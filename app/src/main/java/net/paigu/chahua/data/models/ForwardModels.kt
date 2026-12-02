package net.paigu.chahua.data.models

import kotlinx.serialization.Serializable

/**
 * 发送 / 编辑消息时附带的元数据（当前仅链接预览），对应后端 `MessageMetadataInput`。
 *
 * 后端只在客户端**显式**给出 `linkPreviews` 时才抓取 / 关闭预览：
 * 条款里 `status = enabled` 表示「按需抓取」，`status = disabled` 表示「用户关掉了这条链接的预览」。
 */
@Serializable
data class MessageMetadataInputDto(
    val linkPreviews: List<LinkPreviewInputDto> = emptyList(),
)

/** 单条链接预览的用户意图，对应后端 `LinkPreviewInput`。 */
@Serializable
data class LinkPreviewInputDto(
    val url: String,
    /** `enabled` | `disabled`；省略表示沿用旧行为（自动抓取）。 */
    val status: String? = null,
    val title: String? = null,
    val imageUrl: String? = null,
)

/** 链接预览输入状态的常量。 */
object LinkPreviewInputStatus {
    const val ENABLED = "enabled"
    const val DISABLED = "disabled"
}

/** 链接预览服务端状态常量（`LinkPreviewResponse.status`）。 */
object LinkPreviewStatus {
    const val PENDING = "pending"
    const val READY = "ready"
    const val UNAVAILABLE = "unavailable"
    const val DISABLED = "disabled"
}

/** 单条转发请求体，对应后端 `ForwardMessageBody`（目标会话在路径里）。 */
@Serializable
data class ForwardMessageBody(
    /** 源消息所在会话。 */
    val sourceChatId: String,
    val clientGeneratedId: String,
    /** 目标话题根消息；省略表示发到会话主时间线。 */
    val threadId: String? = null,
    /** 用户已确认把未转码语音 / 过深嵌套替换为不可变占位消息。 */
    val allowPlaceholders: Boolean = false,
)

/** 合并转发请求体（2～100 条），对应后端 `ForwardMessagesBody`。 */
@Serializable
data class ForwardMessagesBody(
    val sourceChatId: String,
    val messageIds: List<String>,
    val clientGeneratedId: String,
    val threadId: String? = null,
    val allowPlaceholders: Boolean = false,
)

/** 批量撤回请求体，对应后端 `BulkDeleteMessagesBody`（1～100 条）。 */
@Serializable
data class BulkDeleteMessagesBody(
    val messageIds: List<String> = emptyList(),
)

/** 转发记录响应，对应后端 `ForwardedMessagesResponse`。 */
@Serializable
data class ForwardedMessagesResponseDto(
    val total: Int = 0,
    val messages: List<ForwardedMessageDto> = emptyList(),
)

/**
 * 转发记录中的一条原始消息，对应后端 `ForwardedMessageResponse`。
 *
 * 与 [MessageDto] 的差别：没有会话内 ID / 反应 / 话题信息，但保留原始会话与原始消息 ID。
 */
@Serializable
data class ForwardedMessageDto(
    val originalMessageId: String,
    val originalChatId: String,
    val message: String? = null,
    val messageType: String = "text",
    val sender: UserDto,
    val originalCreatedAt: String? = null,
    val sticker: StickerDto? = null,
    /** 转发束内的引用；`kind = redacted` 表示引用内容已被隐藏。 */
    val reply: ForwardedReplyDto? = null,
    val attachments: List<AttachmentDto> = emptyList(),
    val metadata: MessageMetadataDto? = null,
    val mentions: List<MentionDto> = emptyList(),
    /** 该条本身也是一条合并转发时，它的消息束 ID。 */
    val forwardedBundleId: String? = null,
    val forwardedPreview: ForwardedMessagesPreviewDto? = null,
)

/** 转发束内的引用，对应后端 `ForwardedReplyResponse`（tagged by `kind`）。 */
@Serializable
data class ForwardedReplyDto(
    val kind: String = "redacted",
    val originalMessageId: String? = null,
    val preview: ForwardedMessagePreviewDto? = null,
)

/** 转发最大条数（与后端 `MAX_FORWARD_MESSAGES` 一致）。 */
const val MAX_FORWARD_MESSAGES: Int = 100

/** 批量撤回最大条数（与后端 `BulkDeleteMessagesBody` 上限一致）。 */
const val MAX_BULK_DELETE_MESSAGES: Int = 100

/**
 * 本地把一段消息压成合并转发预览（最多 3 条，与 PWA `forwardPreview` 一致）。
 *
 * 仅用于「待转发的本地预览」；真实消息束的预览以服务端返回为准。
 */
fun List<MessageDto>.toForwardedPreview(): ForwardedMessagesPreviewDto = ForwardedMessagesPreviewDto(
    total = size,
    containsForwardedMessages = any { it.messageType == "forwarded" },
    messages = take(3).map { message ->
        ForwardedMessagePreviewDto(
            metadata = message.metadata,
            originalMessageId = message.id,
            originalChatId = message.chatId,
            message = message.message,
            messageType = message.messageType,
            sender = message.sender,
            originalCreatedAt = message.createdAt,
            attachments = message.attachments.map { MessagePreviewAttachmentDto(kind = it.kind) },
            sticker = message.sticker?.let { MessagePreviewStickerDto(emoji = it.emoji) },
            mentions = message.mentions,
        )
    },
)

/** 消息是否允许进入转发选择（系统消息与邀请消息不能转发）。 */
val MessageDto.canForward: Boolean
    get() = !isDeleted && messageType != "system" && messageType != "invite"

/** 消息是否允许进入多选（系统消息不可选，但可被「从这条起扩选」跨越）。 */
val MessageDto.canSelect: Boolean
    get() = !isDeleted && messageType != "system"

/**
 * 一次尚未提交的转发：来源消息 + 目标会话/话题。
 *
 * 放在进程内 Store 而不是某个 ViewModel：选择目标后可能要跳到目标会话
 * （另一个 Activity 实例）再输入附言并确认发送，状态必须跨页面存活。
 */
data class PendingForward(
    val sources: List<MessageDto>,
    val targetChatId: String,
    val targetThreadId: String?,
) {
    val count: Int get() = sources.size
    val first: MessageDto? get() = sources.firstOrNull()
}
