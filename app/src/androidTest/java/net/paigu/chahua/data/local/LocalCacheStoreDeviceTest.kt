package net.paigu.chahua.data.local

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.runBlocking
import net.paigu.chahua.data.models.ChatDto
import net.paigu.chahua.data.ApiJson
import net.paigu.chahua.data.models.FriendRequestHistoryEntryDto
import net.paigu.chahua.data.models.FriendResponse
import net.paigu.chahua.data.models.MemberSummaryDto
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.data.models.ThreadDto
import net.paigu.chahua.data.models.UserDto
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalCacheStoreDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dbName = "test_local_cache_${UUID.randomUUID()}.db"
    private lateinit var store: LocalCacheStore

    @Before
    fun setUp() {
        store = LocalCacheStore(context, dbName)
    }

    @After
    fun tearDown() {
        store.close()
        context.deleteDatabase(dbName)
    }

    private fun chat(id: String, archived: Boolean = false) = ChatDto(
        id = id,
        name = "chat $id",
        archived = archived,
    )

    private fun thread(chatId: String) = ThreadDto(
        chatId = chatId,
        chatName = "chat $chatId",
        replyCount = 3,
    )

    private fun message(id: Int, chatId: String = "42", text: String = "message $id") = MessageDto(
        id = id.toString(),
        message = text,
        sender = UserDto(uid = 1, name = "alice"),
        chatId = chatId,
        createdAt = Instant.ofEpochSecond(1_700_000_000L + id).toString(),
    )

    @Test
    fun chatListRoundTripAccountIsolationAndEmptySnapshot() = runBlocking {
        store.saveChats("acc-a", listOf(chat("1"), chat("2")), listOf(thread("1")))
        val loaded = store.loadChats("acc-a")
        assertNotNull(loaded)
        assertEquals(listOf("1", "2"), loaded!!.chats.map { it.id })
        assertEquals(1, loaded.threads.size)
        assertTrue(loaded.savedAt > 0)
        assertNull(store.loadChats("acc-b"))

        store.saveArchived("acc-a", listOf(chat("9", archived = true)), emptyList())
        assertNotNull(store.loadArchived("acc-a"))
        assertNull(store.loadArchived("acc-b"))

        // 服务端明确返回空列表也要落库，下一次冷启动不能读到旧快照。
        store.saveChats("acc-a", emptyList(), emptyList())
        val empty = store.loadChats("acc-a")
        assertNotNull(empty)
        assertTrue(empty!!.chats.isEmpty() && empty.threads.isEmpty())
    }

    @Test
    fun friendsAndRequestsRoundTrip() = runBlocking {
        val user = MemberSummaryDto(uid = 7, username = "bob")
        val friends = listOf(FriendResponse(user = user, since = "2026-01-01"))
        store.saveFriends("acc", friends, pendingCount = 3)
        val loadedFriends = store.loadFriends("acc")
        assertNotNull(loadedFriends)
        assertEquals(7, loadedFriends!!.friends.single().user.uid)
        assertEquals(3, loadedFriends.pendingCount)
        assertNull(store.loadFriends("other"))

        val request = FriendRequestHistoryEntryDto(
            id = "r1",
            from = user,
            to = MemberSummaryDto(uid = 8, username = "carol"),
            message = "hi",
            direction = "incoming",
        )
        store.saveFriendRequests("acc", listOf(request), pendingCount = 2)
        val loadedRequests = store.loadFriendRequests("acc")
        assertNotNull(loadedRequests)
        assertEquals("r1", loadedRequests!!.requests.single().id)
        assertEquals("hi", loadedRequests.requests.single().message)
        assertEquals(2, loadedRequests.pendingCount)
        assertNull(store.loadFriendRequests("other"))

        store.savePendingCount("acc", 5)
        assertEquals(5, store.loadFriends("acc")!!.pendingCount)
        assertEquals(5, store.loadFriendRequests("acc")!!.pendingCount)
    }

    @Test
    fun messagesKeepFullHistoryAndOlderNewerQueriesWork() = runBlocking {
        val all = (1..120).map { message(it) }
        store.saveMessages("acc", "42", null, all.take(100))
        store.saveMessages("acc", "42", null, all.drop(100))

        val recent = store.loadRecentMessages("acc", "42", null, 30)
        assertEquals((91..120).map { it.toString() }, recent.map { it.id })

        val oldestInWindow = recent.first()
        val older = store.loadMessagesBefore(
            "acc",
            "42",
            null,
            oldestInWindow.createdAt.orEmpty(),
            oldestInWindow.id,
            50,
        )
        assertEquals((41..90).map { it.toString() }, older.map { it.id })

        val newer = store.loadMessagesAfter(
            "acc",
            "42",
            null,
            recent.last().createdAt.orEmpty(),
            recent.last().id,
            50,
        )
        assertTrue(newer.isEmpty())

        val edited = message(50, text = "edited").copy(isEdited = true)
        store.saveMessages("acc", "42", null, listOf(edited))
        val page = store.loadMessagesBefore(
            "acc",
            "42",
            null,
            recent.first().createdAt.orEmpty(),
            recent.first().id,
            50,
        )
        assertEquals("edited", page.first { it.id == "50" }.message)
        assertTrue(page.first { it.id == "50" }.isEdited)
        assertEquals(120, store.loadRecentMessages("acc", "42", null, 200).size)

        // 话题时间线与普通时间线互不串数据；账号隔离。
        store.saveMessages("acc", "42", "t1", listOf(message(1, text = "thread")))
        assertEquals("thread", store.loadRecentMessages("acc", "42", "t1", 10).single().message)
        assertTrue(store.loadRecentMessages("other", "42", null, 10).isEmpty())
    }

    @Test
    fun clearAccountOnlyClearsThatAccount() = runBlocking {
        store.saveChats("acc-a", listOf(chat("1")), emptyList())
        store.saveChats("acc-b", listOf(chat("2")), emptyList())
        store.saveMessages("acc-a", "1", null, listOf(message(1, chatId = "1")))
        store.saveMessages("acc-b", "2", null, listOf(message(2, chatId = "2")))
        store.clearAccount("acc-a")
        assertNull(store.loadChats("acc-a"))
        assertTrue(store.loadRecentMessages("acc-a", "1", null, 20).isEmpty())
        assertNotNull(store.loadChats("acc-b"))
        assertFalse(store.loadRecentMessages("acc-b", "2", null, 20).isEmpty())

        store.clearAll()
        assertNull(store.loadChats("acc-b"))
    }

    @Test
    fun legacyJsonCachesAreImportedIntoTheDatabase() = runBlocking {
        val root = File(context.cacheDir, "legacy-cache-${UUID.randomUUID()}")
        val account = "legacy-host-77"
        val chatDir = File(root, "chat-list-cache/$account").apply { mkdirs() }
        val chatJson = ApiJson.instance.encodeToString(ChatDto.serializer(), chat("77"))
        File(chatDir, "chats.json").writeText(
            """{"version":1,"savedAt":123,"chats":[$chatJson],"threads":[]}""",
        )
        val messageDir = File(root, "message-cache/$account").apply { mkdirs() }
        val messageJson = ApiJson.instance.encodeToString(MessageDto.serializer(), message(1, "77"))
        File(messageDir, "timeline.json").writeText(
            """{"version":1,"savedAt":123,"chatId":"77","threadId":null,"messages":[$messageJson]}""",
        )

        try {
            store.importLegacyJsonCaches(root)
            assertEquals("77", store.loadChats(account)!!.chats.single().id)
            assertEquals(
                "message 1",
                store.loadRecentMessages(account, "77", null, 50).single().message,
            )
        } finally {
            root.deleteRecursively()
        }
    }
}
