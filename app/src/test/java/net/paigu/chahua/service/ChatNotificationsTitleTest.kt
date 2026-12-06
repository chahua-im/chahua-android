package net.paigu.chahua.service

import net.paigu.chahua.data.models.ChatDto
import net.paigu.chahua.data.models.MemberSummaryDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
