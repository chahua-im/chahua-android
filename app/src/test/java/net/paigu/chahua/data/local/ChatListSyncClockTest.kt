package net.paigu.chahua.data.local

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 会话列表新鲜度窗口：窗口内不请求，切号 / 登出后失效。 */
class ChatListSyncClockTest {

    @Before
    fun resetClock() {
        ChatListSyncClock.reset()
    }

    @Test
    fun `fresh right after a sync`() {
        ChatListSyncClock.markChats("acc")
        assertTrue(ChatListSyncClock.chatsFresh("acc"))
        assertFalse("话题还没同步过", ChatListSyncClock.threadsFresh("acc"))
    }

    @Test
    fun `stale once the window passes`() {
        val old = System.currentTimeMillis() - ChatListSyncClock.FRESH_WINDOW_MS - 1_000
        ChatListSyncClock.markThreads("acc", old)
        assertFalse(ChatListSyncClock.threadsFresh("acc"))
    }

    @Test
    fun `another account key is not fresh`() {
        ChatListSyncClock.markChats("acc-a")
        assertFalse(ChatListSyncClock.chatsFresh("acc-b"))
    }

    @Test
    fun `switching account drops the previous timestamps`() {
        ChatListSyncClock.markChats("acc-a")
        ChatListSyncClock.markThreads("acc-a")
        ChatListSyncClock.markChats("acc-b")
        assertFalse(ChatListSyncClock.threadsFresh("acc-b"))
        assertFalse(ChatListSyncClock.chatsFresh("acc-a"))
    }

    @Test
    fun `reset makes everything stale`() {
        ChatListSyncClock.markArchived("acc")
        assertTrue(ChatListSyncClock.archivedFresh("acc"))
        ChatListSyncClock.reset()
        assertFalse(ChatListSyncClock.archivedFresh("acc"))
    }
}
