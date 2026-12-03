package net.paigu.chahua.ui.common

import net.paigu.chahua.data.models.SystemMessageLinksDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 系统消息里「被操作者名字」的提取规则（对齐 Web 端 `system-message.ts`）。 */
class SystemMessagesTest {

    @Test
    fun `member added and removed carry the invitee name`() {
        assertEquals("alice", systemTargetName("member_added", "added alice"))
        assertEquals("bob", systemTargetName("member_removed", "removed bob"))
        assertNull(systemTargetName("member_added", "alice joined"))
        assertNull(systemTargetName("member_removed", "alice left"))
    }

    @Test
    fun `friend request accepted strips the english suffix`() {
        assertEquals(
            "carol",
            systemTargetName("friend_request_accepted", "accepted carol's friend request"),
        )
        assertNull(systemTargetName("friend_request_accepted", "accepted carol"))
    }

    @Test
    fun `click target prefers message then explicit uid then sender`() {
        assertEquals(
            SystemMessageClickTarget(messageId = "42"),
            systemMessageClickTarget(
                systemKind = "message_pinned",
                links = SystemMessageLinksDto(uid = 7, messageId = "42"),
                senderUid = 9,
            ),
        )
        assertEquals(
            SystemMessageClickTarget(userUid = 7),
            systemMessageClickTarget(
                systemKind = "member_added",
                links = SystemMessageLinksDto(uid = 7),
                senderUid = 9,
            ),
        )
        assertEquals(
            SystemMessageClickTarget(userUid = 9),
            systemMessageClickTarget(
                systemKind = "member_joined",
                links = null,
                senderUid = 9,
            ),
        )
        assertEquals(
            SystemMessageClickTarget(userUid = 9),
            systemMessageClickTarget(
                systemKind = "member_left",
                links = SystemMessageLinksDto(),
                senderUid = 9,
            ),
        )
    }

    @Test
    fun `unknown kinds without links are not clickable`() {
        assertEquals(
            SystemMessageClickTarget(),
            systemMessageClickTarget(
                systemKind = "message_pinned",
                links = null,
                senderUid = 9,
            ),
        )
        assertEquals(
            SystemMessageClickTarget(),
            systemMessageClickTarget(systemKind = null, links = null, senderUid = 9),
        )
    }

    @Test
    fun `kinds without a target return null`() {
        assertNull(systemTargetName("member_joined", "alice joined"))
        assertNull(systemTargetName("message_pinned", "pinned a message"))
        assertNull(systemTargetName(null, "anything"))
    }
}
