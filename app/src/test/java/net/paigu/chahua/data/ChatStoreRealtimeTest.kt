package net.paigu.chahua.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.paigu.chahua.data.models.ChatDto
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.data.models.MessagePreviewDto
import net.paigu.chahua.data.models.ThreadDto
import net.paigu.chahua.data.models.UserDto
import net.paigu.chahua.data.realtime.ConversationState
import net.paigu.chahua.data.realtime.ConversationStatesPayload
import net.paigu.chahua.data.realtime.ConversationUnreadPayload
import net.paigu.chahua.data.realtime.ConversationUnreadSummary
import net.paigu.chahua.data.realtime.MainUnread
import net.paigu.chahua.data.realtime.MainUnreadChat
import net.paigu.chahua.data.realtime.RealtimeEvent
import net.paigu.chahua.data.realtime.RealtimeEvents
import net.paigu.chahua.data.realtime.WsEventType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ChatStore] 对实时事件的落库行为测试。
 *
 * 事件 JSON 使用后端真实 wire 形状（camelCase、Snowflake ID 字符串），
 * 先经 [RealtimeEvents.decode] 再交给 [ChatStore.onRealtimeEvent]，
 * 从而同时覆盖“解码 → 存储”这条真实链路。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatStoreRealtimeTest {

    private val json = ApiJson.instance
    private val store = ChatStore()

    private fun decode(type: String, payload: String): RealtimeEvent =
        RealtimeEvents.decode(type, json.parseToJsonElement(payload))

    private fun dispatch(type: String, payload: String) {
        store.onRealtimeEvent(decode(type, payload))
    }

    // ---- 设置类事件 ----

    @Test
    fun chatAndNotificationSettingsEventsWriteSnapshots() {
        dispatch(
            WsEventType.CHAT_SETTINGS_CHANGED,
            """{"showMembershipMessages": false, "showUnreadMessageCount": true}""",
        )
        assertEquals(false, store.chatSettings.value?.showMembershipMessages)
        assertEquals(true, store.chatSettings.value?.showUnreadMessageCount)

        dispatch(
            WsEventType.NOTIFICATION_SETTINGS_CHANGED,
            """{"muteGroupChatsByDefault": true, "muteDirectChatsByDefault": false}""",
        )
        assertEquals(true, store.notificationSettings.value?.muteGroupChatsByDefault)
        assertEquals(false, store.notificationSettings.value?.muteDirectChatsByDefault)
    }

    @Test
    fun chatNotificationSettingChangedWritesMapAndChatRow() {
        store.setChats(listOf(ChatDto(id = "7", mutedUntil = null)))

        dispatch(
            WsEventType.CHAT_NOTIFICATION_SETTING_CHANGED,
            """
            {"chatId": "7", "kind": "dm", "archived": false,
             "mutedUntil": "2026-02-01T00:00:00Z", "muteOverride": true, "isMuted": true}
            """.trimIndent(),
        )

        val payload = store.chatNotificationSettings.value.getValue("7")
        assertEquals("dm", payload.kind)
        assertEquals("2026-02-01T00:00:00Z", payload.mutedUntil)
        assertEquals(true, payload.muteOverride)
        assertTrue(payload.isMuted)
        // 会话列表行同步免打扰时间。
        assertEquals("2026-02-01T00:00:00Z", store.chats.value.single().mutedUntil)
    }

    @Test
    fun speakingModeAndStickerOrderEventsWriteSnapshots() {
        dispatch(
            WsEventType.GROUP_SPEAKING_MODE_CHANGED,
            """{"chatId": "7", "speakingMode": "readOnly"}""",
        )
        assertEquals("readOnly", store.groupSpeakingModes.value.getValue("7").speakingMode)

        dispatch(
            WsEventType.MEMBER_SPEAKING_MODE_CHANGED,
            """
            {"chatId": "7", "uid": 2, "role": "admin", "speakingMode": "threadsOnly",
             "groupSpeakingMode": "repliesOnly", "effectiveSpeakingMode": "repliesOnly"}
            """.trimIndent(),
        )
        val member = store.memberSpeakingModes.value.getValue("7:2")
        assertEquals("repliesOnly", member.effectiveSpeakingMode)

        dispatch(
            WsEventType.STICKER_PACK_ORDER_UPDATED,
            """{"order": [{"stickerPackId": "p2", "lastUsedOn": 20}, {"stickerPackId": "p1", "lastUsedOn": 10}]}""",
        )
        assertEquals(listOf("p2", "p1"), store.stickerPackOrder.value.map { it.stickerPackId })
        assertEquals(20L, store.stickerPackOrder.value.first().lastUsedOn)
    }

    // ---- 已读回执 ----

    @Test
    fun readReceiptPrivacyChangeClearsRenderedReceipt() {
        store.setReadReceipt("7", "m5")

        // privacyChanged=false / 缺省：只做缓存失效，不清空已渲染的回执。
        dispatch(
            WsEventType.READ_RECEIPT_CHANGED,
            """{"chatId": "7", "privacyChanged": false, "readerUid": 5}""",
        )
        assertEquals("m5", store.readReceipts.value["7"])

        // privacyChanged=true：清除已渲染回执，等待重新拉取。
        dispatch(
            WsEventType.READ_RECEIPT_CHANGED,
            """{"chatId": "7", "privacyChanged": true, "readerUid": 5}""",
        )
        assertTrue(store.readReceipts.value.containsKey("7"))
        assertNull(store.readReceipts.value["7"])
    }

    // ---- 好友 / 话题 / 通知事件 ----

    @Test
    fun friendRequestReceivedSignalsRefresh() = runTest {
        val signals = mutableListOf<Unit>()
        backgroundScope.launch { store.friendRequestSignal.collect { signals.add(it) } }
        runCurrent()

        dispatch(WsEventType.FRIEND_REQUEST_RECEIVED, """{"fromUid": 9}""")
        runCurrent()

        assertEquals(1, signals.size)
    }

    @Test
    fun threadMembershipChangedRemovesUnsubscribedAndArchivedThreads() {
        store.setThreads(
            listOf(
                ThreadDto(chatId = "7", chatName = "g", threadRootMessage = preview("42")),
                ThreadDto(chatId = "7", chatName = "g", threadRootMessage = preview("43")),
            ),
        )

        // 旧服务端省略 status：不改变本地话题列表。
        dispatch(
            WsEventType.THREAD_MEMBERSHIP_CHANGED,
            """{"threadRootId": "42", "chatId": "7"}""",
        )
        assertEquals(2, store.threads.value.size)

        // subscribed=false → 移除该话题行。
        dispatch(
            WsEventType.THREAD_MEMBERSHIP_CHANGED,
            """{"threadRootId": "42", "chatId": "7", "status": {"subscribed": false, "archived": false}}""",
        )
        assertEquals(listOf("43"), store.threads.value.map { it.threadRootMessage?.id })

        // subscribed=true 且未归档 → 保留。
        dispatch(
            WsEventType.THREAD_MEMBERSHIP_CHANGED,
            """{"threadRootId": "43", "chatId": "7", "status": {"subscribed": true, "archived": false}}""",
        )
        assertEquals(1, store.threads.value.size)

        // 归档也视为从活跃话题列表移除。
        dispatch(
            WsEventType.THREAD_MEMBERSHIP_CHANGED,
            """{"threadRootId": "43", "chatId": "7", "status": {"subscribed": true, "archived": true}}""",
        )
        assertTrue(store.threads.value.isEmpty())
    }

    // ---- 消息写入的本地计数 ----

    @Test
    fun syncPathReplayDoesNotBumpThreadReplyCountButLegacyPathDoes() {
        store.setThreads(
            listOf(
                ThreadDto(
                    chatId = "chat-1",
                    chatName = "g",
                    threadRootMessage = MessagePreviewDto(id = "root-1"),
                    replyCount = 5,
                    unreadCount = 2,
                ),
            ),
        )
        val reply = MessageDto(
            id = "r1",
            message = "reply",
            chatId = "chat-1",
            replyRootId = "root-1",
            sender = UserDto(uid = 2, name = "bob"),
            createdAt = "2026-01-01T00:00:00Z",
        )

        // 增量同步 replay：bumpUnread=false 时默认 bumpThreadCount=false，不改写服务端权威 replyCount。
        store.onNewMessage(reply, bumpUnread = false)
        var thread = store.threads.value.single()
        assertEquals(5L, thread.replyCount)
        assertEquals(2L, thread.unreadCount)

        // legacy 实时事件：默认 bumpUnread=true → 回复数 / 未读仍本地 +1。
        store.onNewMessage(reply.copy(id = "r2"))
        thread = store.threads.value.single()
        assertEquals(6L, thread.replyCount)
        assertEquals(3L, thread.unreadCount)

        // 显式覆盖：需要时同步路径也可以只 bump 回复数。
        store.onNewMessage(reply.copy(id = "r3"), bumpUnread = false, bumpThreadCount = true)
        assertEquals(7L, store.threads.value.single().replyCount)
    }

    @Test
    fun onChatArchiveStateAppliesArchivedFlagAndMutedUntil() {
        store.setChats(listOf(ChatDto(id = "7", archived = false, mutedUntil = "old")))
        store.onChatArchiveState("7", archived = true, mutedUntil = "2026-02-01T00:00:00Z")

        val chat = store.chats.value.single()
        assertTrue(chat.archived)
        assertEquals("2026-02-01T00:00:00Z", chat.mutedUntil)
    }

    @Test
    fun notificationEventsGoToDedicatedChannelAndRealtimeStream() = runTest {
        val notifications = mutableListOf<RealtimeEvent.Notification>()
        val allEvents = mutableListOf<RealtimeEvent>()
        backgroundScope.launch { store.notificationEvents.collect { notifications.add(it) } }
        backgroundScope.launch { store.realtimeEvents.collect { allEvents.add(it) } }
        runCurrent()

        dispatch(
            WsEventType.NOTIFICATION,
            """
            {"notificationType": "mention", "chatId": "7", "messageId": "9",
             "threadRootId": "8", "actorUid": 3, "actorName": "bob"}
            """.trimIndent(),
        )
        runCurrent()

        assertEquals(1, notifications.size)
        val payload = notifications.single().payload
        assertEquals("mention", payload.notificationType)
        assertEquals("7", payload.chatId)
        assertEquals("8", payload.threadRootId)
        assertEquals(3, payload.actorUid)
        assertEquals(1, allEvents.size)
    }

    // ---- 未读汇总 ----

    @Test
    fun applyConversationUnreadFullReplacesAndPartialMerges() {
        store.applyConversationUnread(
            ConversationUnreadPayload(
                requestId = 1,
                full = true,
                summaries = listOf(summary("all", 3), summary("group", 1)),
                appBadgeCount = 7,
                mainUnread = MainUnread(
                    showUnreadMessageCount = true,
                    chats = listOf(MainUnreadChat(chatId = "7", unreadCount = 1)),
                ),
            ),
        )
        assertEquals(setOf("all", "group"), store.unreadSummaries.value.keys)
        assertEquals(3L, store.unreadSummaries.value.getValue("all").unreadMessageCount)
        assertEquals(7L, store.appBadgeCount.value)
        assertTrue(store.mainUnread.value?.showUnreadMessageCount ?: false)

        // partial：只替换列出的 key；未携带的 appBadgeCount / mainUnread 保留。
        store.applyConversationUnread(
            ConversationUnreadPayload(
                requestId = 1,
                full = false,
                summaries = listOf(summary("all", 4)),
            ),
        )
        assertEquals(2, store.unreadSummaries.value.size)
        assertEquals(4L, store.unreadSummaries.value.getValue("all").unreadMessageCount)
        assertEquals(1L, store.unreadSummaries.value.getValue("group").unreadMessageCount)
        assertEquals(7L, store.appBadgeCount.value)
        assertNotNull(store.mainUnread.value)

        // full：整体替换（包括空列表），未携带的 appBadge / mainUnread 视为未知。
        store.applyConversationUnread(
            ConversationUnreadPayload(requestId = 2, full = true, summaries = emptyList()),
        )
        assertTrue(store.unreadSummaries.value.isEmpty())
        assertNull(store.appBadgeCount.value)
        assertNull(store.mainUnread.value)
    }

    // ---- 会话绝对状态 ----

    @Test
    fun applyConversationStatesUpdatesChatAndThreadRows() {
        store.setChats(
            listOf(
                ChatDto(
                    id = "7",
                    unreadCount = 5,
                    unreadMentions = 3,
                    unreadReactions = 2,
                    lastReadMessageId = "old",
                ),
            ),
        )
        store.setThreads(
            listOf(
                ThreadDto(
                    chatId = "7",
                    chatName = "g",
                    threadRootMessage = preview("42"),
                    unreadCount = 1,
                    unreadMentions = 1,
                    unreadReactions = 1,
                ),
            ),
        )

        store.applyConversationStates(
            ConversationStatesPayload(
                requestId = 1,
                full = true,
                states = listOf(
                    ConversationState(
                        chatId = "7",
                        accessible = true,
                        lastReadMessageId = "m9",
                        unreadCount = 2,
                        unreadMentions = 1,
                        unreadReactions = 4,
                    ),
                    ConversationState(
                        chatId = "7",
                        threadId = "42",
                        accessible = true,
                        unreadCount = 4,
                        unreadMentions = 2,
                        unreadReactions = 5,
                    ),
                ),
            ),
        )

        assertEquals(setOf("7:", "7:42"), store.conversationStates.value.keys)
        val chat = store.chats.value.single()
        assertEquals(2L, chat.unreadCount)
        assertEquals(1L, chat.unreadMentions)
        assertEquals(4L, chat.unreadReactions)
        assertEquals("m9", chat.lastReadMessageId)
        val thread = store.threads.value.single()
        assertEquals(4L, thread.unreadCount)
        assertEquals(2L, thread.unreadMentions)
        assertEquals(5L, thread.unreadReactions)

        // accessible=false：不采用服务端计数（可能已被收回访问权）。
        store.applyConversationStates(
            ConversationStatesPayload(
                requestId = 2,
                full = false,
                states = listOf(
                    ConversationState(
                        chatId = "7",
                        accessible = false,
                        unreadCount = 99,
                        unreadMentions = 9,
                        unreadReactions = 9,
                    ),
                ),
            ),
        )
        assertEquals(2L, store.chats.value.single().unreadCount)
        assertEquals(1L, store.chats.value.single().unreadMentions)
        assertEquals(4L, store.chats.value.single().unreadReactions)

        // full 再次发布：整体替换显式监视状态，旧 key 不残留。
        store.applyConversationStates(
            ConversationStatesPayload(
                requestId = 3,
                full = true,
                states = listOf(
                    ConversationState(
                        chatId = "7",
                        threadId = "42",
                        accessible = true,
                        unreadCount = 6,
                        unreadMentions = 0,
                        unreadReactions = 1,
                    ),
                ),
            ),
        )
        assertFalse(store.conversationStates.value.containsKey("7:"))
        val updated = store.threads.value.single()
        assertEquals(6L, updated.unreadCount)
        assertEquals(0L, updated.unreadMentions)
        assertEquals(1L, updated.unreadReactions)
        // 主时间线不在本页发布里：保留原值不被误清。
        assertEquals(1L, store.chats.value.single().unreadMentions)
        assertEquals(4L, store.chats.value.single().unreadReactions)
    }

    // ---- 会话失效 / 清空 ----

    @Test
    fun sessionInvalidatedFlagAndClearResetsState() {
        store.setSessionInvalidated("revoked")
        assertEquals("revoked", store.sessionInvalidated.value)

        store.setChats(listOf(ChatDto(id = "7")))
        store.onRealtimeEvent(decode(WsEventType.CHAT_SETTINGS_CHANGED, """{"showMembershipMessages": true, "showUnreadMessageCount": false}"""))
        assertNotNull(store.chatSettings.value)

        store.clear()
        assertNull(store.sessionInvalidated.value)
        assertTrue(store.chats.value.isEmpty())
        assertNull(store.chatSettings.value)
        assertNull(store.notificationSettings.value)
    }

    // ---- 新消息字段：解码后仍保留并进入 store 事件流 ----

    @Test
    fun messageEventKeepsNewProtocolFieldsAndReachesStore() = runTest {
        val received = mutableListOf<RealtimeEvent>()
        backgroundScope.launch { store.realtimeEvents.collect { received.add(it) } }
        runCurrent()

        val event = decode(
            WsEventType.MESSAGE,
            """
            {
              "id": "10",
              "message": "forwarded body",
              "messageType": "forwarded",
              "clientGeneratedId": "cg-10",
              "sender": {"uid": 7, "name": "alice"},
              "chatId": "42",
              "createdAt": "2026-01-01T00:00:00Z",
              "systemKind": "message_pinned",
              "metadata": {
                "linkPreviews": [{
                  "url": "https://example.com/article",
                  "status": "ready",
                  "title": "Example"
                }]
              },
              "forwardedFrom": {
                "sender": {"uid": 8, "name": "bob"},
                "originalChatId": "100",
                "originalMessageId": "200"
              }
            }
            """.trimIndent(),
        )
        store.onRealtimeEvent(event)
        runCurrent()

        val direct = (event as RealtimeEvent.Message).payload
        assertEquals("message_pinned", direct.systemKind)
        assertEquals("ready", direct.metadata?.linkPreviews?.single()?.status)
        assertEquals("bob", direct.forwardedFrom?.sender?.name)
        assertEquals("100", direct.forwardedFrom?.originalChatId)

        // store 广播出去的事件里 payload 字段完整保留。
        val stored = received.single()
        assertTrue(stored is RealtimeEvent.Message)
        val payload: MessageDto = (stored as RealtimeEvent.Message).payload
        assertEquals("message_pinned", payload.systemKind)
        assertEquals("bob", payload.forwardedFrom?.sender?.name)
        assertEquals("ready", payload.metadata?.linkPreviews?.single()?.status)
    }

    // ---- 测试数据 ----

    private fun preview(id: String) =
        net.paigu.chahua.data.models.MessagePreviewDto(id = id)

    private fun summary(key: String, unreadMessages: Long) = ConversationUnreadSummary(
        key = key,
        unreadMessageCount = unreadMessages,
        unreadUnmutedMessageCount = unreadMessages,
        unreadConversationCount = 1,
        unreadUnmutedConversationCount = 1,
        unreadAttentionCount = 0,
        unreadUnmutedAttentionCount = 0,
    )
}
