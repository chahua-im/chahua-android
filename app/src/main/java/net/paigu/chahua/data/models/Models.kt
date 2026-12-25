package net.paigu.chahua.data.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** 用户信息（消息发送者 / 话题参与者等）。 */
@Serializable
data class UserDto(
    val uid: Int,
    val avatarUrl: String? = null,
    val name: String? = null,
    val gender: Int = 0,
    val userGroup: UserGroupTagDto? = null,
)

/** 会话/群组信息中的对端用户摘要（MemberSummary，字段名为 username）。 */
@Serializable
data class MemberSummaryDto(
    val uid: Int,
    val username: String? = null,
    val avatarUrl: String? = null,
    val gender: Int = 0,
    val userGroup: UserGroupTagDto? = null,
) {
    fun toUserDto(): UserDto = UserDto(
        uid = uid,
        avatarUrl = avatarUrl,
        name = username,
        gender = gender,
        userGroup = userGroup,
    )
}

@Serializable
data class UserGroupTagDto(
    val groupId: Int,
    val name: String? = null,
    val chatGroupColor: String? = null,
    val chatGroupColorDark: String? = null,
)

/** GET /users/me 响应。 */
@Serializable
data class MeResponse(
    val uid: Int,
    val username: String,
    val avatarUrl: String? = null,
    val gender: Int = 0,
    val stickerPackOrder: List<StickerPackOrderItemDto> = emptyList(),
    val permissions: List<String> = emptyList(),
    /** 账号级通知默认值：群聊/私聊默认静音。 */
    val muteGroupChatsByDefault: Boolean = false,
    val muteDirectChatsByDefault: Boolean = false,
    /** 群里是否显示成员进出消息。 */
    val showMembershipMessages: Boolean = true,
    /** false 按会话计未读（默认），true 按消息条数计。 */
    val showUnreadMessageCount: Boolean = false,
    val groupChatWriteRestricted: Boolean = false,
)

@Serializable
data class AuthTokenResponse(val token: String)

@Serializable
data class TicketResponse(val ticket: String)

/** 邀请码对应的群聊信息。 */
@Serializable
data class InviteGroupDto(
    val id: String,
    val name: String = "",
    val description: String? = null,
    val avatar: String? = null,
    val visibility: String = "private",
    val createdAt: String? = null,
    val mutedUntil: String? = null,
    val myRole: String? = null,
)

@Serializable
data class InviteResponse(
    val id: String,
    val code: String,
    val chatId: String,
    val inviteType: String = "generic",
    val creatorUid: Int? = null,
    val targetUid: Int? = null,
    val requiredChatId: String? = null,
    val createdAt: String? = null,
    val expiresAt: String? = null,
    val revokedAt: String? = null,
    val usedAt: String? = null,
)

@Serializable
data class InvitePreviewResponse(
    val invite: InviteResponse,
    val chat: InviteGroupDto,
    val alreadyMember: Boolean = false,
)

@Serializable
data class RedeemInviteResponse(
    val chat: InviteGroupDto,
)

@Serializable
data class RedeemInviteBody(
    val code: String,
)

@Serializable
data class StickerPackOrderItemDto(
    val stickerPackId: String,
    val lastUsedOn: Long = 0,
)

/** 聊天（会话）列表项，对应 ChatListItem。 */
@Serializable
data class ChatDto(
    val id: String,
    val name: String? = null,
    val avatar: String? = null,
    val lastMessageAt: String? = null,
    val unreadCount: Long = 0,
    /** 未读 @ 提及消息数（群聊/topic 才可能非 0）。 */
    val unreadMentions: Long = 0,
    /** 我发出的消息上有未读表态的消息数（时间游标独立于已读游标）。 */
    val unreadReactions: Long = 0,
    val lastReadMessageId: String? = null,
    val lastMessage: MessagePreviewDto? = null,
    val mutedUntil: String? = null,
    val archived: Boolean = false,
    val kind: String = "group",
    /** DM 会话中的对端用户；普通群聊为 null。 */
    val peer: MemberSummaryDto? = null,
)

/** 会话是否为 DM（私聊）。 */
val ChatDto.isDm: Boolean get() = kind == "dm"

/** DM 会话的展示名称：优先对端用户名，其次群名。 */
val ChatDto.displayName: String?
    get() = if (isDm) peer?.username?.takeIf { it.isNotBlank() } ?: name else name

@Serializable
data class ListChatsResponse(
    val chats: List<ChatDto> = emptyList(),
    val nextCursor: String? = null,
)

/** 话题列表项，对应 ThreadListItem。 */
@Serializable
data class ThreadDto(
    val chatId: String,
    val chatName: String,
    /** 所属会话类型：group | dm（对应后端 ThreadListItem.chatKind）。 */
    val chatKind: String = "group",
    val chatAvatar: String? = null,
    val threadRootMessage: MessagePreviewDto? = null,
    val participants: List<UserDto> = emptyList(),
    val lastReply: MessagePreviewDto? = null,
    val replyCount: Long = 0,
    val lastReplyAt: String? = null,
    val unreadCount: Long = 0,
    /** 未读 @ 提及消息数（话题作用域）。 */
    val unreadMentions: Long = 0,
    /** 话题作用域里我发出的消息上的未读表态消息数。 */
    val unreadReactions: Long = 0,
    val lastReadMessageId: String? = null,
    val subscribedAt: String? = null,
    val archived: Boolean = false,
)

/** 话题所属会话是否为 DM；未知/旧数据按群组处理。 */
val ThreadDto.isDm: Boolean get() = chatKind == "dm"

@Serializable
data class ListThreadsResponse(
    val threads: List<ThreadDto> = emptyList(),
    val nextCursor: String? = null,
)

/**
 * 群内话题列表的响应：`threads` 是话题的根消息（不是 [ThreadDto]）。
 *
 * 群内列表只按根消息 ID 排序，不带 `lastReply` / `unreadCount`。
 */
@Serializable
data class ListChatThreadsResponse(
    val threads: List<MessageDto> = emptyList(),
    val nextCursor: String? = null,
)

/** 话题参与者（作者集合，不是订阅者）。 */
@Serializable
data class ListThreadParticipantsResponse(
    val participants: List<UserDto> = emptyList(),
    val nextCursor: Int? = null,
)

/** 消息，对应 MessageResponse。 */
@Serializable
data class MessageDto(
    val id: String,
    val message: String? = null,
    val messageType: String = "text",
    val sticker: StickerDto? = null,
    val replyRootId: String? = null,
    val clientGeneratedId: String = "",
    val sender: UserDto,
    val chatId: String,
    val createdAt: String? = null,
    val isEdited: Boolean = false,
    val isDeleted: Boolean = false,
    val hasAttachments: Boolean = false,
    val threadInfo: ThreadInfoDto? = null,
    val replyToMessage: MessagePreviewDto? = null,
    val attachments: List<AttachmentDto> = emptyList(),
    val reactions: List<ReactionDto> = emptyList(),
    val mentions: List<MentionDto> = emptyList(),
    // ---- 与 PWA 协议对齐的 MessageResponse 新增字段：全部可空，保证旧 JSON 兼容 ----
    /** 系统消息的稳定类型（snake_case，如 `message_pinned`）；非系统消息为 null。 */
    val systemKind: String? = null,
    /** 系统消息指向的用户 / 消息稳定链接。 */
    val systemLinks: SystemMessageLinksDto? = null,
    /** 转发消息的来源信息（原始发送者与原始会话）。 */
    val forwardedFrom: ForwardedFromDto? = null,
    /** 消息元数据（当前仅链接预览）。 */
    val metadata: MessageMetadataDto? = null,
    /** 合并转发（消息束）ID。 */
    val forwardedBundleId: String? = null,
    /** 合并转发消息束的摘要预览。 */
    val forwardedPreview: ForwardedMessagesPreviewDto? = null,
)

/**
 * 占位消息 `message` 字段的固定原因代码；客户端据此本地化展示。
 *
 * 对应后端 `models::ForwardPlaceholder`：转发时无法保留的语音消息，或超过
 * 最大嵌套层数的转发，会被服务端替换为不可变的 placeholder 消息。
 */
object MessagePlaceholder {
    const val PENDING_AUDIO = "pendingAudio"
    const val NESTED_FORWARD = "nestedForward"
}

/**
 * 占位原因代码；仅当 [MessageDto.messageType] 为 `placeholder` 时返回 message。
 *
 * 普通文本即使内容恰好等于占位代码也不会被误判（与后端判定规则一致）。
 */
val MessageDto.placeholderKind: String?
    get() = if (messageType == "placeholder") message else null

/** 将完整消息转为会话列表使用的轻量预览。 */
fun MessageDto.toPreview(): MessagePreviewDto = MessagePreviewDto(
    id = id,
    clientGeneratedId = clientGeneratedId,
    createdAt = createdAt,
    sender = sender,
    message = message,
    messageType = messageType,
    sticker = sticker?.let { MessagePreviewStickerDto(emoji = it.emoji) },
    attachments = attachments.map { MessagePreviewAttachmentDto(kind = it.kind) },
    isDeleted = isDeleted,
    mentions = mentions,
    metadata = metadata,
    systemKind = systemKind,
    systemLinks = systemLinks,
    forwardedFromName = forwardedFrom?.sender?.name,
)

@Serializable
data class ThreadInfoDto(
    val replyCount: Long = 0,
)

@Serializable
data class MentionDto(
    val uid: Int,
    val username: String? = null,
    val avatarUrl: String? = null,
    val gender: Int = 0,
)

/** 消息预览（会话列表最后一条消息 / 被回复消息）。 */
@Serializable
data class MessagePreviewDto(
    val id: String,
    val clientGeneratedId: String = "",
    val createdAt: String? = null,
    val sender: UserDto? = null,
    val message: String? = null,
    val messageType: String = "text",
    val sticker: MessagePreviewStickerDto? = null,
    val attachments: List<MessagePreviewAttachmentDto> = emptyList(),
    val isDeleted: Boolean = false,
    val mentions: List<MentionDto> = emptyList(),
    /** 消息元数据（当前仅链接预览）。 */
    val metadata: MessageMetadataDto? = null,
    /** 系统消息的稳定类型（snake_case）。 */
    val systemKind: String? = null,
    /** 系统消息指向的用户 / 消息稳定链接。 */
    val systemLinks: SystemMessageLinksDto? = null,
    /** 转发消息的原始发送者展示名。 */
    val forwardedFromName: String? = null,
)

@Serializable
data class MessagePreviewStickerDto(val emoji: String = "")

@Serializable
data class MessagePreviewAttachmentDto(val kind: String = "")

/** 消息元数据（当前仅链接预览），对应 MessageMetadataResponse。 */
@Serializable
data class MessageMetadataDto(
    val linkPreviews: List<LinkPreviewDto> = emptyList(),
)

/** 链接预览，对应 LinkPreviewResponse；status: pending | ready | unavailable | disabled。 */
@Serializable
data class LinkPreviewDto(
    val url: String,
    val status: String = "pending",
    val expiresAt: String? = null,
    val title: String? = null,
    val description: String? = null,
    val image: LinkPreviewImageDto? = null,
)

/** 链接预览配图，对应 LinkPreviewImageResponse。 */
@Serializable
data class LinkPreviewImageDto(
    val url: String,
    val width: Int = 0,
    val height: Int = 0,
)

/** 系统消息中指向用户 / 消息的稳定目标，对应 SystemMessageLinks。 */
@Serializable
data class SystemMessageLinksDto(
    val uid: Int? = null,
    val messageId: String? = null,
)

/** 转发消息的来源信息，对应 ForwardedFromInfo。 */
@Serializable
data class ForwardedFromDto(
    val sender: UserDto,
    val originalChatId: String,
    val originalMessageId: String,
    /** 源回复上下文；仅用于目标会话展示。 */
    val originalReplyTo: MessagePreviewDto? = null,
)

/** 合并转发消息束摘要，对应 ForwardedMessagesPreviewResponse。 */
@Serializable
data class ForwardedMessagesPreviewDto(
    val total: Int = 0,
    val containsForwardedMessages: Boolean = false,
    val messages: List<ForwardedMessagePreviewDto> = emptyList(),
)

/** 合并转发中的单条消息预览，对应 ForwardedMessagePreviewResponse。 */
@Serializable
data class ForwardedMessagePreviewDto(
    val metadata: MessageMetadataDto? = null,
    val originalMessageId: String,
    val originalChatId: String,
    val message: String? = null,
    val messageType: String = "text",
    val sender: UserDto,
    val originalCreatedAt: String? = null,
    val attachments: List<MessagePreviewAttachmentDto> = emptyList(),
    val sticker: MessagePreviewStickerDto? = null,
    val mentions: List<MentionDto> = emptyList(),
)

/** GET /chats/{chatId}/read-receipt 响应；null 表示对方未公开或暂无回执。 */
@Serializable
data class ReadReceiptResponseDto(
    val lastReadMessageId: String? = null,
)

@Serializable
data class StickerDto(
    val id: String,
    val emoji: String = "",
    val name: String? = null,
    val description: String? = null,
    val createdAt: String? = null,
    val isFavorited: Boolean = false,
    val media: StickerMediaDto? = null,
)

@Serializable
data class StickerMediaDto(
    val id: String,
    val url: String,
    val contentType: String = "",
    val size: Long = 0,
    val width: Int? = null,
    val height: Int? = null,
)

/** 贴纸摘要（贴纸包详情 / 收藏贴纸列表项）。*/
@Serializable
data class StickerSummaryDto(
    val id: String,
    val media: StickerMediaDto,
    val emoji: String = "",
    val name: String? = null,
    val description: String? = null,
    val createdAt: String? = null,
    val isFavorited: Boolean = false,
)

@Serializable
data class StickerPackPreviewStickerDto(
    val id: String,
    val media: StickerMediaDto,
    val emoji: String = "",
)

@Serializable
data class StickerPackSummaryDto(
    val id: String,
    val ownerUid: Int = 0,
    val ownerName: String? = null,
    val name: String = "",
    val description: String? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val stickerCount: Long = 0,
    val isSubscribed: Boolean = false,
    val previewSticker: StickerPackPreviewStickerDto? = null,
    /** public | private；仅贴纸包主人可以修改。 */
    val visibility: String = "public",
)

@Serializable
data class StickerPackListResponse(
    val packs: List<StickerPackSummaryDto> = emptyList(),
)

@Serializable
data class FavoriteStickerListResponse(
    val stickers: List<StickerSummaryDto> = emptyList(),
)

@Serializable
data class StickerPackDetailResponse(
    val id: String,
    val ownerUid: Int = 0,
    val ownerName: String? = null,
    val name: String = "",
    val description: String? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val stickerCount: Long = 0,
    val isSubscribed: Boolean = false,
    val previewSticker: StickerPackPreviewStickerDto? = null,
    val visibility: String = "public",
    val stickers: List<StickerSummaryDto> = emptyList(),
)

/** GET /stickers/{sticker_id} 响应：贴纸详情（展平 StickerSummary）+ 所属贴纸包。 */
@Serializable
data class StickerDetailResponse(
    val id: String,
    val media: StickerMediaDto,
    val emoji: String = "",
    val name: String? = null,
    val description: String? = null,
    val createdAt: String? = null,
    val isFavorited: Boolean = false,
    val packs: List<StickerPackSummaryDto> = emptyList(),
)

/** 好友验证设置（GET/PUT /friends/me/settings）。mode: direct | need_message | question | forbid。 */
@Serializable
data class FriendSettingsResponse(
    val mode: String = "direct",
    val question: String? = null,
)

@Serializable
data class UpdateFriendSettingsBody(
    val mode: String,
    val question: String? = null,
)

/** 好友列表项，对应 FriendResponse。 */
@Serializable
data class FriendResponse(
    val user: MemberSummaryDto,
    val since: String? = null,
)

@Serializable
data class ListFriendsResponse(
    val friends: List<FriendResponse> = emptyList(),
)

/** 好友请求记录，对应 FriendRequestResponse。 */
@Serializable
data class FriendRequestDto(
    val id: String,
    val from: MemberSummaryDto,
    val to: MemberSummaryDto,
    val status: String = "pending",
    val createdAt: String? = null,
    val decidedAt: String? = null,
    /** 验证消息（need_message）或请求者答案（question）。 */
    val message: String? = null,
    /** 目标用户设置的问题（question 模式）。 */
    val question: String? = null,
)

/** 好友请求历史条目：服务端将请求字段展平并与 direction 并列返回。 */
@Serializable
data class FriendRequestHistoryEntryDto(
    val id: String,
    val from: MemberSummaryDto,
    val to: MemberSummaryDto,
    val status: String = "pending",
    val createdAt: String? = null,
    val decidedAt: String? = null,
    val message: String? = null,
    val question: String? = null,
    val direction: String = "incoming",
) {
    val request: FriendRequestDto
        get() = FriendRequestDto(
            id = id,
            from = from,
            to = to,
            status = status,
            createdAt = createdAt,
            decidedAt = decidedAt,
            message = message,
            question = question,
        )
}

@Serializable
data class ListFriendRequestHistoryResponse(
    val requests: List<FriendRequestHistoryEntryDto> = emptyList(),
)

@Serializable
data class PendingFriendRequestCountResponse(
    val pendingIncomingCount: Long = 0,
)

/** 目标用户的好友验证信息（GET /friends/add-info/{uid}）。 */
@Serializable
data class FriendAddInfoResponse(
    val mode: String = "direct",
    val question: String? = null,
)

/** 发送好友请求（POST /friends/requests）。 */
@Serializable
data class CreateFriendRequestBody(
    val toUid: Int,
    val message: String? = null,
)

@Serializable
data class CreateStickerPackBody(
    val name: String,
    val description: String? = null,
    /** public | private；省略时服务端按 public 处理。 */
    val visibility: String? = null,
)

@Serializable
data class AttachmentDto(
    val id: String,
    val url: String,
    val kind: String = "other",
    val size: Long = 0,
    val fileName: String = "",
    val width: Int? = null,
    val height: Int? = null,
)

@Serializable
data class ReactionReactorDto(
    val uid: Int,
    val name: String? = null,
    val avatarUrl: String? = null,
    val sortIndex: Int? = null,
)

@Serializable
data class ReactionDto(
    val emoji: String,
    val count: Long = 0,
    val reactedByMe: Boolean? = null,
    val reactors: List<ReactionReactorDto>? = null,
)

@Serializable
data class ReactionGroupDto(
    val emoji: String,
    val reactors: List<ReactionReactorDto> = emptyList(),
)

@Serializable
data class ReactionDetailResponse(
    val reactions: List<ReactionGroupDto> = emptyList(),
)

@Serializable
data class ListMessagesResponse(
    val messages: List<MessageDto> = emptyList(),
    val nextCursor: String? = null,
    val prevCursor: String? = null,
    val olderCursor: String? = null,
    val newerCursor: String? = null,
)

@Serializable
data class UploadUrlResponse(
    val attachmentId: String,
    val uploadUrl: String,
    val uploadHeaders: Map<String, String> = emptyMap(),
)

@Serializable
data class MarkReadResponse(
    val lastReadMessageId: String? = null,
    val unreadCount: Long = 0,
    /** 推进已读游标后剩余的未读 @ 提及数。 */
    val unreadMentions: Long = 0,
    /** 与已读游标无关的表态未读数（按表态游标计数）。 */
    val unreadReactions: Long = 0,
)

/** 未读 @ 提及的消息 ID（最新在前），对应后端 `UnreadMentionIdsResponse`。 */
@Serializable
data class UnreadMentionIdsResponse(
    val messageIds: List<String> = emptyList(),
)

/**
 * 有未读表态的消息 ID（最新在前）与本次快照边界，对应后端 `UnreadReactionIdsResponse`。
 *
 * `readThrough` 需要在离开会话时回传给 ack 接口，把表态游标推进到这次看到的范围。
 */
@Serializable
data class UnreadReactionIdsResponse(
    val readThrough: String? = null,
    val messageIds: List<String> = emptyList(),
)

/** 表态已读回执请求体，对应后端 `AcknowledgeReactionsBody`。 */
@Serializable
data class AcknowledgeReactionsBody(
    val readThrough: String? = null,
    val threadId: String? = null,
)

/** 表态 ack 响应：推进游标后剩余未读表态数。 */
@Serializable
data class UnreadReactionsAckResponse(
    val unreadReactions: Long = 0,
)

@Serializable
data class UnreadCountResponse(
    val unreadCount: Long = 0,
    val archivedUnreadCount: Long = 0,
    val unreadChatCount: Long = 0,
    val archivedUnreadChatCount: Long = 0,
)

/** 群组搜索列表项，对应 GroupSelectorItem。 */
@Serializable
data class GroupSelectorItem(
    val id: String,
    val name: String = "",
    val description: String? = null,
    val avatar: String? = null,
    val visibility: String = "private",
    val role: String? = null,
)

@Serializable
data class ListGroupsResponse(
    val groups: List<GroupSelectorItem> = emptyList(),
    val nextCursor: String? = null,
)

@Serializable
data class GroupInfoDto(
    val id: String,
    val name: String = "",
    val description: String? = null,
    val avatarImageId: String? = null,
    val avatar: String? = null,
    val visibility: String = "private",
    val createdAt: String? = null,
    val mutedUntil: String? = null,
    /** null 表示跟随账号默认值；true 永久静音；false 永久通知。 */
    val muteOverride: Boolean? = null,
    /** 服务端算好的最终静音状态（含账号默认值与临时静音）。 */
    val isMuted: Boolean = false,
    val myRole: String? = null,
    val kind: String = "group",
    /** DM 会话中的对端用户；普通群聊为 null。 */
    val peer: MemberSummaryDto? = null,
    /** 群级发言权限：unrestricted / threadsOnly / repliesOnly / readOnly。 */
    val speakingMode: String = SPEAKING_UNRESTRICTED,
    /** 本人的个人发言限制；非成员为 null。 */
    val mySpeakingMode: String? = null,
    /** 群级与个人限制取更严格者；管理员恒为 unrestricted；非成员为 null。 */
    val effectiveSpeakingMode: String? = null,
    /** 成员变动消息的可见范围与本人是否能看。 */
    val membershipMessagePolicy: MembershipMessagePolicyDto? = null,
) {
    /** 能否管理本群（改资料、发言权限、成员）。 */
    val canManage: Boolean get() = myRole == ROLE_ADMIN

    val isDm: Boolean get() = kind == "dm"
}

/** 群发言权限的四档取值，顺序即严格程度（越靠后越严格）。 */
object SpeakingMode {
    const val UNRESTRICTED = "unrestricted"
    const val THREADS_ONLY = "threadsOnly"
    const val REPLIES_ONLY = "repliesOnly"
    const val READ_ONLY = "readOnly"

    val all = listOf(UNRESTRICTED, THREADS_ONLY, REPLIES_ONLY, READ_ONLY)
}

const val SPEAKING_UNRESTRICTED = SpeakingMode.UNRESTRICTED
const val ROLE_ADMIN = "admin"
const val ROLE_MEMBER = "member"

/** 成员变动消息可见范围：members / admins / nobody。 */
@Serializable
data class MembershipMessagePolicyDto(
    val visibility: String = "members",
    val canView: Boolean = true,
)

/**
 * 与某个用户的关系壳（`GET /friends/{uid}`）。
 *
 * 资料页据此决定显示「解除好友 / 拉黑 / 解除拉黑」中的哪几个。
 */
@Serializable
data class FriendRelationshipDto(
    val peerUid: Int = 0,
    val isFriend: Boolean = false,
    val dmChatId: String? = null,
    /** 我拉黑了对方。 */
    val blocking: Boolean = false,
    /** 对方拉黑了我。 */
    val blockedBy: Boolean = false,
    val canDm: Boolean = false,
    val hasPendingOutgoingRequest: Boolean = false,
)

@Serializable
data class UpdateGroupSpeakingModeBody(
    val speakingMode: String,
)

@Serializable
data class GroupSpeakingModeResponseDto(
    val chatId: String,
    val speakingMode: String = SPEAKING_UNRESTRICTED,
)

@Serializable
data class UpdateMemberSpeakingModeBody(
    val speakingMode: String,
)

@Serializable
data class MemberSpeakingModeResponseDto(
    val chatId: String,
    val uid: Int,
    val role: String? = null,
    val speakingMode: String = SPEAKING_UNRESTRICTED,
    val groupSpeakingMode: String = SPEAKING_UNRESTRICTED,
    val effectiveSpeakingMode: String = SPEAKING_UNRESTRICTED,
)

@Serializable
data class UpdateMemberRoleBody(
    val role: String,
)

@Serializable
data class AddMemberBody(
    val uid: Int,
    val role: String? = null,
)

@Serializable
data class MuteBody(
    val durationSeconds: Long? = null,
)

@Serializable
data class MuteResponse(
    val mutedUntil: String? = null,
)

@Serializable
data class MemberDto(
    val uid: Int,
    val username: String? = null,
    val avatarUrl: String? = null,
    val role: String? = null,
    val joinedAt: String? = null,
    val gender: Int = 0,
    /** 个人发言限制；管理员恒为 unrestricted。 */
    val speakingMode: String = SPEAKING_UNRESTRICTED,
) {
    val isAdmin: Boolean get() = role == ROLE_ADMIN
}

@Serializable
data class ListMembersResponse(
    val members: List<MemberDto> = emptyList(),
    val nextCursor: Int? = null,
    val canManageMembers: Boolean = false,
)

@Serializable
data class ChatAttachmentDto(
    val id: String,
    val messageId: String = "",
    val messageCreatedAt: String? = null,
    val sender: UserDto? = null,
    val url: String = "",
    val kind: String = "other",
    val size: Long = 0,
    val fileName: String = "",
    val width: Int? = null,
    val height: Int? = null,
    val order: Int = 0,
)

@Serializable
data class ListChatAttachmentsResponse(
    val attachments: List<ChatAttachmentDto> = emptyList(),
    val olderCursor: String? = null,
    val newerCursor: String? = null,
)

@Serializable
data class SavedAttachmentSnapshotDto(
    val id: String,
    val url: String = "",
    val kind: String = "other",
    val size: Long = 0,
    val fileName: String = "",
    val width: Int? = null,
    val height: Int? = null,
    val order: Int = 0,
)

@Serializable
data class SavedSenderSnapshotDto(
    val uid: Int = 0,
    val name: String? = null,
    val avatarUrl: String? = null,
    val gender: Int = 0,
)

@Serializable
data class SavedChatSnapshotDto(
    val id: String = "",
    val name: String = "",
    val avatarUrl: String? = null,
)

@Serializable
data class SavedMessageDto(
    val id: String,
    val originalChatId: String = "",
    val originalThreadRootId: String? = null,
    val originalMessageId: String = "",
    val originalReplyToMessageId: String? = null,
    val originalSenderUid: Int = 0,
    val originalCreatedAt: String? = null,
    val savedAt: String? = null,
    val message: String? = null,
    val messageType: String = "text",
    val attachments: List<SavedAttachmentSnapshotDto> = emptyList(),
    val sticker: MessagePreviewStickerDto? = null,
    val mentions: List<MentionDto> = emptyList(),
    val sender: SavedSenderSnapshotDto? = null,
    val chat: SavedChatSnapshotDto? = null,
    val canLocateContext: Boolean = false,
)

@Serializable
data class ListSavedMessagesResponse(
    val savedMessages: List<SavedMessageDto> = emptyList(),
    val nextCursor: String? = null,
)

/** 申请附件预签名上传地址的请求体。 */
@Serializable
data class UploadUrlRequest(
    val filename: String,
    val contentType: String,
    val size: Long,
    val width: Int? = null,
    val height: Int? = null,
    val order: Int? = null,
)

/** 发送消息请求体，对应 CreateMessageBody。 */
@Serializable
data class CreateMessageBody(
    val message: String? = null,
    val messageType: String = "text",
    val stickerId: String? = null,
    val clientGeneratedId: String,
    val replyToId: String? = null,
    val replyRootId: String? = null,
    val attachmentIds: List<String> = emptyList(),
    /** 消息元数据（当前仅链接预览）；省略时不抓取预览。 */
    val metadata: MessageMetadataInputDto? = null,
)

/** WebSocket 事件信封：{ "type": "...", "payload": { ... } }。 */
@Serializable
data class WsEnvelope(
    val type: String,
    val payload: JsonElement? = null,
)

@Serializable
data class ReactionUpdateDto(
    val messageId: String,
    val chatId: String,
    val reactions: List<ReactionDto> = emptyList(),
)

@Serializable
data class ThreadUpdateDto(
    val threadRootId: String,
    val chatId: String,
    val lastReplyAt: String? = null,
    val replyCount: Long = 0,
)

@Serializable
data class ChatArchiveStateDto(
    val chatId: String,
    val archived: Boolean = false,
    val mutedUntil: String? = null,
)

@Serializable
data class BulkDeletedDto(
    val chatId: String,
    val messageIds: List<String> = emptyList(),
    /** 中间批次为 false；元数据与已读游标对齐完成后为 true。 */
    val complete: Boolean? = null,
    /** 被删除消息所属的话题根 ID；仅话题内的批量删除会携带。 */
    val threadRootIds: List<String>? = null,
)

@Serializable
data class PresenceUpdateDto(
    val activeConnections: Long = 0,
)

/** 置顶消息，对应 PinResponse。 */
@Serializable
data class PinDto(
    val id: String,
    val chatId: String,
    val message: MessageDto,
    val pinnedBy: Int = 0,
    val pinnedAt: String? = null,
    val expiresAt: String? = null,
)

@Serializable
data class ListPinsResponse(
    val pins: List<PinDto> = emptyList(),
)

@Serializable
data class CreatePinBody(
    val messageId: String,
)

/** 新建群聊请求与响应。 */
@Serializable
data class CreateChatBody(
    val name: String? = null,
)

@Serializable
data class CreateChatResponse(
    val id: String,
    val name: String? = null,
    val createdAt: String? = null,
)

/** 更新群资料（管理员）。 */
@Serializable
data class UpdateGroupBody(
    val name: String? = null,
    val description: String? = null,
    val avatarImageId: String? = null,
    /** 群可见性（public / private）；DM 不适用。 */
    val visibility: String? = null,
    /** 成员变动消息可见范围：members / admins / nobody。 */
    val membershipMessageVisibility: String? = null,
)

@Serializable
data class GroupAvatarUploadUrlRequest(
    val filename: String,
    val contentType: String,
    val size: Long,
    val width: Int? = null,
    val height: Int? = null,
)

@Serializable
data class GroupAvatarUploadUrlResponse(
    val imageId: String,
    val uploadUrl: String,
    val uploadHeaders: Map<String, String> = emptyMap(),
)

/** 邀请码列表 / 创建。 */
@Serializable
data class ListInvitesResponse(
    val invites: List<InviteResponse> = emptyList(),
)

@Serializable
data class CreateInviteBody(
    val chatId: String,
    val inviteType: String = "generic",
    val targetUid: Int? = null,
    val requiredChatId: String? = null,
    val expiresAt: String? = null,
)

@Serializable
data class SendInviteMessageBody(
    val sourceChatId: String,
    val destinationChatId: String,
    val inviteId: String? = null,
    val expiresAt: String? = null,
    val clientGeneratedId: String,
)

/** 贴纸包排序同步。 */
@Serializable
data class UpdateStickerPackOrderItemBody(
    val stickerPackId: String,
    val lastUsedOn: Long,
    val isAutoSort: Boolean? = null,
)

@Serializable
data class UpdateStickerPackOrderRequest(
    val order: List<UpdateStickerPackOrderItemBody> = emptyList(),
)

/** 推送订阅请求体；Android 端固定使用 FCM。 */
@Serializable
data class PushSubscribeBody(
    val provider: String,
    val deviceToken: String,
)

/** 取消推送订阅请求体；Android 端固定使用 FCM。 */
@Serializable
data class PushUnsubscribeBody(
    val provider: String,
    val deviceToken: String,
)

/** 后端推送订阅状态（开发者设置里的 FCM 状态详情使用）。 */
@Serializable
data class PushSubscriptionStatusResponse(
    val hasActiveSubscription: Boolean = false,
    val hasMatchingSubscription: Boolean? = null,
    val hasMatchingEndpoint: Boolean? = null,
)
