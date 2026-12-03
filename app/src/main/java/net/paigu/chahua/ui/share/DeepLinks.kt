package net.paigu.chahua.ui.share

import android.net.Uri
import net.paigu.chahua.data.SessionManager
import java.nio.ByteBuffer
import java.util.Base64

/**
 * 站内链接（App Links / 分享链接）解析后的目标。
 *
 * 与 PWA `message-link.guard.ts`、`router` 的站内路由白名单保持一致：
 * - [Chat]：`/chats/chat/{chatId}`、`/chats/chat/{chatId}/thread/{threadRootId}`（兼容旧的
 *   `/chats/{chatId}` 形式），可用 `#msg={messageId}` / `?message={messageId}` 定位到具体消息；
 *   也可以来自永久链接 `/m/{encoded}`（此时只有会话与消息，没有话题信息）。
 * - [Invite]：`/chats/join/{code}`，或用户直接粘贴的裸邀请码。
 */
sealed class DeepLinkTarget {

    /** 打开某个会话（可选：话题作用域 + 消息定位）。 */
    data class Chat(
        val chatId: String,
        val threadRootId: String? = null,
        val messageId: String? = null,
    ) : DeepLinkTarget()

    /** 打开邀请兑换页。 */
    data class Invite(val code: String) : DeepLinkTarget()
}

/**
 * 站内链接解析工具。
 *
 * 解析规则（全部只认页面域，避免 API 域链接被误判为站内深链）：
 * 1. `/m/{base64url}`：16 字节大端 `chatId(8) ‖ messageId(8)`，两个 i64 必须为正；
 * 2. `/chats/join/{code}`：邀请；
 * 3. `/chats/chat/{id}`、`/chats/chat/{id}/thread/{root}`、旧式 `/chats/{id}`、`/chats/{id}/thread/{root}`：会话；
 * 4. 消息定位参数：优先 `?message=`，其次 `#msg=`（两者都接受对方的名字，兼容手工改写）。
 *
 * 历史版本用 API 域（`chahui.app`）拼过永久链接，这里兼容解析，保证旧链接仍然可用；
 * 但**生成**链接只用 [SessionManager.PAGE_ORIGIN]。
 */
object DeepLinks {

    /** 页面域 host。 */
    private const val PAGE_HOST = "chahua.app"

    /** 历史错误链接的 host（旧版本用 API 域生成永久链接），仅解析兼容，不再生成。 */
    private const val LEGACY_HOST = "chahui.app"

    private val PERMALINK_PATH = Regex("^/m/([^/]+)/?$")
    private val JOIN_PATH = Regex("^/chats/join/([^/]+)/?$")

    /** 同时匹配 `/chats/chat/{id}` 与旧的 `/chats/{id}`，可选话题路径。 */
    private val CHAT_PATH = Regex("^/chats/(?:chat/)?(\\d+)(?:/thread/(\\d+))?/?$")

    private val BARE_CODE = Regex("^[A-Za-z0-9_-]{4,128}$")

    /** 是否为站内页面域（含历史 host）。 */
    fun isPageHost(host: String?): Boolean {
        val value = host?.lowercase() ?: return false
        return value == PAGE_HOST || value == LEGACY_HOST
    }

    /** 解析任意站内链接；不是站内链接或路径不在白名单内时返回 null。 */
    fun parseAppLink(uri: Uri?): DeepLinkTarget? {
        uri ?: return null
        if (!isPageHost(uri.host)) return null

        parseMessagePermalink(uri)?.let { return it }

        val path = uri.path ?: return null
        JOIN_PATH.find(path)?.groupValues?.getOrNull(1)
            ?.takeIf { it.isNotBlank() }
            ?.let { return DeepLinkTarget.Invite(Uri.decode(it)) }

        val match = CHAT_PATH.find(path) ?: return null
        val chatId = match.groupValues[1]
        if (!isPositiveId(chatId)) return null
        val threadRootId = match.groupValues[2].takeIf { it.isNotBlank() && isPositiveId(it) }
        return DeepLinkTarget.Chat(
            chatId = chatId,
            threadRootId = threadRootId,
            messageId = messageIdFrom(uri),
        )
    }

    /** 字符串版本：[parseAppLink] 的便捷重载。 */
    fun parseAppLink(rawUrl: String?): DeepLinkTarget? {
        if (rawUrl.isNullOrBlank()) return null
        val uri = runCatching { Uri.parse(rawUrl.trim()) }.getOrNull() ?: return null
        return parseAppLink(uri)
    }

    /** 解析消息永久链接 `/m/{encoded}`。 */
    fun parseMessagePermalink(uri: Uri?): DeepLinkTarget.Chat? {
        uri ?: return null
        if (!isPageHost(uri.host)) return null
        val path = uri.path ?: return null
        val encoded = PERMALINK_PATH.find(path)?.groupValues?.getOrNull(1) ?: return null
        return decodePermalink(encoded)
    }

    /** 解析裸邀请码或邀请链接，返回邀请码；解析失败返回 null。 */
    fun parseInviteCode(raw: String?): String? {
        val input = raw?.trim().orEmpty()
        if (input.isEmpty()) return null
        (parseAppLink(input) as? DeepLinkTarget.Invite)?.let { return it.code }
        // 用户直接粘贴裸 code 时也接受（PWA 的 `/chats/join/{code}` 同样接受裸 code）。
        return input.takeIf { BARE_CODE.matches(it) }
    }

    /** 解码永久链接的 base64url 负载（必须正好 16 字节）。 */
    fun decodePermalink(encoded: String): DeepLinkTarget.Chat? = runCatching {
        val bytes = Base64.getUrlDecoder().decode(encoded.trim())
        if (bytes.size != 16) return@runCatching null
        val buffer = ByteBuffer.wrap(bytes)
        val chatId = buffer.long
        val messageId = buffer.long
        // snowflake 恒为正；解出非正数说明链接被截断 / 篡改。
        if (chatId <= 0L || messageId <= 0L) return@runCatching null
        DeepLinkTarget.Chat(
            chatId = chatId.toString(),
            threadRootId = null,
            messageId = messageId.toString(),
        )
    }.getOrNull()

    /** 编码永久链接负载：16 字节大端 `chatId ‖ messageId`，base64url 无填充。 */
    fun encodePermalink(chatId: String, messageId: String): String? = runCatching {
        val cid = chatId.trim().toLong()
        val mid = messageId.trim().toLong()
        val bytes = ByteBuffer.allocate(16).putLong(cid).putLong(mid).array()
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }.getOrNull()

    /** 生成消息永久链接（页面域 + `/m/{encoded}`）；id 非数字时返回 null。 */
    fun permalinkUrl(
        chatId: String,
        messageId: String,
        origin: String = SessionManager.PAGE_ORIGIN,
    ): String? = encodePermalink(chatId, messageId)
        ?.let { encoded -> "${origin.trimEnd('/')}/m/$encoded" }

    /** 会话链接（可选话题 / 消息定位），用于不支持永久链接的场景。 */
    fun chatUrl(
        chatId: String,
        threadRootId: String? = null,
        messageId: String? = null,
        origin: String = SessionManager.PAGE_ORIGIN,
    ): String {
        val base = "${origin.trimEnd('/')}/chats/chat/$chatId"
        val scoped = if (threadRootId.isNullOrBlank()) base else "$base/thread/$threadRootId"
        return if (messageId.isNullOrBlank()) scoped else "$scoped#msg=$messageId"
    }

    /** 邀请链接（页面域 + `/chats/join/{code}`）。 */
    fun inviteUrl(code: String, origin: String = SessionManager.PAGE_ORIGIN): String =
        "${origin.trimEnd('/')}/chats/join/${Uri.encode(code.trim())}"

    private fun isPositiveId(value: String): Boolean = value.toLongOrNull()?.let { it > 0L } == true

    /** 从查询参数或 fragment 取消息定位 id。 */
    private fun messageIdFrom(uri: Uri): String? {
        val fromQuery = queryParameter(uri.encodedQuery, "message")
            ?: queryParameter(uri.encodedQuery, "msg")
        val fromFragment = uri.fragment?.let { fragment ->
            queryParameter(fragment, "msg") ?: queryParameter(fragment, "message")
        }
        return (fromQuery ?: fromFragment)?.takeIf { isPositiveId(it) }
    }

    private fun queryParameter(raw: String?, name: String): String? {
        if (raw.isNullOrBlank()) return null
        return raw.split('&').firstNotNullOfOrNull { pair ->
            val separator = pair.indexOf('=')
            if (separator <= 0) return@firstNotNullOfOrNull null
            if (pair.substring(0, separator) != name) return@firstNotNullOfOrNull null
            Uri.decode(pair.substring(separator + 1)).takeIf { it.isNotBlank() }
        }
    }
}
