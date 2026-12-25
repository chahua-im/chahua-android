package net.paigu.chahua.ui.main

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.data.VideoCache
import net.paigu.chahua.data.VideoThumbnail

internal data class CacheThumbnail(
    val bitmap: Bitmap,
    val durationMs: Long = 0L,
)

internal data class CacheMediaFacts(
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val durationMs: Long = 0L,
)

internal fun formatCacheDuration(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    val minuteText = minutes.toString().padStart(2, '0')
    val secondText = seconds.toString().padStart(2, '0')
    return if (hours > 0L) "$hours:$minuteText:$secondText" else "$minuteText:$secondText"
}

/**
 * 缓存文件页专用的本地预览加载器。
 *
 * 与聊天里的图片 / 视频封面加载不同，这里严格只读本地缓存：
 * - 图片只从 Coil 磁盘缓存快照解码，不把原始 URL 交给网络图片加载器；
 * - 视频只读已有封面或已缓存的本地分片，缺帧时返回 null，绝不补下载；
 * - 不产生新的磁盘文件，不修改缓存统计；缩略图只留在有上限的内存 LRU。
 */
internal object CachePreviewLoader {
    private const val MEMORY_CACHE_BYTES = 24 * 1024 * 1024

    private val videoSemaphore = Semaphore(2)

    private val memory = object : LruCache<String, CacheThumbnail>(MEMORY_CACHE_BYTES) {
        override fun sizeOf(key: String, value: CacheThumbnail): Int =
            value.bitmap.allocationByteCount.coerceAtLeast(1)
    }

    private fun cacheKey(entry: CacheFileEntry, targetPx: Int): String =
        "${entry.id}|${entry.sizeBytes}|${entry.lastUsedAt}|$targetPx"

    fun peek(entry: CacheFileEntry, targetPx: Int): CacheThumbnail? =
        memory.get(cacheKey(entry, targetPx))

    fun invalidate(entryId: String) {
        val prefix = "$entryId|"
        memory.snapshot().keys
            .filter { it.startsWith(prefix) }
            .forEach { memory.remove(it) }
    }

    fun clearMemory() {
        memory.evictAll()
    }

    suspend fun loadThumbnail(
        context: Context,
        entry: CacheFileEntry,
        targetPx: Int,
    ): CacheThumbnail? {
        if (!entry.hasVisualPreview || targetPx <= 0) return null
        val key = cacheKey(entry, targetPx)
        memory.get(key)?.let { return it }
        val loaded = withContext(Dispatchers.IO) {
            when (entry.mediaKind) {
                CacheMediaKind.IMAGE -> loadImageThumbnail(context, entry, targetPx)
                CacheMediaKind.VIDEO -> videoSemaphore.withPermit {
                    loadVideoThumbnail(context, entry, targetPx)
                }
                CacheMediaKind.NONE -> null
            }
        }
        if (loaded != null) memory.put(key, loaded)
        return loaded
    }

    suspend fun loadFacts(context: Context, entry: CacheFileEntry): CacheMediaFacts =
        withContext(Dispatchers.IO) {
            when (entry.mediaKind) {
                CacheMediaKind.IMAGE -> loadImageFacts(context, entry)
                CacheMediaKind.VIDEO -> videoSemaphore.withPermit { loadVideoFacts(context, entry) }
                CacheMediaKind.NONE -> CacheMediaFacts()
            }
        }

    private fun loadImageThumbnail(
        context: Context,
        entry: CacheFileEntry,
        targetPx: Int,
    ): CacheThumbnail? {
        val loader = if (entry.category == CacheCategory.STABLE_IMAGE) {
            AppGraph.stableImageLoader
        } else {
            AppGraph.imageLoader
        }
        val snapshot = runCatching { loader.diskCache?.openSnapshot(entry.key) }.getOrNull()
            ?: return null
        return snapshot.use { snap ->
            val file = runCatching { snap.data.toFile() }.getOrNull() ?: return null
            decodeFile(file, targetPx, targetPx)?.let { CacheThumbnail(it) }
        }
    }

    private fun loadImageFacts(context: Context, entry: CacheFileEntry): CacheMediaFacts {
        val loader = if (entry.category == CacheCategory.STABLE_IMAGE) {
            AppGraph.stableImageLoader
        } else {
            AppGraph.imageLoader
        }
        val snapshot = runCatching { loader.diskCache?.openSnapshot(entry.key) }.getOrNull()
            ?: return CacheMediaFacts()
        return snapshot.use { snap ->
            val file = runCatching { snap.data.toFile() }.getOrNull() ?: return CacheMediaFacts()
            val size = readImageSize(file) ?: return CacheMediaFacts()
            CacheMediaFacts(widthPx = size.first, heightPx = size.second)
        }
    }

    private fun loadVideoThumbnail(
        context: Context,
        entry: CacheFileEntry,
        targetPx: Int,
    ): CacheThumbnail? {
        val durationFromDisk = VideoThumbnail.cachedDurationMs(context, entry.key)
        val poster = VideoThumbnail.cachedPosterFile(context, entry.key)
        if (poster != null) {
            decodeFile(poster, targetPx, targetPx)?.let { bitmap ->
                return CacheThumbnail(bitmap, durationFromDisk)
            }
        }
        return extractLocalVideoFrame(entry.key) { width, height ->
            if (width > 0 && height > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                val (targetWidth, targetHeight) = fitSize(width, height, targetPx, targetPx)
                targetWidth to targetHeight
            } else {
                null
            }
        }?.let { frame ->
            val scaled = scaleToFit(frame.first, targetPx, targetPx)
            CacheThumbnail(scaled, frame.second)
        }
    }

    private fun loadVideoFacts(context: Context, entry: CacheFileEntry): CacheMediaFacts {
        val fallbackDuration = VideoThumbnail.cachedDurationMs(context, entry.key)
        return readLocalVideoMetadata(entry.key)?.let { meta ->
            CacheMediaFacts(
                widthPx = if (meta.rotation % 180 != 0) meta.height else meta.width,
                heightPx = if (meta.rotation % 180 != 0) meta.width else meta.height,
                durationMs = meta.durationMs.takeIf { it > 0L } ?: fallbackDuration,
            )
        } ?: CacheMediaFacts(durationMs = fallbackDuration)
    }

    /**
     * 从本地分片里取第一帧。返回的 Pair 是帧和时长；抽帧失败（例如只缓存了尾部片段）
     * 时返回 null，不会请求网络。
     */
    private fun extractLocalVideoFrame(
        url: String,
        targetSize: (width: Int, height: Int) -> Pair<Int, Int>?,
    ): Pair<Bitmap, Long>? {
        val source = VideoCache.localOnlyMediaDataSource(url) ?: return null
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(source)
            val duration = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(0L) ?: 0L
            val width = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val height = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val size = targetSize(width, height)
            val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && size != null) {
                retriever.getScaledFrameAtTime(
                    0L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    size.first,
                    size.second,
                )
            } else {
                retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.frameAtTime
            }
            frame?.let { it to duration }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private data class LocalVideoMetadata(
        val width: Int,
        val height: Int,
        val rotation: Int,
        val durationMs: Long,
    )

    private fun readLocalVideoMetadata(url: String): LocalVideoMetadata? {
        val source = VideoCache.localOnlyMediaDataSource(url) ?: return null
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(source)
            LocalVideoMetadata(
                width = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    ?.toIntOrNull() ?: 0,
                height = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    ?.toIntOrNull() ?: 0,
                rotation = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                    ?.toIntOrNull() ?: 0,
                durationMs = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()
                    ?.coerceAtLeast(0L) ?: 0L,
            )
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun decodeFile(file: File, maxWidth: Int, maxHeight: Int): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(file)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val (targetWidth, targetHeight) = fitSize(
                    info.size.width,
                    info.size.height,
                    maxWidth,
                    maxHeight,
                )
                decoder.setTargetSize(targetWidth, targetHeight)
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxWidth, maxHeight)
            }
            val decoded = BitmapFactory.decodeFile(file.absolutePath, options)
                ?: return@runCatching null
            val (targetWidth, targetHeight) = fitSize(
                decoded.width,
                decoded.height,
                maxWidth,
                maxHeight,
            )
            val scaled = if (decoded.width == targetWidth && decoded.height == targetHeight) {
                decoded
            } else {
                val resized = Bitmap.createScaledBitmap(decoded, targetWidth, targetHeight, true)
                if (resized !== decoded) decoded.recycle()
                resized
            }
            applyExifOrientation(file, scaled)
        }
    }.getOrNull()

    private fun readImageSize(file: File): Pair<Int, Int>? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            var size: Pair<Int, Int>? = null
            val source = ImageDecoder.createSource(file)
            val ignored = runCatching {
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    size = info.size.width to info.size.height
                    decoder.setTargetSize(1, 1)
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            }.getOrNull()
            ignored?.recycle()
            size
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                bounds.outWidth to bounds.outHeight
            } else {
                null
            }
        }
    }.getOrNull()

    private fun applyExifOrientation(file: File, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return runCatching {
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated !== bitmap) bitmap.recycle()
            rotated
        }.getOrDefault(bitmap)
    }

    private fun scaleToFit(bitmap: Bitmap, maxWidth: Int, maxHeight: Int): Bitmap {
        val (width, height) = fitSize(bitmap.width, bitmap.height, maxWidth, maxHeight)
        if (width == bitmap.width && height == bitmap.height) return bitmap
        val scaled = runCatching {
            Bitmap.createScaledBitmap(bitmap, width, height, true)
        }.getOrDefault(bitmap)
        if (scaled !== bitmap) bitmap.recycle()
        return scaled
    }

    private fun fitSize(width: Int, height: Int, maxWidth: Int, maxHeight: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 1 to 1
        val scale = min(
            maxWidth.toFloat() / width,
            maxHeight.toFloat() / height,
        ).coerceAtMost(1f)
        return max(1, (width * scale).roundToInt()) to max(1, (height * scale).roundToInt())
    }

    private fun sampleSize(width: Int, height: Int, maxWidth: Int, maxHeight: Int): Int {
        var sample = 1
        while (width / (sample * 2) >= maxWidth && height / (sample * 2) >= maxHeight) {
            sample *= 2
        }
        return sample
    }
}
