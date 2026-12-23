package net.paigu.chahua.data.local

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import net.paigu.chahua.data.ApiJson
import net.paigu.chahua.data.AppLog
import net.paigu.chahua.data.models.MessageDto

/**
 * 会话消息的本地缓存（磁盘 JSON）。
 *
 * 目标：重新进入会话时先用缓存渲染，弱网/离线也能看到最近读过的内容；
 * 网络返回后由正常加载流程覆盖窗口。缓存按「服务器 + 账号」隔离目录，
 * 同一设备切换账号不会互相看到消息。
 *
 * 边界：
 * - 只保存最近 [MAX_MESSAGES] 条已确认的服务器消息，不含待发队列；
 * - 文件写入为「临时文件 + rename」，避免进程被杀留下半截 JSON；
 * - 解码失败（版本升级/文件损坏）时删除该文件，不阻断页面。
 */
class MessageCacheStore(
    private val rootDir: File,
) {

    private val json = ApiJson.instance

    @Volatile
    private var savesSincePrune = 0

    @Serializable
    private data class CachedTimeline(
        val version: Int = FORMAT_VERSION,
        val savedAt: Long = 0,
        val chatId: String = "",
        val threadId: String? = null,
        val messages: List<MessageDto> = emptyList(),
    )

    /** 读取缓存；没有缓存、损坏或版本不符时返回空列表。 */
    suspend fun load(accountKey: String, chatId: String, threadId: String?): List<MessageDto> =
        withContext(Dispatchers.IO) {
            val file = fileFor(accountKey, chatId, threadId)
            if (!file.exists()) return@withContext emptyList()
            runCatching {
                val cached = json.decodeFromString(CachedTimeline.serializer(), file.readText())
                if (cached.version != FORMAT_VERSION) {
                    file.delete()
                    emptyList()
                } else {
                    cached.messages
                }
            }.getOrElse {
                AppLog.w(TAG, "message cache unreadable, dropping: ${it.message}")
                runCatching { file.delete() }
                emptyList()
            }
        }

    /** 写入缓存；[messages] 为空时删除对应文件（例如会话被清空）。 */
    suspend fun save(
        accountKey: String,
        chatId: String,
        threadId: String?,
        messages: List<MessageDto>,
    ) = withContext(Dispatchers.IO) {
        if (messages.isEmpty()) {
            runCatching { fileFor(accountKey, chatId, threadId).delete() }
            return@withContext
        }
        val trimmed = messages
            .sortedWith(compareBy({ it.createdAt.orEmpty() }, { it.id }))
            .takeLast(MAX_MESSAGES)
        val payload = CachedTimeline(
            savedAt = System.currentTimeMillis(),
            chatId = chatId,
            threadId = threadId,
            messages = trimmed,
        )
        runCatching {
            val file = fileFor(accountKey, chatId, threadId)
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(json.encodeToString(CachedTimeline.serializer(), payload))
            if (!tmp.renameTo(file)) {
                // Windows/部分文件系统 rename 覆盖会失败：先删再 rename。
                file.delete()
                if (!tmp.renameTo(file)) {
                    tmp.delete()
                    error("cannot replace message cache file")
                }
            }
            savesSincePrune += 1
            if (savesSincePrune >= PRUNE_EVERY_SAVES) {
                savesSincePrune = 0
                pruneLocked()
            }
        }.onFailure {
            AppLog.w(TAG, "message cache write failed: ${it.message}")
        }
    }

    /** 清空某个账号的全部缓存（退出登录、切换服务器时调用）。 */
    suspend fun clearAccount(accountKey: String) = withContext(Dispatchers.IO) {
        runCatching { accountDir(accountKey).deleteRecursively() }
        Unit
    }

    /** 清空所有缓存（设置里的「清除缓存」）。 */
    suspend fun clearAll() = withContext(Dispatchers.IO) {
        runCatching {
            rootDir.listFiles()?.forEach { it.deleteRecursively() }
        }
        Unit
    }

    /** 文件路径：`<root>/<account>/<sha1(chatId|threadId)>.json`。 */
    fun fileFor(accountKey: String, chatId: String, threadId: String?): File =
        File(accountDir(accountKey), "${fileKey(chatId, threadId)}.json")

    /**
     * 每个账号最多保留 [MAX_FILES] 个时间线文件，按最近写入时间淘汰。
     *
     * 在每次写入时累计计数、每 [PRUNE_EVERY_SAVES] 次执行一次，避免频繁扫目录。
     */
    fun prune(maxFiles: Int = MAX_FILES) {
        synchronized(this) { pruneLocked(maxFiles) }
    }

    private fun pruneLocked(maxFiles: Int = MAX_FILES) {
        rootDir.listFiles()?.forEach { dir ->
            val files = dir.listFiles { file -> file.isFile && file.name.endsWith(".json") }
                ?.sortedByDescending { it.lastModified() }
                ?: return@forEach
            files.drop(maxFiles).forEach { it.delete() }
        }
    }

    private fun accountDir(accountKey: String): File =
        File(rootDir, accountKey.replace(Regex("[^A-Za-z0-9._-]"), "_"))

    private fun fileKey(chatId: String, threadId: String?): String {
        val digest = MessageDigest.getInstance("SHA-1")
        val bytes = digest.digest("$chatId|${threadId.orEmpty()}".toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val TAG = "MessageCache"
        const val FORMAT_VERSION = 1

        /** 每个会话保留的消息条数（约等于两屏半的历史）。 */
        const val MAX_MESSAGES = 200

        /** 每个账号最多缓存的会话/话题数。 */
        const val MAX_FILES = 120

        const val PRUNE_EVERY_SAVES = 20
    }
}
