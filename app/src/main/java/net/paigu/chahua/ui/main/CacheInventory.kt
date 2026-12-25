package net.paigu.chahua.ui.main

import android.content.Context
import java.io.File
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.data.CacheCatalog
import net.paigu.chahua.data.VideoCache
import net.paigu.chahua.data.VideoThumbnail
import net.paigu.chahua.data.VoiceCache

enum class CacheCategory {
    CHAT_IMAGE,
    STABLE_IMAGE,
    VIDEO,
    VOICE,
    VIDEO_THUMBNAIL,
    TEMP,
}

enum class CacheMediaKind { NONE, IMAGE, VIDEO }

enum class CacheSizeSort { SIZE_DESC, SIZE_ASC }

/** 清理页展示的一项缓存：对应一个逻辑资源（图片 URL / 视频 / 语音 / 一张封面 / 一个临时文件）。 */
data class CacheFileEntry(
    val id: String,
    val category: CacheCategory,
    val key: String,
    val displayName: String,
    val sizeBytes: Long,
    val lastUsedAt: Long,
    /** 只有完整缓存才允许离线播放；仅部分分片命中时为 false。 */
    val isComplete: Boolean = true,
)

val CacheFileEntry.mediaKind: CacheMediaKind
    get() = when (category) {
        CacheCategory.CHAT_IMAGE, CacheCategory.STABLE_IMAGE -> CacheMediaKind.IMAGE
        CacheCategory.VIDEO -> CacheMediaKind.VIDEO
        else -> CacheMediaKind.NONE
    }

val CacheFileEntry.hasVisualPreview: Boolean
    get() = mediaKind != CacheMediaKind.NONE

/** 大小排序只改展示顺序；大小相同时用文件名和 id 保证顺序稳定。 */
internal fun sortCacheEntries(
    entries: List<CacheFileEntry>,
    sort: CacheSizeSort,
): List<CacheFileEntry> {
    val comparator = if (sort == CacheSizeSort.SIZE_ASC) {
        compareBy<CacheFileEntry> { it.sizeBytes }
    } else {
        compareByDescending<CacheFileEntry> { it.sizeBytes }
    }
    return entries.sortedWith(
        comparator
            .thenBy { it.displayName.lowercase() }
            .thenBy { it.id },
    )
}

object CacheInventory {
    private const val CHAT_IMAGE_DIR = "coil3_disk_cache"
    private const val STABLE_IMAGE_DIR = "stable_image_cache"
    private const val VIDEO_CACHE_DIR = "video_cache"
    private const val VOICE_CACHE_DIR = "voice_cache"
    private const val THUMBNAIL_DIR = "video_thumbs"

    private val knownCacheDirs = setOf(
        CHAT_IMAGE_DIR,
        STABLE_IMAGE_DIR,
        VIDEO_CACHE_DIR,
        VOICE_CACHE_DIR,
        THUMBNAIL_DIR,
    )

    /** 需要在后台线程调用：会读取缓存文件统计大小。 */
    fun list(context: Context): List<CacheFileEntry> {
        val app = context.applicationContext
        val entries = mutableListOf<CacheFileEntry>()

        val validRecords = HashSet<String>()
        CacheCatalog.imageRecords().forEach { record ->
            val loader = if (record.stable) {
                AppGraph.stableImageLoader
            } else {
                AppGraph.imageLoader
            }
            val snapshot = runCatching { loader.diskCache?.openSnapshot(record.url) }
                .getOrNull()
            if (snapshot != null) {
                val bytes = runCatching {
                    snapshot.use { it.data.toFile().length() }
                }.getOrDefault(0L)
                if (bytes > 0L) {
                    validRecords.add(CacheCatalog.imageKey(record))
                    entries += CacheFileEntry(
                        id = "image|${if (record.stable) "stable" else "chat"}|${record.url}",
                        category = if (record.stable) CacheCategory.STABLE_IMAGE else CacheCategory.CHAT_IMAGE,
                        key = record.url,
                        displayName = fileNameFromUrl(record.url),
                        sizeBytes = bytes,
                        lastUsedAt = record.lastUsedAt,
                    )
                }
            }
        }
        CacheCatalog.retainImages(validRecords)

        VideoCache.cachedItems().forEach { item ->
            entries += CacheFileEntry(
                id = "video|${item.url}",
                category = CacheCategory.VIDEO,
                key = item.url,
                displayName = fileNameFromUrl(item.url),
                sizeBytes = item.bytes,
                lastUsedAt = item.lastUsedAt,
                isComplete = VideoCache.isCached(item.url),
            )
        }

        VoiceCache.entries().forEach { item ->
            entries += CacheFileEntry(
                id = "voice|${item.url}",
                category = CacheCategory.VOICE,
                key = item.url,
                displayName = item.displayName,
                sizeBytes = item.bytes,
                lastUsedAt = item.lastUsedAt,
            )
        }

        val thumbnailDir = File(app.cacheDir, THUMBNAIL_DIR)
        thumbnailDir.listFiles()
            ?.filter { it.isFile }
            ?.groupBy { it.nameWithoutExtension }
            ?.forEach { (base, files) ->
                val bytes = files.sumOf { it.length() }
                if (bytes > 0L) {
                    entries += CacheFileEntry(
                        id = "thumbnail|$base",
                        category = CacheCategory.VIDEO_THUMBNAIL,
                        key = base,
                        displayName = files.firstOrNull { it.extension == "jpg" }?.name ?: base,
                        sizeBytes = bytes,
                        lastUsedAt = files.maxOfOrNull { it.lastModified() } ?: 0L,
                    )
                }
            }

        val cacheRoot = app.cacheDir
        cacheRoot.listFiles()
            ?.filter { it.name !in knownCacheDirs }
            ?.forEach { child ->
                if (child.isFile) {
                    entries += tempEntry(app, child, child.name)
                } else if (child.isDirectory) {
                    child.walkTopDown()
                        .filter { it.isFile }
                        .forEach { file ->
                            val relative = file.relativeTo(cacheRoot).path
                            entries += tempEntry(app, file, relative)
                        }
                }
            }

        return entries.sortedWith(
            compareBy<CacheFileEntry> { it.category.ordinal }
                .thenByDescending { it.sizeBytes },
        )
    }

    fun delete(context: Context, entry: CacheFileEntry): Boolean {
        val app = context.applicationContext
        return when (entry.category) {
            CacheCategory.CHAT_IMAGE -> {
                val removed = runCatching {
                    AppGraph.imageLoader.diskCache?.remove(entry.key) == true
                }.getOrDefault(false)
                CacheCatalog.removeImage(entry.key, stable = false)
                removed
            }
            CacheCategory.STABLE_IMAGE -> {
                val removed = runCatching {
                    AppGraph.stableImageLoader.diskCache?.remove(entry.key) == true
                }.getOrDefault(false)
                CacheCatalog.removeImage(entry.key, stable = true)
                removed
            }
            CacheCategory.VIDEO -> VideoCache.remove(entry.key)
            CacheCategory.VOICE -> VoiceCache.remove(entry.key)
            CacheCategory.VIDEO_THUMBNAIL -> {
                val dir = File(app.cacheDir, THUMBNAIL_DIR)
                val any = dir.listFiles()
                    ?.filter { it.nameWithoutExtension == entry.key }
                    ?.map { it.delete() }
                    ?.any { it } == true
                VideoThumbnail.clearMemory()
                any
            }
            CacheCategory.TEMP -> {
                val root = app.cacheDir.canonicalFile
                val file = File(root, entry.key).canonicalFile
                if (!file.path.startsWith(root.path + File.separator)) return false
                file.delete()
            }
        }
    }

    fun deleteCategory(context: Context, category: CacheCategory): Int {
        val entries = list(context).filter { it.category == category }
        return entries.count { delete(context, it) }
    }

    private fun tempEntry(app: Context, file: File, relativePath: String): CacheFileEntry =
        CacheFileEntry(
            id = "temp|$relativePath",
            category = CacheCategory.TEMP,
            key = relativePath,
            displayName = relativePath,
            sizeBytes = file.length(),
            lastUsedAt = file.lastModified(),
        )

    private fun fileNameFromUrl(url: String): String =
        url.substringBefore('#')
            .substringBefore('?')
            .substringAfterLast('/')
            .takeIf { it.isNotBlank() }
            ?: url.take(120)
}
