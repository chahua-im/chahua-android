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
}
