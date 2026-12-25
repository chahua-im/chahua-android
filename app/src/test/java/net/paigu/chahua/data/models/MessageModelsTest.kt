package net.paigu.chahua.data.models

import net.paigu.chahua.data.ApiJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 消息模型的新旧 JSON 兼容性测试。
 *
 * wire 形状取自后端 `dto/messages.rs`、`dto/link_previews.rs`、`dto/read_receipts.rs`
 * 与 `models.rs` 的序列化规则（camelCase 字段、snake_case 枚举、Snowflake ID 字符串）。
 */
class MessageModelsTest {

    private val json = ApiJson.instance

    /** 旧版后端 MessageResponse：没有 systemKind / metadata / forwarded* 等新增字段。 */
    private val legacyMessageJson = """
        {
          "id": "9223372036854775807",
          "message": "hello",
          "messageType": "text",
          "sticker": null,
          "replyRootId": null,
          "clientGeneratedId": "android-legacy-1",
          "sender": {"uid": 7, "name": "alice", "avatarUrl": "https://example.com/a.png", "gender": 2},
          "chatId": "42",
          "createdAt": "2026-01-01T00:00:00Z",
          "isEdited": false,
          "isDeleted": false,
          "hasAttachments": false,
          "threadInfo": null,
          "replyToMessage": null,
          "attachments": [],
          "reactions": [],
          "mentions": []
        }
    """.trimIndent()

    /** 新版后端 MessageResponse：带链接预览、系统消息稳定类型、转发来源与合并转发摘要。 */
    private val richMessageJson = """
        {
          "systemKind": "message_pinned",
          "systemLinks": {"uid": 9, "messageId": "123"},
          "forwardedFrom": {
            "sender": {"uid": 8, "name": "bob", "avatarUrl": null, "gender": 1},
            "originalChatId": "100",
            "originalMessageId": "200",
            "originalReplyTo": {
              "id": "201",
              "clientGeneratedId": "source-1",
              "createdAt": "2025-12-31T00:00:00Z",
              "sender": {"uid": 6, "name": "carol", "gender": 1},
              "message": "quoted",
              "messageType": "text",
              "attachments": [],
              "isDeleted": false,
              "mentions": []
            }
          },
          "id": "9223372036854775806",
          "message": "forwarded body",
          "metadata": {
            "linkPreviews": [{
              "url": "https://example.com/article",
              "status": "ready",
              "expiresAt": "2026-01-02T00:00:00Z",
              "title": "Example",
              "description": "An example link",
              "image": {"url": "https://example.com/og.png", "width": 640, "height": 480}
            }]
          },
          "messageType": "forwarded",
          "sticker": null,
          "replyRootId": null,
          "clientGeneratedId": "android-rich-1",
          "sender": {"uid": 7, "name": "alice", "avatarUrl": null, "gender": 2},
          "chatId": "42",
          "createdAt": "2026-01-01T00:10:00Z",
          "isEdited": true,
          "isDeleted": false,
          "hasAttachments": false,
          "threadInfo": null,
          "replyToMessage": null,
          "attachments": [],
          "reactions": [],
          "mentions": [],
          "forwardedBundleId": "555",
          "forwardedPreview": {
            "total": 2,
            "containsForwardedMessages": true,
            "messages": [{
              "metadata": {"linkPreviews": [{"url": "https://example.com/inner", "status": "pending"}]},
              "originalMessageId": "300",
              "originalChatId": "100",
              "message": "inner body",
              "messageType": "forwarded",
              "sender": {"uid": 8, "name": "bob", "gender": 1},
              "originalCreatedAt": "2025-12-30T00:00:00Z",
              "attachments": [{"kind": "image"}],
              "sticker": {"emoji": "🐱"},
              "mentions": [{"uid": 8, "username": "bob", "avatarUrl": null, "gender": 1}]
            }]
          }
        }
    """.trimIndent()

    private fun decodeMessage(text: String): MessageDto =
        json.decodeFromString(MessageDto.serializer(), text)

    @Test
    fun decodesLegacyMessageJsonWithNewFieldsDefaulted() {
        val message = decodeMessage(legacyMessageJson)

        assertEquals("9223372036854775807", message.id)
        assertEquals("42", message.chatId)
        assertEquals("hello", message.message)
        assertEquals("text", message.messageType)
        assertNull(message.systemKind)
        assertNull(message.systemLinks)
        assertNull(message.forwardedFrom)
        assertNull(message.metadata)
        assertNull(message.forwardedBundleId)
        assertNull(message.forwardedPreview)
        assertNull(message.placeholderKind)
    }

    @Test
    fun decodesNewMessageFieldsFromBackendWireShape() {
        val message = decodeMessage(richMessageJson)

        assertEquals("forwarded", message.messageType)
        assertEquals("message_pinned", message.systemKind)
        assertEquals(9, message.systemLinks?.uid)
        assertEquals("123", message.systemLinks?.messageId)

        val forwardedFrom = message.forwardedFrom
        assertNotNull(forwardedFrom)
        assertEquals("bob", forwardedFrom?.sender?.name)
        assertEquals("100", forwardedFrom?.originalChatId)
        assertEquals("200", forwardedFrom?.originalMessageId)
        assertEquals("quoted", forwardedFrom?.originalReplyTo?.message)
        assertEquals("carol", forwardedFrom?.originalReplyTo?.sender?.name)

        val preview = message.metadata?.linkPreviews?.firstOrNull()
        assertNotNull(preview)
        assertEquals("https://example.com/article", preview?.url)
        assertEquals("ready", preview?.status)
        assertEquals("2026-01-02T00:00:00Z", preview?.expiresAt)
        assertEquals("Example", preview?.title)
        assertEquals("An example link", preview?.description)
        assertEquals("https://example.com/og.png", preview?.image?.url)
        assertEquals(640, preview?.image?.width)
        assertEquals(480, preview?.image?.height)

        assertEquals("555", message.forwardedBundleId)
        val bundle = message.forwardedPreview
        assertNotNull(bundle)
        assertEquals(2, bundle?.total)
        assertEquals(true, bundle?.containsForwardedMessages)
        val item = bundle?.messages?.firstOrNull()
        assertNotNull(item)
        assertEquals("300", item?.originalMessageId)
        assertEquals("100", item?.originalChatId)
        assertEquals("forwarded", item?.messageType)
        assertEquals("bob", item?.sender?.name)
        assertEquals("2025-12-30T00:00:00Z", item?.originalCreatedAt)
        assertEquals("image", item?.attachments?.firstOrNull()?.kind)
        assertEquals("🐱", item?.sticker?.emoji)
        assertEquals("pending", item?.metadata?.linkPreviews?.firstOrNull()?.status)
        assertEquals(8, item?.mentions?.firstOrNull()?.uid)
    }

    @Test
    fun placeholderKindOnlyAppliesToPlaceholderMessages() {
        val pendingAudio = decodeMessage(
            """
            {"id": "1", "chatId": "2", "sender": {"uid": 3}, "messageType": "placeholder",
             "message": "${MessagePlaceholder.PENDING_AUDIO}"}
            """.trimIndent(),
        )
        assertEquals(MessagePlaceholder.PENDING_AUDIO, pendingAudio.placeholderKind)
        assertEquals("pendingAudio", pendingAudio.placeholderKind)

        val nestedForward = decodeMessage(
            """
            {"id": "1", "chatId": "2", "sender": {"uid": 3}, "messageType": "placeholder",
             "message": "${MessagePlaceholder.NESTED_FORWARD}"}
            """.trimIndent(),
        )
        assertEquals(MessagePlaceholder.NESTED_FORWARD, nestedForward.placeholderKind)

        // 普通文本即使内容等于占位代码也不是占位消息。
        val ordinaryText = decodeMessage(
            """
            {"id": "1", "chatId": "2", "sender": {"uid": 3}, "messageType": "text",
             "message": "pendingAudio"}
            """.trimIndent(),
        )
        assertNull(ordinaryText.placeholderKind)

        val emptyPlaceholder = decodeMessage(
            """
            {"id": "1", "chatId": "2", "sender": {"uid": 3}, "messageType": "placeholder"}
            """.trimIndent(),
        )
        assertNull(emptyPlaceholder.placeholderKind)
    }

    @Test
    fun toPreviewCarriesNewFields() {
        val message = decodeMessage(richMessageJson)
        val preview = message.toPreview()

        assertEquals(message.id, preview.id)
        assertEquals("forwarded", preview.messageType)
        assertEquals("message_pinned", preview.systemKind)
        assertEquals(9, preview.systemLinks?.uid)
        assertEquals("123", preview.systemLinks?.messageId)
        assertEquals("bob", preview.forwardedFromName)
        assertEquals(
            "https://example.com/article",
            preview.metadata?.linkPreviews?.firstOrNull()?.url,
        )
        assertEquals("ready", preview.metadata?.linkPreviews?.firstOrNull()?.status)
    }

    @Test
    fun toPreviewKeepsLegacyDefaultsForOldMessages() {
        val preview = decodeMessage(legacyMessageJson).toPreview()

        assertNull(preview.systemKind)
        assertNull(preview.systemLinks)
        assertNull(preview.forwardedFromName)
        assertNull(preview.metadata)
        assertEquals("hello", preview.message)
    }

    @Test
    fun decodesMessagePreviewNewFields() {
        val preview = json.decodeFromString(
            MessagePreviewDto.serializer(),
            """
            {
              "metadata": {"linkPreviews": [{"url": "https://example.com", "status": "pending"}]},
              "systemKind": "member_joined",
              "systemLinks": {"uid": 5},
              "forwardedFromName": "carol",
              "id": "1",
              "clientGeneratedId": "cg-1",
              "createdAt": "2026-01-01T00:00:00Z",
              "sender": {"uid": 7, "name": "alice", "gender": 2},
              "message": "hi",
              "messageType": "system",
              "sticker": null,
              "attachments": [],
              "isDeleted": false,
              "mentions": []
            }
            """.trimIndent(),
        )

        assertEquals("member_joined", preview.systemKind)
        assertEquals(5, preview.systemLinks?.uid)
        assertNull(preview.systemLinks?.messageId)
        assertEquals("carol", preview.forwardedFromName)
        assertEquals("pending", preview.metadata?.linkPreviews?.firstOrNull()?.status)
    }

    @Test
    fun decodesLegacyMessagePreviewWithoutNewFields() {
        val preview = json.decodeFromString(
            MessagePreviewDto.serializer(),
            """
            {"id": "1", "clientGeneratedId": "cg-1", "sender": {"uid": 7}, "message": "hi",
             "messageType": "text", "attachments": [], "isDeleted": false, "mentions": []}
            """.trimIndent(),
        )

        assertNull(preview.metadata)
        assertNull(preview.systemKind)
        assertNull(preview.systemLinks)
        assertNull(preview.forwardedFromName)
    }

    @Test
    fun reencodesEnumsAsSnakeCaseStrings() {
        val message = decodeMessage(
            """
            {
              "systemKind": "member_joined",
              "id": "1",
              "chatId": "2",
              "sender": {"uid": 3},
              "messageType": "system",
              "message": "alice joined"
            }
            """.trimIndent(),
        )
        assertEquals("member_joined", message.systemKind)
        assertEquals("system", message.messageType)

        val encoded = json.encodeToString(MessageDto.serializer(), message)
        assertTrue(encoded, encoded.contains("\"systemKind\":\"member_joined\""))
        assertTrue(encoded, encoded.contains("\"messageType\":\"system\""))
    }

    @Test
    fun bulkDeletedDtoDecodesThreadScopeAndCompletion() {
        val dto = json.decodeFromString(
            BulkDeletedDto.serializer(),
            """{"complete": true, "threadRootIds": ["8"], "chatId": "7", "messageIds": ["11", "12"]}""",
        )
        assertEquals("7", dto.chatId)
        assertEquals(listOf("11", "12"), dto.messageIds)
        assertEquals(true, dto.complete)
        assertEquals(listOf("8"), dto.threadRootIds)

        val legacy = json.decodeFromString(
            BulkDeletedDto.serializer(),
            """{"chatId": "7", "messageIds": ["11"]}""",
        )
        assertNull(legacy.complete)
        assertNull(legacy.threadRootIds)
        assertFalse(legacy.messageIds.isEmpty())
    }

    @Test
    fun readReceiptResponseHandlesAbsentCursor() {
        val withCursor = json.decodeFromString(
            ReadReceiptResponseDto.serializer(),
            """{"lastReadMessageId": "9223372036854775807"}""",
        )
        assertEquals("9223372036854775807", withCursor.lastReadMessageId)

        val empty = json.decodeFromString(ReadReceiptResponseDto.serializer(), "{}")
        assertNull(empty.lastReadMessageId)

        val explicitNull = json.decodeFromString(
            ReadReceiptResponseDto.serializer(),
            """{"lastReadMessageId": null}""",
        )
        assertNull(explicitNull.lastReadMessageId)
    }

    @Test
    fun ignoresUnknownFutureFields() {
        val message = decodeMessage(
            """
            {"id": "1", "chatId": "2", "sender": {"uid": 3}, "messageType": "text",
             "futureField": {"nested": true}, "message": "hi"}
            """.trimIndent(),
        )
        assertEquals("hi", message.message)
        assertNotNull(message.sender)
    }

    /* ---------------- 阶段 1：转发 / 链接预览输入 ---------------- */

    @Test
    fun encodesSendMetadataWithLinkPreviewIntent() {
        val body = CreateMessageBody(
            message = "看这个 https://example.com/a",
            clientGeneratedId = "cg-1",
            metadata = MessageMetadataInputDto(
                linkPreviews = listOf(
                    LinkPreviewInputDto("https://example.com/a", LinkPreviewInputStatus.ENABLED),
                    LinkPreviewInputDto("https://example.com/b", LinkPreviewInputStatus.DISABLED),
                ),
            ),
        )
        val encoded = json.encodeToString(CreateMessageBody.serializer(), body)
        assertTrue(encoded, encoded.contains("\"status\":\"enabled\""))
        assertTrue(encoded, encoded.contains("\"status\":\"disabled\""))
        assertTrue(encoded, encoded.contains("\"linkPreviews\""))

        // 没有链接预览时不序列化 metadata 字段（后端按「未提供」处理）。
        val plain = json.encodeToString(
            CreateMessageBody.serializer(),
            CreateMessageBody(message = "hi", clientGeneratedId = "cg-2"),
        )
        assertFalse(plain, plain.contains("metadata"))
    }

    @Test
    fun forwardBodiesSerializeCamelCaseAndOmitNullThread() {
        val single = json.encodeToString(
            ForwardMessageBody.serializer(),
            ForwardMessageBody(sourceChatId = "10", clientGeneratedId = "cg-1"),
        )
        assertTrue(single, single.contains("\"sourceChatId\":\"10\""))
        assertTrue(single, single.contains("\"allowPlaceholders\":false"))
        assertFalse(single, single.contains("threadId"))

        val merged = json.encodeToString(
            ForwardMessagesBody.serializer(),
            ForwardMessagesBody(
                sourceChatId = "10",
                messageIds = listOf("1", "2"),
                clientGeneratedId = "cg-2",
                threadId = "7",
                allowPlaceholders = true,
            ),
        )
        assertTrue(merged, merged.contains("\"messageIds\":[\"1\",\"2\"]"))
        assertTrue(merged, merged.contains("\"threadId\":\"7\""))
        assertTrue(merged, merged.contains("\"allowPlaceholders\":true"))
    }

    @Test
    fun bulkDeleteBodySerializesMessageIdsAsStrings() {
        val encoded = json.encodeToString(
            BulkDeleteMessagesBody.serializer(),
            BulkDeleteMessagesBody(messageIds = listOf("11", "9223372036854775807")),
        )
        assertEquals("""{"messageIds":["11","9223372036854775807"]}""", encoded)
    }

    @Test
    fun decodesForwardedMessagesResponseWithNestedBundles() {
        val response = json.decodeFromString(
            ForwardedMessagesResponseDto.serializer(),
            """
            {
              "total": 2,
              "messages": [
                {
                  "originalMessageId": "11",
                  "originalChatId": "42",
                  "message": "hello",
                  "messageType": "text",
                  "sender": {"uid": 7, "name": "alice"},
                  "originalCreatedAt": "2026-01-01T00:00:00Z",
                  "reply": {"kind": "redacted"},
                  "attachments": [],
                  "mentions": []
                },
                {
                  "originalMessageId": "12",
                  "originalChatId": "42",
                  "messageType": "forwarded",
                  "sender": {"uid": 8, "name": "bob"},
                  "originalCreatedAt": "2026-01-01T00:01:00Z",
                  "attachments": [],
                  "forwardedBundleId": "900",
                  "forwardedPreview": {
                    "total": 3,
                    "containsForwardedMessages": false,
                    "messages": [{
                      "originalMessageId": "5",
                      "originalChatId": "43",
                      "messageType": "text",
                      "sender": {"uid": 9, "name": "carol"},
                      "originalCreatedAt": "2025-12-31T23:59:00Z",
                      "attachments": []
                    }]
                  }
                }
              ]
            }
            """.trimIndent(),
        )
        assertEquals(2, response.total)
        val first = response.messages[0]
        assertEquals("redacted", first.reply?.kind)
        assertNull(first.reply?.preview)
        val second = response.messages[1]
        assertEquals("900", second.forwardedBundleId)
        assertEquals(3, second.forwardedPreview?.total)
        assertEquals("carol", second.forwardedPreview?.messages?.first()?.sender?.name)
    }

    @Test
    fun localPreviewSummarisesAtMostThreeMessages() {
        fun message(id: String, type: String = "text") = MessageDto(
            id = id,
            message = "m$id",
            messageType = type,
            sender = UserDto(uid = 1, name = "alice"),
            chatId = "42",
            createdAt = "2026-01-01T00:00:0${id}Z",
        )
        val preview = listOf(
            message("1"),
            message("2"),
            message("3"),
            message("4", "forwarded"),
        ).toForwardedPreview()
        assertEquals(4, preview.total)
        assertEquals(3, preview.messages.size)
        assertTrue(preview.containsForwardedMessages)
        assertEquals("1", preview.messages.first().originalMessageId)
    }

    @Test
    fun forwardingEligibilityMatchesServerRules() {
        fun message(type: String, deleted: Boolean = false) = MessageDto(
            id = "1",
            messageType = type,
            sender = UserDto(uid = 1),
            chatId = "42",
            isDeleted = deleted,
        )
        assertTrue(message("text").canForward)
        assertTrue(message("sticker").canSelect)
        assertFalse(message("system").canForward)
        assertFalse(message("system").canSelect)
        assertFalse(message("invite").canForward)
        assertFalse(message("text", deleted = true).canSelect)
    }

    @Test
    fun placeholderKindIgnoresLookalikePlainText() {
        val placeholder = MessageDto(
            id = "1",
            message = MessagePlaceholder.PENDING_AUDIO,
            messageType = "placeholder",
            sender = UserDto(uid = 1),
            chatId = "42",
        )
        assertEquals(MessagePlaceholder.PENDING_AUDIO, placeholder.placeholderKind)

        val text = placeholder.copy(messageType = "text")
        assertNull(text.placeholderKind)
    }

    /* ---------------- 阶段 2：未读 @ / 表态 ---------------- */

    @Test
    fun decodesUnreadMentionAndReactionResponses() {
        val mentions = json.decodeFromString(
            UnreadMentionIdsResponse.serializer(),
            """{"messageIds": ["11", "12"]}""",
        )
        assertEquals(listOf("11", "12"), mentions.messageIds)

        val reactions = json.decodeFromString(
            UnreadReactionIdsResponse.serializer(),
            """{"readThrough": "2026-12-03T01:02:03Z", "messageIds": ["21"]}""",
        )
        assertEquals("2026-12-03T01:02:03Z", reactions.readThrough)
        assertEquals(listOf("21"), reactions.messageIds)

        val ack = json.decodeFromString(
            UnreadReactionsAckResponse.serializer(),
            """{"unreadReactions": 3}""",
        )
        assertEquals(3L, ack.unreadReactions)
    }

    @Test
    fun acknowledgesReactionsWithOptionalScope() {
        val main = json.encodeToString(
            AcknowledgeReactionsBody.serializer(),
            AcknowledgeReactionsBody(readThrough = "2026-12-03T01:02:03Z"),
        )
        assertTrue(main, main.contains("\"readThrough\":\"2026-12-03T01:02:03Z\""))
        assertFalse(main, main.contains("threadId"))

        val thread = json.encodeToString(
            AcknowledgeReactionsBody.serializer(),
            AcknowledgeReactionsBody(threadId = "9"),
        )
        assertTrue(thread, thread.contains("\"threadId\":\"9\""))
        assertFalse(thread, thread.contains("readThrough"))
    }

    /* ---------------- 首页行与已读回执的提及/表态计数 ---------------- */

    @Test
    fun decodesMentionAndReactionCountsOnListRowsAndReadReceipt() {
        val chat = json.decodeFromString(
            ChatDto.serializer(),
            """
            {"id": "42", "name": "G", "kind": "group",
             "unreadCount": 3, "unreadMentions": 1, "unreadReactions": 2}
            """.trimIndent(),
        )
        assertEquals(1L, chat.unreadMentions)
        assertEquals(2L, chat.unreadReactions)

        // 旧版后端/磁盘缓存没有这两个字段：默认 0，不破坏反序列化。
        val oldChat = json.decodeFromString(
            ChatDto.serializer(),
            """{"id": "42", "name": "G", "unreadCount": 3}""",
        )
        assertEquals(0L, oldChat.unreadMentions)
        assertEquals(0L, oldChat.unreadReactions)

        val thread = json.decodeFromString(
            ThreadDto.serializer(),
            """
            {"chatId": "42", "chatName": "G", "chatKind": "dm",
             "threadRootMessage": {"id": "7"},
             "replyCount": 4, "unreadCount": 2, "unreadMentions": 1, "unreadReactions": 1}
            """.trimIndent(),
        )
        assertEquals("dm", thread.chatKind)
        assertTrue(thread.isDm)
        assertEquals(1L, thread.unreadMentions)
        assertEquals(1L, thread.unreadReactions)

        // POST /read 与话题已读响应里的新计数。
        val read = json.decodeFromString(
            MarkReadResponse.serializer(),
            """{"lastReadMessageId": "8", "unreadCount": 0, "unreadMentions": 0, "unreadReactions": 2}""",
        )
        assertEquals("8", read.lastReadMessageId)
        assertEquals(0L, read.unreadCount)
        assertEquals(0L, read.unreadMentions)
        assertEquals(2L, read.unreadReactions)

        val oldRead = json.decodeFromString(
            MarkReadResponse.serializer(),
            """{"lastReadMessageId": "8", "unreadCount": 0}""",
        )
        assertEquals(0L, oldRead.unreadMentions)
        assertEquals(0L, oldRead.unreadReactions)
    }
}
