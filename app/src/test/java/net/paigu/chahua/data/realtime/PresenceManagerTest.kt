package net.paigu.chahua.data.realtime

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import net.paigu.chahua.data.ChatStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `presence.watch` 的发布、并集范围与 requestId 校验。 */
@OptIn(ExperimentalCoroutinesApi::class)
class PresenceManagerTest {

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    private fun params(call: RecordedRpcCall): PresenceWatchParamsJson =
        json.decodeFromString(PresenceWatchParamsJson.serializer(), call.params.toString())

    private fun snapshotJson(requestId: Long?, users: String, groups: String = "[]"): String =
        """{"requestId": ${requestId ?: "null"}, "users": $users, "groups": $groups}"""

    @Test
    fun `watch publishes the union of consumer scopes`() = runTest {
        val store = ChatStore()
        val manager = PresenceManager(store, TestScope(testScheduler))
        val rpc = FakeRpcCaller()
        manager.onAuthenticated(rpc)
        advanceUntilIdle()

        manager.watch("header", PresenceScope(userIds = listOf(2, 3)))
        manager.watch("list", PresenceScope(userIds = listOf(3, 4), chatIds = listOf("7")))
        advanceUntilIdle()

        val last = params(rpc.lastCall("presence.watch"))
        assertEquals(listOf(2, 3, 4), last.userIds)
        assertEquals(listOf("7"), last.chatIds)
    }

    @Test
    fun `unwatching one consumer republishes the remaining scope`() = runTest {
        val store = ChatStore()
        val manager = PresenceManager(store, TestScope(testScheduler))
        val rpc = FakeRpcCaller()
        manager.onAuthenticated(rpc)
        manager.watch("a", PresenceScope(userIds = listOf(1)))
        manager.watch("b", PresenceScope(userIds = listOf(2)))
        advanceUntilIdle()

        manager.unwatch("a")
        advanceUntilIdle()

        assertEquals(listOf(2), params(rpc.lastCall("presence.watch")).userIds)
    }

    @Test
    fun `snapshot with a stale requestId is ignored`() = runTest {
        val store = ChatStore()
        val manager = PresenceManager(store, TestScope(testScheduler))
        val rpc = FakeRpcCaller()
        manager.onAuthenticated(rpc)
        manager.watch("a", PresenceScope(userIds = listOf(5)))
        advanceUntilIdle()
        val requestId = params(rpc.lastCall("presence.watch")).requestId

        val consumed = manager.onNotification(
            WsEventType.PRESENCE_SNAPSHOT,
            json.parseToJsonElement(snapshotJson(requestId + 10, """[{"uid": 5, "online": true}]""")),
        )
        assertTrue(consumed)
        assertNull(store.userPresence.value[5])

        manager.onNotification(
            WsEventType.PRESENCE_SNAPSHOT,
            json.parseToJsonElement(snapshotJson(requestId, """[{"uid": 5, "online": true}]""")),
        )
        assertEquals(true, store.userPresence.value[5]?.online)
    }

    @Test
    fun `snapshot drops users outside the watched scope`() = runTest {
        val store = ChatStore()
        val manager = PresenceManager(store, TestScope(testScheduler))
        val rpc = FakeRpcCaller()
        manager.onAuthenticated(rpc)
        manager.watch("a", PresenceScope(userIds = listOf(5)))
        advanceUntilIdle()
        val requestId = params(rpc.lastCall("presence.watch")).requestId

        manager.onNotification(
            WsEventType.PRESENCE_SNAPSHOT,
            json.parseToJsonElement(
                snapshotJson(
                    requestId,
                    """[{"uid": 5, "online": true}, {"uid": 99, "online": true}]""",
                    """[{"chatId": "8", "memberCount": 3, "onlineCount": 1}]""",
                ),
            ),
        )
        assertEquals(true, store.userPresence.value[5]?.online)
        assertNull(store.userPresence.value[99])
        assertNull(store.groupPresence.value["8"])
    }

    @Test
    fun `unwatching everything clears the local snapshots`() = runTest {
        val store = ChatStore()
        val manager = PresenceManager(store, TestScope(testScheduler))
        val rpc = FakeRpcCaller()
        manager.onAuthenticated(rpc)
        manager.watch("a", PresenceScope(userIds = listOf(5)))
        advanceUntilIdle()
        val requestId = params(rpc.lastCall("presence.watch")).requestId
        manager.onNotification(
            WsEventType.PRESENCE_SNAPSHOT,
            json.parseToJsonElement(snapshotJson(requestId, """[{"uid": 5, "online": true}]""")),
        )
        assertEquals(true, store.userPresence.value[5]?.online)

        manager.unwatch("a")
        advanceUntilIdle()
        assertNull(store.userPresence.value[5])
        assertEquals(emptyList<Int>(), params(rpc.lastCall("presence.watch")).userIds)
    }

    @Test
    fun `failed watch is retried with backoff`() = runTest {
        val store = ChatStore()
        val manager = PresenceManager(store, TestScope(testScheduler))
        val rpc = FakeRpcCaller()
        manager.onAuthenticated(rpc)
        advanceUntilIdle()
        val before = rpc.callsOf("presence.watch").size

        // 只让第一次调用失败：随后的退避重试必须成功，测试才不会被无限重试拖住。
        var failures = 1
        rpc.suspendHook = {
            if (failures > 0) {
                failures -= 1
                throw IllegalStateException("boom")
            }
        }
        manager.watch("a", PresenceScope(userIds = listOf(1)))
        advanceUntilIdle()

        val calls = rpc.callsOf("presence.watch")
        assertTrue(calls.size >= before + 2)
        assertEquals(listOf(1), params(calls.last()).userIds)
    }
}

/** 测试用：`presence.watch` 参数的最小反序列化形状。 */
@kotlinx.serialization.Serializable
internal data class PresenceWatchParamsJson(
    val requestId: Long = 0,
    val userIds: List<Int> = emptyList(),
    val chatIds: List<String> = emptyList(),
)
