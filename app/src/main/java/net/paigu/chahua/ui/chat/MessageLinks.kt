package net.paigu.chahua.ui.chat

import net.paigu.chahua.ui.share.DeepLinkTarget
import net.paigu.chahua.ui.share.DeepLinks

/**
 * 消息深链解析（与 Web 端 `message-link.guard.ts` / 会话内 `#msg=` 对齐）。
 *
 * 真正的解析规则集中在 [DeepLinks]（页面域 + 路径白名单 + 永久链接 base64url 解码），
 * 这里只保留聊天侧使用的类型和便捷入口，避免两处规则各说各话。
 *
 * 支持的站内链接：
 * - `/m/{base64url(chatId|messageId)}`：消息永久链接（16 字节大端两个 snowflake）；
 * - `/chats/chat/{chatId}?message={id}`、`/chats/chat/{chatId}#msg={id}`：Web 端会话内定位；
 * - 兼容旧写法 `/chats/{chatId}`，以及话题路径 `/chats/chat/{chatId}/thread/{rootId}`；
 * - `/chats/join/{code}`：邀请链接（[parseInvite]）。
 */
object MessageLinks {

    /**
     * 带消息定位的深链目标。
     *
     * @param threadRootId 话题根 id（`/thread/{rootId}` 形式才有；普通会话为 null）
     */
    data class Target(
        val chatId: String,
        val messageId: String,
        val threadRootId: String? = null,
    )

    /** 解析到「会话 + 消息」；链接只指向会话、没有消息定位时返回 null。 */
    fun parse(rawUrl: String?): Target? {
        val chat = parseChat(rawUrl) ?: return null
        val messageId = chat.messageId ?: return null
        return Target(
            chatId = chat.chatId,
            messageId = messageId,
            threadRootId = chat.threadRootId,
        )
    }

    /** 解析会话深链（不要求消息定位）。 */
    fun parseChat(rawUrl: String?): DeepLinkTarget.Chat? =
        DeepLinks.parseAppLink(rawUrl) as? DeepLinkTarget.Chat

    /** 解析邀请链接 / 裸邀请码，返回邀请码。 */
    fun parseInvite(rawUrl: String?): String? =
        (DeepLinks.parseAppLink(rawUrl) as? DeepLinkTarget.Invite)?.code

    /** 生成消息永久链接（页面域 + `/m/{encoded}`）；id 非数字时返回 null。 */
    fun permalink(chatId: String, messageId: String): String? =
        DeepLinks.permalinkUrl(chatId, messageId)
}
