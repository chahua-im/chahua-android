package net.paigu.chahua.data.realtime

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.decodeFromJsonElement
import net.paigu.chahua.data.ApiJson
import net.paigu.chahua.data.models.BulkDeletedDto
import net.paigu.chahua.data.models.ChatArchiveStateDto
import net.paigu.chahua.data.models.ChatMembershipChangedPayload
import net.paigu.chahua.data.models.ChatNotificationSettingPayload
import net.paigu.chahua.data.models.ChatSettingsPayload
import net.paigu.chahua.data.models.FriendRequestReceivedPayload
import net.paigu.chahua.data.models.FriendRequestResolvedPayload
import net.paigu.chahua.data.models.FriendshipRemovedPayload
import net.paigu.chahua.data.models.GroupSpeakingModePayload
import net.paigu.chahua.data.models.MemberSpeakingModePayload
import net.paigu.chahua.data.models.MembershipMessagePolicyChangedPayload
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.data.models.NotificationEventPayload
import net.paigu.chahua.data.models.NotificationExceptionsClearedPayload
import net.paigu.chahua.data.models.NotificationSettingsPayload
import net.paigu.chahua.data.models.PinUpdatePayload
import net.paigu.chahua.data.models.ReactionUpdateDto
import net.paigu.chahua.data.models.ReadReceiptChangedPayload
import net.paigu.chahua.data.models.StickerPackOrderUpdatedPayload
import net.paigu.chahua.data.models.ThreadMembershipChangedPayload
import net.paigu.chahua.data.models.ThreadUpdateDto

// 与事件子类型同名的 payload 类型使用文件级别名，避免类名在自己的构造参数里被遮蔽。
private typealias MessageSyncHelloPayload = MessageSyncHello
private typealias MessageSyncBatchPayload = MessageSyncBatch
private typealias MessageSyncReadyPayload = MessageSyncReady
private typealias MessageSyncResetPayload = MessageSyncReset
private typealias MessageSyncRevokedPayload = MessageSyncRevoked
private typealias MessageSyncPageResultPayload = MessageSyncPageResult
private typealias MessageSyncResumedPayload = MessageSyncResumed
private typealias PresenceUpdatePayloadDto = PresenceUpdate
private typealias PresenceSnapshotPayloadDto = PresenceSnapshot

/**
 * 后端 `dto/ws.rs::server_ws_messages!` 中每种服务端事件的类型化表示。
 *
 * RPC 通道把事件编码为 `{"method":"events.<type>","params":<payload>}` 通知；
 * [RealtimeEvents.decode] 接收去掉 `events.` 前缀的 type 与 params，返回对应子类型。
 *
 * 只有 [Unknown] 表示未知事件或 payload 解析失败，调用方应安全忽略。
 */
sealed interface RealtimeEvent {

    /** 未知事件（或已知事件但 payload 解析失败）：保留原始类型与 payload 便于日志排查。 */
    data class Unknown(val type: String, val params: JsonElement? = null) : RealtimeEvent

    // ---- 成员关系 / 消息 ----

    data class ChatMembershipChanged(val payload: ChatMembershipChangedPayload) : RealtimeEvent

    data class MembershipMessagePolicyChanged(
        val payload: MembershipMessagePolicyChangedPayload,
    ) : RealtimeEvent

    data class Message(val payload: MessageDto) : RealtimeEvent

    data class MessageUpdated(val payload: MessageDto) : RealtimeEvent

    data class MessageDeleted(val payload: MessageDto) : RealtimeEvent

    data class MessagesBulkDeleted(val payload: BulkDeletedDto) : RealtimeEvent

    data class ReactionUpdated(val payload: ReactionUpdateDto) : RealtimeEvent

    // ---- 消息增量同步（消息同步管理器也会直接消费；解码器仍需可用） ----

    data class MessageSyncHello(val payload: MessageSyncHelloPayload) : RealtimeEvent

    data class MessageSyncBatch(val payload: MessageSyncBatchPayload) : RealtimeEvent

    data class MessageSyncReady(val payload: MessageSyncReadyPayload) : RealtimeEvent

    data class MessageSyncReset(val payload: MessageSyncResetPayload) : RealtimeEvent

    data class MessageSyncRevoked(val payload: MessageSyncRevokedPayload) : RealtimeEvent

    data class MessageSyncPageResult(val payload: MessageSyncPageResultPayload) : RealtimeEvent

    data class MessageSyncResumed(val payload: MessageSyncResumedPayload) : RealtimeEvent

    // ---- 在线状态 ----

    data class PresenceUpdate(val payload: PresenceUpdatePayloadDto) : RealtimeEvent

    data class PresenceSnapshot(val payload: PresenceSnapshotPayloadDto) : RealtimeEvent

    // ---- 会话未读 / 会话状态（conversation watch 也会直接消费） ----

    data class ConversationUnread(val payload: ConversationUnreadPayload) : RealtimeEvent

    data class ConversationStates(val payload: ConversationStatesPayload) : RealtimeEvent

    data class ConversationStatesError(val payload: ConversationUnreadErrorPayload) : RealtimeEvent

    data class ConversationUnreadError(val payload: ConversationUnreadErrorPayload) : RealtimeEvent

    // ---- 话题 / 归档 ----

    data class ThreadUpdate(val payload: ThreadUpdateDto) : RealtimeEvent

    data class ThreadMembershipChanged(val payload: ThreadMembershipChangedPayload) : RealtimeEvent

    data class ChatArchiveStateChanged(val payload: ChatArchiveStateDto) : RealtimeEvent

    // ---- 设置 ----

    data class NotificationExceptionsCleared(
        val payload: NotificationExceptionsClearedPayload,
    ) : RealtimeEvent

    data class NotificationSettingsChanged(val payload: NotificationSettingsPayload) : RealtimeEvent

    data class ChatSettingsChanged(val payload: ChatSettingsPayload) : RealtimeEvent

    data class ChatNotificationSettingChanged(
        val payload: ChatNotificationSettingPayload,
    ) : RealtimeEvent

    // ---- 发言权限 ----

    data class GroupSpeakingModeChanged(val payload: GroupSpeakingModePayload) : RealtimeEvent

    data class MemberSpeakingModeChanged(val payload: MemberSpeakingModePayload) : RealtimeEvent

    // ---- 已读回执 / 置顶 ----

    data class ReadReceiptChanged(val payload: ReadReceiptChangedPayload) : RealtimeEvent

    data class PinAdded(val payload: PinUpdatePayload) : RealtimeEvent

    data class ThreadPinAdded(val payload: PinUpdatePayload) : RealtimeEvent

    data class PinRemoved(val payload: PinUpdatePayload) : RealtimeEvent

    data class ThreadPinRemoved(val payload: PinUpdatePayload) : RealtimeEvent

    data class StickerPackOrderUpdated(val payload: StickerPackOrderUpdatedPayload) : RealtimeEvent

    // ---- 好友 / 定向通知 ----

    data class FriendRequestReceived(val payload: FriendRequestReceivedPayload) : RealtimeEvent

    data class FriendRequestResolved(val payload: FriendRequestResolvedPayload) : RealtimeEvent

    data class FriendshipRemoved(val payload: FriendshipRemovedPayload) : RealtimeEvent

    data class Notification(val payload: NotificationEventPayload) : RealtimeEvent
}

/**
 * 服务端事件解码器。
 *
 * 真值源是后端 `dto/ws.rs::server_ws_messages!`；新增事件时两边必须同步。
 * 解码使用 [ApiJson.instance]（ignoreUnknownKeys / isLenient / coerceInputValues /
 * explicitNulls=false），服务端多出的字段不会导致失败。
 */
object RealtimeEvents {

    /**
     * 把一条服务端事件解码为类型化事件。
     *
     * @param type 事件类型，即 RPC 通知 `events.<type>` 去掉 `events.` 前缀后的部分。
     * @param params 通知的 params（即后端的 payload 对象）；可为 `null`。
     * @return 已知且可解析的事件；未知类型或解析失败返回 [RealtimeEvent.Unknown]。
     */
    fun decode(type: String, params: JsonElement?): RealtimeEvent {
        val event: RealtimeEvent? = when (type) {
            WsEventType.CHAT_MEMBERSHIP_CHANGED ->
                decodePayload<ChatMembershipChangedPayload>(params)
                    ?.let { RealtimeEvent.ChatMembershipChanged(it) }

            WsEventType.MEMBERSHIP_MESSAGE_POLICY_CHANGED ->
                decodePayload<MembershipMessagePolicyChangedPayload>(params)
                    ?.let { RealtimeEvent.MembershipMessagePolicyChanged(it) }

            WsEventType.MESSAGE ->
                decodePayload<MessageDto>(params)?.let { RealtimeEvent.Message(it) }

            WsEventType.MESSAGE_UPDATED ->
                decodePayload<MessageDto>(params)?.let { RealtimeEvent.MessageUpdated(it) }

            WsEventType.MESSAGE_DELETED ->
                decodePayload<MessageDto>(params)?.let { RealtimeEvent.MessageDeleted(it) }

            WsEventType.MESSAGES_BULK_DELETED ->
                decodePayload<BulkDeletedDto>(params)?.let { RealtimeEvent.MessagesBulkDeleted(it) }

            WsEventType.REACTION_UPDATED ->
                decodePayload<ReactionUpdateDto>(params)?.let { RealtimeEvent.ReactionUpdated(it) }

            WsEventType.MESSAGE_SYNC_HELLO ->
                decodePayload<MessageSyncHelloPayload>(params)
                    ?.let { RealtimeEvent.MessageSyncHello(it) }

            WsEventType.MESSAGE_SYNC_BATCH ->
                decodePayload<MessageSyncBatchPayload>(params)
                    ?.let { RealtimeEvent.MessageSyncBatch(it) }

            WsEventType.MESSAGE_SYNC_READY ->
                decodePayload<MessageSyncReadyPayload>(params)
                    ?.let { RealtimeEvent.MessageSyncReady(it) }

            WsEventType.MESSAGE_SYNC_RESET ->
                decodePayload<MessageSyncResetPayload>(params)
                    ?.let { RealtimeEvent.MessageSyncReset(it) }

            WsEventType.MESSAGE_SYNC_REVOKED ->
                decodePayload<MessageSyncRevokedPayload>(params)
                    ?.let { RealtimeEvent.MessageSyncRevoked(it) }

            WsEventType.MESSAGE_SYNC_PAGE_RESULT ->
                decodePayload<MessageSyncPageResultPayload>(params)
                    ?.let { RealtimeEvent.MessageSyncPageResult(it) }

            WsEventType.MESSAGE_SYNC_RESUMED ->
                decodePayload<MessageSyncResumedPayload>(params)
                    ?.let { RealtimeEvent.MessageSyncResumed(it) }

            WsEventType.PRESENCE_UPDATE ->
                decodePayload<PresenceUpdatePayloadDto>(params)
                    ?.let { RealtimeEvent.PresenceUpdate(it) }

            WsEventType.PRESENCE_SNAPSHOT ->
                decodePayload<PresenceSnapshotPayloadDto>(params)
                    ?.let { RealtimeEvent.PresenceSnapshot(it) }

            WsEventType.CONVERSATION_UNREAD ->
                decodePayload<ConversationUnreadPayload>(params)
                    ?.let { RealtimeEvent.ConversationUnread(it) }

            WsEventType.CONVERSATION_STATES ->
                decodePayload<ConversationStatesPayload>(params)
                    ?.let { RealtimeEvent.ConversationStates(it) }

            WsEventType.CONVERSATION_STATES_ERROR ->
                decodePayload<ConversationUnreadErrorPayload>(params)
                    ?.let { RealtimeEvent.ConversationStatesError(it) }

            WsEventType.CONVERSATION_UNREAD_ERROR ->
                decodePayload<ConversationUnreadErrorPayload>(params)
                    ?.let { RealtimeEvent.ConversationUnreadError(it) }

            WsEventType.THREAD_UPDATE ->
                decodePayload<ThreadUpdateDto>(params)?.let { RealtimeEvent.ThreadUpdate(it) }

            WsEventType.THREAD_MEMBERSHIP_CHANGED ->
                decodePayload<ThreadMembershipChangedPayload>(params)
                    ?.let { RealtimeEvent.ThreadMembershipChanged(it) }

            WsEventType.CHAT_ARCHIVE_STATE_CHANGED ->
                decodePayload<ChatArchiveStateDto>(params)
                    ?.let { RealtimeEvent.ChatArchiveStateChanged(it) }

            WsEventType.NOTIFICATION_EXCEPTIONS_CLEARED ->
                decodePayload<NotificationExceptionsClearedPayload>(params)
                    ?.let { RealtimeEvent.NotificationExceptionsCleared(it) }

            WsEventType.NOTIFICATION_SETTINGS_CHANGED ->
                decodePayload<NotificationSettingsPayload>(params)
                    ?.let { RealtimeEvent.NotificationSettingsChanged(it) }

            WsEventType.CHAT_SETTINGS_CHANGED ->
                decodePayload<ChatSettingsPayload>(params)
                    ?.let { RealtimeEvent.ChatSettingsChanged(it) }

            WsEventType.CHAT_NOTIFICATION_SETTING_CHANGED ->
                decodePayload<ChatNotificationSettingPayload>(params)
                    ?.let { RealtimeEvent.ChatNotificationSettingChanged(it) }

            WsEventType.GROUP_SPEAKING_MODE_CHANGED ->
                decodePayload<GroupSpeakingModePayload>(params)
                    ?.let { RealtimeEvent.GroupSpeakingModeChanged(it) }

            WsEventType.MEMBER_SPEAKING_MODE_CHANGED ->
                decodePayload<MemberSpeakingModePayload>(params)
                    ?.let { RealtimeEvent.MemberSpeakingModeChanged(it) }

            WsEventType.READ_RECEIPT_CHANGED ->
                decodePayload<ReadReceiptChangedPayload>(params)
                    ?.let { RealtimeEvent.ReadReceiptChanged(it) }

            WsEventType.PIN_ADDED ->
                decodePayload<PinUpdatePayload>(params)?.let { RealtimeEvent.PinAdded(it) }

            WsEventType.THREAD_PIN_ADDED ->
                decodePayload<PinUpdatePayload>(params)?.let { RealtimeEvent.ThreadPinAdded(it) }

            WsEventType.PIN_REMOVED ->
                decodePayload<PinUpdatePayload>(params)?.let { RealtimeEvent.PinRemoved(it) }

            WsEventType.THREAD_PIN_REMOVED ->
                decodePayload<PinUpdatePayload>(params)?.let { RealtimeEvent.ThreadPinRemoved(it) }

            WsEventType.STICKER_PACK_ORDER_UPDATED ->
                decodePayload<StickerPackOrderUpdatedPayload>(params)
                    ?.let { RealtimeEvent.StickerPackOrderUpdated(it) }

            WsEventType.FRIEND_REQUEST_RECEIVED ->
                decodePayload<FriendRequestReceivedPayload>(params)
                    ?.let { RealtimeEvent.FriendRequestReceived(it) }

            WsEventType.FRIEND_REQUEST_RESOLVED ->
                decodePayload<FriendRequestResolvedPayload>(params)
                    ?.let { RealtimeEvent.FriendRequestResolved(it) }

            WsEventType.FRIENDSHIP_REMOVED ->
                decodePayload<FriendshipRemovedPayload>(params)
                    ?.let { RealtimeEvent.FriendshipRemoved(it) }

            WsEventType.NOTIFICATION ->
                decodePayload<NotificationEventPayload>(params)
                    ?.let { RealtimeEvent.Notification(it) }

            else -> null
        }
        return event ?: RealtimeEvent.Unknown(type, params)
    }

    /** 解码单个 payload；缺失 / JSON null / 字段不符时返回 null（调用方降级为 Unknown）。 */
    private inline fun <reified T> decodePayload(params: JsonElement?): T? {
        if (params == null || params is JsonNull) return null
        return try {
            ApiJson.instance.decodeFromJsonElement<T>(params)
        } catch (_: Exception) {
            null
        }
    }
}
