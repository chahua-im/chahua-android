package net.paigu.chahua.data

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

@Serializable
data class VoiceCacheRecord(
    val url: String,
    val fileName: String,
    val displayName: String? = null,
    val size: Long = 0L,
    val lastUsedAt: Long = 0L,
)

/** 一条语音缓存（按 URL 聚合，一个文件）。 */
data class VoiceCacheItem(
    val url: String,
    val displayName: String,
    val bytes: Long,
    val lastUsedAt: Long,
)

/**
 * 聊天语音消息的独立磁盘缓存：进入聊天页时后台预加载当前时间线里的语音，播放优先用本地文件。
 * 使用自己的目录与容量上限，LRU 淘汰，不占用聊天图片和视频额度。
 */
object VoiceCache {
    private const val TAG = "VoiceCache"
    private const val DIR_NAME = "voice_cache"
    private const val INDEX_FILE = "voice_cache_index.json"
    private const val PERSIST_DELAY_MS = 500L
    private const val MAX_CONCURRENT = 3

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val lock = Any()
    private val records = LinkedHashMap<String, VoiceCacheRecord>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val semaphore = Semaphore(MAX_CONCURRENT)
    private var appContext: Context? = null
    private var client: OkHttpClient? = null
    private var headersFor: (String) -> Map<String, String> = { emptyMap() }
    private var maxCacheBytes: Long = 100L * 1024 * 1024
    private var persistJob: Job? = null

    fun init(
        context: Context,
        client: OkHttpClient,
        headersFor: (String) -> Map<String, String>,
        maxCacheBytes: Long,
    ) {
        val app = context.applicationContext
        appContext = app
        this.client = client
        this.headersFor = headersFor
        this.maxCacheBytes = maxCacheBytes.coerceAtLeast(1L)
        synchronized(lock) {
            runCatching {
                val file = File(app.filesDir, INDEX_FILE)
                if (file.exists()) {
                    json.decodeFromString<List<VoiceCacheRecord>>(file.readText())
                        .forEach { record ->
                            if (File(File(app.cacheDir, DIR_NAME), record.fileName).isFile) {
                                records[record.url] = record
                            }
                        }
                }
            }
            trimLocked()
        }
    }

    /** 进入聊天页时调用：把当前时间线里尚未缓存的语音加入后台下载。 */
    fun preload(urls: List<String>) {
        if (appContext == null) return
        urls.asSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().forEach { url ->
            if (localFile(url) != null) {
                touch(url)
                return@forEach
            }
            if (jobs[url]?.isActive == true) return@forEach
            jobs[url] = scope.launch {
                semaphore.withPermit {
                    runCatching { download(url) }
                        .onFailure { AppLog.w(TAG, "语音预缓存失败: ${it.message}") }
                }
                val current = coroutineContext[Job]
                if (current != null && jobs[url] === current) jobs.remove(url)
            }
        }
    }

    fun localFile(url: String): File? {
        val app = appContext ?: return null
        val record = synchronized(lock) { records[url] } ?: return null
        val file = File(File(app.cacheDir, DIR_NAME), record.fileName)
        return file.takeIf { it.isFile }
    }

    /** 播放命中本地缓存时刷新最近使用时间，供 LRU 排序。 */
    fun touch(url: String) {
        val now = System.currentTimeMillis()
        var changed = false
        synchronized(lock) {
            val record = records[url] ?: return
            if (now - record.lastUsedAt >= 1_000L) {
                records[url] = record.copy(lastUsedAt = now)
                changed = true
            }
        }
        if (changed) schedulePersist()
    }

    fun cacheSpace(): Long = synchronized(lock) {
        records.values.sumOf { it.size }
    }

    fun entries(): List<VoiceCacheItem> {
        val app = appContext ?: return emptyList()
        val dir = File(app.cacheDir, DIR_NAME)
        return synchronized(lock) {
            records.values.mapNotNull { record ->
                val file = File(dir, record.fileName)
                if (!file.isFile) return@mapNotNull null
                VoiceCacheItem(
                    url = record.url,
                    displayName = record.displayName
                        ?.takeIf { it.isNotBlank() }
                        ?: displayNameFromUrl(record.url),
                    bytes = file.length(),
                    lastUsedAt = record.lastUsedAt,
                )
            }
        }
    }

    fun remove(url: String): Boolean {
        val app = appContext ?: return false
        val removed = synchronized(lock) { records.remove(url) } ?: return false
        runCatching { File(File(app.cacheDir, DIR_NAME), removed.fileName).delete() }
        schedulePersist()
        return true
    }

    fun clearAll() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        val app = appContext ?: return
        synchronized(lock) {
            records.clear()
            File(app.cacheDir, DIR_NAME).listFiles()?.forEach { it.delete() }
        }
        schedulePersist()
    }

    fun setMaxCacheBytes(bytes: Long) {
        val normalized = bytes.coerceAtLeast(1L)
        val changed = synchronized(lock) {
            if (normalized == maxCacheBytes) return
            maxCacheBytes = normalized
            trimLocked()
        }
        if (changed) schedulePersist()
    }

    private suspend fun download(url: String) {
        val app = appContext ?: return
        val http = client ?: return
        val dir = File(app.cacheDir, DIR_NAME).apply { mkdirs() }
        val hash = hash(url)
        val fileName = hash + extensionFromUrl(url)
        val target = File(dir, fileName)
        val temp = File(dir, "$hash.part")
        try {
            coroutineContext.ensureActive()
            val request = Request.Builder()
                .url(url)
                .get()
                .apply {
                    headersFor(url).forEach { (key, value) -> header(key, value) }
                }
                .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val body = response.body ?: throw IOException("Empty response body")
                val expected = body.contentLength()
                FileOutputStream(temp).use { output ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (count == 0) continue
                            output.write(buffer, 0, count)
                        }
                    }
                }
                val size = temp.length()
                if (expected > 0L && size != expected) {
                    throw IOException("语音缓存不完整: $size / $expected")
                }
                coroutineContext.ensureActive()
                if (target.exists()) target.delete()
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
                val displayName = displayNameFromUrl(url)
                synchronized(lock) {
                    records[url] = VoiceCacheRecord(
                        url = url,
                        fileName = fileName,
                        displayName = displayName,
                        size = size,
                        lastUsedAt = System.currentTimeMillis(),
                    )
                    trimLocked()
                }
                schedulePersist()
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    /** 调用方必须持有 lock。 */
    private fun trimLocked(): Boolean {
        val app = appContext ?: return false
        var changed = false
        var total = records.values.sumOf { it.size }
        while (total > maxCacheBytes && records.isNotEmpty()) {
            val oldest = records.values.minByOrNull { it.lastUsedAt } ?: break
            records.remove(oldest.url)
            runCatching { File(File(app.cacheDir, DIR_NAME), oldest.fileName).delete() }
            total -= oldest.size
            changed = true
        }
        return changed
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
        val snapshot = synchronized(lock) { records.values.toList() }
        val app = appContext ?: return
        runCatching {
            File(app.filesDir, INDEX_FILE).writeText(json.encodeToString(snapshot))
        }
    }

    private fun hash(url: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(url.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun extensionFromUrl(url: String): String {
        val name = url.substringBefore('#').substringBefore('?').substringAfterLast('/')
        val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return if (extension in AUDIO_EXTENSIONS) ".$extension" else ".m4a"
    }

    private fun displayNameFromUrl(url: String): String =
        url.substringBefore('#')
            .substringBefore('?')
            .substringAfterLast('/')
            .takeIf { it.isNotBlank() }
            ?: "voice"

    private val AUDIO_EXTENSIONS = setOf(
        "mp3", "m4a", "aac", "ogg", "opus", "wav", "amr", "mp4", "3gp", "webm",
    )
}
