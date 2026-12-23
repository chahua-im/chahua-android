package net.paigu.chahua.data.local

import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import net.paigu.chahua.data.AppLog
import net.paigu.chahua.data.LogLevelOption
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.data.models.UserDto
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MessageCacheStoreTest {

    @Before
    fun silenceLogs() {
        // 单元测试里没有 android.util.Log 的桩实现：把日志等级关掉，避免 AppLog 触达 Logcat。
        AppLog.minLevel = LogLevelOption.OFF
    }

    private val root = File(System.getProperty("java.io.tmpdir"), "chahua-cache-${UUID.randomUUID()}")
    private val store = MessageCacheStore(root)

    @After
    fun cleanup() {
        root.deleteRecursively()
    }

    private fun message(id: Int) = MessageDto(
        id = id.toString(),
        message = "message $id",
        sender = UserDto(uid = 1, name = "alice"),
        chatId = "42",
        createdAt = "2026-01-01T00:00:%02dZ".format(id),
    )

    @Test
    fun `round trip keeps recent messages in order`() = runBlocking {
        store.save("acc", "42", null, (1..5).map(::message))
        val loaded = store.load("acc", "42", null)
        assertEquals(5, loaded.size)
        assertEquals("message 5", loaded.last().message)
    }

    @Test
    fun `accounts are isolated`() = runBlocking {
        store.save("acc-a", "42", null, listOf(message(1)))
        assertTrue(store.load("acc-b", "42", null).isEmpty())
        assertEquals(1, store.load("acc-a", "42", null).size)
    }

    @Test
    fun `corrupt cache is dropped instead of crashing`() = runBlocking {
        val file = store.fileFor("acc", "42", null)
        file.parentFile?.mkdirs()
        file.writeText("{not json")
        assertTrue(store.load("acc", "42", null).isEmpty())
        assertFalse(file.exists())
    }

    @Test
    fun `empty save removes the cached file`() = runBlocking {
        store.save("acc", "42", null, listOf(message(1)))
        val file = store.fileFor("acc", "42", null)
        assertTrue(file.exists())
        store.save("acc", "42", null, emptyList())
        assertFalse(file.exists())
    }

    @Test
    fun `thread timelines use separate files`() = runBlocking {
        store.save("acc", "42", null, listOf(message(1)))
        store.save("acc", "42", "7", listOf(message(2)))
        assertEquals(1, store.load("acc", "42", null).size)
        assertEquals("message 2", store.load("acc", "42", "7").single().message)
    }
}
