package net.paigu.chahua.ui.share

import android.net.Uri
import net.paigu.chahua.data.SessionManager
import java.net.URI
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.util.Base64

/**
 * 站内链接（App Links / 分享链接）解析后的目标。
 *
 * 与 PWA 的路由白名单保持一致：
 * - [Chat]：`/chats/chat/{chatId}`、`/chats/chat/{chatId}/thread/{threadRootId}`
 *   （兼容旧的 `/chats/{chatId}` 写法），可用 `#msg=` / `?message=` 定位到具体消息；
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

    /**
     * 登录链接：`https://chahua.app/landing?token=<JWT>`（App Links），
     * 或未做域名验证时的兜底 scheme `chahua://landing?token=<JWT>`。
     *
     * 这里只负责把令牌搬进 App：**令牌是否有效完全由服务端判定**。
     * 调用方必须先拿它请求一次 `/users/me`，通过之后才写入会话，
     * 否则一个过期链接会把用户从现有登录态里踢下去。
     */
    data class Login(val token: String) : DeepLinkTarget()

    /** 打开会话（可选话题作用域）并展开置顶消息。 */
    data class Pins(
        val chatId: String,
        val threadRootId: String? = null,
    ) : DeepLinkTarget()

    /** 打开收藏消息列表。 */
    data object SavedMessages : DeepLinkTarget()

    /** 打开展开后的转发记录（来源是某条会话消息）。 */
    data class Forwarded(
        val chatId: String,
        val messageId: String,
        val bundleId: String? = null,
    ) : DeepLinkTarget()

    /** 打开展开后的转发记录（来源是一条收藏消息）。 */
    data class SavedForwarded(
        val savedMessageId: String,
        val bundleId: String? = null,
    ) : DeepLinkTarget()
}

/**
 * 站内链接解析工具。
 *
 * 只用 `java.net.URI` 解析，不依赖 `android.net.Uri`：这样同一套规则在单元测试里
 * 也能直接跑（Android 的 Uri 在 JVM 测试里是桩实现）。
 *
 * 解析规则（只认页面域，避免把 API 域链接误判为站内深链）：
 * 1. `/m/{base64url}`：16 字节大端 `chatId ‖ messageId`，两个 i64 必须为正；
 * 2. `/chats/join/{code}`：邀请；
 * 3. `/chats/chat/{id}`、`/chats/chat/{id}/thread/{root}`、旧式 `/chats/{id}`、
 *    `/chats/{id}/thread/{root}`：会话；
 * 4. `/chats/chat/{id}/pins`、`/chats/chat/{id}/thread/{root}/pins`：会话 / 话题的置顶消息；
 * 5. `/chats/saved`：收藏消息列表；
 * 6. `/chats/chat/{id}/message/{mid}/forwarded[/{bundleId}]`、
 *    `/chats/saved/{savedId}/forwarded[/{bundleId}]`：展开后的转发记录；
 * 7. 消息定位参数：优先 `?message=`，其次 `#msg=`（两者都接受对方的参数名）。
 *
 * 历史版本用 API 域（`chahui.app`）拼过永久链接，这里兼容解析；
 * 但**生成**链接只用 [SessionManager.PAGE_ORIGIN]。
 */
object DeepLinks {

    /** 页面域 host。 */
    private const val PAGE_HOST = "chahua.app"

    /** 历史错误链接的 host，仅解析兼容，不再生成。 */
    private const val LEGACY_HOST = "chahui.app"

    private val PERMALINK_PATH = Regex("^/m/([^/]+)/?$")
    private val JOIN_PATH = Regex("^/chats/join/([^/]+)/?$")

    /** Web 端的登录落地页路径；登录态以 `?token=` 参数传递。 */
    private const val LANDING_PATH = "/landing"

    /** App Links 未验证（或从别的 App 打开）时的兜底 scheme。 */
    private const val APP_SCHEME = "chahua"
    private const val APP_LANDING_HOST = "landing"

    /** 登录链接的令牌参数名，兼容短写 `t`。 */
    private val LOGIN_TOKEN_PARAMS = listOf("token", "t")

    /** 同时匹配 `/chats/chat/{id}` 与旧的 `/chats/{id}`，可选话题路径。 */
    private val CHAT_PATH = Regex("^/chats/(?:chat/)?(\\d+)(?:/thread/(\\d+))?/?$")

    private val BARE_CODE = Regex("^[A-Za-z0-9_-]{4,128}$")

    /** `/chats/saved`：收藏消息列表。 */
    private val SAVED_PATH = Regex("^/chats/saved/?$")

    /** `/chats/saved/{savedId}/forwarded[/{bundleId}]`：收藏消息的转发记录。 */
    private val SAVED_FORWARDED_PATH = Regex("^/chats/saved/(\\d+)/forwarded(?:/([^/]+))?/?$")

    /** `/chats/chat/{id}/message/{mid}/forwarded[/{bundleId}]`：会话消息的转发记录。 */
    private val FORWARDED_PATH =
        Regex("^/chats/chat/(\\d+)/message/(\\d+)/forwarded(?:/([^/]+))?/?$")

    /** `/chats/chat/{id}/pins` 与 `/chats/chat/{id}/thread/{root}/pins`：置顶消息。 */
    private val PINS_PATH = Regex("^/chats/chat/(\\d+)/pins/?$")
    private val THREAD_PINS_PATH = Regex("^/chats/chat/(\\d+)/thread/(\\d+)/pins/?$")

    /** 是否为站内页面域（含历史 host）。 */
    fun isPageHost(host: String?): Boolean {
        val value = host?.lowercase() ?: return false
        return value == PAGE_HOST || value == LEGACY_HOST
    }

    /** 解析任意站内链接；不是站内链接或路径不在白名单内时返回 null。 */
    fun parseAppLink(rawUrl: String?): DeepLinkTarget? {
        val input = rawUrl?.trim()
        if (input.isNullOrBlank()) return null
        val uri = runCatching { URI(input) }.getOrNull() ?: return null
        parseLoginLink(uri)?.let { return it }
        if (!isPageHost(uri.host)) return null

        parseMessagePermalink(rawUrl)?.let { return it }

        val path = uri.rawPath ?: return null

        // 顺序要紧：/chats/saved/{id}/forwarded 必须先于 /chats/saved；
        // 转发记录与置顶也都要先于普通的会话路径判断。
        SAVED_FORWARDED_PATH.find(path)?.let { match ->
            val savedId = match.groupValues[1]
            if (!isPositiveId(savedId)) return null
            return DeepLinkTarget.SavedForwarded(
                savedMessageId = savedId,
                bundleId = match.groupValues[2].takeIf { it.isNotBlank() },
            )
        }
        if (SAVED_PATH.matches(path)) return DeepLinkTarget.SavedMessages
        FORWARDED_PATH.find(path)?.let { match ->
            val chatId = match.groupValues[1]
            val messageId = match.groupValues[2]
            if (!isPositiveId(chatId) || !isPositiveId(messageId)) return null
            return DeepLinkTarget.Forwarded(
                chatId = chatId,
                messageId = messageId,
                bundleId = match.groupValues[3].takeIf { it.isNotBlank() },
            )
        }
        THREAD_PINS_PATH.find(path)?.let { match ->
            val chatId = match.groupValues[1]
            val threadRootId = match.groupValues[2]
            if (!isPositiveId(chatId) || !isPositiveId(threadRootId)) return null
            return DeepLinkTarget.Pins(chatId = chatId, threadRootId = threadRootId)
        }
        PINS_PATH.find(path)?.let { match ->
            val chatId = match.groupValues[1]
            if (!isPositiveId(chatId)) return null
            return DeepLinkTarget.Pins(chatId = chatId)
        }

        JOIN_PATH.find(path)?.groupValues?.getOrNull(1)
            ?.takeIf { it.isNotBlank() }
            ?.let { return DeepLinkTarget.Invite(decodeComponent(it)) }

        val match = CHAT_PATH.find(path) ?: return null
        val chatId = match.groupValues[1]
        if (!isPositiveId(chatId)) return null
        val threadRootId = match.groupValues[2].takeIf { it.isNotBlank() && isPositiveId(it) }
        return DeepLinkTarget.Chat(
            chatId = chatId,
            threadRootId = threadRootId,
            messageId = messageIdFrom(rawUrl),
        )
    }

    /** Android 侧的便捷重载：直接传 `Intent.data`。 */
    fun parseAppLink(uri: Uri?): DeepLinkTarget? = parseAppLink(uri?.toString())

    /**
     * 解析登录链接：`https://chahua.app/landing?token=…` 或 `chahua://landing?token=…`。
     *
     * 只认页面域（含历史 host）的 `/landing` 与自定义 scheme；
     * 令牌必须形如 JWT，否则返回 null，让调用方继续按普通深链处理。
     */
    fun parseLoginLink(rawUrl: String?): DeepLinkTarget.Login? {
        val input = rawUrl?.trim()
        if (input.isNullOrBlank()) return null
        val uri = runCatching { URI(input) }.getOrNull() ?: return null
        return parseLoginLink(uri)
    }

    private fun parseLoginLink(uri: URI): DeepLinkTarget.Login? {
        val scheme = uri.scheme?.lowercase() ?: return null
        val path = uri.rawPath.orEmpty().trimEnd('/')
        val isWebLanding = scheme == "https" && isPageHost(uri.host) && path == LANDING_PATH
        val isAppLanding = scheme == APP_SCHEME &&
            uri.host.equals(APP_LANDING_HOST, ignoreCase = true)
        if (!isWebLanding && !isAppLanding) return null
        val token = LOGIN_TOKEN_PARAMS.firstNotNullOfOrNull { name ->
            queryParameter(uri.rawQuery, name)
        } ?: return null
        return token
            .takeIf { SessionManager.looksLikeJwt(it) }
            ?.let(DeepLinkTarget::Login)
    }

    /** 解析消息永久链接 `/m/{encoded}`。 */
    fun parseMessagePermalink(rawUrl: String?): DeepLinkTarget.Chat? {
        val input = rawUrl?.trim()
        if (input.isNullOrBlank()) return null
        val uri = runCatching { URI(input) }.getOrNull() ?: return null
        if (!isPageHost(uri.host)) return null
        val path = uri.rawPath ?: return null
        val encoded = PERMALINK_PATH.find(path)?.groupValues?.getOrNull(1) ?: return null
        return decodePermalink(encoded)
    }

    /** [parseMessagePermalink] 的 Android 重载。 */
    fun parseMessagePermalink(uri: Uri?): DeepLinkTarget.Chat? =
        parseMessagePermalink(uri?.toString())

    /** 解析裸邀请码或邀请链接，返回邀请码；解析失败返回 null。 */
    fun parseInviteCode(raw: String?): String? {
        val input = raw?.trim().orEmpty()
        if (input.isEmpty()) return null
        (parseAppLink(input) as? DeepLinkTarget.Invite)?.let { return it.code }
        // 用户直接粘贴裸 code 时也接受。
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
        "${origin.trimEnd('/')}/chats/join/${code.trim()}"

    private fun isPositiveId(value: String): Boolean = value.toLongOrNull()?.let { it > 0L } == true

    /** 从查询参数或 fragment 取消息定位 id。 */
    private fun messageIdFrom(rawUrl: String): String? {
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return null
        val fromQuery = queryParameter(uri.rawQuery, "message")
            ?: queryParameter(uri.rawQuery, "msg")
        val fromFragment = uri.rawFragment?.let { fragment ->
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
            decodeComponent(pair.substring(separator + 1)).takeIf { it.isNotBlank() }
        }
    }

    /** 百分比解码；非法编码时原样返回，不抛异常。 */
    private fun decodeComponent(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
}
