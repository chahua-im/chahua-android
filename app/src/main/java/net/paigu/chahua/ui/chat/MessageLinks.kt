package net.paigu.chahua.ui.chat

import java.net.URI
import java.nio.ByteBuffer
import java.util.Base64

/**
 * 消息深链解析（与 Web 端 `message-link.guard.ts` / 会话内 `#msg=` 对齐）。
 *
 * 支持两种形式：
 * - `/m/{base64url(chatId|messageId)}`：App 复制的永久链接（16 字节大端两个 snowflake）；
 * - `/chats/{chatId}?message={id}` 或 `/chats/{chatId}#msg={id}`：Web 端会话内定位链接，
 *   兼容 `/chats/{chatId}/thread/{rootId}` 的话题路径。
 */
object MessageLinks {

    data class Target(val chatId: String, val messageId: String)

    private val CHAT_PATH = Regex("^/chats/(\\d+)(?:/thread/\\d+)?$")
    private val FRAGMENT_MSG = Regex("(?:^|&)msg=(\\d+)")

    fun parse(rawUrl: String?): Target? {
        if (rawUrl.isNullOrBlank()) return null
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return null
        val path = uri.path ?: return null
        if (path.startsWith("/m/")) {
            return parsePermalink(path.removePrefix("/m/"))
        }
        val chatId = CHAT_PATH.find(path)?.groupValues?.getOrNull(1) ?: return null
        val messageId = queryParameter(uri.rawQuery, "message")
            ?: uri.fragment?.let { FRAGMENT_MSG.find(it)?.groupValues?.getOrNull(1) }
            ?: return null
        if (messageId.toLongOrNull() == null) return null
        return Target(chatId = chatId, messageId = messageId)
    }

    private fun parsePermalink(encoded: String): Target? = runCatching {
        val bytes = Base64.getUrlDecoder().decode(encoded)
        if (bytes.size != 16) return@runCatching null
        val buffer = ByteBuffer.wrap(bytes)
        val chatId = buffer.long
        val messageId = buffer.long
        // snowflake 恒为正；解出负数说明链接被截断 / 篡改。
        if (chatId <= 0L || messageId <= 0L) return@runCatching null
        Target(chatId = chatId.toString(), messageId = messageId.toString())
    }.getOrNull()

    private fun queryParameter(rawQuery: String?, name: String): String? {
        if (rawQuery.isNullOrBlank()) return null
        return rawQuery.split('&').firstNotNullOfOrNull { pair ->
            val separator = pair.indexOf('=')
            if (separator <= 0) return@firstNotNullOfOrNull null
            val key = pair.substring(0, separator)
            if (key != name) return@firstNotNullOfOrNull null
            pair.substring(separator + 1).takeIf { it.isNotBlank() }
        }
    }
}
