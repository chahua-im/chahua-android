package net.paigu.chahua.data.realtime

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import net.paigu.chahua.data.models.ListMessagesResponse
import net.paigu.chahua.data.models.MessageDto

/**
 * RPC 通道使用的线上数据结构。
 *
 * 字段名与后端 DTO 一一对应（camelCase；Snowflake ID 为十进制字符串）。
 * 这些结构只服务实时通道，不进入 REST 模型，避免两种协议的字段互相污染。
 */

// ---- session.open ----

@Serializable
data class SessionOpenResult(
    val protocolVersion: Int = 0,
    val authenticated: Boolean = false,
    val uid: Int? = null,
    val clientId: String? = null,
    /** 服务端在认证结果中回显 `messageSync: 1` 才代表可以启用消息增量同步。 */
    val messageSync: Int? = null,
) {
    val syncEnabled: Boolean get() = messageSync == RpcProtocol.VERSION
}

@Serializable
data class EmptyResult(val unused: JsonElement? = null)

@Serializable
data class AppStateParams(val state: String)

// ---- message sync ----

@Serializable
data class MessageSyncHello(val version: Int = 0)

@Serializable
data class MessageSyncResumed(val unused: JsonElement? = null)

@Serializable
data class MessageSyncChat(
    val chatId: String,
    val cursor: String? = null,
)

@Serializable
data class MessageSyncResumeParams(
    val chats: List<MessageSyncChat> = emptyList(),
    val last: Boolean,
    val priorityChatId: String? = null,
)

@Serializable
data class MessageSyncPageParams(
    /** 无符号 64 位请求 id；由客户端自增分配并与 `messageSyncPageResult` 相关。 */
    val requestId: Long,
    val chatId: String,
    val threadId: String? = null,
    val before: String? = null,
    val after: String? = null,
    val around: String? = null,
    val max: Int? = null,
)

/** 一条同步变更：`kind` 为 `upsert` 或 `delete`。 */
@Serializable
data class MessageSyncChange(
    val kind: String,
    /** 仅 upsert：消息是否第一次出现在该会话的可见时间线中。 */
    val appeared: Boolean = false,
    /** 仅 upsert：消息当前视角下的完整状态。 */
    val message: MessageDto? = null,
    /** 仅 delete。 */
    val messageId: String? = null,
    /** 仅 delete；主时间线消息为 null。 */
    val threadRootId: String? = null,
) {
    val isUpsert: Boolean get() = kind == "upsert"
    val isDelete: Boolean get() = kind == "delete"
}

@Serializable
data class MessageSyncBatch(
    val chatId: String,
    val from: String,
    val to: String,
    val changes: List<MessageSyncChange> = emptyList(),
)

@Serializable
data class MessageSyncReady(
    val chatId: String,
    val cursor: String,
)

/** 重置原因；`visibilityChanged` / `invalidCursor` / `epochChanged` 时旧本地窗口不可信。 */
@Serializable
data class MessageSyncReset(
    val chatId: String,
    val cursor: String,
    val reason: String = "noBaseline",
) {
    val requiresWindowReload: Boolean
        get() = reason == "visibilityChanged" ||
            reason == "invalidCursor" ||
            reason == "epochChanged"

    val requiresPurge: Boolean get() = requiresWindowReload
}

@Serializable
data class MessageSyncRevoked(val chatId: String)

@Serializable
data class MessageSyncPageResult(
    val requestId: Long,
    val chatId: String,
    /** 页面快照对应的已安装游标；不可访问/未附加时两个字段均为 null。 */
    val at: String? = null,
    val page: ListMessagesResponse? = null,
)

// ---- conversations.watchUnread / watchStates ----

/** 与会话引用相关的分类；服务端枚举序列化为 camelCase。 */
object ConversationCategory {
    const val GROUP = "group"
    const val DM = "dm"
    const val GROUP_THREAD = "groupThread"
    const val DM_THREAD = "dmThread"
}

@Serializable
data class ConversationRef(
    val chatId: String,
    val threadId: String? = null,
) {
    val key: String get() = "$chatId:${threadId.orEmpty()}"
}

@Serializable
data class ConversationSelector(
    val categories: List<String> = emptyList(),
    /** 与 categories 取并集；成员/订阅/归档条件仍然生效。 */
    val include: List<ConversationRef> = emptyList(),
    /** 优先级高于 categories 与 include。 */
    val exclude: List<ConversationRef> = emptyList(),
    val archived: Boolean = false,
)

/** 一个统计视图；[key] 由客户端定义，用于把多次发布合并到同一份快照。 */
@Serializable
data class ConversationView(
    val key: String,
    val selector: ConversationSelector,
)

@Serializable
data class ConversationsWatchUnreadParams(
    val requestId: Long,
    val views: List<ConversationView> = emptyList(),
    val appBadge: Boolean = false,
)

@Serializable
data class ConversationsWatchStatesParams(
    val requestId: Long,
    val conversations: List<ConversationRef> = emptyList(),
)

@Serializable
data class ConversationUnreadSummary(
    val key: String = "",
    /** 未读数（含静音会话），上限 1000。 */
    val unreadMessageCount: Long = 0,
    /** 未读数（不含静音会话，含私聊与话题），上限 1000。 */
    val unreadUnmutedMessageCount: Long = 0,
    val unreadConversationCount: Long = 0,
    val unreadUnmutedConversationCount: Long = 0,
    /** 未读群组提及/回复（含静音），上限 1000。 */
    val unreadAttentionCount: Long = 0,
    /** 用于 tab / 标题角标：未静音的群组提及/回复数，上限 1000。 */
    val unreadUnmutedAttentionCount: Long = 0,
)

@Serializable
data class MainUnreadChat(
    val chatId: String,
    val unreadCount: Long = 0,
)

@Serializable
data class MainUnread(
    val showUnreadMessageCount: Boolean = false,
    val chats: List<MainUnreadChat> = emptyList(),
)

/**
 * 未读汇总的绝对快照 / 增量。
 *
 * [full] = true 时整体替换（包括空列表）；false 时按 [ConversationUnreadSummary.key] 合并。
 * [appBadgeCount] 与 [mainUnread] 仅在请求了 `appBadge` 时出现。
 */
@Serializable
data class ConversationUnreadPayload(
    val requestId: Long,
    val full: Boolean = false,
    val summaries: List<ConversationUnreadSummary> = emptyList(),
    val appBadgeCount: Long? = null,
    val mainUnread: MainUnread? = null,
)

@Serializable
data class ConversationUnreadErrorPayload(val requestId: Long)

/** 一个显式监视会话的绝对状态。 */
@Serializable
data class ConversationState(
    val chatId: String,
    val threadId: String? = null,
    val accessible: Boolean = false,
    val lastReadMessageId: String? = null,
    val unreadCount: Long = 0,
    val unreadMentions: Long = 0,
    val unreadReactions: Long = 0,
) {
    val key: String get() = "$chatId:${threadId.orEmpty()}"
}

@Serializable
data class ConversationStatesPayload(
    val requestId: Long,
    val full: Boolean = false,
    val states: List<ConversationState> = emptyList(),
)

@Serializable
data class ConversationStatesErrorPayload(val requestId: Long)

// ---- session lifecycle notifications (RPC-only) ----

object SessionNotification {
    const val INVALIDATED = "session.invalidated"
    const val UNAVAILABLE = "session.unavailable"
}

@Serializable
data class SessionLifecyclePayload(
    /** `revoked` / `authLookupUnavailable` / `messageSyncUnavailable`。 */
    val reason: String = "",
)

// ---- presence ----

/** 单个用户隐私过滤后的在线状态；隐藏时只有 bucket 且 `online=false`。 */
@Serializable
data class UserPresence(
    val uid: Int,
    val online: Boolean = false,
    /** 仅在“精确可见”且无活动连接、且最后连接处于离开宽限期时出现。 */
    val away: Boolean? = null,
    val lastSeenAt: String? = null,
    /** `recently` / `withinWeek` / `withinMonth` / `longAgo`。 */
    val lastSeenBucket: String? = null,
)

/** 一个普通群的聚合在线状态。 */
@Serializable
data class GroupPresenceSnapshot(
    val chatId: String,
    val memberCount: Int = 0,
    val onlineCount: Int = 0,
)

/** `watchPresence` 的绝对快照；`requestId` 仅在客户端提供了关联 id 时回显。 */
@Serializable
data class PresenceSnapshot(
    val requestId: Long? = null,
    val users: List<UserPresence> = emptyList(),
    val groups: List<GroupPresenceSnapshot> = emptyList(),
)

/** `presenceUpdate`：当前用户所有连接的聚合活动数。 */
@Serializable
data class PresenceUpdate(val activeConnections: Int = 0)

// ---- legacy server events (delivered as `events.<type>` over RPC) ----

/**
 * 服务端事件名。完整清单由后端 `dto/ws.rs::server_ws_messages!` 维护；
 * 这里只列客户端需要按名字分派的类型，未知类型被安全忽略。
 */
object WsEventType {
    const val CHAT_MEMBERSHIP_CHANGED = "chatMembershipChanged"
    const val MEMBERSHIP_MESSAGE_POLICY_CHANGED = "membershipMessagePolicyChanged"
    const val MESSAGE = "message"
    const val MESSAGE_UPDATED = "messageUpdated"
    const val MESSAGE_DELETED = "messageDeleted"
    const val MESSAGES_BULK_DELETED = "messagesBulkDeleted"
    const val REACTION_UPDATED = "reactionUpdated"
    const val MESSAGE_SYNC_HELLO = "messageSyncHello"
    const val MESSAGE_SYNC_BATCH = "messageSyncBatch"
    const val MESSAGE_SYNC_READY = "messageSyncReady"
    const val MESSAGE_SYNC_RESET = "messageSyncReset"
    const val MESSAGE_SYNC_REVOKED = "messageSyncRevoked"
    const val MESSAGE_SYNC_PAGE_RESULT = "messageSyncPageResult"
    const val MESSAGE_SYNC_RESUMED = "messageSyncResumed"
    const val PRESENCE_UPDATE = "presenceUpdate"
    const val PRESENCE_SNAPSHOT = "presenceSnapshot"
    const val CONVERSATION_UNREAD = "conversationUnread"
    const val CONVERSATION_STATES = "conversationStates"
    const val CONVERSATION_STATES_ERROR = "conversationStatesError"
    const val CONVERSATION_UNREAD_ERROR = "conversationUnreadError"
    const val THREAD_UPDATE = "threadUpdate"
    const val THREAD_MEMBERSHIP_CHANGED = "threadMembershipChanged"
    const val CHAT_ARCHIVE_STATE_CHANGED = "chatArchiveStateChanged"
    const val NOTIFICATION_EXCEPTIONS_CLEARED = "notificationExceptionsCleared"
    const val NOTIFICATION_SETTINGS_CHANGED = "notificationSettingsChanged"
    const val CHAT_SETTINGS_CHANGED = "chatSettingsChanged"
    const val CHAT_NOTIFICATION_SETTING_CHANGED = "chatNotificationSettingChanged"
    const val GROUP_SPEAKING_MODE_CHANGED = "groupSpeakingModeChanged"
    const val MEMBER_SPEAKING_MODE_CHANGED = "memberSpeakingModeChanged"
    const val READ_RECEIPT_CHANGED = "readReceiptChanged"
    const val PIN_ADDED = "pinAdded"
    const val THREAD_PIN_ADDED = "threadPinAdded"
    const val PIN_REMOVED = "pinRemoved"
    const val THREAD_PIN_REMOVED = "threadPinRemoved"
    const val STICKER_PACK_ORDER_UPDATED = "stickerPackOrderUpdated"
    const val FRIEND_REQUEST_RECEIVED = "friendRequestReceived"
    const val FRIEND_REQUEST_RESOLVED = "friendRequestResolved"
    const val FRIENDSHIP_REMOVED = "friendshipRemoved"
    const val NOTIFICATION = "notification"
}
