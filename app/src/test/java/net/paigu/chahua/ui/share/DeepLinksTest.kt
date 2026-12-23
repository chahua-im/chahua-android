package net.paigu.chahua.ui.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 深链解析的纯 JVM 测试：只依赖 `java.net.URI`，不需要 Android 桩实现。
 *
 * 登录链接（`/landing?token=…`）是 Web 端把登录态交给 App 的唯一入口，
 * 这里覆盖「认得出」和「不乱认」两类规则。
 */
class DeepLinksTest {

    /** 结构合法的令牌（三段 base64url，够 [net.paigu.chahua.data.SessionManager.looksLikeJwt] 认可）。 */
    private val token = listOf(
        "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9",
        "eyJ1aWQiOjQwODIzNywiY2lkIjoiYyIsImdlbiI6MH0",
        "bSEhuKrwlqZpHysgmBewzotslZMKpYXgG2bltWEWDk4",
    ).joinToString(".")

    @Test
    fun `landing link carries the token as a login target`() {
        assertEquals(
            DeepLinkTarget.Login(token),
            DeepLinks.parseAppLink("https://chahua.app/landing?token=$token"),
        )
    }

    @Test
    fun `landing link accepts trailing slash and the short t alias`() {
        assertEquals(
            DeepLinkTarget.Login(token),
            DeepLinks.parseAppLink("https://chahua.app/landing/?t=$token"),
        )
    }

    @Test
    fun `landing link survives a url encoded token`() {
        val encoded = token.replace(".", "%2E")
        assertEquals(
            DeepLinkTarget.Login(token),
            DeepLinks.parseAppLink("https://chahua.app/landing?token=$encoded"),
        )
    }

    @Test
    fun `custom scheme is accepted when app links are not verified`() {
        assertEquals(
            DeepLinkTarget.Login(token),
            DeepLinks.parseAppLink("chahua://landing?token=$token"),
        )
    }

    @Test
    fun `landing link without token is not a login target`() {
        assertNull(DeepLinks.parseAppLink("https://chahua.app/landing"))
        assertNull(DeepLinks.parseAppLink("https://chahua.app/landing?next=/chats"))
        assertNull(DeepLinks.parseLoginLink("https://chahua.app/landing"))
    }

    @Test
    fun `token that is not a jwt is rejected`() {
        assertNull(DeepLinks.parseAppLink("https://chahua.app/landing?token=408237"))
        assertNull(DeepLinks.parseAppLink("https://chahua.app/landing?token=abc.def"))
        assertNull(DeepLinks.parseAppLink("chahua://landing?token="))
    }

    @Test
    fun `login link on a foreign host is ignored`() {
        assertNull(DeepLinks.parseAppLink("https://evil.example/landing?token=$token"))
        assertNull(DeepLinks.parseAppLink("http://chahua.app/landing?token=$token"))
    }

    @Test
    fun `existing deep links keep working`() {
        assertEquals(
            DeepLinkTarget.Invite("abc123"),
            DeepLinks.parseAppLink("https://chahua.app/chats/join/abc123"),
        )
        assertEquals(
            DeepLinkTarget.Chat(chatId = "42", threadRootId = null, messageId = "77"),
            DeepLinks.parseAppLink("https://chahua.app/chats/chat/42#msg=77"),
        )
    }

    // ---- 置顶 / 收藏 / 转发记录 ----

    @Test
    fun `chat pins link opens the pin list`() {
        assertEquals(
            DeepLinkTarget.Pins(chatId = "42"),
            DeepLinks.parseAppLink("https://chahua.app/chats/chat/42/pins"),
        )
        assertEquals(
            DeepLinkTarget.Pins(chatId = "42"),
            DeepLinks.parseAppLink("https://chahua.app/chats/chat/42/pins/"),
        )
    }

    @Test
    fun `thread pins link keeps the thread scope`() {
        assertEquals(
            DeepLinkTarget.Pins(chatId = "42", threadRootId = "77"),
            DeepLinks.parseAppLink("https://chahua.app/chats/chat/42/thread/77/pins"),
        )
    }

    @Test
    fun `saved messages link has no parameters`() {
        assertEquals(
            DeepLinkTarget.SavedMessages,
            DeepLinks.parseAppLink("https://chahua.app/chats/saved"),
        )
        assertEquals(
            DeepLinkTarget.SavedMessages,
            DeepLinks.parseAppLink("https://chahua.app/chats/saved/"),
        )
    }

    @Test
    fun `forwarded records link from a chat message`() {
        assertEquals(
            DeepLinkTarget.Forwarded(chatId = "42", messageId = "77"),
            DeepLinks.parseAppLink("https://chahua.app/chats/chat/42/message/77/forwarded"),
        )
        assertEquals(
            DeepLinkTarget.Forwarded(chatId = "42", messageId = "77", bundleId = "b-1"),
            DeepLinks.parseAppLink("https://chahua.app/chats/chat/42/message/77/forwarded/b-1"),
        )
    }

    @Test
    fun `forwarded records link from a saved message`() {
        assertEquals(
            DeepLinkTarget.SavedForwarded(savedMessageId = "88"),
            DeepLinks.parseAppLink("https://chahua.app/chats/saved/88/forwarded"),
        )
        assertEquals(
            DeepLinkTarget.SavedForwarded(savedMessageId = "88", bundleId = "b-1"),
            DeepLinks.parseAppLink("https://chahua.app/chats/saved/88/forwarded/b-1"),
        )
    }

    @Test
    fun `saved forwarded link is not mistaken for the saved list`() {
        // 顺序回归：/chats/saved/{id}/forwarded 不能被 /chats/saved 吃掉。
        assertEquals(
            DeepLinkTarget.SavedForwarded(savedMessageId = "88"),
            DeepLinks.parseAppLink("https://chahua.app/chats/saved/88/forwarded/"),
        )
    }

    @Test
    fun `non positive ids on the new routes are rejected`() {
        assertNull(DeepLinks.parseAppLink("https://chahua.app/chats/chat/0/pins"))
        assertNull(DeepLinks.parseAppLink("https://chahua.app/chats/chat/42/thread/0/pins"))
        assertNull(DeepLinks.parseAppLink("https://chahua.app/chats/chat/42/message/0/forwarded"))
        assertNull(DeepLinks.parseAppLink("https://chahua.app/chats/saved/0/forwarded"))
        assertNull(DeepLinks.parseAppLink("https://chahua.app/chats/saved/abc/forwarded"))
    }

    @Test
    fun `pins link keeps working for the legacy host`() {
        assertEquals(
            DeepLinkTarget.Pins(chatId = "42"),
            DeepLinks.parseAppLink("https://chahui.app/chats/chat/42/pins"),
        )
    }
}
