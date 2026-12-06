package net.paigu.chahua.service

import net.paigu.chahua.data.models.ChatDto
import net.paigu.chahua.data.models.MemberSummaryDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatNotificationsTitleTest {

    private fun dm(name: String?, peerName: String?) = ChatDto(
        id = "chat-dm",
        name = name,
        kind = "dm",
        peer = MemberSummaryDto(uid = 7, username = peerName),
    )

    private fun group(name: String?) = ChatDto(id = "chat-group", name = name, kind = "group")

    @Test
    fun `私聊用对端昵称而不是服务端会话名`() {
        val title = ChatNotifications.titleFor(
            threadChatName = null,
            chat = dm(name = "paigu-ya-server", peerName = "paigu_ya"),
            senderName = "paigu_ya",
        )
        assertEquals("paigu_ya", title)
    }

    @Test
    fun `私聊缺少对端信息时用发送者昵称`() {
        val title = ChatNotifications.titleFor(
            threadChatName = null,
            chat = dm(name = "server-name", peerName = null),
            senderName = "小明",
        )
        assertEquals("小明", title)
    }

    @Test
    fun `群里仍用群名`() {
        val title = ChatNotifications.titleFor(
            threadChatName = null,
            chat = group("技术交流群"),
            senderName = "小明",
        )
        assertEquals("技术交流群", title)
    }

    @Test
    fun `话题用所属群名`() {
        val title = ChatNotifications.titleFor(
            threadChatName = "技术交流群",
            chat = group("技术交流群"),
            senderName = "小明",
        )
        assertEquals("技术交流群", title)
    }

    @Test
    fun `没有会话数据时退回发送者昵称`() {
        val title = ChatNotifications.titleFor(
            threadChatName = null,
            chat = null,
            senderName = "小明",
        )
        assertEquals("小明", title)
    }

    @Test
    fun `全空返回 null 由调用方兜底`() {
        val title = ChatNotifications.titleFor(
            threadChatName = " ",
            chat = group(""),
            senderName = null,
        )
        assertNull(title)
    }

    // ---- 是否提到了我（决定通知正文用「提到了你」） ----

    @Test
    fun `被 @ 时算提到了我`() {
        assertTrue(ChatNotifications.mentionsMe(mentionUids = listOf(7), replyToSenderUid = null, myUid = 7))
    }

    @Test
    fun `引用我的消息也算提到了我`() {
        assertTrue(ChatNotifications.mentionsMe(mentionUids = emptyList(), replyToSenderUid = 7, myUid = 7))
    }

    @Test
    fun `@ 别人或引用别人不算`() {
        assertFalse(ChatNotifications.mentionsMe(mentionUids = listOf(8), replyToSenderUid = 8, myUid = 7))
    }

    @Test
    fun `未登录拿不到自己的 uid 时不判定`() {
        assertFalse(ChatNotifications.mentionsMe(mentionUids = listOf(7), replyToSenderUid = 7, myUid = null))
    }
}
