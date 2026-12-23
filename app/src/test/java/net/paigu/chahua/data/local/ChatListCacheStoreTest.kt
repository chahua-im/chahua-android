package net.paigu.chahua.data.local

import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import net.paigu.chahua.data.AppLog
import net.paigu.chahua.data.LogLevelOption
import net.paigu.chahua.data.models.ChatDto
import net.paigu.chahua.data.models.ThreadDto
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 会话列表磁盘缓存：读写、账号隔离、损坏文件丢弃、归档空列表的语义。 */
class ChatListCacheStoreTest {

    @Before
    fun silenceLogs() {
        // 单元测试里没有 android.util.Log 的桩实现：关掉日志，避免 AppLog 触达 Logcat。
        AppLog.minLevel = LogLevelOption.OFF
    }

    private val root = File(System.getProperty("java.io.tmpdir"), "chahua-chat-list-${UUID.randomUUID()}")
    private val store = ChatListCacheStore(root)

    @After
    fun cleanup() {
        root.deleteRecursively()
    }

    private fun chat(id: String) = ChatDto(id = id, name = "chat $id", kind = "group")

    private fun thread() = ThreadDto(chatId = "42", chatName = "chat 42", replyCount = 3)

    @Test
    fun `round trip keeps chats and threads`() = runBlocking {
        store.saveChats("acc", listOf(chat("1"), chat("2")), listOf(thread()))
        val loaded = store.loadChats("acc")
        assertNotNull(loaded)
        assertEquals(listOf("1", "2"), loaded!!.chats.map { it.id })
        assertEquals(1, loaded.threads.size)
        assertTrue(loaded.savedAt > 0)
    }

    @Test
    fun `account directories are isolated`() = runBlocking {
        store.saveChats("acc-a", listOf(chat("1")), emptyList())
        assertNull(store.loadChats("acc-b"))
        assertEquals(1, store.loadChats("acc-a")!!.chats.size)
    }

    @Test
    fun `empty chats delete the file`() = runBlocking {
        store.saveChats("acc", listOf(chat("1")), emptyList())
        store.saveChats("acc", emptyList(), emptyList())
        assertNull(store.loadChats("acc"))
    }

    @Test
    fun `empty archive keeps an explicit empty snapshot`() = runBlocking {
        store.saveArchived("acc", emptyList(), emptyList())
        val loaded = store.loadArchived("acc")
        assertNotNull(loaded)
        assertTrue(loaded!!.chats.isEmpty() && loaded.threads.isEmpty())
    }

    @Test
    fun `corrupted file is dropped`() = runBlocking {
        store.saveChats("acc", listOf(chat("1")), emptyList())
        store.fileFor("acc").writeText("{ not json")
        assertNull(store.loadChats("acc"))
        assertTrue(!store.fileFor("acc").exists())
    }

    @Test
    fun `version mismatch is dropped`() = runBlocking {
        store.saveChats("acc", listOf(chat("1")), emptyList())
        val file = store.fileFor("acc")
        file.writeText(file.readText().replace("\"version\":1", "\"version\":0"))
        assertNull(store.loadChats("acc"))
    }

    @Test
    fun `clear account removes only that account`() = runBlocking {
        store.saveChats("acc-a", listOf(chat("1")), emptyList())
        store.saveChats("acc-b", listOf(chat("2")), emptyList())
        store.clearAccount("acc-a")
        assertNull(store.loadChats("acc-a"))
        assertNotNull(store.loadChats("acc-b"))
    }
}
