package net.paigu.chahua.data.realtime

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.paigu.chahua.data.ApiJson
import net.paigu.chahua.data.ChatStore
import net.paigu.chahua.data.models.ChatDto
import net.paigu.chahua.data.models.MessagePreviewDto
import net.paigu.chahua.data.models.ThreadDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ConversationWatchManager] 的订阅发布 / 未读快照合并 / 重试测试。
 *
 * 服务端语义参考后端 `dto/conversations.rs`：
 * - `watchUnread` 的 `full` 发布替换整份快照，partial 只替换列出的视图 key；
 * - 每次重新发布都会换新 `requestId`，旧 requestId 的事件必须忽略；
 * - `watchStates` 只对显式列出的会话返回绝对状态，客户端要按当前选定 key 过滤。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ConversationWatchManagerTest {

    private val json = ApiJson.instance

    // ---- watchUnread 发布 ----

    @Test
    fun authenticatedPublishesUnreadViewsAndRotatesRequestId() = runTest {
        val store = ChatStore()
        val caller = FakeRpcCaller()
        val manager = ConversationWatchManager(store, backgroundScope)
        manager.setUnreadViews(
            listOf(
                ConversationView("all", ConversationSelector(categories = listOf(ConversationCategory.GROUP))),
                ConversationView("friends", ConversationSelector(categories = listOf(ConversationCategory.DM))),
            ),
            includeAppBadge = true,
        )

        manager.onAuthenticated(caller)
        runCurrent()

        val firstCalls = caller.callsOf("conversations.watchUnread")
        assertEquals(1, firstCalls.size)
        val first = decodeWatchUnread(firstCalls.single())
        assertEquals(1L, first.requestId)
        assertTrue(first.appBadge)
        assertEquals(listOf("all", "friends"), first.views.map { it.key })
        assertEquals(
            listOf(ConversationCategory.GROUP),
            first.views.first().selector.categories,
        )

        // 视图变化 → 重新发布，requestId 必须换新。
        manager.setUnreadViews(
            listOf(ConversationView("threads", ConversationSelector(categories = listOf(ConversationCategory.GROUP_THREAD)))),
            includeAppBadge = false,
        )
        runCurrent()

        val allCalls = caller.callsOf("conversations.watchUnread")
        assertEquals(2, allCalls.size)
        val second = decodeWatchUnread(allCalls[1])
        assertEquals(2L, second.requestId)
        assertFalse(second.appBadge)
        assertEquals(listOf("threads"), second.views.map { it.key })
    }

    // ---- conversationUnread 合并语义 ----

    @Test
    fun conversationUnreadRequiresMatchingRequestIdAndFullBeforePartial() = runTest {
        val store = ChatStore()
        val caller = FakeRpcCaller()
        val manager = ConversationWatchManager(store, backgroundScope)
        manager.setUnreadViews(
            listOf(ConversationView("all", ConversationSelector(categories = listOf(ConversationCategory.GROUP)))),
        )
        manager.onAuthenticated(caller)
        runCurrent()
        val requestId = decodeWatchUnread(caller.lastCall("conversations.watchUnread")).requestId

        // requestId 不匹配：忽略。
        manager.onNotification(
            WsEventType.CONVERSATION_UNREAD,
            encodeUnread(
                ConversationUnreadPayload(
                    requestId = requestId + 100,
                    full = true,
                    summaries = listOf(summary("all", 1)),
                ),
            ),
        )
        assertTrue(store.unreadSummaries.value.isEmpty())

        // 未收到 full 之前的 partial：忽略（否则合并到未知快照上）。
        manager.onNotification(
            WsEventType.CONVERSATION_UNREAD,
            encodeUnread(
                ConversationUnreadPayload(
                    requestId = requestId,
                    full = false,
                    summaries = listOf(summary("all", 2)),
                ),
            ),
        )
        assertTrue(store.unreadSummaries.value.isEmpty())

        // full：整体替换，并写入 appBadgeCount / mainUnread。
        manager.onNotification(
            WsEventType.CONVERSATION_UNREAD,
            encodeUnread(
                ConversationUnreadPayload(
                    requestId = requestId,
                    full = true,
                    summaries = listOf(summary("all", 3), summary("group", 1)),
                    appBadgeCount = 7,
                    mainUnread = MainUnread(
                        showUnreadMessageCount = false,
                        chats = listOf(MainUnreadChat(chatId = "7", unreadCount = 1)),
                    ),
                ),
            ),
        )
        assertEquals(setOf("all", "group"), store.unreadSummaries.value.keys)
        assertEquals(3L, store.unreadSummaries.value.getValue("all").unreadMessageCount)
        assertEquals(7L, store.appBadgeCount.value)
        assertFalse(store.mainUnread.value!!.showUnreadMessageCount)

        // partial：按视图 key 合并，未列出的 key 与 appBadge 保留。
        manager.onNotification(
            WsEventType.CONVERSATION_UNREAD,
            encodeUnread(
                ConversationUnreadPayload(
                    requestId = requestId,
                    full = false,
                    summaries = listOf(summary("all", 5)),
                ),
            ),
        )
        assertEquals(2, store.unreadSummaries.value.size)
        assertEquals(5L, store.unreadSummaries.value.getValue("all").unreadMessageCount)
        assertEquals(1L, store.unreadSummaries.value.getValue("group").unreadMessageCount)
        assertEquals(7L, store.appBadgeCount.value)
    }

    @Test
    fun conversationUnreadErrorRetriesAfterOneSecondWithNewRequestId() = runTest {
        val store = ChatStore()
        val caller = FakeRpcCaller()
        val manager = ConversationWatchManager(store, backgroundScope)
        manager.setUnreadViews(
            listOf(ConversationView("all", ConversationSelector(categories = listOf(ConversationCategory.GROUP)))),
        )
        manager.onAuthenticated(caller)
        runCurrent()
        val first = decodeWatchUnread(caller.lastCall("conversations.watchUnread"))

        manager.onNotification(
            WsEventType.CONVERSATION_UNREAD_ERROR,
            json.encodeToJsonElement(
                ConversationUnreadErrorPayload.serializer(),
                ConversationUnreadErrorPayload(requestId = first.requestId),
            ),
        )

        // 退避 1s 之前不应重试。
        advanceTimeBy(999)
        runCurrent()
        assertEquals(1, caller.callsOf("conversations.watchUnread").size)

        advanceTimeBy(2)
        runCurrent()
        val calls = caller.callsOf("conversations.watchUnread")
        assertEquals(2, calls.size)
        assertEquals(first.requestId + 1, decodeWatchUnread(calls[1]).requestId)
    }

    // ---- watchStates 范围并集 ----

    @Test
    fun watchStateScopesMergesOwnersDeduplicatesSortsAndShrinks() = runTest {
        val store = ChatStore()
        val caller = FakeRpcCaller()
        val manager = ConversationWatchManager(store, backgroundScope)
        manager.onAuthenticated(caller)
        runCurrent()
        // 认证时按空范围发布（空列表即取消订阅）。
        assertEquals(
            emptyList<ConversationRef>(),
            decodeWatchStates(caller.lastCall("conversations.watchStates")).conversations,
        )

        val pageOwner = Any()
        val chatOwner = Any()
        manager.watchStateScopes(
            pageOwner,
            listOf(ConversationRef(chatId = "chat-2"), ConversationRef(chatId = "chat-1")),
        )
        runCurrent()
        val ownerACall = caller.lastCall("conversations.watchStates")
        assertEquals(listOf("chat-1:", "chat-2:"), decodeWatchStates(ownerACall).conversations.map { it.key })

        // 第二个 owner 引入 chat-3，并与第一个 owner 的 chat-2 去重；结果按 key 排序。
        manager.watchStateScopes(
            chatOwner,
            listOf(ConversationRef(chatId = "chat-2"), ConversationRef(chatId = "chat-3")),
        )
        runCurrent()
        val mergedCall = caller.lastCall("conversations.watchStates")
        assertEquals(
            listOf("chat-1:", "chat-2:", "chat-3:"),
            decodeWatchStates(mergedCall).conversations.map { it.key },
        )
        assertEquals(3, decodeWatchStates(mergedCall).conversations.size)

        // 释放一个 owner：范围缩小并触发新 requestId。
        val requestIdBeforeUnwatch = decodeWatchStates(mergedCall).requestId
        manager.unwatchStateScopes(chatOwner)
        runCurrent()
        val shrunkCall = caller.lastCall("conversations.watchStates")
        assertEquals(listOf("chat-1:", "chat-2:"), decodeWatchStates(shrunkCall).conversations.map { it.key })
        assertEquals(requestIdBeforeUnwatch + 1, decodeWatchStates(shrunkCall).requestId)

        // 释放最后一个 owner：发送空 conversations 取消订阅。
        manager.unwatchStateScopes(pageOwner)
        runCurrent()
        val cancelledCall = caller.lastCall("conversations.watchStates")
        assertEquals(emptyList<ConversationRef>(), decodeWatchStates(cancelledCall).conversations)
        assertEquals(requestIdBeforeUnwatch + 2, decodeWatchStates(cancelledCall).requestId)

        // 释放未登记的 owner 不应重复发布。
        val callsBeforeUnknownUnwatch = caller.callsOf("conversations.watchStates").size
        manager.unwatchStateScopes(Any())
        runCurrent()
        assertEquals(callsBeforeUnknownUnwatch, caller.callsOf("conversations.watchStates").size)
    }

    // ---- conversationStates ----

    @Test
    fun conversationStatesFiltersSelectedKeysWritesRowsAndRetriesOnError() = runTest {
        val store = ChatStore()
        store.setChats(listOf(ChatDto(id = "7", unreadCount = 5, lastReadMessageId = "old")))
        store.setThreads(
            listOf(
                ThreadDto(
                    chatId = "7",
                    chatName = "g",
                    threadRootMessage = MessagePreviewDto(id = "42"),
                    unreadCount = 1,
                ),
            ),
        )
        val caller = FakeRpcCaller()
        val manager = ConversationWatchManager(store, backgroundScope)
        val owner = Any()
        manager.watchStateScopes(
            owner,
            listOf(ConversationRef(chatId = "7"), ConversationRef(chatId = "7", threadId = "42")),
        )
        manager.onAuthenticated(caller)
        runCurrent()

        val params = decodeWatchStates(caller.lastCall("conversations.watchStates"))
        assertEquals(listOf("7:", "7:42"), params.conversations.map { it.key })
        val requestId = params.requestId

        // requestId 不匹配：忽略。
        manager.onNotification(
            WsEventType.CONVERSATION_STATES,
            encodeStates(
                ConversationStatesPayload(
                    requestId = requestId + 100,
                    full = true,
                    states = listOf(state(chatId = "7", unreadCount = 9)),
                ),
            ),
        )
        assertTrue(store.conversationStates.value.isEmpty())

        // 未收到 full 前的 partial：忽略。
        manager.onNotification(
            WsEventType.CONVERSATION_STATES,
            encodeStates(
                ConversationStatesPayload(
                    requestId = requestId,
                    full = false,
                    states = listOf(state(chatId = "7", unreadCount = 1)),
                ),
            ),
        )
        assertTrue(store.conversationStates.value.isEmpty())

        // full：只接受当前选定的 key，忽略未订阅会话。
        manager.onNotification(
            WsEventType.CONVERSATION_STATES,
            encodeStates(
                ConversationStatesPayload(
                    requestId = requestId,
                    full = true,
                    states = listOf(
                        ConversationState(
                            chatId = "7",
                            accessible = true,
                            lastReadMessageId = "m9",
                            unreadCount = 2,
                        ),
                        ConversationState(
                            chatId = "7",
                            threadId = "42",
                            accessible = true,
                            unreadCount = 4,
                        ),
                        state(chatId = "8", unreadCount = 99),
                    ),
                ),
            ),
        )

        assertEquals(setOf("7:", "7:42"), store.conversationStates.value.keys)
        val chat = store.chats.value.single()
        assertEquals(2L, chat.unreadCount)
        assertEquals("m9", chat.lastReadMessageId)
        assertEquals(4L, store.threads.value.single().unreadCount)

        // 错误帧 → 1s 后用新 requestId 重试。
        manager.onNotification(
            WsEventType.CONVERSATION_STATES_ERROR,
            json.encodeToJsonElement(
                ConversationStatesErrorPayload.serializer(),
                ConversationStatesErrorPayload(requestId = requestId),
            ),
        )
        val callsBeforeRetry = caller.callsOf("conversations.watchStates").size
        advanceTimeBy(1_000)
        runCurrent()

        val callsAfterRetry = caller.callsOf("conversations.watchStates")
        assertEquals(callsBeforeRetry + 1, callsAfterRetry.size)
        assertEquals(requestId + 1, decodeWatchStates(callsAfterRetry.last()).requestId)
    }

    // ---- 辅助 ----

    private fun decodeWatchUnread(call: RecordedRpcCall): ConversationsWatchUnreadParams =
        json.decodeFromJsonElement(ConversationsWatchUnreadParams.serializer(), call.params!!)

    private fun decodeWatchStates(call: RecordedRpcCall): ConversationsWatchStatesParams =
        json.decodeFromJsonElement(ConversationsWatchStatesParams.serializer(), call.params!!)

    private fun encodeUnread(payload: ConversationUnreadPayload) =
        json.encodeToJsonElement(ConversationUnreadPayload.serializer(), payload)

    private fun encodeStates(payload: ConversationStatesPayload) =
        json.encodeToJsonElement(ConversationStatesPayload.serializer(), payload)

    private fun summary(key: String, unreadMessages: Long) = ConversationUnreadSummary(
        key = key,
        unreadMessageCount = unreadMessages,
        unreadUnmutedMessageCount = unreadMessages,
        unreadConversationCount = 1,
        unreadUnmutedConversationCount = 1,
        unreadAttentionCount = 0,
        unreadUnmutedAttentionCount = 0,
    )

    private fun state(
        chatId: String,
        threadId: String? = null,
        unreadCount: Long = 0,
    ) = ConversationState(
        chatId = chatId,
        threadId = threadId,
        accessible = true,
        unreadCount = unreadCount,
    )
}
