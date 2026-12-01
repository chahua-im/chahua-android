package net.paigu.chahua.data.models

import kotlinx.serialization.Serializable

/**
 * 后端实时事件（`dto/ws.rs::server_ws_messages!`）中「无现成 DTO 可复用」的 payload。
 *
 * 约定：
 * - 字段名与后端 DTO 一一对应（camelCase；Snowflake ID 为十进制字符串）；
 * - 后端必填字段保持必填（缺字段解码失败 → 事件安全降级为 Unknown）；
 * - 后端可缺省 / 可空字段给默认值，保证服务端向前兼容。
 */

/** `chatMembershipChanged`：成员关系变化后让客户端刷新会话列表。 */
@Serializable
data class ChatMembershipChangedPayload(
    val chatId: String,
)

/**
 * `membershipMessagePolicyChanged`：会话成员消息可见策略变化。
 *
 * 后端 `dto/groups.rs::MembershipMessagePolicyChanged` 目前只携带 chatId，客户端收到后重新拉取。
 */
@Serializable
data class MembershipMessagePolicyChangedPayload(
    val chatId: String,
)

/** `pinAdded` / `threadPinAdded` / `pinRemoved` / `threadPinRemoved` 的 payload，对应 PinUpdatePayload。 */
@Serializable
data class PinUpdatePayload(
    val chatId: String,
    val pinId: String,
    val messageId: String,
    /** 话题内消息的置顶携带话题根 ID；主时间线置顶为空。 */
    val threadRootId: String? = null,
    /** 新增时携带完整置顶对象；移除时为空。 */
    val pin: PinDto? = null,
)

/**
 * `readReceiptChanged`：只做缓存失效，不携带对方的已读游标（游标仍走 HTTP）。
 *
 * [privacyChanged] 为 true 时客户端应先清除已渲染的回执，等待重新拉取。
 */
@Serializable
data class ReadReceiptChangedPayload(
    val chatId: String,
    val privacyChanged: Boolean? = null,
    /** 推进了游标的读取方 uid；旧服务端 / 隐私失效时为空。 */
    val readerUid: Int? = null,
    val threadRootId: String? = null,
)

/** `chatSettingsChanged`：账号级显示偏好（绝对快照），对应 ChatSettings。 */
@Serializable
data class ChatSettingsPayload(
    val showMembershipMessages: Boolean,
    val showUnreadMessageCount: Boolean,
)

/** `chatNotificationSettingChanged`：单个会话的通知设置，对应 ChatNotificationSettingResponse。 */
@Serializable
data class ChatNotificationSettingPayload(
    val chatId: String,
    /** group | dm。 */
    val kind: String,
    val archived: Boolean,
    val mutedUntil: String? = null,
    val muteOverride: Boolean? = null,
    val isMuted: Boolean,
)

/** `notificationSettingsChanged`：账号级通知默认值，对应 NotificationSettingsResponse。 */
@Serializable
data class NotificationSettingsPayload(
    val muteGroupChatsByDefault: Boolean,
    val muteDirectChatsByDefault: Boolean,
)

/** `notificationExceptionsCleared`：通知例外被整体清除，对应 NotificationExceptionsCleared。 */
@Serializable
data class NotificationExceptionsClearedPayload(
    val kind: String,
    val chatIds: List<String> = emptyList(),
)

/** `groupSpeakingModeChanged`：群发言模式变化，对应 GroupSpeakingModeResponse。 */
@Serializable
data class GroupSpeakingModePayload(
    val chatId: String,
    /** unrestricted | threadsOnly | repliesOnly | readOnly。 */
    val speakingMode: String,
)

/** `memberSpeakingModeChanged`：成员发言模式变化，对应 MemberSpeakingModeResponse。 */
@Serializable
data class MemberSpeakingModePayload(
    val chatId: String,
    val uid: Int,
    /** member | admin。 */
    val role: String,
    /** unrestricted | threadsOnly | repliesOnly | readOnly。 */
    val speakingMode: String,
    val groupSpeakingMode: String,
    val effectiveSpeakingMode: String,
)

/** `threadMembershipChanged`：话题订阅的绝对状态；旧服务端省略 status。 */
@Serializable
data class ThreadMembershipChangedPayload(
    val threadRootId: String,
    val chatId: String,
    val status: ThreadSubscriptionStatusDto? = null,
)

/** 话题订阅状态，对应 ThreadSubscriptionStatusResponse。 */
@Serializable
data class ThreadSubscriptionStatusDto(
    val subscribed: Boolean,
    val archived: Boolean,
)

/** `stickerPackOrderUpdated`：贴纸包排序的绝对快照。 */
@Serializable
data class StickerPackOrderUpdatedPayload(
    val order: List<StickerPackOrderItemDto> = emptyList(),
)

/** `friendRequestReceived`：收到新的好友请求。 */
@Serializable
data class FriendRequestReceivedPayload(
    val fromUid: Int,
)

/** `friendRequestResolved`：好友请求被处理；status: pending | archived | accepted | rejected。 */
@Serializable
data class FriendRequestResolvedPayload(
    val requestId: String,
    val status: String,
    /** 接受 / 拒绝该请求的用户 uid。 */
    val byUid: Int,
)

/** `friendshipRemoved`：好友关系被移除。 */
@Serializable
data class FriendshipRemovedPayload(
    val actorUid: Int,
)

/** `notification`：定向提及 / 回复 / 表态通知。 */
@Serializable
data class NotificationEventPayload(
    /** mention | reply | reaction。 */
    val notificationType: String,
    val chatId: String,
    val messageId: String,
    val threadRootId: String? = null,
    val actorUid: Int,
    val actorName: String? = null,
)
