package net.paigu.chahua.ui.chat

import java.nio.ByteBuffer
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 消息深链解析：与 Web 端 `message-link.guard.ts` / `#msg=` 对齐。 */
class MessageLinksTest {

    private fun permalink(chatId: Long, messageId: Long): String {
        val bytes = ByteBuffer.allocate(16).putLong(chatId).putLong(messageId).array()
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        return "https://chahui.example.com/m/$encoded"
    }

    @Test
    fun `parses the app permalink`() {
        val target = MessageLinks.parse(permalink(42L, 9223372036854775807L))
        assertEquals("42", target?.chatId)
        assertEquals("9223372036854775807", target?.messageId)
    }

    @Test
    fun `parses chat path with message query`() {
        val target = MessageLinks.parse("https://chahui.example.com/chats/42?message=123")
        assertEquals("42", target?.chatId)
        assertEquals("123", target?.messageId)
    }

    @Test
    fun `parses message fragment`() {
        val target = MessageLinks.parse("https://chahui.example.com/chats/42#msg=123")
        assertEquals("42", target?.chatId)
        assertEquals("123", target?.messageId)
    }

    @Test
    fun `accepts thread path`() {
        val target = MessageLinks.parse("https://chahui.example.com/chats/42/thread/99?message=123")
        assertEquals("42", target?.chatId)
        assertEquals("123", target?.messageId)
    }

    @Test
    fun `rejects unrelated or malformed links`() {
        assertNull(MessageLinks.parse(null))
        assertNull(MessageLinks.parse(""))
        assertNull(MessageLinks.parse("https://chahui.example.com/chats/42"))
        assertNull(MessageLinks.parse("https://chahui.example.com/chats/42?message=abc"))
        assertNull(MessageLinks.parse("https://chahui.example.com/chats/42?foo=1#bar=2"))
        assertNull(MessageLinks.parse("https://chahui.example.com/m/not-base64"))
        // 截断的 8 字节载荷不是合法永久链接。
        val short = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(ByteBuffer.allocate(8).putLong(42L).array())
        assertNull(MessageLinks.parse("https://chahui.example.com/m/$short"))
    }
}
