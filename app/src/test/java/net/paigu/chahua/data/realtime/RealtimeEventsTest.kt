package net.paigu.chahua.data.realtime

import net.paigu.chahua.data.ApiJson
import net.paigu.chahua.data.models.MessagePlaceholder
import net.paigu.chahua.data.models.placeholderKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 服务端事件解码测试。
 *
 * 事件清单与 wire 形状来自后端 `dto/ws.rs::server_ws_messages!` 及对应 DTO
 * （`dto/messages.rs`、`dto/link_previews.rs`、`dto/groups.rs`、`dto/users.rs`、
 * `dto/speaking.rs`、`dto/threads.rs`、`dto/message_sync.rs`、`dto/conversations.rs`）。
 */
class RealtimeEventsTest {

    private fun decode(type: String, payload: String): RealtimeEvent =
        RealtimeEvents.decode(type, ApiJson.instance.parseToJsonElement(payload))

    @Test
    fun messageEventCarriesProtocolFields() {
        val event = decode(
            WsEventType.MESSAGE,
            """
            {
              "systemKind": "message_pinned",
              "systemLinks": {"uid": 9, "messageId": "123"},
              "forwardedFrom": {
                "sender": {"uid": 8, "name": "bob", "gender": 1},
                "originalChatId": "100",
                "originalMessageId": "200"
              },
              "id": "10",
              "message": "forwarded body",
              "metadata": {
                "linkPreviews": [{
                  "url": "https://example.com/article",
                  "status": "ready",
                  "title": "Example",
                  "image": {"url": "https://example.com/og.png", "width": 640, "height": 480}
                }]
              },
              "messageType": "forwarded",
              "clientGeneratedId": "cg-10",
              "sender": {"uid": 7, "name": "alice", "gender": 2},
              "chatId": "42",
              "createdAt": "2026-01-01T00:00:00Z",
              "isEdited": false,
              "isDeleted": false,
              "hasAttachments": true,
              "replyToMessage": null,
              "attachments": [],
              "reactions": [],
              "mentions": [],
              "forwardedBundleId": "555",
              "forwardedPreview": {
                "total": 1,
                "containsForwardedMessages": false,
                "messages": [{
                  "originalMessageId": "200",
                  "originalChatId": "100",
                  "messageType": "text",
                  "sender": {"uid": 7, "name": "alice"},
                  "originalCreatedAt": "2025-12-31T00:00:00Z",
                  "attachments": [{"kind": "image"}]
                }]
              },
              "futureServerField": {"ignored": true}
            }
            """.trimIndent(),
        )

        assertTrue(event is RealtimeEvent.Message)
        val message = (event as RealtimeEvent.Message).payload
        assertEquals("10", message.id)
        assertEquals("message_pinned", message.systemKind)
        assertEquals(9, message.systemLinks?.uid)
        assertEquals("123", message.systemLinks?.messageId)
        assertEquals("bob", message.forwardedFrom?.sender?.name)
        assertEquals("100", message.forwardedFrom?.originalChatId)
        assertEquals("ready", message.metadata?.linkPreviews?.firstOrNull()?.status)
        assertEquals(640, message.metadata?.linkPreviews?.firstOrNull()?.image?.width)
        assertEquals("555", message.forwardedBundleId)
        assertEquals(1, message.forwardedPreview?.total)
        assertEquals(
            "image",
            message.forwardedPreview?.messages?.firstOrNull()?.attachments?.firstOrNull()?.kind,
        )
        assertNull(message.placeholderKind)
    }

    @Test
    fun placeholderMessageEventExposesReasonCode() {
        val pendingAudio = decode(
            WsEventType.MESSAGE,
            """
            {"id": "1", "chatId": "2", "sender": {"uid": 3}, "messageType": "placeholder",
             "message": "pendingAudio"}
            """.trimIndent(),
        )
        assertEquals(
            MessagePlaceholder.PENDING_AUDIO,
            (pendingAudio as RealtimeEvent.Message).payload.placeholderKind,
        )

        val nestedForward = decode(
            WsEventType.MESSAGE,
            """
            {"id": "1", "chatId": "2", "sender": {"uid": 3}, "messageType": "placeholder",
             "message": "nestedForward"}
            """.trimIndent(),
        )
        assertEquals(
            MessagePlaceholder.NESTED_FORWARD,
            (nestedForward as RealtimeEvent.Message).payload.placeholderKind,
        )

        // 普通文本即使内容相同也不是占位消息。
        val text = decode(
            WsEventType.MESSAGE,
            """{"id": "1", "chatId": "2", "sender": {"uid": 3}, "message": "pendingAudio"}""",
        )
        assertNull((text as RealtimeEvent.Message).payload.placeholderKind)
    }

    @Test
    fun pinEventsCarryThreadScopeAndPinObject() {
        val fullPin = """
            {
              "chatId": "7",
              "pinId": "21",
              "messageId": "22",
              "threadRootId": "8",
              "pin": {
                "id": "21",
                "chatId": "7",
                "threadRootId": "8",
                "message": {
                  "id": "22",
                  "chatId": "7",
                  "sender": {"uid": 7, "name": "alice"},
                  "message": "pinned",
                  "messageType": "text",
                  "systemKind": "message_pinned"
                },
                "pinnedBy": 7,
                "pinnedAt": "2026-01-01T00:00:00Z",
                "expiresAt": null
              }
            }
        """.trimIndent()

        val added = decode(WsEventType.PIN_ADDED, fullPin)
        assertTrue(added is RealtimeEvent.PinAdded)
        val addedPayload = (added as RealtimeEvent.PinAdded).payload
        assertEquals("21", addedPayload.pinId)
        assertEquals("22", addedPayload.messageId)
        assertEquals("8", addedPayload.threadRootId)
        assertEquals(7, addedPayload.pin?.pinnedBy)
        assertEquals("message_pinned", addedPayload.pin?.message?.systemKind)

        // 话题置顶与聊天级置顶是不同事件类型，不能合并处理。
        val threadAdded = decode(WsEventType.THREAD_PIN_ADDED, fullPin)
        assertTrue(threadAdded is RealtimeEvent.ThreadPinAdded)
        assertEquals("8", (threadAdded as RealtimeEvent.ThreadPinAdded).payload.threadRootId)

        val removed = decode(
            WsEventType.PIN_REMOVED,
            """{"chatId": "7", "pinId": "21", "messageId": "22"}""",
        )
        assertTrue(removed is RealtimeEvent.PinRemoved)
        val removedPayload = (removed as RealtimeEvent.PinRemoved).payload
        assertNull(removedPayload.pin)
        assertNull(removedPayload.threadRootId)

        val threadRemoved = decode(
            WsEventType.THREAD_PIN_REMOVED,
            """{"chatId": "7", "pinId": "21", "messageId": "22", "threadRootId": "8"}""",
        )
        assertTrue(threadRemoved is RealtimeEvent.ThreadPinRemoved)
    }

    @Test
    fun readReceiptChangedCarriesInvalidationOnly() {
        val minimal = decode(
            WsEventType.READ_RECEIPT_CHANGED,
            """{"chatId": "9223372036854775807"}""",
        )
        assertTrue(minimal is RealtimeEvent.ReadReceiptChanged)
        val minimalPayload = (minimal as RealtimeEvent.ReadReceiptChanged).payload
        assertEquals("9223372036854775807", minimalPayload.chatId)
        assertNull(minimalPayload.privacyChanged)
        assertNull(minimalPayload.readerUid)
        assertNull(minimalPayload.threadRootId)

        val privacy = decode(
            WsEventType.READ_RECEIPT_CHANGED,
            """{"chatId": "7", "privacyChanged": true, "readerUid": 5, "threadRootId": "8"}""",
        )
        val privacyPayload = (privacy as RealtimeEvent.ReadReceiptChanged).payload
        assertEquals(true, privacyPayload.privacyChanged)
        assertEquals(5, privacyPayload.readerUid)
        assertEquals("8", privacyPayload.threadRootId)
    }

    @Test
    fun chatSettingsChangedCarriesBothPreferences() {
        val event = decode(
            WsEventType.CHAT_SETTINGS_CHANGED,
            """{"showMembershipMessages": false, "showUnreadMessageCount": true}""",
        )
        assertTrue(event is RealtimeEvent.ChatSettingsChanged)
        val payload = (event as RealtimeEvent.ChatSettingsChanged).payload
        assertFalse(payload.showMembershipMessages)
        assertTrue(payload.showUnreadMessageCount)
    }

    @Test
    fun notificationSettingsChangedCarriesDefaults() {
        val event = decode(
            WsEventType.NOTIFICATION_SETTINGS_CHANGED,
            """{"muteGroupChatsByDefault": true, "muteDirectChatsByDefault": false}""",
        )
        assertTrue(event is RealtimeEvent.NotificationSettingsChanged)
        val payload = (event as RealtimeEvent.NotificationSettingsChanged).payload
        assertTrue(payload.muteGroupChatsByDefault)
        assertFalse(payload.muteDirectChatsByDefault)
    }

    @Test
    fun chatNotificationSettingChangedCarriesAbsoluteSetting() {
        val event = decode(
            WsEventType.CHAT_NOTIFICATION_SETTING_CHANGED,
            """
            {"chatId": "7", "kind": "dm", "archived": false,
             "mutedUntil": "2026-02-01T00:00:00Z", "muteOverride": true, "isMuted": true}
            """.trimIndent(),
        )
        assertTrue(event is RealtimeEvent.ChatNotificationSettingChanged)
        val payload = (event as RealtimeEvent.ChatNotificationSettingChanged).payload
        assertEquals("7", payload.chatId)
        assertEquals("dm", payload.kind)
        assertEquals("2026-02-01T00:00:00Z", payload.mutedUntil)
        assertEquals(true, payload.muteOverride)
        assertTrue(payload.isMuted)

        val cleared = decode(
            WsEventType.NOTIFICATION_EXCEPTIONS_CLEARED,
            """{"kind": "group", "chatIds": ["7", "8"]}""",
        )
        assertTrue(cleared is RealtimeEvent.NotificationExceptionsCleared)
        val clearedPayload = (cleared as RealtimeEvent.NotificationExceptionsCleared).payload
        assertEquals("group", clearedPayload.kind)
        assertEquals(listOf("7", "8"), clearedPayload.chatIds)
    }

    @Test
    fun speakingModeEventsCarryEffectiveModes() {
        val group = decode(
            WsEventType.GROUP_SPEAKING_MODE_CHANGED,
            """{"chatId": "7", "speakingMode": "readOnly"}""",
        )
        assertTrue(group is RealtimeEvent.GroupSpeakingModeChanged)
        assertEquals(
            "readOnly",
            (group as RealtimeEvent.GroupSpeakingModeChanged).payload.speakingMode,
        )

        val member = decode(
            WsEventType.MEMBER_SPEAKING_MODE_CHANGED,
            """
            {"chatId": "7", "uid": 2, "role": "admin", "speakingMode": "threadsOnly",
             "groupSpeakingMode": "repliesOnly", "effectiveSpeakingMode": "repliesOnly"}
            """.trimIndent(),
        )
        assertTrue(member is RealtimeEvent.MemberSpeakingModeChanged)
        val memberPayload = (member as RealtimeEvent.MemberSpeakingModeChanged).payload
        assertEquals(2, memberPayload.uid)
        assertEquals("admin", memberPayload.role)
        assertEquals("threadsOnly", memberPayload.speakingMode)
        assertEquals("repliesOnly", memberPayload.groupSpeakingMode)
        assertEquals("repliesOnly", memberPayload.effectiveSpeakingMode)
    }

    @Test
    fun friendEventsDecode() {
        val received = decode(WsEventType.FRIEND_REQUEST_RECEIVED, """{"fromUid": 9}""")
        assertTrue(received is RealtimeEvent.FriendRequestReceived)
        assertEquals(9, (received as RealtimeEvent.FriendRequestReceived).payload.fromUid)

        val resolved = decode(
            WsEventType.FRIEND_REQUEST_RESOLVED,
            """{"requestId": "31", "status": "accepted", "byUid": 9}""",
        )
        assertTrue(resolved is RealtimeEvent.FriendRequestResolved)
        val resolvedPayload = (resolved as RealtimeEvent.FriendRequestResolved).payload
        assertEquals("31", resolvedPayload.requestId)
        assertEquals("accepted", resolvedPayload.status)
        assertEquals(9, resolvedPayload.byUid)

        val removed = decode(WsEventType.FRIENDSHIP_REMOVED, """{"actorUid": 9}""")
        assertTrue(removed is RealtimeEvent.FriendshipRemoved)
        assertEquals(9, (removed as RealtimeEvent.FriendshipRemoved).payload.actorUid)
    }

    @Test
    fun threadMembershipChangedCarriesAbsoluteStatus() {
        val event = decode(
            WsEventType.THREAD_MEMBERSHIP_CHANGED,
            """
            {"threadRootId": "42", "chatId": "7",
             "status": {"subscribed": true, "archived": false}}
            """.trimIndent(),
        )
        assertTrue(event is RealtimeEvent.ThreadMembershipChanged)
        val payload = (event as RealtimeEvent.ThreadMembershipChanged).payload
        assertEquals("42", payload.threadRootId)
        assertEquals("7", payload.chatId)
        assertEquals(true, payload.status?.subscribed)
        assertEquals(false, payload.status?.archived)

        // 旧服务端省略 status：事件仍可解码，客户端应自行刷新话题状态。
        val legacy = decode(
            WsEventType.THREAD_MEMBERSHIP_CHANGED,
            """{"threadRootId": "42", "chatId": "7"}""",
        )
        assertTrue(legacy is RealtimeEvent.ThreadMembershipChanged)
        assertNull((legacy as RealtimeEvent.ThreadMembershipChanged).payload.status)
    }

    @Test
    fun presenceEventsDecode() {
        val update = decode(WsEventType.PRESENCE_UPDATE, """{"activeConnections": 3}""")
        assertTrue(update is RealtimeEvent.PresenceUpdate)
        assertEquals(3, (update as RealtimeEvent.PresenceUpdate).payload.activeConnections)

        val snapshot = decode(
            WsEventType.PRESENCE_SNAPSHOT,
            """
            {
              "requestId": 12,
              "users": [{
                "uid": 2,
                "online": true,
                "away": false,
                "lastSeenAt": "2026-01-01T00:00:00Z",
                "lastSeenBucket": "recently"
              }],
              "groups": [{"chatId": "9223372036854775807", "memberCount": 5, "onlineCount": 2}]
            }
            """.trimIndent(),
        )
        assertTrue(snapshot is RealtimeEvent.PresenceSnapshot)
        val payload = (snapshot as RealtimeEvent.PresenceSnapshot).payload
        assertEquals(12L, payload.requestId)
        assertEquals(1, payload.users.size)
        assertEquals(2, payload.users.first().uid)
        assertTrue(payload.users.first().online)
        assertEquals("recently", payload.users.first().lastSeenBucket)
        assertEquals("9223372036854775807", payload.groups.first().chatId)
        assertEquals(5, payload.groups.first().memberCount)
        assertEquals(2, payload.groups.first().onlineCount)
    }

    @Test
    fun conversationUnreadDecodesAbsoluteSnapshot() {
        val event = decode(
            WsEventType.CONVERSATION_UNREAD,
            """
            {
              "requestId": 1,
              "full": true,
              "summaries": [{
                "key": "tabs",
                "unreadMessageCount": 3,
                "unreadUnmutedMessageCount": 2,
                "unreadConversationCount": 1,
                "unreadUnmutedConversationCount": 1,
                "unreadAttentionCount": 0,
                "unreadUnmutedAttentionCount": 0
              }],
              "appBadgeCount": 2,
              "mainUnread": {
                "showUnreadMessageCount": true,
                "chats": [{"chatId": "7", "unreadCount": 1}]
              }
            }
            """.trimIndent(),
        )
        assertTrue(event is RealtimeEvent.ConversationUnread)
        val payload = (event as RealtimeEvent.ConversationUnread).payload
        assertEquals(1L, payload.requestId)
        assertTrue(payload.full)
        assertEquals(3L, payload.summaries.first().unreadMessageCount)
        assertEquals("tabs", payload.summaries.first().key)
        assertEquals(2L, payload.appBadgeCount)
        assertTrue(payload.mainUnread?.showUnreadMessageCount ?: false)
        assertEquals("7", payload.mainUnread?.chats?.firstOrNull()?.chatId)

        val error = decode(WsEventType.CONVERSATION_UNREAD_ERROR, """{"requestId": 1}""")
        assertTrue(error is RealtimeEvent.ConversationUnreadError)
        assertEquals(1L, (error as RealtimeEvent.ConversationUnreadError).payload.requestId)
    }

    @Test
    fun conversationStatesDecodeAndFilterErrors() {
        val event = decode(
            WsEventType.CONVERSATION_STATES,
            """
            {
              "requestId": 2,
              "full": true,
              "states": [{
                "chatId": "7", "threadId": "8", "accessible": true,
                "lastReadMessageId": "9", "unreadCount": 1, "unreadMentions": 0, "unreadReactions": 0
              }]
            }
            """.trimIndent(),
        )
        assertTrue(event is RealtimeEvent.ConversationStates)
        val payload = (event as RealtimeEvent.ConversationStates).payload
        assertEquals(2L, payload.requestId)
        val state = payload.states.first()
        assertEquals("7", state.chatId)
        assertEquals("8", state.threadId)
        assertTrue(state.accessible)
        assertEquals("9", state.lastReadMessageId)

        val error = decode(WsEventType.CONVERSATION_STATES_ERROR, """{"requestId": 2}""")
        assertTrue(error is RealtimeEvent.ConversationStatesError)
        assertEquals(2L, (error as RealtimeEvent.ConversationStatesError).payload.requestId)
    }

    @Test
    fun messageSyncEventsDecode() {
        val hello = decode(WsEventType.MESSAGE_SYNC_HELLO, """{"version": 1}""")
        assertTrue(hello is RealtimeEvent.MessageSyncHello)
        assertEquals(1, (hello as RealtimeEvent.MessageSyncHello).payload.version)

        val batch = decode(
            WsEventType.MESSAGE_SYNC_BATCH,
            """
            {
              "chatId": "9223372036854775807", "from": "cursor_a", "to": "cursor_b",
              "changes": [
                {"kind": "upsert", "appeared": true,
                 "message": {"id": "10", "chatId": "42", "sender": {"uid": 7}, "messageType": "text"}},
                {"kind": "delete", "messageId": "9", "threadRootId": null}
              ]
            }
            """.trimIndent(),
        )
        assertTrue(batch is RealtimeEvent.MessageSyncBatch)
        val batchPayload = (batch as RealtimeEvent.MessageSyncBatch).payload
        assertEquals("cursor_a", batchPayload.from)
        assertEquals("cursor_b", batchPayload.to)
        assertEquals(2, batchPayload.changes.size)
        assertTrue(batchPayload.changes[0].isUpsert)
        assertTrue(batchPayload.changes[0].appeared)
        assertEquals("10", batchPayload.changes[0].message?.id)
        assertTrue(batchPayload.changes[1].isDelete)
        assertNull(batchPayload.changes[1].threadRootId)

        val ready = decode(
            WsEventType.MESSAGE_SYNC_READY,
            """{"chatId": "42", "cursor": "cursor_b"}""",
        )
        assertTrue(ready is RealtimeEvent.MessageSyncReady)
        assertEquals("cursor_b", (ready as RealtimeEvent.MessageSyncReady).payload.cursor)

        val reset = decode(
            WsEventType.MESSAGE_SYNC_RESET,
            """{"chatId": "42", "cursor": "cursor_a", "reason": "invalidCursor"}""",
        )
        assertTrue(reset is RealtimeEvent.MessageSyncReset)
        assertTrue((reset as RealtimeEvent.MessageSyncReset).payload.requiresWindowReload)

        val revoked = decode(WsEventType.MESSAGE_SYNC_REVOKED, """{"chatId": "42"}""")
        assertTrue(revoked is RealtimeEvent.MessageSyncRevoked)
        assertEquals("42", (revoked as RealtimeEvent.MessageSyncRevoked).payload.chatId)

        val page = decode(
            WsEventType.MESSAGE_SYNC_PAGE_RESULT,
            """{"requestId": 4, "chatId": "42", "at": "cursor_a", "page": {"messages": []}}""",
        )
        assertTrue(page is RealtimeEvent.MessageSyncPageResult)
        val pagePayload = (page as RealtimeEvent.MessageSyncPageResult).payload
        assertEquals(4L, pagePayload.requestId)
        assertEquals(0, pagePayload.page?.messages?.size)

        val resumed = decode(WsEventType.MESSAGE_SYNC_RESUMED, "{}")
        assertTrue(resumed is RealtimeEvent.MessageSyncResumed)
    }

    @Test
    fun legacyMessageLifecycleEventsDecode() {
        val messageJson =
            """{"id": "10", "chatId": "42", "sender": {"uid": 7}, "messageType": "text", "message": "hi"}"""

        val updated = decode(WsEventType.MESSAGE_UPDATED, messageJson)
        assertTrue(updated is RealtimeEvent.MessageUpdated)
        assertEquals("10", (updated as RealtimeEvent.MessageUpdated).payload.id)

        val deleted = decode(WsEventType.MESSAGE_DELETED, messageJson)
        assertTrue(deleted is RealtimeEvent.MessageDeleted)
        assertEquals("42", (deleted as RealtimeEvent.MessageDeleted).payload.chatId)

        val bulk = decode(
            WsEventType.MESSAGES_BULK_DELETED,
            """{"complete": true, "threadRootIds": ["8"], "chatId": "42", "messageIds": ["10", "11"]}""",
        )
        assertTrue(bulk is RealtimeEvent.MessagesBulkDeleted)
        val bulkPayload = (bulk as RealtimeEvent.MessagesBulkDeleted).payload
        assertEquals(listOf("10", "11"), bulkPayload.messageIds)
        assertEquals(true, bulkPayload.complete)
        assertEquals(listOf("8"), bulkPayload.threadRootIds)

        val reaction = decode(
            WsEventType.REACTION_UPDATED,
            """
            {"messageId": "10", "chatId": "42",
             "reactions": [{"emoji": "👍", "count": 2, "reactedByMe": true}]}
            """.trimIndent(),
        )
        assertTrue(reaction is RealtimeEvent.ReactionUpdated)
        val reactionPayload = (reaction as RealtimeEvent.ReactionUpdated).payload
        assertEquals("👍", reactionPayload.reactions.first().emoji)
        assertEquals(true, reactionPayload.reactions.first().reactedByMe)

        val threadUpdate = decode(
            WsEventType.THREAD_UPDATE,
            """
            {"threadRootId": "8", "chatId": "42",
             "lastReplyAt": "2026-01-01T00:00:00Z", "replyCount": 3}
            """.trimIndent(),
        )
        assertTrue(threadUpdate is RealtimeEvent.ThreadUpdate)
        assertEquals(3L, (threadUpdate as RealtimeEvent.ThreadUpdate).payload.replyCount)

        val archive = decode(
            WsEventType.CHAT_ARCHIVE_STATE_CHANGED,
            """{"chatId": "42", "archived": true, "mutedUntil": null}""",
        )
        assertTrue(archive is RealtimeEvent.ChatArchiveStateChanged)
        assertEquals(true, (archive as RealtimeEvent.ChatArchiveStateChanged).payload.archived)
    }

    @Test
    fun chatMembershipEventsDecode() {
        val membership = decode(WsEventType.CHAT_MEMBERSHIP_CHANGED, """{"chatId": "42"}""")
        assertTrue(membership is RealtimeEvent.ChatMembershipChanged)
        assertEquals("42", (membership as RealtimeEvent.ChatMembershipChanged).payload.chatId)

        val policy = decode(
            WsEventType.MEMBERSHIP_MESSAGE_POLICY_CHANGED,
            """{"chatId": "42"}""",
        )
        assertTrue(policy is RealtimeEvent.MembershipMessagePolicyChanged)
        assertEquals(
            "42",
            (policy as RealtimeEvent.MembershipMessagePolicyChanged).payload.chatId,
        )
    }

    @Test
    fun notificationEventCarriesDirectedTarget() {
        val event = decode(
            WsEventType.NOTIFICATION,
            """
            {"notificationType": "mention", "chatId": "7", "messageId": "22",
             "threadRootId": "8", "actorUid": 9, "actorName": "alice"}
            """.trimIndent(),
        )
        assertTrue(event is RealtimeEvent.Notification)
        val payload = (event as RealtimeEvent.Notification).payload
        assertEquals("mention", payload.notificationType)
        assertEquals("7", payload.chatId)
        assertEquals("22", payload.messageId)
        assertEquals("8", payload.threadRootId)
        assertEquals(9, payload.actorUid)
        assertEquals("alice", payload.actorName)

        // 后端 Option 字段会显式序列化为 null。
        val noThread = decode(
            WsEventType.NOTIFICATION,
            """
            {"notificationType": "reaction", "chatId": "7", "messageId": "22",
             "threadRootId": null, "actorUid": 9, "actorName": null}
            """.trimIndent(),
        )
        assertTrue(noThread is RealtimeEvent.Notification)
        val noThreadPayload = (noThread as RealtimeEvent.Notification).payload
        assertNull(noThreadPayload.threadRootId)
        assertNull(noThreadPayload.actorName)
    }

    @Test
    fun stickerPackOrderUpdatedDecodesOrder() {
        val event = decode(
            WsEventType.STICKER_PACK_ORDER_UPDATED,
            """{"order": [{"stickerPackId": "pack-1", "lastUsedOn": 1735689600000}]}""",
        )
        assertTrue(event is RealtimeEvent.StickerPackOrderUpdated)
        val order = (event as RealtimeEvent.StickerPackOrderUpdated).payload.order
        assertEquals(1, order.size)
        assertEquals("pack-1", order.first().stickerPackId)
        assertEquals(1735689600000L, order.first().lastUsedOn)
    }

    @Test
    fun unknownEventTypeIsPreservedForDiagnostics() {
        val params = ApiJson.instance.parseToJsonElement("""{"futureField": [1, 2]}""")
        val event = RealtimeEvents.decode("futureServerEvent", params)

        assertTrue(event is RealtimeEvent.Unknown)
        val unknown = event as RealtimeEvent.Unknown
        assertEquals("futureServerEvent", unknown.type)
        assertEquals(params, unknown.params)
    }

    @Test
    fun malformedKnownPayloadFallsBackToUnknown() {
        // message 缺少 id/chatId/sender：解析失败必须降级而不是抛异常。
        val missingFields = RealtimeEvents.decode(
            WsEventType.MESSAGE,
            ApiJson.instance.parseToJsonElement("""{"message": "hi"}"""),
        )
        assertTrue(missingFields is RealtimeEvent.Unknown)
        assertEquals(WsEventType.MESSAGE, (missingFields as RealtimeEvent.Unknown).type)

        // payload 缺失 / 显式 null：已知类型同样降级。
        val nullPayload = RealtimeEvents.decode(WsEventType.READ_RECEIPT_CHANGED, null)
        assertTrue(nullPayload is RealtimeEvent.Unknown)

        val explicitNull = RealtimeEvents.decode(
            WsEventType.PRESENCE_UPDATE,
            ApiJson.instance.parseToJsonElement("null"),
        )
        assertTrue(explicitNull is RealtimeEvent.Unknown)
    }

    /**
     * 覆盖后端 `server_ws_messages!` 的全部 39 种事件：每种事件都必须解码为
     * 各自的类型化子类型（而不是 Unknown），且互不重复。
     */
    @Test
    fun decodesEveryServerEventType() {
        val payloads = linkedMapOf(
            "chatMembershipChanged" to """{"chatId": "7"}""",
            "membershipMessagePolicyChanged" to """{"chatId": "7"}""",
            "message" to """{"id": "10", "chatId": "7", "sender": {"uid": 1}}""",
            "messageUpdated" to """{"id": "10", "chatId": "7", "sender": {"uid": 1}}""",
            "messageDeleted" to """{"id": "10", "chatId": "7", "sender": {"uid": 1}}""",
            "messagesBulkDeleted" to """{"chatId": "7", "messageIds": ["10", "11"]}""",
            "reactionUpdated" to """{"messageId": "10", "chatId": "7", "reactions": []}""",
            "messageSyncHello" to """{"version": 1}""",
            "messageSyncBatch" to """{"chatId": "7", "from": "a", "to": "b", "changes": []}""",
            "messageSyncReady" to """{"chatId": "7", "cursor": "b"}""",
            "messageSyncReset" to """{"chatId": "7", "cursor": "a", "reason": "noBaseline"}""",
            "messageSyncRevoked" to """{"chatId": "7"}""",
            "messageSyncPageResult" to """{"requestId": 1, "chatId": "7"}""",
            "messageSyncResumed" to "{}",
            "presenceUpdate" to """{"activeConnections": 1}""",
            "presenceSnapshot" to """{"users": [], "groups": []}""",
            "conversationUnread" to """{"requestId": 1, "full": true, "summaries": []}""",
            "conversationStates" to """{"requestId": 1, "full": true, "states": []}""",
            "conversationStatesError" to """{"requestId": 1}""",
            "conversationUnreadError" to """{"requestId": 1}""",
            "threadUpdate" to """
                {"threadRootId": "8", "chatId": "7",
                 "lastReplyAt": "2026-01-01T00:00:00Z", "replyCount": 0}
            """.trimIndent(),
            "threadMembershipChanged" to """{"threadRootId": "8", "chatId": "7"}""",
            "chatArchiveStateChanged" to """{"chatId": "7", "archived": false, "mutedUntil": null}""",
            "notificationExceptionsCleared" to """{"kind": "group", "chatIds": []}""",
            "notificationSettingsChanged" to """
                {"muteGroupChatsByDefault": false, "muteDirectChatsByDefault": false}
            """.trimIndent(),
            "chatSettingsChanged" to """
                {"showMembershipMessages": true, "showUnreadMessageCount": false}
            """.trimIndent(),
            "chatNotificationSettingChanged" to """
                {"chatId": "7", "kind": "group", "archived": false,
                 "mutedUntil": null, "muteOverride": null, "isMuted": false}
            """.trimIndent(),
            "groupSpeakingModeChanged" to """{"chatId": "7", "speakingMode": "unrestricted"}""",
            "memberSpeakingModeChanged" to """
                {"chatId": "7", "uid": 2, "role": "member", "speakingMode": "unrestricted",
                 "groupSpeakingMode": "unrestricted", "effectiveSpeakingMode": "unrestricted"}
            """.trimIndent(),
            "readReceiptChanged" to """{"chatId": "7"}""",
            "pinAdded" to """{"chatId": "7", "pinId": "21", "messageId": "22"}""",
            "threadPinAdded" to """
                {"chatId": "7", "pinId": "21", "messageId": "22", "threadRootId": "8"}
            """.trimIndent(),
            "pinRemoved" to """{"chatId": "7", "pinId": "21", "messageId": "22"}""",
            "threadPinRemoved" to """
                {"chatId": "7", "pinId": "21", "messageId": "22", "threadRootId": "8"}
            """.trimIndent(),
            "stickerPackOrderUpdated" to """{"order": []}""",
            "friendRequestReceived" to """{"fromUid": 9}""",
            "friendRequestResolved" to """{"requestId": "31", "status": "rejected", "byUid": 9}""",
            "friendshipRemoved" to """{"actorUid": 9}""",
            "notification" to """
                {"notificationType": "reply", "chatId": "7", "messageId": "22",
                 "threadRootId": null, "actorUid": 9}
            """.trimIndent(),
        )

        assertEquals(39, payloads.size)
        val decodedTypes = mutableSetOf<String>()
        for ((type, payload) in payloads) {
            val event = decode(type, payload)
            assertTrue("$type 解码失败：$event", event !is RealtimeEvent.Unknown)
            decodedTypes.add(event.javaClass.name)
        }
        assertEquals("事件类型必须各自对应唯一的子类型", payloads.size, decodedTypes.size)
    }
}
