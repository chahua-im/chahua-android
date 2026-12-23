package net.paigu.chahua.data.outbox

import kotlinx.serialization.Serializable
import net.paigu.chahua.data.models.MessageMetadataInputDto

/**
 * 待发队列里的一条记录。
 *
 * 持久化设计要点：
 * - 附件只存本机 Uri 与元数据，不存字节；进程重启后重新读 Uri 上传；
 * - [uploadedIds] 记住已经上传成功的附件，重试时不再重复上传；
 * - [clientGeneratedId] 是全生命周期不变的幂等键，服务端据此去重。
 */
@Serializable
data class OutboxEntry(
    val clientGeneratedId: String,
    val chatId: String,
    val threadId: String? = null,
    /** text / sticker / image / video / file / voice。 */
    val messageType: String = "text",
    val text: String? = null,
    val replyToId: String? = null,
    val stickerId: String? = null,
    val attachments: List<OutboxAttachment> = emptyList(),
    val metadata: MessageMetadataInputDto? = null,
    val createdAt: String = "",
    /** [OutboxState] 的持久化名字。 */
    val state: String = OutboxState.QUEUED.name,
    /** 附件上传进度 0..1；尚未开始为 null。 */
    val uploadProgress: Float? = null,
    /** 已上传成功的附件 ID（与 [OutboxAttachment] 顺序无关，按追加顺序）。 */
    val uploadedIds: List<String> = emptyList(),
    val error: String? = null,
    val attempts: Int = 0,
    /** 下次自动重试的绝对时间（毫秒）；null 表示立即可试。 */
    val nextAttemptAt: Long? = null,
) {
    /** 同一会话同一话题串行发送的键。 */
    val queueKey: String get() = "$chatId|${threadId.orEmpty()}"

    val failed: Boolean get() = state == OutboxState.FAILED.name

    /** 需要（重新）上传的附件。 */
    val pendingAttachments: List<OutboxAttachment>
        get() = attachments.drop(uploadedIds.size)
}

@Serializable
data class OutboxAttachment(
    val uri: String,
    val name: String = "",
    val mimeType: String = "",
    /** image / video / file / voice。 */
    val kind: String = "image",
    val width: Int? = null,
    val height: Int? = null,
    val size: Long? = null,
)

/** 待发记录的阶段。 */
enum class OutboxState {
    /** 排队中，等上传 / 等发送。 */
    QUEUED,

    /** 正在上传附件。 */
    UPLOADING,

    /** 附件就绪，正在提交消息。 */
    SENDING,

    /** 失败，等待用户重试或退避重试。 */
    FAILED,
}
