package net.paigu.chahua.data

import android.content.Context
import android.os.SystemClock
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import net.paigu.chahua.R

@Serializable
enum class DownloadKind { FILE, VIDEO_CACHE }

@Serializable
enum class DownloadStatus { RUNNING, COMPLETED, FAILED, CANCELED, MISSING }

@Serializable
data class DownloadTask(
    val id: String,
    val kind: DownloadKind,
    val url: String,
    val name: String,
    val fileName: String? = null,
    val mime: String? = null,
    /** 视频附件标注的原始大小，重试和展示都使用它；未知为 0。 */
    val sizeHint: Long = 0L,
    val totalBytes: Long = 0L,
    val downloadedBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val status: DownloadStatus = DownloadStatus.RUNNING,
    val error: String? = null,
    /** 文件实际保存名或缓存后的说明，供下载历史展示。 */
    val destination: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    /** false 表示自动视频预缓存：只出现在进行中，不写入下载历史。 */
    val history: Boolean = true,
) {
    val isActive: Boolean get() = status == DownloadStatus.RUNNING

    val progress: Float?
        get() = if (totalBytes > 0L) {
            (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
        } else {
            null
        }
}

/** 下载器实际写入磁盘后的结果；位置可能是 MediaStore content URI，也可能是旧系统的文件路径。 */
data class DownloadedFile(
    val displayName: String,
    val mime: String,
    val sizeBytes: Long = 0L,
    val contentUri: String? = null,
    val filePath: String? = null,
)

/**
 * 已下载文件索引项。
 *
 * 这份索引独立于可见的下载历史：清空历史、裁剪旧任务后，聊天里仍能直接打开本地文件。
 */
@Serializable
data class DownloadedFileRecord(
    val url: String,
    val displayName: String,
    val mime: String = "application/octet-stream",
    val sizeBytes: Long = 0L,
    val contentUri: String? = null,
    val filePath: String? = null,
    val savedAt: Long = 0L,
)

private typealias FileDownloader = suspend (
    url: String,
    fileName: String?,
    mime: String,
    onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
) -> DownloadedFile

/**
 * 统一的下载任务状态源：聊天分享文件 + 视频缓存下载。
 *
 * 任务在应用级作用域执行，退出页面或切到后台仍继续；历史记录持久化到 filesDir。
 * 这里不负责发通知。
 */
object DownloadManager {
    private const val HISTORY_FILE = "download_history.json"
    private const val DOWNLOADED_FILES_FILE = "downloaded_files.json"
    private const val MAX_HISTORY = 100
    private const val PROGRESS_INTERVAL_MS = 200L
    private const val PERSIST_DELAY_MS = 400L

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val ordered = LinkedHashMap<String, DownloadTask>()
    private val downloadedFiles = LinkedHashMap<String, DownloadedFileRecord>()
    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()
    private val _downloadedFiles = MutableStateFlow<Map<String, DownloadedFileRecord>>(emptyMap())
    val completedFiles: StateFlow<Map<String, DownloadedFileRecord>> = _downloadedFiles.asStateFlow()

    private var appContext: Context? = null
    private var fileDownloader: FileDownloader? = null
    private val fileJobs = ConcurrentHashMap<String, Job>()
    private val canceledFiles = ConcurrentHashMap.newKeySet<String>()
    private val lastSpeedAt = HashMap<String, Long>()
    private val lastSpeedBytes = HashMap<String, Long>()
    private val lastProgressEmit = HashMap<String, Long>()
    private var persistJob: Job? = null

    private fun fileId(url: String): String = "file|$url"

    private fun videoId(url: String): String = "video|$url"

    fun init(context: Context, downloader: FileDownloader? = null) {
        appContext = context.applicationContext
        fileDownloader = downloader
        val loaded = runCatching {
            val file = File(context.applicationContext.filesDir, HISTORY_FILE)
            if (file.exists()) {
                json.decodeFromString<List<DownloadTask>>(file.readText())
            } else {
                emptyList()
            }
        }.getOrDefault(emptyList())
        val loadedFiles = runCatching {
            val file = File(context.applicationContext.filesDir, DOWNLOADED_FILES_FILE)
            if (file.exists()) {
                json.decodeFromString<List<DownloadedFileRecord>>(file.readText())
            } else {
                emptyList()
            }
        }.getOrDefault(emptyList())
        val now = System.currentTimeMillis()
        val interrupted = context.getString(R.string.download_error_interrupted)
        synchronized(lock) {
            loaded.forEach { saved ->
                // 进程退出时正在下载的任务没有协程可继续，标记为失败，保留历史供用户重试。
                val task = if (saved.status == DownloadStatus.RUNNING) {
                    saved.copy(
                        status = DownloadStatus.FAILED,
                        speedBytesPerSec = 0L,
                        error = interrupted,
                        updatedAt = now,
                    )
                } else {
                    saved
                }
                ordered[task.id] = task
            }
            loadedFiles.forEach { record ->
                if (record.url.isNotBlank()) downloadedFiles[record.url] = record
            }
            pruneHistoryLocked()
            publishLocked()
        }
    }

    /** 开始一个聊天分享文件的下载；同一 URL 的进行中任务不会重复创建。 */
    fun startFileDownload(
        url: String,
        fileName: String?,
        mime: String,
        onResult: ((Result<String>) -> Unit)? = null,
    ): String {
        val id = fileId(url)
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val existing = ordered[id]
            if (existing?.isActive == true) return id
            canceledFiles.remove(id)
            ordered[id] = DownloadTask(
                id = id,
                kind = DownloadKind.FILE,
                url = url,
                name = displayName(fileName, url),
                fileName = fileName,
                mime = mime,
                status = DownloadStatus.RUNNING,
                createdAt = now,
                updatedAt = now,
                history = true,
            )
            publishLocked()
        }
        resetSpeedSample(id, 0L)
        schedulePersist()

        val job = scope.launch {
            val result = runCatching {
                val downloader = fileDownloader
                    ?: throw IOException("DownloadManager not initialized")
                downloader(url, fileName, mime) { downloaded, total ->
                    if (id in canceledFiles) throw IOException("download canceled")
                    onProgress(id, downloaded, total)
                }
            }
            fileJobs.remove(id)
            val canceled = canceledFiles.remove(id) == true
            when {
                canceled -> finishCanceled(id)
                result.isSuccess -> finishFileSuccess(
                    id,
                    result.getOrThrow(),
                )
                else -> finishFailed(id, result.exceptionOrNull()?.message ?: "download failed")
            }
            if (!canceled) {
                withContext(Dispatchers.Main.immediate) {
                    onResult?.invoke(result.map { it.displayName })
                }
            }
        }
        fileJobs[id] = job
        return id
    }

    fun cancel(id: String) {
        val task = synchronized(lock) { ordered[id] } ?: return
        if (!task.isActive) return
        when (task.kind) {
            DownloadKind.FILE -> {
                canceledFiles.add(id)
                fileJobs[id]?.cancel()
                finishCanceled(id)
            }
            DownloadKind.VIDEO_CACHE -> {
                finishCanceled(id)
                VideoCache.cancelPreCache(task.url)
            }
        }
    }

    fun retry(id: String): Boolean {
        val task = synchronized(lock) { ordered[id] } ?: return false
        if (task.isActive) return false
        return when (task.kind) {
            DownloadKind.FILE -> {
                startFileDownload(
                    url = task.url,
                    fileName = task.fileName,
                    mime = task.mime ?: "application/octet-stream",
                )
                true
            }
            DownloadKind.VIDEO_CACHE -> {
                VideoCache.preCache(
                    url = task.url,
                    totalHint = task.sizeHint,
                    fileName = task.fileName,
                    recordHistory = true,
                )
                true
            }
        }
    }

    fun clearHistory() {
        synchronized(lock) {
            ordered.entries.removeAll { !it.value.isActive && it.value.history }
            publishLocked()
        }
        schedulePersist()
    }

    /** 当前聊天文件任务（只按文件 URL 查找，不包含同 URL 的视频缓存任务）。 */
    fun fileTask(url: String): DownloadTask? =
        synchronized(lock) { ordered[fileId(url)] }

    /** 已完成文件的本地位置；不受下载历史清空或裁剪影响。 */
    fun completedFile(url: String): DownloadedFileRecord? =
        synchronized(lock) { downloadedFiles[url] }

    /** 旧版本只保存了文件名，按原下载结果唯一匹配后补记到这里。 */
    fun rememberCompletedFile(record: DownloadedFileRecord) {
        val changed = synchronized(lock) {
            if (downloadedFiles.containsKey(record.url)) {
                false
            } else {
                downloadedFiles[record.url] = record
                publishLocked()
                true
            }
        }
        if (changed) schedulePersist()
    }

    /** 本地文件已不存在 / 无法读取：移除打开索引，并把对应任务标为需要重新下载。 */
    fun markCompletedFileMissing(url: String, message: String) {
        val now = System.currentTimeMillis()
        val changed = synchronized(lock) {
            val hadRecord = downloadedFiles.remove(url) != null
            val id = fileId(url)
            val task = ordered[id]
            val changedTask = task != null && task.kind == DownloadKind.FILE && !task.isActive &&
                task.status != DownloadStatus.MISSING
            if (changedTask) {
                ordered[id] = task!!.copy(
                    status = DownloadStatus.MISSING,
                    speedBytesPerSec = 0L,
                    error = message,
                    updatedAt = now,
                )
            }
            if (hadRecord || changedTask) publishLocked()
            hadRecord || changedTask
        }
        if (changed) schedulePersist()
    }

    // ---- 视频缓存下载（由 VideoCache 回调） ----

    fun onVideoCacheStarted(
        url: String,
        totalHint: Long,
        fileName: String?,
        recordHistory: Boolean,
        startBytes: Long,
    ) {
        val id = videoId(url)
        val now = System.currentTimeMillis()
        var resetSample = false
        synchronized(lock) {
            val existing = ordered[id]
            if (existing?.isActive == true) {
                ordered[id] = existing.copy(
                    history = existing.history || recordHistory,
                    fileName = fileName?.takeIf { it.isNotBlank() } ?: existing.fileName,
                    name = if (existing.name.isBlank()) displayName(fileName, url) else existing.name,
                    sizeHint = if (totalHint > 0L) totalHint else existing.sizeHint,
                    updatedAt = now,
                )
                publishLocked()
            } else {
                ordered[id] = DownloadTask(
                    id = id,
                    kind = DownloadKind.VIDEO_CACHE,
                    url = url,
                    name = displayName(fileName, url),
                    fileName = fileName,
                    sizeHint = totalHint,
                    totalBytes = totalHint,
                    downloadedBytes = startBytes.coerceAtLeast(0L),
                    status = DownloadStatus.RUNNING,
                    createdAt = now,
                    updatedAt = now,
                    history = recordHistory,
                )
                publishLocked()
                resetSample = true
            }
        }
        if (resetSample) resetSpeedSample(id, startBytes)
        schedulePersist()
    }

    fun onVideoCacheProgress(url: String, downloadedBytes: Long, totalBytes: Long) {
        onProgress(videoId(url), downloadedBytes, totalBytes)
    }

    fun onVideoCacheCompleted(url: String) {
        finishVideo(videoId(url), DownloadStatus.COMPLETED)
    }

    fun onVideoCacheFailed(url: String, message: String) {
        finishVideo(videoId(url), DownloadStatus.FAILED, message)
    }

    fun onVideoCacheCanceled(url: String) {
        finishVideo(videoId(url), DownloadStatus.CANCELED)
    }

    // ---- 任务状态更新 ----

    private fun onProgress(id: String, downloadedBytes: Long, totalBytes: Long) {
        val now = SystemClock.elapsedRealtime()
        val total = totalBytes.coerceAtLeast(0L)
        val downloaded = if (total > 0L) {
            downloadedBytes.coerceIn(0L, total)
        } else {
            downloadedBytes.coerceAtLeast(0L)
        }
        synchronized(lock) {
            val task = ordered[id] ?: return
            if (task.status != DownloadStatus.RUNNING) return
            val lastEmit = lastProgressEmit[id] ?: 0L
            if (total > 0L && downloaded < total && now - lastEmit < PROGRESS_INTERVAL_MS) {
                return
            }
            lastProgressEmit[id] = now
            val newTotal = if (total > 0L) total else task.totalBytes
            val speed = speedLocked(id, downloaded, now, task.speedBytesPerSec)
            ordered[id] = task.copy(
                totalBytes = newTotal,
                downloadedBytes = downloaded,
                speedBytesPerSec = speed,
                updatedAt = System.currentTimeMillis(),
            )
            publishLocked()
        }
        schedulePersist()
    }

    private fun resetSpeedSample(id: String, bytes: Long) {
        synchronized(lock) {
            lastSpeedAt[id] = SystemClock.elapsedRealtime()
            lastSpeedBytes[id] = bytes
            lastProgressEmit.remove(id)
        }
    }

    private fun speedLocked(id: String, bytes: Long, now: Long, previousSpeed: Long): Long {
        val previousAt = lastSpeedAt[id] ?: return 0L
        val previousBytes = lastSpeedBytes[id] ?: 0L
        val elapsed = now - previousAt
        if (elapsed < PROGRESS_INTERVAL_MS) return previousSpeed
        val speed = ((bytes - previousBytes).coerceAtLeast(0L) * 1000L) / elapsed
        lastSpeedAt[id] = now
        lastSpeedBytes[id] = bytes
        return speed
    }

    private fun finishFileSuccess(id: String, saved: DownloadedFile) {
        synchronized(lock) {
            val task = ordered[id] ?: return
            if (task.status != DownloadStatus.RUNNING) return
            val now = System.currentTimeMillis()
            val savedName = saved.displayName.ifBlank { task.name }
            val total = saved.sizeBytes.takeIf { it > 0L }
                ?: if (task.totalBytes > 0L) task.totalBytes else task.downloadedBytes
            val mime = saved.mime.ifBlank { task.mime ?: "application/octet-stream" }
            ordered[id] = task.copy(
                status = DownloadStatus.COMPLETED,
                name = savedName,
                mime = mime,
                destination = savedName,
                totalBytes = total,
                downloadedBytes = total,
                speedBytesPerSec = 0L,
                error = null,
                updatedAt = now,
            )
            downloadedFiles[task.url] = DownloadedFileRecord(
                url = task.url,
                displayName = savedName,
                mime = mime,
                sizeBytes = total,
                contentUri = saved.contentUri,
                filePath = saved.filePath,
                savedAt = now,
            )
            pruneHistoryLocked()
            publishLocked()
        }
        schedulePersist()
    }

    private fun finishFailed(id: String, message: String) {
        synchronized(lock) {
            val task = ordered[id] ?: return
            if (task.status != DownloadStatus.RUNNING) return
            ordered[id] = task.copy(
                status = DownloadStatus.FAILED,
                speedBytesPerSec = 0L,
                error = message,
                updatedAt = System.currentTimeMillis(),
            )
            pruneHistoryLocked()
            publishLocked()
        }
        schedulePersist()
    }

    private fun finishCanceled(id: String) {
        synchronized(lock) {
            val task = ordered[id] ?: return
            if (task.status != DownloadStatus.RUNNING) return
            if (!task.history) {
                ordered.remove(id)
                publishLocked()
            } else {
                ordered[id] = task.copy(
                    status = DownloadStatus.CANCELED,
                    speedBytesPerSec = 0L,
                    error = null,
                    updatedAt = System.currentTimeMillis(),
                )
                pruneHistoryLocked()
                publishLocked()
            }
        }
        schedulePersist()
    }

    private fun finishVideo(id: String, status: DownloadStatus, error: String? = null) {
        synchronized(lock) {
            val task = ordered[id] ?: return
            if (task.status != DownloadStatus.RUNNING) return
            if (!task.history) {
                // 自动预缓存不保留历史，完成后从任务列表消失。
                ordered.remove(id)
                publishLocked()
            } else {
                val total = if (task.totalBytes > 0L) task.totalBytes else task.downloadedBytes
                ordered[id] = task.copy(
                    status = status,
                    totalBytes = total,
                    downloadedBytes = if (status == DownloadStatus.COMPLETED) total else task.downloadedBytes,
                    speedBytesPerSec = 0L,
                    error = if (status == DownloadStatus.FAILED) error else null,
                    updatedAt = System.currentTimeMillis(),
                )
                pruneHistoryLocked()
                publishLocked()
            }
        }
        schedulePersist()
    }

    private fun pruneHistoryLocked() {
        val history = ordered.values.filter { it.history && !it.isActive }
        if (history.size > MAX_HISTORY) {
            history.sortedBy { it.updatedAt }
                .take(history.size - MAX_HISTORY)
                .forEach { ordered.remove(it.id) }
        }
    }

    private fun publishLocked() {
        _tasks.value = ordered.values.sortedWith(
            compareByDescending<DownloadTask> { it.updatedAt }
                .thenByDescending { it.createdAt },
        )
        _downloadedFiles.value = LinkedHashMap(downloadedFiles)
    }

    private fun schedulePersist() {
        synchronized(lock) {
            persistJob?.cancel()
            persistJob = scope.launch {
                delay(PERSIST_DELAY_MS)
                persistNow()
            }
        }
    }

    private fun persistNow() {
        val (snapshot, fileSnapshot) = synchronized(lock) {
            ordered.values.filter { it.history } to downloadedFiles.values.toList()
        }
        val app = appContext ?: return
        runCatching {
            writeSnapshot(app, HISTORY_FILE, json.encodeToString(snapshot))
            writeSnapshot(app, DOWNLOADED_FILES_FILE, json.encodeToString(fileSnapshot))
        }
    }

    private fun writeSnapshot(app: Context, name: String, content: String) {
        val file = File(app.filesDir, name)
        val temp = File(app.filesDir, "$name.tmp")
        temp.writeText(content)
        if (!temp.renameTo(file)) {
            file.writeText(temp.readText())
            temp.delete()
        }
    }

    private fun displayName(fileName: String?, url: String): String {
        val raw = fileName?.takeIf { it.isNotBlank() }
            ?: url.substringBefore('#')
                .substringBefore('?')
                .substringAfterLast('/')
                .takeIf { it.isNotBlank() }
            ?: "file"
        return raw.take(120)
    }
}
