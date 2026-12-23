package net.paigu.chahua.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import java.io.File
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.paigu.chahua.data.AppLog

/**
 * 上传前的图片压缩，规则与 PWA 的 `media-processing/compression.ts` 对齐：
 *
 * - 目标尺寸三约束取最小缩放：短边 ≤ 1400、总像素 ≤ 800 万、长边 ≤ 16000，
 *   所以普通照片被短边压到 1400，聊天长截图仍保留纵向细节；
 * - 有透明通道时优先 WEBP，无透明时 WEBP → JPEG；
 * - 动图（GIF / 动画 WebP）完全不压，避免丢帧；
 * - 压缩后不比原图小 25% 以上就放弃，直接沿用原图；
 * - EXIF 方向按图像自身方向校正后重新编码，避免竖拍照片被旋转。
 */
object ImageCompressor {

    private const val MAX_SHORT_SIDE = 1400
    private const val MAX_PIXELS = 8_000_000
    private const val MAX_LONG_SIDE = 16_000
    private const val WEBP_QUALITY = 60
    private const val JPEG_QUALITY = 80

    /** 值得压缩的最小收益比：压缩结果 ≥ 原图 * 该比例时放弃。 */
    private const val SIZE_SHRINK_THRESHOLD = 0.75

    data class PreparedImage(
        val uri: Uri,
        val mimeType: String,
        val size: Long,
        val width: Int?,
        val height: Int?,
        val compressed: Boolean,
    )

    /**
     * 压缩一张图片。[maxBytes] 是最小可用校验：原图本身超标时仍然压缩，
     * 压缩后仍超标返回 null，由调用方提示「图片过大」。
     */
    suspend fun compress(context: Context, uri: Uri, maxBytes: Long): PreparedImage? =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val mime = resolver.getType(uri) ?: "image/jpeg"
            val sourceSize = runCatching {
                resolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
            }.getOrNull() ?: 0L

            // 动图不压缩：解码-重编码会丢帧。
            if (isAnimated(context, uri, mime)) {
                return@withContext if (sourceSize in 1..maxBytes) {
                    PreparedImage(uri, mime, sourceSize, null, null, compressed = false)
                } else {
                    null
                }
            }

            val bounds = readBounds(context, uri) ?: return@withContext null
            val target = targetSize(bounds.first, bounds.second)
            val decoded = decodeScaled(context, uri, target.first, target.second)
                ?: return@withContext fallback(uri, mime, sourceSize, bounds, maxBytes)

            val rotated = applyOrientation(context, uri, decoded)
            val encoded = encode(context, rotated)
            if (encoded == null) {
                return@withContext fallback(uri, mime, sourceSize, bounds, maxBytes)
            }
            val encodedSize = encoded.file.length()
            if (encodedSize > maxBytes) {
                encoded.file.delete()
                return@withContext null
            }
            // 收益不足时保留原图，减少一次无意义的转码与画质损失。
            if (sourceSize > 0 && encodedSize >= sourceSize * SIZE_SHRINK_THRESHOLD) {
                encoded.file.delete()
                return@withContext if (sourceSize <= maxBytes) {
                    PreparedImage(uri, mime, sourceSize, bounds.first, bounds.second, false)
                } else {
                    null
                }
            }
            AppLog.d(
                "ImageCompress",
                "compressed ${sourceSize}B -> ${encodedSize}B (${encoded.width}x${encoded.height})",
            )
            PreparedImage(
                uri = Uri.fromFile(encoded.file),
                mimeType = encoded.mimeType,
                size = encodedSize,
                width = encoded.width,
                height = encoded.height,
                compressed = true,
            )
        }

    private fun fallback(
        uri: Uri,
        mime: String,
        size: Long,
        bounds: Pair<Int, Int>,
        maxBytes: Long,
    ): PreparedImage? = if (size in 1..maxBytes) {
        PreparedImage(uri, mime, size, bounds.first, bounds.second, compressed = false)
    } else {
        null
    }

    private fun targetSize(width: Int, height: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return width to height
        val shortSide = min(width, height).toFloat()
        val longSide = max(width, height).toFloat()
        val scale = min(
            1f,
            min(
                MAX_SHORT_SIDE / shortSide,
                sqrt(MAX_PIXELS.toFloat() / (width.toFloat() * height.toFloat())),
            ),
        ).let { it.coerceAtMost(MAX_LONG_SIDE / longSide) }
        return max(1, floor(width * scale).toInt()) to max(1, floor(height * scale).toInt())
    }

    private fun readBounds(context: Context, uri: Uri): Pair<Int, Int>? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            }
            if (options.outWidth > 0 && options.outHeight > 0) {
                options.outWidth to options.outHeight
            } else {
                null
            }
        }.getOrNull()
    }

    private fun decodeScaled(
        context: Context,
        uri: Uri,
        targetWidth: Int,
        targetHeight: Int,
    ): Bitmap? = runCatching {
        val bounds = readBounds(context, uri) ?: return@runCatching null
        var sample = 1
        while (bounds.first / (sample * 2) >= targetWidth &&
            bounds.second / (sample * 2) >= targetHeight
        ) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: return@runCatching null
        // 采样后仍比目标大时再等比缩放到目标尺寸，避免上传超大位图。
        if (bitmap.width <= targetWidth && bitmap.height <= targetHeight) {
            bitmap
        } else {
            val scaled = Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
            if (scaled !== bitmap) bitmap.recycle()
            scaled
        }
    }.getOrNull()

    /** 按 EXIF 方向把图摆正；没有方向信息时原样返回。 */
    private fun applyOrientation(context: Context, uri: Uri, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
        val matrix = android.graphics.Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return bitmap
        }
        return runCatching {
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated !== bitmap) bitmap.recycle()
            rotated
        }.getOrDefault(bitmap)
    }

    private data class Encoded(val file: File, val mimeType: String, val width: Int, val height: Int)

    /**
     * 编码为 WEBP（有透明通道也能保留），写入应用缓存目录。
     *
     * 不落在 `java.io.tmpdir`：那个路径在 Android 上不保证可写，也不归应用管理。
     */
    private fun encode(context: Context, bitmap: Bitmap): Encoded? = runCatching {
        val dir = File(context.cacheDir, "compressed").apply { mkdirs() }
        val file = File(dir, "img-${System.currentTimeMillis()}.webp")
        file.outputStream().use { stream ->
            val format = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
            if (!bitmap.compress(format, WEBP_QUALITY, stream)) return@runCatching null
        }
        if (file.length() <= 0L) {
            file.delete()
            return@runCatching null
        }
        Encoded(file, "image/webp", bitmap.width, bitmap.height)
    }.getOrNull()

    /** 动图判定：GIF 直接按 MIME 判定，动画 WebP 看 VP8X 头。 */
    private fun isAnimated(context: Context, uri: Uri, mime: String): Boolean {
        if (mime.equals("image/gif", ignoreCase = true)) return true
        val header = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArray(32)
                val read = input.read(buffer)
                if (read < 16) ByteArray(0) else buffer.copyOf(read)
            }
        }.getOrNull() ?: return false
        // RIFF....WEBPVP8X 且 VP8X 的动画标志位（0x02）被置上。
        if (header.size >= 21 &&
            String(header, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(header, 8, 4, Charsets.US_ASCII) == "WEBP" &&
            String(header, 12, 4, Charsets.US_ASCII) == "VP8X"
        ) {
            return header[20].toInt() and 0x02 != 0
        }
        return false
    }

    /** 供上传前判断是否可以压缩：只处理常见位图格式。 */
    fun isCompressibleMime(mime: String): Boolean = when (mime.lowercase()) {
        "image/jpeg", "image/png", "image/webp", "image/jpg" -> true
        else -> false
    }
}
