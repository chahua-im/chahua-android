package net.paigu.chahua.ui.chat

import java.nio.ByteBuffer
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 消息深链解析：与 Web 端 `message-link.guard.ts` / `#msg=` / `/chats/chat/{id}` 对齐。
 *
 * 解析规则集中在 `DeepLinks`，这里验证聊天侧适配层的行为。
 */
class MessageLinksTest {

    private fun permalink(chatId: Long, messageId: Long): String {
        val bytes = ByteBuffer.allocate(16).putLong(chatId).putLong(messageId).array()
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        return "https://chahua.app/m/$encoded"
    }

    @Test
    fun `parses the app permalink`() {
        val target = MessageLinks.parse(permalink(42L, 9223372036854775807L))
        assertEquals("42", target?.chatId)
        assertEquals("9223372036854775807", target?.messageId)
    }

    @Test
    fun `parses chat path with message query`() {
        val target = MessageLinks.parse("https://chahua.app/chats/chat/42?message=123")
        assertEquals("42", target?.chatId)
        assertEquals("123", target?.messageId)
    }

    @Test
    fun `parses message fragment`() {
        val target = MessageLinks.parse("https://chahua.app/chats/chat/42#msg=123")
        assertEquals("42", target?.chatId)
        assertEquals("123", target?.messageId)
    }

    @Test
    fun `accepts thread path and keeps the thread root`() {
        val target = MessageLinks.parse("https://chahua.app/chats/chat/42/thread/99?message=123")
        assertEquals("42", target?.chatId)
        assertEquals("123", target?.messageId)
        assertEquals("99", target?.threadRootId)
    }

    @Test
    fun `keeps legacy chat path working`() {
        val target = MessageLinks.parse("https://chahua.app/chats/42?message=123")
        assertEquals("42", target?.chatId)
        assertEquals("123", target?.messageId)
    }

    @Test
    fun `parses invite links and bare codes`() {
        assertEquals("Ab3xK9mP2q", MessageLinks.parseInvite("https://chahua.app/chats/join/Ab3xK9mP2q"))
        assertEquals("Ab3xK9mP2q", MessageLinks.parseInvite("Ab3xK9mP2q"))
        assertNull(MessageLinks.parseInvite("https://chahua.app/chats/chat/42"))
    }

    @Test
    fun `generates permalinks on the page origin`() {
        val link = MessageLinks.permalink("42", "9223372036854775807")
        assertEquals(permalink(42L, 9223372036854775807L), link)
    }

    @Test
    fun `rejects unrelated or malformed links`() {
        assertNull(MessageLinks.parse(null))
        assertNull(MessageLinks.parse(""))
        // 只有会话、没有消息定位时不算消息深链。
        assertNull(MessageLinks.parse("https://chahua.app/chats/chat/42"))
        assertNull(MessageLinks.parse("https://chahua.app/chats/chat/42?message=abc"))
        assertNull(MessageLinks.parse("https://chahua.app/chats/chat/42?foo=1#bar=2"))
        assertNull(MessageLinks.parse("https://chahua.app/m/not-base64"))
        // 非站内域名一律不认。
        assertNull(MessageLinks.parse("https://example.com/chats/chat/42?message=123"))
        // 截断的 8 字节载荷不是合法永久链接。
        val short = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(ByteBuffer.allocate(8).putLong(42L).array())
        assertNull(MessageLinks.parse("https://chahua.app/m/$short"))
    }
}
