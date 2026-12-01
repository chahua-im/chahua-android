package net.paigu.chahua.data.realtime

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.paigu.chahua.data.ApiJson
import net.paigu.chahua.data.ChatStore
import net.paigu.chahua.data.models.ChatDto
import net.paigu.chahua.data.models.ListMessagesResponse
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.data.models.UserDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [MessageSyncManager] 的协议行为测试。
 *
 * 用 [FakeRpcCaller] 截获 `messageSync.resume` / `messageSync.page` 控制调用，
 * 用 [FakeCursorStore] 提供持久化游标，测试通知则按后端 `events.messageSync*`
 * 的 wire 形状直接喂给 `onNotification`。时间推进全部走 `runTest` 虚拟调度器。
 *
 * 覆盖的协议不变量：
 * - resume 分片 128 条、`last` 标记、`priorityChatId` 只在最后一片；
 * - batch 的 `from` 必须等于已安装游标，先应用 changes 再安装 `to`；
 * - page 结果的 `at` / `chatId` 必须与已安装游标一致；
 * - 账号切换时旧账号游标不得复用。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MessageSyncManagerTest {

    private val json = ApiJson.instance

    // ---- 协商 / resume ----

    @Test
    fun authenticatedWithNegotiationResumesAndBecomesResumed() = runTest {
        val store = ChatStore()
        val caller = FakeRpcCaller()
        val manager = MessageSyncManager(FakeCursorStore(), store, backgroundScope)

        manager.onAuthenticated(uid = 1, caller = caller, negotiated = true)
        runCurrent()

        assertTrue(manager.isSupported)
        assertTrue(manager.isResumed)
        val resumes = caller.callsOf("messageSync.resume")
        assertEquals(1, resumes.size)
        val params = decodeResume(resumes.single())
        assertTrue(params.last)
        assertTrue(params.chats.isEmpty())
        assertNull(params.priorityChatId)
        assertFalse(manager.isCovered("chat-1"))
    }

    /**
     * 回归测试（Major-2）：resume 的网络调用期间不得持有 mutex。
     *
     * 服务端会在 resume 调用返回前先把该批 chat 的 Reset/Batch/Ready 事件发完；如果客户端
     * 在整段网络调用期间持锁，通知消费者会被饿死（大批量会话时撑爆通知队列）。这里把
     * resume 挂起在 FakeRpcCaller 里，断言挂起期间 Reset 通知仍能被应用（cursor 更新 +
     * 事件发出），放行后 resume 才完成。
     */
    @Test
    fun resumeSuspendedOnNetworkCallStillConsumesNotifications() = runTest {
        val cursorStore = FakeCursorStore(mapOf(1 to linkedMapOf("chat-1" to "c0")))
        val caller = FakeRpcCaller()
        val resumeGate = CompletableDeferred<Unit>()
        caller.suspendHook = { call ->
            if (call.method == "messageSync.resume") resumeGate.await()
        }
        val manager = MessageSyncManager(cursorStore, ChatStore(), backgroundScope)
        manager.onAuthenticated(1, caller, true)
        runCurrent()

        // resume 已发出并挂起在 gate 上。
        assertEquals(1, caller.callsOf("messageSync.resume").size)
        assertFalse(manager.isResumed)

        val events = mutableListOf<MessageSyncEvent>()
        backgroundScope.launch { manager.events.collect { events.add(it) } }
        runCurrent()

        // resume 仍挂起：通知必须能立刻处理（旧实现会在 mutex 上阻塞到 resume 返回）。
        val handled = withTimeout(1_000) {
            manager.onNotification(
                WsEventType.MESSAGE_SYNC_RESET,
                json.encodeToJsonElement(
                    MessageSyncReset.serializer(),
                    MessageSyncReset(chatId = "chat-1", cursor = "c9", reason = "noBaseline"),
                ),
            )
        }
        runCurrent()

        assertTrue(handled)
        assertEquals("c9", manager.cursorFor("chat-1"))
        val reset = events.filterIsInstance<MessageSyncEvent.Reset>().single()
        assertEquals("c9", reset.reset.cursor)
        // 通知已生效时 resume 仍未完成。
        assertFalse(manager.isResumed)

        // 放行网络调用后 resume 才提交最终状态。
        resumeGate.complete(Unit)
        runCurrent()
        assertTrue(manager.isResumed)
    }

    @Test
    fun resumeChunksTwoHundredCursorsInto128Then72AndPriorityOnlyOnLast() = runTest {
        val cursors = LinkedHashMap<String, String>()
        repeat(200) { index ->
            val suffix = index.toString().padStart(3, '0')
            cursors["chat-$suffix"] = "cur-$suffix"
        }
        val cursorStore = FakeCursorStore(mapOf(1 to cursors))
        val caller = FakeRpcCaller()
        val manager = MessageSyncManager(cursorStore, ChatStore(), backgroundScope)
        manager.setPriorityChat("chat-042")

        manager.onAuthenticated(uid = 1, caller = caller, negotiated = true)
        runCurrent()

        val resumes = caller.callsOf("messageSync.resume")
        assertEquals(2, resumes.size)
        val first = decodeResume(resumes[0])
        val second = decodeResume(resumes[1])

        // 分片大小与 last 标记：128 + 72，最后一片 last=true。
        assertEquals(128, first.chats.size)
        assertFalse(first.last)
        assertNull(first.priorityChatId)
        assertEquals(72, second.chats.size)
        assertTrue(second.last)
        assertEquals("chat-042", second.priorityChatId)

        // 实现用 ConcurrentHashMap 保存游标（Major-2 修复后网络调用不再持锁），
        // 清单顺序不保证插入顺序；这里断言两份分片恰好覆盖全部 200 个游标且无重复。
        val combined = first.chats + second.chats
        assertEquals(200, combined.size)
        assertEquals(200, combined.map { it.chatId }.toSet().size)
        val expected = LinkedHashMap<String, String>().apply {
            repeat(200) { index ->
                val suffix = index.toString().padStart(3, '0')
                put("chat-$suffix", "cur-$suffix")
            }
        }
        assertEquals(expected, combined.associate { it.chatId to it.cursor })

        // Snowflake ID / 游标在 JSON 里必须是字符串。
        val rawChats = resumes[0].params!!.jsonObject.getValue("chats").jsonArray
        assertTrue(rawChats.first().jsonObject.getValue("chatId").jsonPrimitive.isString)
        assertTrue(rawChats.first().jsonObject.getValue("cursor").jsonPrimitive.isString)
    }

    @Test
    fun negotiatedFalseDoesNotResumeAndDisablesPage() = runTest {
        val caller = FakeRpcCaller()
        val manager = MessageSyncManager(FakeCursorStore(), ChatStore(), backgroundScope)

        manager.onAuthenticated(uid = 1, caller = caller, negotiated = false)
        runCurrent()

        assertFalse(manager.isSupported)
        assertFalse(manager.isResumed)
        assertTrue(caller.callsOf("messageSync.resume").isEmpty())
        assertTrue(caller.callsOf("messageSync.page").isEmpty())
        assertNull(manager.page("chat-1"))
    }

    // ---- batch 应用 ----

    @Test
    fun batchAppliesUpsertInstallsNewCursorAndPersistsOnDisconnect() = runTest {
        val store = ChatStore()
        val cursorStore = FakeCursorStore(mapOf(1 to linkedMapOf("chat-1" to "c0")))
        val caller = FakeRpcCaller()
        val manager = MessageSyncManager(cursorStore, store, backgroundScope)
        manager.onAuthenticated(1, caller, true)
        runCurrent()

        assertTrue(
            manager.onNotification(
                WsEventType.MESSAGE_SYNC_BATCH,
                encodeBatch("chat-1", from = "c0", to = "c1", changes = listOf(upsert(message("m1")))),
            ),
        )

        assertEquals("c1", manager.cursorFor("chat-1"))
        assertTrue(manager.isCovered("chat-1"))
        assertTrue(manager.canNotify("chat-1"))
        assertEquals(listOf("m1"), store.messages.value["chat-1"].orEmpty().map { it.id })

        manager.onDisconnected()
        assertEquals("c1", cursorStore.savedSnapshots[1]?.get("chat-1"))
    }

    @Test
    fun batchUpsertWithAppearedFalseUpdatesExistingMessage() = runTest {
        val store = ChatStore()
        store.setMessages("chat-1", null, listOf(message("m1", text = "old")))
        val cursorStore = FakeCursorStore(mapOf(1 to linkedMapOf("chat-1" to "c0")))
        val caller = FakeRpcCaller()
        val manager = MessageSyncManager(cursorStore, store, backgroundScope)
        manager.onAuthenticated(1, caller, true)
        runCurrent()

        manager.onNotification(
            WsEventType.MESSAGE_SYNC_BATCH,
            encodeBatch(
                "chat-1",
                from = "c0",
                to = "c1",
                changes = listOf(upsert(message("m1", text = "edited", edited = true), appeared = false)),
            ),
        )

        val timeline = store.messages.value["chat-1"].orEmpty()
        assertEquals(1, timeline.size)
        assertEquals("edited", timeline.single().message)
        assertTrue(timeline.single().isEdited)
        assertEquals("c1", manager.cursorFor("chat-1"))
    }

    @Test
    fun batchDeleteRemovesMessageFromTimeline() = runTest {
        val store = ChatStore()
        store.setMessages("chat-1", null, listOf(message("m1"), message("m2")))
        val cursorStore = FakeCursorStore(mapOf(1 to linkedMapOf("chat-1" to "c0")))
        val caller = FakeRpcCaller()
        val manager = MessageSyncManager(cursorStore, store, backgroundScope)
        manager.onAuthenticated(1, caller, true)
        runCurrent()

        manager.onNotification(
            WsEventType.MESSAGE_SYNC_BATCH,
            encodeBatch("chat-1", from = "c0", to = "c1", changes = listOf(delete("m1"))),
        )

        assertEquals(listOf("m2"), store.messages.value["chat-1"].orEmpty().map { it.id })
        assertEquals("c1", manager.cursorFor("chat-1"))
    }

    @Test
    fun batchFromMismatchRequestsReconnectAndDoesNotApply() = runTest {
        val store = ChatStore()
        val cursorStore = FakeCursorStore(mapOf(1 to linkedMapOf("chat-1" to "c0")))
        var reconnects = 0
        val manager = MessageSyncManager(cursorStore, store, backgroundScope)
        manager.onConnectionRequired = { reconnects++ }
        manager.onAuthenticated(1, FakeRpcCaller(), true)
        runCurrent()

        assertTrue(
            manager.onNotification(
                WsEventType.MESSAGE_SYNC_BATCH,
                encodeBatch("chat-1", from = "wrong", to = "c1", changes = listOf(upsert(message("m1")))),
            ),
        )
        runCurrent()

        assertEquals(1, reconnects)
        assertEquals("c0", manager.cursorFor("chat-1"))
        assertTrue(store.messages.value["chat-1"].isNullOrEmpty())
        assertFalse(manager.isCovered("chat-1"))
    }

    // ---- reset / revoked / ready ----

    @Test
    fun resetInstallsNewCursorAndEmitsResetEvent() = runTest {
        val store = ChatStore()
        val cursorStore = FakeCursorStore(mapOf(1 to linkedMapOf("chat-1" to "c0")))
        val caller = FakeRpcCaller()
        val manager = MessageSyncManager(cursorStore, store, backgroundScope)
        val events = mutableListOf<MessageSyncEvent>()
        manager.onAuthenticated(1, caller, true)
        runCurrent()
        backgroundScope.launch { manager.events.collect { events.add(it) } }
        runCurrent()

        assertTrue(
            manager.onNotification(
                WsEventType.MESSAGE_SYNC_RESET,
                json.encodeToJsonElement(
                    MessageSyncReset.serializer(),
                    MessageSyncReset(chatId = "chat-1", cursor = "c9", reason = "visibilityChanged"),
                ),
            ),
        )
        runCurrent()

        assertEquals("c9", manager.cursorFor("chat-1"))
        assertFalse(manager.isCovered("chat-1"))
        assertTrue(manager.canNotify("chat-1"))
        val reset = events.filterIsInstance<MessageSyncEvent.Reset>().single()
        assertEquals("c9", reset.reset.cursor)
        assertEquals("visibilityChanged", reset.reset.reason)
        assertTrue(reset.reset.requiresWindowReload)
        assertTrue(reset.reset.requiresPurge)
    }

    @Test
    fun revokedDropsChatDataAndEmitsRevokedEvent() = runTest {
        val store = ChatStore()
        store.setChats(listOf(ChatDto(id = "chat-1")))
        store.setMessages("chat-1", null, listOf(message("m1")))
        val cursorStore = FakeCursorStore(mapOf(1 to linkedMapOf("chat-1" to "c0")))
        val caller = FakeRpcCaller()
        val manager = MessageSyncManager(cursorStore, store, backgroundScope)
        val events = mutableListOf<MessageSyncEvent>()
        manager.onAuthenticated(1, caller, true)
        runCurrent()
        backgroundScope.launch { manager.events.collect { events.add(it) } }
        runCurrent()

        assertTrue(
            manager.onNotification(
                WsEventType.MESSAGE_SYNC_REVOKED,
                json.encodeToJsonElement(
                    MessageSyncRevoked.serializer(),
                    MessageSyncRevoked(chatId = "chat-1"),
                ),
            ),
        )
        runCurrent()

        assertTrue(store.chats.value.isEmpty())
        assertTrue(store.messages.value["chat-1"].isNullOrEmpty())
        assertNull(manager.cursorFor("chat-1"))
        assertFalse(manager.isCovered("chat-1"))
        val revoked = events.filterIsInstance<MessageSyncEvent.Revoked>().single()
        assertEquals("chat-1", revoked.revoked.chatId)
    }

    @Test
    fun readyWithMatchingCursorMarksChatCovered() = runTest {
        val cursorStore = FakeCursorStore(mapOf(1 to linkedMapOf("chat-1" to "c0")))
        val manager = MessageSyncManager(cursorStore, ChatStore(), backgroundScope)
        manager.onAuthenticated(1, FakeRpcCaller(), true)
        runCurrent()

        manager.onNotification(
            WsEventType.MESSAGE_SYNC_READY,
            json.encodeToJsonElement(
                MessageSyncReady.serializer(),
                MessageSyncReady(chatId = "chat-1", cursor = "c0"),
            ),
        )

        assertTrue(manager.isCovered("chat-1"))
        assertTrue(manager.canNotify("chat-1"))
    }

    @Test
    fun readyWithMismatchedCursorRequestsReconnect() = runTest {
        val cursorStore = FakeCursorStore(mapOf(1 to linkedMapOf("chat-1" to "c0")))
        var reconnects = 0
        val manager = MessageSyncManager(cursorStore, ChatStore(), backgroundScope)
        manager.onConnectionRequired = { reconnects++ }
        manager.onAuthenticated(1, FakeRpcCaller(), true)
        runCurrent()

        manager.onNotification(
            WsEventType.MESSAGE_SYNC_READY,
            json.encodeToJsonElement(
                MessageSyncReady.serializer(),
                MessageSyncReady(chatId = "chat-1", cursor = "other"),
            ),
        )
        runCurrent()

        assertEquals(1, reconnects)
        assertFalse(manager.isCovered("chat-1"))
    }

    // ---- page 一致性快照 ----

    @Test
    fun pageReturnsSnapshotMatchingInstalledCursor() = runTest {
        val store = ChatStore()
        val cursorStore = FakeCursorStore(mapOf(1 to linkedMapOf("chat-1" to "c0")))
        val caller = FakeRpcCaller()
        val manager = MessageSyncManager(cursorStore, store, backgroundScope)
        manager.onAuthenticated(1, caller, true)
        runCurrent()

        var result: MessageSyncPageResult? = null
        var completed = false
        backgroundScope.launch {
            result = manager.page(chatId = "chat-1", max = 50)
            completed = true
        }
        runCurrent()

        val pageRequest = decodePageParams(caller.lastCall("messageSync.page"))
        assertEquals("chat-1", pageRequest.chatId)
        assertEquals(50, pageRequest.max)
        assertNull(pageRequest.threadId)
        assertTrue(pageRequest.requestId > 0)

        val page = ListMessagesResponse(messages = listOf(message("m9")))
        manager.onNotification(
            WsEventType.MESSAGE_SYNC_PAGE_RESULT,
            json.encodeToJsonElement(
                MessageSyncPageResult.serializer(),
                MessageSyncPageResult(
                    requestId = pageRequest.requestId,
                    chatId = "chat-1",
                    at = "c0",
                    page = page,
                ),
            ),
        )
        runCurrent()

        assertTrue(completed)
        assertNotNull(result)
        assertEquals("chat-1", result!!.chatId)
        assertEquals("c0", result!!.at)
        assertEquals(listOf("m9"), result!!.page!!.messages.map { it.id })
    }

    @Test
    fun pageRejectsNonEmptySnapshotWithMismatchedAtCursor() = runTest {
        val cursorStore = FakeCursorStore(mapOf(1 to linkedMapOf("chat-1" to "c0")))
        val caller = FakeRpcCaller()
        var reconnects = 0
        val manager = MessageSyncManager(cursorStore, ChatStore(), backgroundScope)
        manager.onConnectionRequired = { reconnects++ }
        manager.onAuthenticated(1, caller, true)
        runCurrent()

        var result: MessageSyncPageResult? = null
        var completed = false
        backgroundScope.launch {
            result = manager.page("chat-1")
            completed = true
        }
        runCurrent()
        val request = decodePageParams(caller.lastCall("messageSync.page"))
        // page 非空时 at 必须等于已安装游标（c0），"cX" 必须被拒绝。
        manager.onNotification(
            WsEventType.MESSAGE_SYNC_PAGE_RESULT,
            json.encodeToJsonElement(
                MessageSyncPageResult.serializer(),
                MessageSyncPageResult(
                    requestId = request.requestId,
                    chatId = "chat-1",
                    at = "cX",
                    page = ListMessagesResponse(messages = listOf(message("m9"))),
                ),
            ),
        )
        runCurrent()

        assertTrue(completed)
        assertNull(result)
        assertEquals(1, reconnects)
    }

    @Test
    fun pageRejectsNonEmptySnapshotWithoutAt() = runTest {
        val cursorStore = FakeCursorStore(mapOf(1 to linkedMapOf("chat-1" to "c0")))
        val caller = FakeRpcCaller()
        var reconnects = 0
        val manager = MessageSyncManager(cursorStore, ChatStore(), backgroundScope)
        manager.onConnectionRequired = { reconnects++ }
        manager.onAuthenticated(1, caller, true)
        runCurrent()

        var result: MessageSyncPageResult? = null
        var completed = false
        backgroundScope.launch {
            result = manager.page(chatId = "chat-1", max = 100)
            completed = true
        }
        runCurrent()
        val request = decodePageParams(caller.lastCall("messageSync.page"))
        // 对齐 PWA：page 非空时 at 必须非 null 且等于已安装游标；at=null 不再被当作合法。
        manager.onNotification(
            WsEventType.MESSAGE_SYNC_PAGE_RESULT,
            json.encodeToJsonElement(
                MessageSyncPageResult.serializer(),
                MessageSyncPageResult(
                    requestId = request.requestId,
                    chatId = "chat-1",
                    at = null,
                    page = ListMessagesResponse(messages = listOf(message("m9"))),
                ),
            ),
        )
        runCurrent()

        assertTrue(completed)
        assertNull(result)
        assertEquals(1, reconnects)
    }

    @Test
    fun pageNullResultIsLegalEmptySnapshotWithoutReconnect() = runTest {
        val cursorStore = FakeCursorStore(mapOf(1 to linkedMapOf("chat-1" to "c0")))
        val caller = FakeRpcCaller()
        var reconnects = 0
        val manager = MessageSyncManager(cursorStore, ChatStore(), backgroundScope)
        manager.onConnectionRequired = { reconnects++ }
        manager.onAuthenticated(1, caller, true)
        runCurrent()

        var result: MessageSyncPageResult? = null
        var completed = false
        backgroundScope.launch {
            result = manager.page(chatId = "chat-1", max = 100)
            completed = true
        }
        runCurrent()
        val request = decodePageParams(caller.lastCall("messageSync.page"))
        // 未附加 / 不可访问的会话返回 {at:null, page:null}：合法空结果，不是协议错位。
        manager.onNotification(
            WsEventType.MESSAGE_SYNC_PAGE_RESULT,
            json.encodeToJsonElement(
                MessageSyncPageResult.serializer(),
                MessageSyncPageResult(
                    requestId = request.requestId,
                    chatId = "chat-1",
                    at = null,
                    page = null,
                ),
            ),
        )
        runCurrent()

        assertTrue(completed)
        assertEquals(0, reconnects)
        // 管理器返回的是"空快照结果对象"（page/at 均为 null），调用方（ChatViewModel）用 `?.page` 回退 REST。
        assertNotNull(result)
        val empty = result!!
        assertEquals("chat-1", empty.chatId)
        assertEquals(request.requestId, empty.requestId)
        assertNull(empty.at)
        assertNull(empty.page)
    }

    @Test
    fun pageRejectsSnapshotForDifferentChat() = runTest {
        val cursorStore = FakeCursorStore(mapOf(1 to linkedMapOf("chat-1" to "c0")))
        val caller = FakeRpcCaller()
        var reconnects = 0
        val manager = MessageSyncManager(cursorStore, ChatStore(), backgroundScope)
        manager.onConnectionRequired = { reconnects++ }
        manager.onAuthenticated(1, caller, true)
        runCurrent()

        var result: MessageSyncPageResult? = null
        var completed = false
        backgroundScope.launch {
            result = manager.page("chat-1")
            completed = true
        }
        runCurrent()
        val request = decodePageParams(caller.lastCall("messageSync.page"))
        // 响应的 chatId 与请求不一致：该会话没有已安装游标，必须按游标错位处理。
        manager.onNotification(
            WsEventType.MESSAGE_SYNC_PAGE_RESULT,
            json.encodeToJsonElement(
                MessageSyncPageResult.serializer(),
                MessageSyncPageResult(requestId = request.requestId, chatId = "chat-2", at = "c0"),
            ),
        )
        runCurrent()

        assertTrue(completed)
        assertNull(result)
        assertEquals(1, reconnects)
    }

    /**
     * 回归测试：响应 chatId 与请求不一致、且 `at=null`（看起来像未附加会话）时，
     * 也必须按协议错位处理，不能把别的会话的快照当成本次 page 的结果。
     */
    @Test
    fun pageRejectsDifferentChatEvenWhenAtIsNullAndPageIsNonEmpty() = runTest {
        val store = ChatStore()
        val cursorStore = FakeCursorStore(mapOf(1 to linkedMapOf("chat-1" to "c0")))
        val caller = FakeRpcCaller()
        var reconnects = 0
        val manager = MessageSyncManager(cursorStore, store, backgroundScope)
        manager.onConnectionRequired = { reconnects++ }
        manager.onAuthenticated(1, caller, true)
        runCurrent()

        var result: MessageSyncPageResult? = null
        var completed = false
        backgroundScope.launch {
            result = manager.page(chatId = "chat-1", max = 100)
            completed = true
        }
        runCurrent()
        val request = decodePageParams(caller.lastCall("messageSync.page"))
        assertEquals("chat-1", request.chatId)

        // at=null 会让旧的“只校验 at 与已安装游标”逻辑放行错误会话；修复后必须拒绝。
        manager.onNotification(
            WsEventType.MESSAGE_SYNC_PAGE_RESULT,
            json.encodeToJsonElement(
                MessageSyncPageResult.serializer(),
                MessageSyncPageResult(
                    requestId = request.requestId,
                    chatId = "chat-2",
                    at = null,
                    page = ListMessagesResponse(messages = listOf(message("m9", chatId = "chat-2"))),
                ),
            ),
        )
        runCurrent()

        assertTrue(completed)
        assertNull(result)
        assertEquals(1, reconnects)
        // 被拒绝的快照不能进入 ChatStore（page 结果由调用方应用，管理器不得代写）。
        assertTrue(store.messages.value["chat-2"].isNullOrEmpty())
        assertTrue(store.messages.value.isEmpty())
        assertNull(manager.cursorFor("chat-2"))
    }

    // ---- 账号切换 ----

    @Test
    fun accountSwitchDoesNotReusePreviousAccountCursors() = runTest {
        val cursorStore = FakeCursorStore(
            mapOf(
                1 to linkedMapOf("chat-1" to "c1"),
                2 to linkedMapOf("chat-2" to "c2"),
            ),
        )
        val caller1 = FakeRpcCaller()
        val caller2 = FakeRpcCaller()
        val manager = MessageSyncManager(cursorStore, ChatStore(), backgroundScope)

        manager.onAuthenticated(uid = 1, caller = caller1, negotiated = true)
        runCurrent()
        assertEquals(
            listOf("chat-1"),
            decodeResume(caller1.lastCall("messageSync.resume")).chats.map { it.chatId },
        )

        manager.onDisconnected()
        manager.onAuthenticated(uid = 2, caller = caller2, negotiated = true)
        runCurrent()

        assertEquals(listOf(1, 2), cursorStore.loadedUids)
        val uid2Resume = decodeResume(caller2.lastCall("messageSync.resume"))
        assertEquals(listOf("chat-2"), uid2Resume.chats.map { it.chatId })
        assertEquals("c2", uid2Resume.chats.single().cursor)
        assertEquals("c2", manager.cursorFor("chat-2"))
        assertNull(manager.cursorFor("chat-1"))
    }

    // ---- 失败降级 ----

    @Test
    fun resumeNotEnabledOnServerDowngradesToRestWithoutReconnect() = runTest {
        // 老服务端 / 未启用消息同步的会话：-32602 + "not enabled"，应静默降级为旧事件 + REST。
        val caller = FakeRpcCaller()
        caller.error = RpcCallException(-32602, "message sync is not enabled for this session")
        var reconnects = 0
        val manager = MessageSyncManager(FakeCursorStore(), ChatStore(), backgroundScope)
        manager.onConnectionRequired = { reconnects++ }

        manager.onAuthenticated(1, caller, true)
        runCurrent()

        assertEquals(0, reconnects)
        assertFalse(manager.isSupported)
        assertFalse(manager.isResumed)
        assertNull(manager.page("chat-1"))
    }

    @Test
    fun resumeFailureRequestsReconnectAndPageUnavailable() = runTest {
        val caller = FakeRpcCaller()
        caller.error = RpcCallException(RpcProtocol.CODE_UNAVAILABLE, "service unavailable")
        var reconnects = 0
        val manager = MessageSyncManager(FakeCursorStore(), ChatStore(), backgroundScope)
        manager.onConnectionRequired = { reconnects++ }

        manager.onAuthenticated(1, caller, true)
        runCurrent()

        assertEquals(1, reconnects)
        // resume 失败不能被视为已就绪：page() 必须退回 REST。
        assertFalse(manager.isResumed)
        assertNull(manager.page("chat-1"))
    }

    // ---- 辅助 ----

    private fun decodeResume(call: RecordedRpcCall): MessageSyncResumeParams =
        json.decodeFromJsonElement(MessageSyncResumeParams.serializer(), call.params!!)

    private fun decodePageParams(call: RecordedRpcCall): MessageSyncPageParams =
        json.decodeFromJsonElement(MessageSyncPageParams.serializer(), call.params!!)

    private fun encodeBatch(
        chatId: String,
        from: String,
        to: String,
        changes: List<MessageSyncChange>,
    ): JsonElement = json.encodeToJsonElement(
        MessageSyncBatch.serializer(),
        MessageSyncBatch(chatId = chatId, from = from, to = to, changes = changes),
    )

    private fun message(
        id: String,
        chatId: String = "chat-1",
        text: String = "hello",
        edited: Boolean = false,
    ) = MessageDto(
        id = id,
        message = text,
        sender = UserDto(uid = 2, name = "bob"),
        chatId = chatId,
        createdAt = "2026-01-01T00:00:00Z",
        isEdited = edited,
    )

    private fun upsert(message: MessageDto, appeared: Boolean = true) = MessageSyncChange(
        kind = "upsert",
        appeared = appeared,
        message = message,
    )

    private fun delete(messageId: String) = MessageSyncChange(
        kind = "delete",
        messageId = messageId,
    )
}
