package net.paigu.chahua.data.local

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import net.paigu.chahua.data.ApiJson
import net.paigu.chahua.data.AppLog
import net.paigu.chahua.data.models.ChatDto
import net.paigu.chahua.data.models.ThreadDto

/**
 * 会话列表（群聊 / 话题 / 已归档）的本地缓存。
 *
 * 目标与 [MessageCacheStore] 一致：冷启动和切换标签时先渲染上次的列表，
 * 网络返回后再覆盖；弱网/离线也能看到列表，不必每次切页都空等一次请求。
 *
 * 边界：
 * - 每个账号两份文件：[CHATS_FILE]（群聊 + 话题）、[ARCHIVED_FILE]（已归档）；
 * - 目录按「服务器 + 账号」隔离，切换账号不会串数据；
 * - 写入为「临时文件 + rename」，损坏或版本不符时删掉文件，不阻断页面。
 */
class ChatListCacheStore(
    private val rootDir: File,
) {

    private val json = ApiJson.instance

    /** 一份列表快照；[savedAt] 同时用作「这份数据有多新」的判断依据。 */
    @Serializable
    data class Snapshot(
        val version: Int = FORMAT_VERSION,
        val savedAt: Long = 0,
        val chats: List<ChatDto> = emptyList(),
        val threads: List<ThreadDto> = emptyList(),
    )

    /** 读取群聊 + 话题缓存；没有缓存、损坏或版本不符时返回 null。 */
    suspend fun loadChats(accountKey: String): Snapshot? = read(accountKey, CHATS_FILE)

    /** 读取已归档缓存。 */
    suspend fun loadArchived(accountKey: String): Snapshot? = read(accountKey, ARCHIVED_FILE)

    /** 写入群聊 + 话题缓存；两者都为空时删文件（例如账号下的会话被清空）。 */
    suspend fun saveChats(
        accountKey: String,
        chats: List<ChatDto>,
        threads: List<ThreadDto>,
    ) = write(accountKey, CHATS_FILE, chats, threads)

    /** 写入已归档缓存；两者都为空时也保留一份空快照，表示「归档确实为空」。 */
    suspend fun saveArchived(
        accountKey: String,
        chats: List<ChatDto>,
        threads: List<ThreadDto>,
    ) = write(accountKey, ARCHIVED_FILE, chats, threads, keepEmpty = true)

    /** 清空某个账号的列表缓存（退出登录 / 切换账号 / 切换服务器时调用）。 */
    suspend fun clearAccount(accountKey: String) = withContext(Dispatchers.IO) {
        runCatching { accountDir(accountKey).deleteRecursively() }
        Unit
    }

    /** 清空所有列表缓存（设置里的「清除缓存」）。 */
    suspend fun clearAll() = withContext(Dispatchers.IO) {
        runCatching { rootDir.listFiles()?.forEach { it.deleteRecursively() } }
        Unit
    }

    /** 缓存文件路径，便于测试与排查。 */
    fun fileFor(accountKey: String, chats: Boolean = true): File =
        File(accountDir(accountKey), if (chats) CHATS_FILE else ARCHIVED_FILE)

    private suspend fun read(accountKey: String, name: String): Snapshot? =
        withContext(Dispatchers.IO) {
            val file = File(accountDir(accountKey), name)
            if (!file.exists()) return@withContext null
            runCatching {
                val snapshot = json.decodeFromString(Snapshot.serializer(), file.readText())
                if (snapshot.version != FORMAT_VERSION) {
                    file.delete()
                    null
                } else {
                    snapshot
                }
            }.getOrElse {
                AppLog.w(TAG, "chat list cache unreadable, dropping: ${it.message}")
                runCatching { file.delete() }
                null
            }
        }

    private suspend fun write(
        accountKey: String,
        name: String,
        chats: List<ChatDto>,
        threads: List<ThreadDto>,
        keepEmpty: Boolean = false,
    ) = withContext(Dispatchers.IO) {
        val dir = accountDir(accountKey)
        val file = File(dir, name)
        if (!keepEmpty && chats.isEmpty() && threads.isEmpty()) {
            runCatching { file.delete() }
            return@withContext
        }
        runCatching {
            dir.mkdirs()
            val tmp = File(dir, name + ".tmp")
            val payload = Snapshot(
                savedAt = System.currentTimeMillis(),
                chats = chats,
                threads = threads,
            )
            tmp.writeText(json.encodeToString(Snapshot.serializer(), payload))
            if (!tmp.renameTo(file)) {
                // Windows/部分文件系统 rename 覆盖会失败：先删再 rename。
                file.delete()
                if (!tmp.renameTo(file)) {
                    tmp.delete()
                    error("cannot replace chat list cache file")
                }
            }
        }.onFailure { AppLog.w(TAG, "chat list cache write failed: ${it.message}") }
        Unit
    }

    private fun accountDir(accountKey: String): File =
        File(rootDir, accountKey.replace(Regex("[^A-Za-z0-9._-]"), "_"))

    private companion object {
        const val TAG = "ChatListCache"
        const val FORMAT_VERSION = 1
        const val CHATS_FILE = "chats.json"
        const val ARCHIVED_FILE = "archived.json"
    }
}
