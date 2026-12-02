package net.paigu.chahua.ui.common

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
    fun `kinds without a target return null`() {
        assertNull(systemTargetName("member_joined", "alice joined"))
        assertNull(systemTargetName("message_pinned", "pinned a message"))
        assertNull(systemTargetName(null, "anything"))
    }
}
