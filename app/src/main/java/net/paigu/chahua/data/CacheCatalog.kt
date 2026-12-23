package net.paigu.chahua.data

import android.content.Context
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Coil 磁盘缓存内部的 key 是哈希，无法反查 URL；这里记录原始 URL 供按文件清理使用。 */
@Serializable
data class ImageCacheRecord(
    val url: String,
    val stable: Boolean,
    val lastUsedAt: Long,
)

object CacheCatalog {
    private const val FILE_NAME = "image_cache_index.json"
    private const val PERSIST_DELAY_MS = 500L
    private const val TOUCH_INTERVAL_MS = 1_000L

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val lock = Any()
    private val records = HashMap<String, ImageCacheRecord>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var context: Context? = null
    private var persistJob: Job? = null

    private fun key(stable: Boolean, url: String): String =
        (if (stable) "stable|" else "chat|") + url

    fun init(context: Context) {
        val app = context.applicationContext
        synchronized(lock) {
            if (this.context != null) return
            this.context = app
            runCatching {
                val file = File(app.filesDir, FILE_NAME)
                if (file.exists()) {
                    json.decodeFromString<List<ImageCacheRecord>>(file.readText())
                        .forEach { records[key(it.stable, it.url)] = it }
                }
            }
        }
    }

    /** 图片成功显示或写入后记录它的 URL；重复访问会刷新最近使用时间。 */
    fun recordImage(url: String, stable: Boolean) {
        val now = System.currentTimeMillis()
        var changed = false
        synchronized(lock) {
            val previous = records[key(stable, url)]
            if (previous == null || now - previous.lastUsedAt >= TOUCH_INTERVAL_MS) {
                records[key(stable, url)] = ImageCacheRecord(
                    url = url,
                    stable = stable,
                    lastUsedAt = now,
                )
                changed = true
            }
        }
        if (changed) schedulePersist()
    }

    fun imageRecords(): List<ImageCacheRecord> = synchronized(lock) { records.values.toList() }

    fun removeImage(url: String, stable: Boolean) {
        val removed = synchronized(lock) { records.remove(key(stable, url)) != null }
        if (removed) schedulePersist()
    }

    /** 清掉已经不在磁盘缓存里的记录，避免索引只增不减。 */
    fun retainImages(validKeys: Set<String>) {
        val changed = synchronized(lock) {
            val stale = records.keys.filter { it !in validKeys }
            stale.forEach(records::remove)
            stale.isNotEmpty()
        }
        if (changed) schedulePersist()
    }

    fun imageKey(record: ImageCacheRecord): String = key(record.stable, record.url)

    fun clear() {
        synchronized(lock) { records.clear() }
        schedulePersist()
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
        val app = context ?: return
        runCatching {
            File(app.filesDir, FILE_NAME).writeText(json.encodeToString(snapshot))
        }
    }
}
