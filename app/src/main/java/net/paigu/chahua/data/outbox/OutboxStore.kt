package net.paigu.chahua.data.outbox

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import net.paigu.chahua.data.ApiJson
import net.paigu.chahua.data.AppLog

/**
 * 待发队列的磁盘存储：每个账号一份 JSON。
 *
 * 与消息缓存一样按「服务器 + 账号」隔离，切换账号不会把别人的待发消息带过去。
 * 写入使用临时文件 + rename，避免进程被杀留下半截 JSON。
 */
class OutboxStore(private val rootDir: File) {

    private val json: Json = ApiJson.instance

    suspend fun load(accountKey: String): List<OutboxEntry> = withContext(Dispatchers.IO) {
        val file = fileFor(accountKey)
        if (!file.exists()) return@withContext emptyList()
        runCatching {
            val text = file.readText()
            if (text.isBlank()) return@withContext emptyList()
            json.decodeFromString(ListSerializer(OutboxEntry.serializer()), text)
        }.getOrElse {
            AppLog.w(TAG, "outbox unreadable, dropping: ${it.message}")
            runCatching { file.delete() }
            emptyList()
        }
    }

    suspend fun save(accountKey: String, entries: List<OutboxEntry>) = withContext(Dispatchers.IO) {
        val file = fileFor(accountKey)
        if (entries.isEmpty()) {
            runCatching { file.delete() }
            return@withContext
        }
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(json.encodeToString(ListSerializer(OutboxEntry.serializer()), entries))
            if (!tmp.renameTo(file)) {
                file.delete()
                if (!tmp.renameTo(file)) {
                    tmp.delete()
                    error("cannot replace outbox file")
                }
            }
        }.onFailure { AppLog.w(TAG, "outbox write failed: ${it.message}") }
        Unit
    }

    /** 清空某个账号的待发队列文件（退出登录时调用）。 */
    suspend fun clearAccount(accountKey: String) = withContext(Dispatchers.IO) {
        runCatching { fileFor(accountKey).delete() }
        Unit
    }

    private fun fileFor(accountKey: String): File =
        File(File(rootDir, accountKey.replace(Regex("[^A-Za-z0-9._-]"), "_")), "outbox.json")

    private companion object {
        const val TAG = "Outbox"
    }
}
