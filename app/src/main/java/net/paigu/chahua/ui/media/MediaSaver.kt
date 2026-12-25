package net.paigu.chahua.ui.media

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import coil3.disk.DiskCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.data.AppLog
import net.paigu.chahua.data.DownloadedFile
import net.paigu.chahua.data.DownloadManager
import net.paigu.chahua.data.VideoCache
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

/** 一次保存请求（图片 / 视频 / 文件）。 */
data class MediaSaveRequest(
    val url: String,
    val kind: String,
    val fileName: String?,
    val sizeBytes: Long = 0L,
)

/** 下载媒体文件并保存到系统相册（图片）或影片（视频）。 */
object MediaSaver {

    private const val TAG = "MediaSaver"
    private const val MAX_INSERT_RETRIES = 8

    /**
     * 与应用同生命周期的作用域：保存过程中退出界面 / 销毁 Activity
     * 都不会中断下载。
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _saving = MutableStateFlow<Set<String>>(emptySet())

    /** 正在保存的媒体 URL，界面退出后再回来仍可显示进度。 */
    val saving: StateFlow<Set<String>> = _saving.asStateFlow()

    /**
     * 后台批量保存到相册 / 影片：顺序执行，避免一次打满带宽。
     * 回调在主线程执行，[onResult] 带上成功与失败数量。
     */
    fun saveToGalleryInBackground(
        context: Context,
        requests: List<MediaSaveRequest>,
        onEachSaved: (MediaSaveRequest) -> Unit = {},
        onResult: (saved: Int, failed: Int, firstError: String?) -> Unit = { _, _, _ -> },
    ) {
        if (requests.isEmpty()) return
        val appContext = context.applicationContext
        scope.launch {
            var saved = 0
            var failed = 0
            var firstError: String? = null
            requests.forEach { request ->
                _saving.update { it + request.url }
                val result = runCatching {
                    downloadToGallery(
                        context = appContext,
                        url = request.url,
                        kind = request.kind,
                        fileName = request.fileName,
                        sizeBytes = request.sizeBytes,
                    )
                }
                _saving.update { it - request.url }
                if (result.isSuccess) {
                    saved++
                    withContext(Dispatchers.Main) { onEachSaved(request) }
                } else {
                    failed++
                    if (firstError == null) firstError = result.exceptionOrNull()?.message
                }
            }
            withContext(Dispatchers.Main) { onResult(saved, failed, firstError) }
        }
    }

    /** 后台保存普通文件到系统“下载”目录；同样不随界面销毁而取消。 */
    fun saveFileInBackground(
        url: String,
        fileName: String?,
        mime: String,
        onResult: (Result<String>) -> Unit,
    ) {
        DownloadManager.startFileDownload(url, fileName, mime, onResult)
    }

    /**
     * 保存媒体到相册 / 影片，返回最终保存的文件名。
     *
     * 优先复用本地已经下载好的字节，不把同一份内容再下一次：
     * - 图片：Coil 磁盘缓存 —— 用户既然已经在查看器里看到这张图，说明这份字节早就下载好了；
     * - 视频：ExoPlayer 的 [VideoCache] —— 整段缓存完整时直接从缓存拷贝，有空洞才回退下载。
     *
     * 缓存里就是原内容：Coil 3 的磁盘缓存只存网络响应的原始编码字节
     * （解码尺寸、裁剪、crossfade 等变换只影响内存缓存与解码结果），
     * 视频缓存则是把响应字节逐段原样落盘，所以拷出来的文件与
     * 「用同一个 URL 重新下载」逐字节一致，也仍是原始尺寸与原始格式。
     *
     * 缓存不可用时回退到网络下载（没在本地看过 / 播过、被 LRU 淘汰、用户清过缓存、
     * 视频还有空洞等），两条路径写入相册的逻辑完全一致。
     * 回退只针对「缓存没有 / 读取缓存失败」；已经拿到字节后的相册写入失败会直接抛出，
     * 不再重新下载一遍来掩盖真正的错误。
     *
     * Android 10+ 走 MediaStore（无需权限）；Android 9 及以下写入公共目录，需要 WRITE_EXTERNAL_STORAGE 权限。
     */
    suspend fun downloadToGallery(
        context: Context,
        url: String,
        kind: String,
        fileName: String?,
        sizeBytes: Long = 0L,
    ): String = withContext(Dispatchers.IO) {
        val isVideo = kind.startsWith("video")
        val mime = galleryMimeType(kind, fileName, url, isVideo)
        val name = galleryDisplayName(url, fileName, isVideo, mime)

        val fromCache = if (isVideo) {
            copyFromVideoCache(context, url, sizeBytes, mime, name)
        } else {
            copyFromImageCache(context, url, mime, name)
        }
        if (fromCache) return@withContext name

        val response = AppGraph.apiClient.okHttpClient.newCall(authRequest(url)).execute()
        response.use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            val body = r.body ?: throw IOException("Empty response body")
            writeToGallery(context, body.byteStream(), isVideo, mime, name)
        }
        name
    }

    /** 下载普通文件并保存到系统“下载”目录（Q+ 用 MediaStore，无需权限）。 */
    suspend fun downloadFile(
        context: Context,
        url: String,
        fileName: String?,
        mime: String,
        onProgress: ((downloadedBytes: Long, totalBytes: Long) -> Unit)? = null,
    ): DownloadedFile = withContext(Dispatchers.IO) {
        val resolvedMime = downloadMimeType(mime, fileName, url)
        val name = buildDownloadName(url, fileName, resolvedMime)
        val response = AppGraph.apiClient.okHttpClient.newCall(authRequest(url)).execute()
        response.use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            val body = r.body ?: throw IOException("Empty response body")
            val totalBytes = body.contentLength().coerceAtLeast(0L)
            val input = if (onProgress != null) {
                ProgressInputStream(body.byteStream(), totalBytes, onProgress)
            } else {
                body.byteStream()
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val inserted = writeFileToDownloads(context, input, resolvedMime, name)
                val actualSize = runCatching {
                    context.contentResolver.openAssetFileDescriptor(inserted.uri, "r")
                        ?.use { it.length }
                }.getOrNull()?.takeIf { it > 0L } ?: totalBytes
                DownloadedFile(
                    displayName = inserted.displayName,
                    mime = resolvedMime,
                    sizeBytes = actualSize,
                    contentUri = inserted.uri.toString(),
                )
            } else {
                val file = writeFileToLegacyDownloads(context, input, resolvedMime, name)
                DownloadedFile(
                    displayName = file.name,
                    mime = resolvedMime,
                    sizeBytes = file.length(),
                    filePath = file.absolutePath,
                )
            }
        }
    }

    /**
     * 尝试把 ExoPlayer 视频缓存里已完整下载的字节直接写进影片（只用于视频）。
     *
     * @return true 表示已经存好；false 表示没有完整缓存（或缓存读取失败），调用方应回退到网络下载。
     */
    private fun copyFromVideoCache(
        context: Context,
        url: String,
        sizeHint: Long,
        mime: String,
        name: String,
    ): Boolean {
        val stream = runCatching { VideoCache.openCachedStream(url, sizeHint) }
            .getOrNull() ?: return false
        return stream.asCacheSource().use { input ->
            try {
                writeToGallery(context, input, true, mime, name)
                AppLog.d(TAG, "保存命中视频缓存: $url")
                true
            } catch (e: CacheReadException) {
                AppLog.w(TAG, "读取视频缓存失败，改为下载: ${e.message}")
                false
            } catch (e: Exception) {
                AppLog.w(TAG, "从视频缓存写入相册失败: ${e.message}")
                throw e
            }
        }
    }

    /**
     * 尝试把 Coil 磁盘缓存里的原始字节直接写进相册（只用于图片）。
     *
     * @return true 表示已经存好；false 表示没有缓存（或缓存读取失败），调用方应回退到网络下载。
     */
    private fun copyFromImageCache(
        context: Context,
        url: String,
        mime: String,
        name: String,
    ): Boolean {
        val snapshot = openCachedImage(url) ?: return false
        // 拷贝期间必须保持 snapshot 打开：打开状态下该条目不会被 LRU 清理或改写。
        return snapshot.use { snap ->
            val raw = runCatching { snap.data.toFile().inputStream() }.getOrElse {
                AppLog.w(TAG, "读取图片缓存失败，改为下载: ${it.message}")
                return false
            }
            raw.asCacheSource().use { input ->
                try {
                    writeToGallery(context, input, false, mime, name)
                    AppLog.d(TAG, "保存命中图片缓存: $url")
                    true
                } catch (e: CacheReadException) {
                    AppLog.w(TAG, "读取图片缓存失败，改为下载: ${e.message}")
                    false
                } catch (e: Exception) {
                    AppLog.w(TAG, "从图片缓存写入相册失败: ${e.message}")
                    throw e
                }
            }
        }
    }

    /**
     * 取 Coil 网络磁盘缓存里这个 URL 的条目；没有（未展示过 / 被 LRU 淘汰 / 用户清过缓存）
     * 或条目正在写入（尚未提交）时返回 null。
     *
     * Coil 3 的磁盘缓存 key 就是 URL 本身（`NetworkFetcher.diskCacheKey = diskCacheKey ?: url`），
     * 与 [net.paigu.chahua.ui.common.AuthAsyncImage] 展示时命中的是同一份条目，
     * 所以只要图片能显示出来，这里通常就能读到。
     *
     * 打开期间该条目不会被清理，调用方必须尽快 close。
     */
    private fun openCachedImage(url: String): DiskCache.Snapshot? =
        runCatching { AppGraph.imageLoader.diskCache?.openSnapshot(url) }.getOrNull()
            ?: runCatching { AppGraph.stableImageLoader.diskCache?.openSnapshot(url) }
                .getOrNull()

    /** 统一的媒体请求：只对服务端同源地址附加鉴权头（与 Coil、视频缓存的取头判断一致）。 */
    private fun authRequest(url: String): Request =
        Request.Builder()
            .url(url)
            .get()
            .apply {
                AppGraph.session.authHeadersFor(url).forEach { (k, v) -> header(k, v) }
            }
            .build()

    /** 按系统版本把输入流写入相册（图片）或影片（视频）；输入流由写入方负责关闭。 */
    private fun writeToGallery(
        context: Context,
        input: InputStream,
        isVideo: Boolean,
        mime: String,
        name: String,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            writeToMediaStore(context, input, isVideo, mime, name)
        } else {
            writeToLegacyStorage(context, input, isVideo, mime, name)
        }
    }

    private fun writeToMediaStore(
        context: Context,
        input: InputStream,
        isVideo: Boolean,
        mime: String,
        name: String,
    ) {
        // 注意末尾的斜杠：MediaStore 按 RELATIVE_PATH 归组，后续按相同值查询重名。
        val relativePath = if (isVideo) {
            "${Environment.DIRECTORY_MOVIES}/Chahua/"
        } else {
            "${Environment.DIRECTORY_PICTURES}/Chahua/"
        }
        val collection = if (isVideo) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val inserted = insertMediaStoreEntry(
            context = context,
            collection = collection,
            relativePath = relativePath,
            mime = mime,
            name = name,
        )
        try {
            val out = context.contentResolver.openOutputStream(inserted.uri)
                ?: throw IOException("MediaStore open failed")
            out.use { output ->
                input.use { it.copyTo(output) }
            }
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            context.contentResolver.update(inserted.uri, done, null, null)
        } catch (e: Exception) {
            context.contentResolver.delete(inserted.uri, null, null)
            throw e
        }
    }

    @Suppress("DEPRECATION")
    private fun writeToLegacyStorage(
        context: Context,
        input: InputStream,
        isVideo: Boolean,
        mime: String,
        name: String,
    ) {
        val baseDir = Environment.getExternalStoragePublicDirectory(
            if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES,
        )
        val dir = File(baseDir, "Chahua").apply { mkdirs() }
        val file = File(dir, uniqueLegacyName(dir, name, mime))
        FileOutputStream(file).use { out ->
            input.use { it.copyTo(out) }
        }
        context.sendBroadcast(
            Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, Uri.fromFile(file)),
        )
    }

    private data class InsertedMediaStoreFile(
        val uri: Uri,
        val displayName: String,
    )

    private fun writeFileToDownloads(
        context: Context,
        input: InputStream,
        mime: String,
        name: String,
    ): InsertedMediaStoreFile {
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/Chahua/"
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val inserted = insertMediaStoreEntry(
            context = context,
            collection = collection,
            relativePath = relativePath,
            mime = mime.ifBlank { "application/octet-stream" },
            name = name,
        )
        try {
            val out = context.contentResolver.openOutputStream(inserted.uri)
                ?: throw IOException("MediaStore open failed")
            out.use { output ->
                input.use { it.copyTo(output) }
            }
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            context.contentResolver.update(inserted.uri, done, null, null)
        } catch (e: Exception) {
            context.contentResolver.delete(inserted.uri, null, null)
            throw e
        }
        return inserted
    }

    /**
     * 向 MediaStore 插入一条 pending 文件。
     *
     * 部分定制 ROM 在当前目录已有同名记录时会让 `insert` 直接返回 null，所以先按
     * RELATIVE_PATH 查重，插入仍失败时再用 `name(1).ext` 形式重试。
     */
    private fun insertMediaStoreEntry(
        context: Context,
        collection: Uri,
        relativePath: String,
        mime: String,
        name: String,
    ): InsertedMediaStoreFile {
        val resolver = context.contentResolver
        val existingNames = runCatching {
            resolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                "${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
                arrayOf(relativePath),
                null,
            )?.use { cursor ->
                buildSet {
                    while (cursor.moveToNext()) {
                        cursor.getString(0)?.let(::add)
                    }
                }
            }.orEmpty()
        }.getOrDefault(emptySet())

        var candidate = if (name in existingNames) {
            var index = 1
            while (true) {
                val numbered = numberedFileName(name, index)
                if (numbered !in existingNames) break
                index++
            }
            numberedFileName(name, index)
        } else {
            name
        }

        var index = 1
        while (true) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, candidate)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values)
            if (uri != null) return InsertedMediaStoreFile(uri, candidate)
            if (index > MAX_INSERT_RETRIES) {
                throw IOException("MediaStore insert failed: $relativePath$candidate")
            }
            candidate = numberedFileName(name, index)
            index++
        }
    }

    @Suppress("DEPRECATION")
    private fun writeFileToLegacyDownloads(
        context: Context,
        input: InputStream,
        mime: String,
        name: String,
    ): File {
        val baseDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val dir = File(baseDir, "Chahua").apply { mkdirs() }
        val file = File(dir, uniqueDownloadName(dir, name, mime))
        FileOutputStream(file).use { out ->
            input.use { it.copyTo(out) }
        }
        context.sendBroadcast(
            Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, Uri.fromFile(file)),
        )
        return file
    }

    private fun uniqueDownloadName(dir: File, name: String, mime: String): String {
        if (!File(dir, name).exists()) return name
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else downloadExtension(mime)
        var index = 1
        var candidate = "$stem($index)$ext"
        while (File(dir, candidate).exists()) {
            index++
            candidate = "$stem($index)$ext"
        }
        return candidate
    }

    private fun buildDownloadName(url: String, fileName: String?, mime: String): String {
        val raw = fileName
            ?.takeIf { it.isNotBlank() }
            ?: url.substringAfterLast('/').substringBefore('?').ifBlank { null }
            ?: "file_${System.currentTimeMillis()}"
        val cleaned = raw
            .take(120)
            .map { if (it.isLetterOrDigit() || it == '.' || it == '-' || it == '_') it else '_' }
            .joinToString("")
            .trim('_')
            .ifBlank { "file_${System.currentTimeMillis()}" }
        return if (cleaned.contains('.')) cleaned else "$cleaned${downloadExtension(mime)}"
    }

    private fun downloadExtension(mime: String): String = when (mime.lowercase()) {
        "application/pdf" -> ".pdf"
        "application/zip" -> ".zip"
        "application/x-zip-compressed" -> ".zip"
        "text/plain" -> ".txt"
        "application/json" -> ".json"
        "application/msword" -> ".doc"
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> ".docx"
        "application/vnd.ms-excel" -> ".xls"
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> ".xlsx"
        "application/vnd.ms-powerpoint" -> ".ppt"
        "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> ".pptx"
        "audio/mpeg" -> ".mp3"
        else -> ".bin"
    }

    private fun uniqueLegacyName(dir: File, name: String, mime: String): String {
        if (!File(dir, name).exists()) return name
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else galleryExtensionForMime(mime)
        var index = 1
        var candidate = "$stem($index)$ext"
        while (File(dir, candidate).exists()) {
            index++
            candidate = "$stem($index)$ext"
        }
        return candidate
    }

    /**
     * 只把缓存读取过程中的 IOException 标成 [CacheReadException]；
     * 写入相册时的异常保持原样。这样上层才知道什么时候该回退网络。
     */
    private fun InputStream.asCacheSource(): InputStream = object : FilterInputStream(this) {
        override fun read(): Int = try {
            super.read()
        } catch (e: IOException) {
            throw CacheReadException(e)
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int = try {
            super.read(b, off, len)
        } catch (e: IOException) {
            throw CacheReadException(e)
        }
    }

    private class CacheReadException(cause: IOException) :
        IOException(cause.message ?: "读取缓存失败", cause)

    /** 只用于统计已读取字节；进度回调异常（如取消）会原样向上抛出。 */
    private class ProgressInputStream(
        source: InputStream,
        private val totalBytes: Long,
        private val onProgress: (Long, Long) -> Unit,
    ) : FilterInputStream(source) {
        private var bytesRead = 0L
        private var lastReportAt = 0L

        override fun read(): Int {
            val value = super.read()
            if (value >= 0) report(1L)
            return value
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = super.read(b, off, len)
            if (count > 0) report(count.toLong())
            return count
        }

        private fun report(count: Long) {
            bytesRead += count
            val now = SystemClock.elapsedRealtime()
            if (lastReportAt == 0L || now - lastReportAt >= 100L || bytesRead == totalBytes) {
                lastReportAt = now
                onProgress(bytesRead, totalBytes)
            }
        }
    }
}
