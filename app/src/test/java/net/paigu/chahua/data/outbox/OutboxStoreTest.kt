package net.paigu.chahua.data.outbox

import java.io.File
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.runBlocking
import net.paigu.chahua.data.AppLog
import net.paigu.chahua.data.LogLevelOption
import net.paigu.chahua.data.models.MessageMetadataInputDto
import net.paigu.chahua.data.models.LinkPreviewInputDto
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OutboxStoreTest {

    @Before
    fun silenceLogs() {
        AppLog.minLevel = LogLevelOption.OFF
    }

    private val root = File(System.getProperty("java.io.tmpdir"), "chahua-outbox-${UUID.randomUUID()}")
    private val store = OutboxStore(root)

    @After
    fun cleanup() {
        root.deleteRecursively()
    }

    private fun entry(
        id: String = "cgid-${UUID.randomUUID()}",
        chatId: String = "42",
        threadId: String? = null,
        text: String? = "hello",
    ) = OutboxEntry(
        clientGeneratedId = id,
        chatId = chatId,
        threadId = threadId,
        text = text,
        createdAt = Instant.now().toString(),
    )

    @Test
    fun `save and load round trip keeps fields`() = runBlocking {
        val original = entry(text = "带附件的消息").copy(
            attachments = listOf(
                OutboxAttachment(
                    uri = "content://media/1",
                    name = "photo.jpg",
                    mimeType = "image/jpeg",
                    kind = "image",
                    size = 1024,
                ),
            ),
            metadata = MessageMetadataInputDto(
                linkPreviews = listOf(LinkPreviewInputDto(url = "https://example.com")),
            ),
        )
        store.save("host#7", listOf(original))

        val loaded = store.load("host#7")
        assertEquals(1, loaded.size)
        assertEquals(original, loaded.single())
    }

    @Test
    fun `accounts are isolated`() = runBlocking {
        store.save("host#7", listOf(entry(id = "a")))
        store.save("host#8", listOf(entry(id = "b"), entry(id = "c")))

        assertEquals(listOf("a"), store.load("host#7").map { it.clientGeneratedId })
        assertEquals(listOf("b", "c"), store.load("host#8").map { it.clientGeneratedId })
        assertTrue(store.load("host#9").isEmpty())
    }

    @Test
    fun `saving empty list deletes the payload`() = runBlocking {
        store.save("host#7", listOf(entry()))
        assertTrue(root.listFiles()?.isNotEmpty() == true)

        store.save("host#7", emptyList())
        assertTrue(store.load("host#7").isEmpty())
        // 只删队列文件，账号目录本身留着（下次入队直接复用）。
        assertFalse(
            root.listFiles()?.any { dir ->
                dir.listFiles()?.any { it.name == "outbox.json" } == true
            } == true,
        )
    }

    @Test
    fun `corrupted file is dropped instead of crashing`() = runBlocking {
        store.save("host#7", listOf(entry()))
        val file = root.listFiles()?.firstOrNull()?.listFiles()?.firstOrNull()
        requireNotNull(file)
        file.writeText("{ not json")

        assertTrue(store.load("host#7").isEmpty())
        assertFalse(file.exists())
    }

    @Test
    fun `pending attachments skip already uploaded ones`() {
        val attachments = listOf(
            OutboxAttachment(uri = "a", kind = "image"),
            OutboxAttachment(uri = "b", kind = "image"),
        )
        val partial = entry().copy(attachments = attachments, uploadedIds = listOf("id-1"))
        assertEquals(listOf("b"), partial.pendingAttachments.map { it.uri })

        val done = partial.copy(uploadedIds = listOf("id-1", "id-2"))
        assertTrue(done.pendingAttachments.isEmpty())
    }

    @Test
    fun `queue key separates main timeline from threads`() {
        assertEquals("42|", entry(chatId = "42").queueKey)
        assertEquals("42|99", entry(chatId = "42", threadId = "99").queueKey)
    }
}
