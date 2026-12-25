package net.paigu.chahua.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import net.paigu.chahua.data.models.ChatDto
import net.paigu.chahua.data.models.ChatSettingsPayload
import net.paigu.chahua.data.models.ChatNotificationSettingPayload
import net.paigu.chahua.data.models.GroupSpeakingModePayload
import net.paigu.chahua.data.models.MemberSpeakingModePayload
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.data.models.NotificationSettingsPayload
import net.paigu.chahua.data.models.PendingForward
import net.paigu.chahua.data.models.ReactionDto
import net.paigu.chahua.data.models.StickerPackOrderItemDto
import net.paigu.chahua.data.models.ThreadDto
import net.paigu.chahua.data.models.ThreadUpdateDto
import net.paigu.chahua.data.models.toPreview
import net.paigu.chahua.data.realtime.ConversationState
import net.paigu.chahua.data.realtime.ConversationStatesPayload
import net.paigu.chahua.data.realtime.ConversationUnreadPayload
import net.paigu.chahua.data.realtime.ConversationUnreadSummary
import net.paigu.chahua.data.realtime.GroupPresenceSnapshot
import net.paigu.chahua.data.realtime.MainUnread
import net.paigu.chahua.data.realtime.PresenceSnapshot
import net.paigu.chahua.data.realtime.PresenceUpdate
import net.paigu.chahua.data.realtime.RealtimeEvent
import net.paigu.chahua.data.realtime.UserPresence

enum class WsStatus { DISCONNECTED, CONNECTING, CONNECTED }

/**
 * 进程内消息/会话缓存（单一数据源）。
 * 后台 Service 通过 WebSocket 写入，各页面的 ViewModel 读取。
 */
class ChatStore {

    /** 当前用户 UID（用于区分自己发送的消息，避免未读计数误增）。 */
    @Volatile
    var currentUid: () -> Int = { -1 }

    private val _chats = MutableStateFlow<List<ChatDto>>(emptyList())
    val chats: StateFlow<List<ChatDto>> = _chats.asStateFlow()

    private val _threads = MutableStateFlow<List<ThreadDto>>(emptyList())
    val threads: StateFlow<List<ThreadDto>> = _threads.asStateFlow()

    /** 消息时间线：key = chatId（顶层消息）或 "chatId:threadRootId"（话题内消息）。 */
    private val _messages = MutableStateFlow<Map<String, List<MessageDto>>>(emptyMap())
    val messages: StateFlow<Map<String, List<MessageDto>>> = _messages.asStateFlow()

    private val _connectionState = MutableStateFlow(WsStatus.DISCONNECTED)
    val connectionState: StateFlow<WsStatus> = _connectionState.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _incoming = MutableSharedFlow<MessageDto>(extraBufferCapacity = 64)
    val incoming: SharedFlow<MessageDto> = _incoming.asSharedFlow()

    // ---- 服务端汇总（RPC 实时通道）----

    private val _unreadSummaries = MutableStateFlow<Map<String, ConversationUnreadSummary>>(emptyMap())

    /** `conversations.watchUnread` 发布的各视图未读汇总，key 为客户端视图 key。 */
    val unreadSummaries: StateFlow<Map<String, ConversationUnreadSummary>> = _unreadSummaries.asStateFlow()

    private val _appBadgeCount = MutableStateFlow<Long?>(null)

    /** 服务端维护的应用角标数；未请求 appBadge 时为 null。 */
    val appBadgeCount: StateFlow<Long?> = _appBadgeCount.asStateFlow()

    private val _mainUnread = MutableStateFlow<MainUnread?>(null)

    /** Main 页角标快照（按会话或按消息，由服务端设置决定）。 */
    val mainUnread: StateFlow<MainUnread?> = _mainUnread.asStateFlow()

    private val _conversationStates = MutableStateFlow<Map<String, ConversationState>>(emptyMap())

    /** `conversations.watchStates` 显式监视会话的绝对状态，key 为 `chatId:threadId`。 */
    val conversationStates: StateFlow<Map<String, ConversationState>> = _conversationStates.asStateFlow()

    private val _readReceipts = MutableStateFlow<Map<String, String?>>(emptyMap())

    /** DM 对端可见的已读游标（chatId -> lastReadMessageId）；null 表示未知/不可见。 */
    val readReceipts: StateFlow<Map<String, String?>> = _readReceipts.asStateFlow()

    private val _userPresence = MutableStateFlow<Map<Int, UserPresence>>(emptyMap())

    /** 被监视用户的在线状态快照。 */
    val userPresence: StateFlow<Map<Int, UserPresence>> = _userPresence.asStateFlow()

    private val _groupPresence = MutableStateFlow<Map<String, GroupPresenceSnapshot>>(emptyMap())

    /** 被监视群的成员数 / 在线人数快照。 */
    val groupPresence: StateFlow<Map<String, GroupPresenceSnapshot>> = _groupPresence.asStateFlow()

    private val _presenceUpdate = MutableStateFlow(0)

    /** 自己所有连接中的活动连接数（`presenceUpdate`）。 */
    val activeConnections: StateFlow<Int> = _presenceUpdate.asStateFlow()

    private val _sessionInvalidated = MutableStateFlow<String?>(null)

    /** 非 null 表示服务端已判定当前会话失效，值为原因（如 `revoked`）。 */
    val sessionInvalidated: StateFlow<String?> = _sessionInvalidated.asStateFlow()

    private val _pendingForward = MutableStateFlow<PendingForward?>(null)

    /**
     * 待提交的转发（来源消息 + 目标会话/话题）。
     *
     * 跨页面存活：从源会话选完目标后可能跳到目标会话再写附言并发送。
     */
    val pendingForward: StateFlow<PendingForward?> = _pendingForward.asStateFlow()

    fun setPendingForward(sources: List<MessageDto>, targetChatId: String, targetThreadId: String?) {
        _pendingForward.value = PendingForward(
            sources = sources.sortedBy { it.id.toLongOrNull() ?: 0L },
            targetChatId = targetChatId,
            targetThreadId = targetThreadId,
        )
    }

    fun clearPendingForward() {
        _pendingForward.value = null
    }

    // ---- 其余旧协议实时事件的类型化快照（Stage 0 只落数据，UI 在后续阶段消费）----

    private val _realtimeEvents = MutableSharedFlow<RealtimeEvent>(extraBufferCapacity = 128)

    /** 所有已解码的实时事件（含消息类），供后续阶段页面订阅。 */
    val realtimeEvents: SharedFlow<RealtimeEvent> = _realtimeEvents.asSharedFlow()

    private val _chatSettings = MutableStateFlow<ChatSettingsPayload?>(null)

    /** 账号级聊天设置（`chatSettingsChanged`）。 */
    val chatSettings: StateFlow<ChatSettingsPayload?> = _chatSettings.asStateFlow()

    private val _notificationSettings = MutableStateFlow<NotificationSettingsPayload?>(null)

    /** 账号级通知默认值（`notificationSettingsChanged`）。 */
    val notificationSettings: StateFlow<NotificationSettingsPayload?> = _notificationSettings.asStateFlow()

    private val _chatNotificationSettings = MutableStateFlow<Map<String, ChatNotificationSettingPayload>>(emptyMap())

    /** 单会话通知设置快照（`chatNotificationSettingChanged`）。 */
    val chatNotificationSettings: StateFlow<Map<String, ChatNotificationSettingPayload>> =
        _chatNotificationSettings.asStateFlow()

    private val _groupSpeakingModes = MutableStateFlow<Map<String, GroupSpeakingModePayload>>(emptyMap())

    /** 群发言权限快照（`groupSpeakingModeChanged`）。 */
    val groupSpeakingModes: StateFlow<Map<String, GroupSpeakingModePayload>> = _groupSpeakingModes.asStateFlow()

    private val _memberSpeakingModes = MutableStateFlow<Map<String, MemberSpeakingModePayload>>(emptyMap())

    /** 成员发言权限快照，key 为 `chatId:uid`（`memberSpeakingModeChanged`）。 */
    val memberSpeakingModes: StateFlow<Map<String, MemberSpeakingModePayload>> = _memberSpeakingModes.asStateFlow()

    private val _stickerPackOrder = MutableStateFlow<List<StickerPackOrderItemDto>>(emptyList())

    /** 贴纸包排序的绝对快照（`stickerPackOrderUpdated`）。 */
    val stickerPackOrder: StateFlow<List<StickerPackOrderItemDto>> = _stickerPackOrder.asStateFlow()

    private val _friendRequestSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 8)

    /** 好友请求变化信号：页面收到后自行刷新待处理数 / 请求历史。 */
    val friendRequestSignal: SharedFlow<Unit> = _friendRequestSignal.asSharedFlow()

    private val _notificationEvents = MutableSharedFlow<RealtimeEvent.Notification>(extraBufferCapacity = 32)

    /** 定向通知（提及 / 回复 / 表态）事件。 */
    val notificationEvents: SharedFlow<RealtimeEvent.Notification> = _notificationEvents.asSharedFlow()

    fun timelineKey(chatId: String, threadId: String?): String =
        if (threadId.isNullOrBlank()) chatId else "$chatId:$threadId"

    fun messagesFor(chatId: String, threadId: String?): Flow<List<MessageDto>> =
        _messages.map { it[timelineKey(chatId, threadId)] ?: emptyList() }.distinctUntilChanged()

    fun setConnectionState(state: WsStatus) {
        _connectionState.value = state
    }

    fun setError(message: String?) {
        _lastError.value = message
    }

    fun setChats(list: List<ChatDto>) {
        _chats.value = list
    }

    fun setThreads(list: List<ThreadDto>) {
        _threads.value = list
    }

    fun setMessages(chatId: String, threadId: String?, list: List<MessageDto>) {
        val key = timelineKey(chatId, threadId)
        _messages.update { current ->
            current + (key to sortMessages(list))
        }
    }

    fun appendMessages(chatId: String, threadId: String?, list: List<MessageDto>) {
        val key = timelineKey(chatId, threadId)
        _messages.update { current ->
            val existing = current[key].orEmpty()
            val merged = (existing + list).associateBy { it.id }.values.toList()
            current + (key to sortMessages(merged))
        }
    }

    /**
     * 新消息到达（含自己发送的确认），写入对应时间线并更新会话列表。
     *
     * [bumpUnread] 为 false 时只更新时间线 / 预览，不本地累加未读数：消息增量同步场景下
     * 未读以服务端 `conversations.watchUnread/watchStates` 为准，本地累加会重复计数。
     * [bumpThreadCount] 同理：增量同步里话题回复数由服务端绝对事件 / 列表投影提供，
     * 重放时再 +1 会重复。
     */
    fun onNewMessage(
        msg: MessageDto,
        bumpUnread: Boolean = true,
        bumpThreadCount: Boolean = bumpUnread,
    ) {
        val key = timelineKey(msg.chatId, msg.replyRootId)
        _messages.update { current ->
            val existing = current[key].orEmpty()
            val merged = (existing + msg).associateBy { it.id }.values.toList()
            current + (key to sortMessages(merged))
        }
        // 会话列表：更新最后一条消息预览与未读数；话题内回复不改变会话主时间线预览。
        _chats.update { chats ->
            chats.map { chat ->
                if (chat.id == msg.chatId) {
                    val isMine = msg.sender.uid == currentUid()
                    val isThreadReply = !msg.replyRootId.isNullOrBlank()
                    if (isThreadReply) {
                        chat
                    } else {
                        chat.copy(
                            lastMessage = if (msg.isDeleted) chat.lastMessage else msg.toPreview(),
                            lastMessageAt = msg.createdAt ?: chat.lastMessageAt,
                            unreadCount = if (!bumpUnread || isMine) {
                                chat.unreadCount
                            } else {
                                chat.unreadCount + 1
                            },
                        )
                    }
                } else chat
            }
        }
        _threads.update { threads ->
            if (msg.replyRootId.isNullOrBlank()) threads
            else threads.map { t ->
                if (t.chatId == msg.chatId && t.threadRootMessage?.id == msg.replyRootId) {
                    val isMine = msg.sender.uid == currentUid()
                    t.copy(
                        replyCount = if (bumpThreadCount) t.replyCount + 1 else t.replyCount,
                        unreadCount = if (!bumpUnread || isMine) t.unreadCount else t.unreadCount + 1,
                    )
                } else t
            }
        }
        _incoming.tryEmit(msg)
    }

    fun onMessageUpdated(msg: MessageDto) {
        val key = timelineKey(msg.chatId, msg.replyRootId)
        _messages.update { current ->
            val existing = current[key].orEmpty()
            val replaced = existing.map { if (it.id == msg.id) msg else it }
            current + (key to sortMessages(replaced))
        }
    }

    /** 收藏/取消收藏贴纸后，同步更新本地所有包含该贴纸的消息。 */
    fun applyStickerFavorite(stickerId: String, favorite: Boolean) {
        _messages.update { current ->
            current.mapValues { (_, list) ->
                list.map { message ->
                    val sticker = message.sticker
                    if (sticker != null && sticker.id == stickerId) {
                        message.copy(sticker = sticker.copy(isFavorited = favorite))
                    } else {
                        message
                    }
                }
            }
        }
    }

    fun onMessageDeleted(chatId: String, threadId: String?, messageId: String) {
        val key = timelineKey(chatId, threadId)
        _messages.update { current ->
            val existing = current[key].orEmpty()
            val remaining = existing.map { m ->
                if (m.id == messageId) m.copy(isDeleted = true, message = null) else m
            }
            current + (key to sortMessages(remaining))
        }
    }

    fun removeMessages(chatId: String, threadId: String?, messageIds: List<String>) {
        val key = timelineKey(chatId, threadId)
        _messages.update { current ->
            val existing = current[key].orEmpty()
            val remaining = existing.filterNot { it.id in messageIds }
            current + (key to sortMessages(remaining))
        }
    }

    fun onReactionUpdate(chatId: String, messageId: String, reactions: List<ReactionDto>) {
        _messages.update { current ->
            current.mapValues { (key, list) ->
                if (key == chatId || key.startsWith("$chatId:")) {
                    list.map { m ->
                        if (m.id == messageId) {
                            // 广播的 reactedByMe 为 null，保留本地已知的“我是否点过”状态，
                            // 否则高亮会消失、再次点击会变成重复添加而不是取消。
                            val merged = reactions.map { incoming ->
                                val previous = m.reactions.firstOrNull { it.emoji == incoming.emoji }
                                if (incoming.reactedByMe == null && previous?.reactedByMe != null) {
                                    incoming.copy(reactedByMe = previous.reactedByMe)
                                } else {
                                    incoming
                                }
                            }
                            m.copy(reactions = merged)
                        } else {
                            m
                        }
                    }
                } else list
            }
        }
    }

    fun onThreadUpdate(payload: ThreadUpdateDto) {
        _threads.update { threads ->
            threads.map { t ->
                if (t.chatId == payload.chatId && t.threadRootMessage?.id == payload.threadRootId) {
                    t.copy(
                        replyCount = payload.replyCount,
                        lastReplyAt = payload.lastReplyAt ?: t.lastReplyAt,
                    )
                } else t
            }
        }
    }

    fun onChatArchiveState(chatId: String, archived: Boolean, mutedUntil: String? = null) {
        _chats.update { chats ->
            chats.map {
                if (it.id == chatId) it.copy(archived = archived, mutedUntil = mutedUntil) else it
            }
        }
    }

    /** 更新会话免打扰状态（群组信息页静音/取消静音后调用）。*/
    fun setChatMuted(chatId: String, mutedUntil: String?) {
        _chats.update { chats ->
            chats.map { if (it.id == chatId) it.copy(mutedUntil = mutedUntil) else it }
        }
    }

    /** 退出群组后从本地列表中移除该会话及其消息。*/
    fun removeChat(chatId: String) {
        _chats.update { chats -> chats.filterNot { it.id == chatId } }
        _threads.update { threads -> threads.filterNot { it.chatId == chatId } }
        _messages.update { messages ->
            messages.filterKeys { key -> key != chatId && !key.startsWith("$chatId:") }
        }
    }

    /** 归档话题后从活跃话题列表移除。*/
    fun removeThread(chatId: String, threadRootId: String) {
        _threads.update { threads ->
            threads.filterNot {
                it.chatId == chatId && it.threadRootMessage?.id == threadRootId
            }
        }
    }

    /**
     * 应用一次已读回执：会话行同步 [lastReadMessageId]、未读消息数与服务端回显的
     * 未读 @ 提及数；表态未读数由独立的表态游标（ack）管理，普通已读不修改它，
     * 只透传响应里的最新快照值。
     */
    fun markChatRead(
        chatId: String,
        lastReadMessageId: String?,
        unreadCount: Long,
        unreadMentions: Long? = null,
        unreadReactions: Long? = null,
    ) {
        _chats.update { chats ->
            chats.map {
                if (it.id == chatId) {
                    it.copy(
                        lastReadMessageId = lastReadMessageId,
                        unreadCount = unreadCount,
                        unreadMentions = unreadMentions ?: it.unreadMentions,
                        unreadReactions = unreadReactions ?: it.unreadReactions,
                    )
                } else it
            }
        }
    }

    /** 应用一次话题已读回执（同 [markChatRead]，作用域为 `chatId:threadRootId`）。 */
    fun markThreadRead(
        chatId: String,
        threadRootId: String,
        unreadCount: Long,
        lastReadMessageId: String? = null,
        unreadMentions: Long? = null,
        unreadReactions: Long? = null,
    ) {
        _threads.update { threads ->
            threads.map {
                if (it.chatId == chatId && it.threadRootMessage?.id == threadRootId) {
                    it.copy(
                        lastReadMessageId = lastReadMessageId ?: it.lastReadMessageId,
                        unreadCount = unreadCount,
                        unreadMentions = unreadMentions ?: it.unreadMentions,
                        unreadReactions = unreadReactions ?: it.unreadReactions,
                    )
                } else it
            }
        }
    }

    /**
     * 应用表态 ack 响应：只更新表态未读数（主时间线或话题作用域）。
     *
     * 与 PWA `applyReactionRead` 一致：已读游标与消息未读数不动；若该作用域正被
     * `watchStates` 显式监视，`ConversationWatchManager` 随后会自行重新发布绝对值。
     */
    fun applyReactionRead(chatId: String, threadId: String?, unreadReactions: Long) {
        if (threadId.isNullOrBlank()) {
            _chats.update { chats ->
                chats.map {
                    if (it.id == chatId) it.copy(unreadReactions = unreadReactions) else it
                }
            }
        } else {
            _threads.update { threads ->
                threads.map {
                    if (it.chatId == chatId && it.threadRootMessage?.id == threadId) {
                        it.copy(unreadReactions = unreadReactions)
                    } else it
                }
            }
        }
    }

    /** 应用 `conversations.watchUnread` 的一次发布（full 替换，partial 按 key 合并）。 */
    fun applyConversationUnread(payload: ConversationUnreadPayload) {
        val incoming = payload.summaries.associateBy { it.key }
        if (payload.full) {
            _unreadSummaries.value = incoming
            _appBadgeCount.value = payload.appBadgeCount
            _mainUnread.value = payload.mainUnread
        } else {
            _unreadSummaries.update { current -> current + incoming }
            payload.appBadgeCount?.let { _appBadgeCount.value = it }
            payload.mainUnread?.let { _mainUnread.value = it }
        }
    }

    /** 应用 `conversations.watchStates` 的一次发布；调用方负责按当前选定范围过滤。 */
    fun applyConversationStates(payload: ConversationStatesPayload) {
        val incoming = payload.states.associateBy { it.key }
        _conversationStates.value = if (payload.full) {
            incoming
        } else {
            _conversationStates.value + incoming
        }
        // 主时间线的绝对未读直接回写会话列表行，避免依赖客户端的本地加总。
        _chats.update { chats ->
            chats.map { chat ->
                val state = incoming[chat.id + ":"] ?: return@map chat
                if (!state.accessible) {
                    chat
                } else {
                    chat.copy(
                        unreadCount = state.unreadCount,
                        unreadMentions = state.unreadMentions,
                        unreadReactions = state.unreadReactions,
                        lastReadMessageId = state.lastReadMessageId ?: chat.lastReadMessageId,
                    )
                }
            }
        }
        // 话题内的绝对未读回写话题列表行。
        _threads.update { threads ->
            threads.map { thread ->
                val rootId = thread.threadRootMessage?.id ?: return@map thread
                val state = incoming["${thread.chatId}:$rootId"] ?: return@map thread
                if (!state.accessible) {
                    thread
                } else {
                    thread.copy(
                        unreadCount = state.unreadCount,
                        unreadMentions = state.unreadMentions,
                        unreadReactions = state.unreadReactions,
                    )
                }
            }
        }
    }

    /** 清空显式会话状态（取消 watch 或切换账号时）。 */
    fun clearConversationStates() {
        _conversationStates.value = emptyMap()
    }

    fun clearConversationUnread() {
        _unreadSummaries.value = emptyMap()
        _appBadgeCount.value = null
        _mainUnread.value = null
    }

    /** 记录/清除 DM 对端已读游标；[lastReadMessageId] 为 null 表示不可见。 */
    fun setReadReceipt(chatId: String, lastReadMessageId: String?) {
        _readReceipts.update { it + (chatId to lastReadMessageId) }
    }

    /**
     * 已读回执可见性变化后丢弃所有缓存游标。
     *
     * 与 PWA 的 `ChatStore.invalidateReadReceiptPrivacy()` 一致：进会话时会重新拉取，
     * 避免仍按旧可见性显示对方的已读位置。
     */
    fun invalidateReadReceipts() {
        if (_readReceipts.value.isNotEmpty()) _readReceipts.value = emptyMap()
    }

    /**
     * 应用一次 `presenceSnapshot`（绝对快照，按 [watchedUserIds] / [watchedChatIds] 过滤）。
     *
     * 快照只覆盖当前 watch 范围：范围外的旧条目会被丢弃，范围内的条目整体替换，
     * 避免取消订阅后仍显示过期的在线状态。
     */
    fun applyPresenceSnapshot(
        payload: PresenceSnapshot,
        watchedUserIds: Set<Int> = payload.users.mapTo(mutableSetOf()) { it.uid },
        watchedChatIds: Set<String> = payload.groups.mapTo(mutableSetOf()) { it.chatId },
    ) {
        val nextUsers = _userPresence.value.filterKeys { it in watchedUserIds }
        val incomingUsers = payload.users
            .filter { it.uid in watchedUserIds }
            .associateBy { it.uid }
        _userPresence.value = nextUsers + incomingUsers

        val nextGroups = _groupPresence.value.filterKeys { it in watchedChatIds }
        val incomingGroups = payload.groups
            .filter { it.chatId in watchedChatIds }
            .associateBy { it.chatId }
        _groupPresence.value = nextGroups + incomingGroups
    }

    /** 清空在线状态（断开 / 重置 / 注销时）。 */
    fun clearPresence() {
        _userPresence.value = emptyMap()
        _groupPresence.value = emptyMap()
    }

    /** 订阅范围缩小时立刻丢掉范围外的状态，避免取消订阅后仍显示过期在线标记。 */
    fun retainPresence(watchedUserIds: Set<Int>, watchedChatIds: Set<String>) {
        if (_userPresence.value.keys.any { it !in watchedUserIds }) {
            _userPresence.value = _userPresence.value.filterKeys { it in watchedUserIds }
        }
        if (_groupPresence.value.keys.any { it !in watchedChatIds }) {
            _groupPresence.value = _groupPresence.value.filterKeys { it in watchedChatIds }
        }
    }

    fun applyPresenceUpdate(payload: PresenceUpdate) {
        _presenceUpdate.value = payload.activeConnections
    }

    /** 服务端判定会话失效（`session.invalidated`）。 */
    fun setSessionInvalidated(reason: String?) {
        _sessionInvalidated.value = reason
    }

    /**
     * 应用一条已解码的实时事件。
     *
     * 消息 / 同步 / 会话未读事件的业务副作用由各自 manager 处理；到达这里的主要是
     * 设置、置顶、已读回执、好友、发言权限等事件。状态在这里落快照并统一广播。
     */
    fun onRealtimeEvent(event: RealtimeEvent) {
        when (event) {
            is RealtimeEvent.ChatSettingsChanged -> _chatSettings.value = event.payload

            is RealtimeEvent.NotificationSettingsChanged -> _notificationSettings.value = event.payload

            is RealtimeEvent.ChatNotificationSettingChanged -> {
                val payload = event.payload
                _chatNotificationSettings.update { it + (payload.chatId to payload) }
                _chats.update { chats ->
                    chats.map { chat ->
                        if (chat.id == payload.chatId) chat.copy(mutedUntil = payload.mutedUntil) else chat
                    }
                }
            }

            is RealtimeEvent.GroupSpeakingModeChanged -> {
                _groupSpeakingModes.update { it + (event.payload.chatId to event.payload) }
            }

            is RealtimeEvent.MemberSpeakingModeChanged -> {
                val payload = event.payload
                _memberSpeakingModes.update { it + ("${payload.chatId}:${payload.uid}" to payload) }
            }

            is RealtimeEvent.StickerPackOrderUpdated -> _stickerPackOrder.value = event.payload.order

            is RealtimeEvent.ReadReceiptChanged -> {
                if (event.payload.privacyChanged == true) {
                    setReadReceipt(event.payload.chatId, null)
                }
            }

            is RealtimeEvent.ThreadMembershipChanged -> {
                val payload = event.payload
                val status = payload.status
                if (status != null && (!status.subscribed || status.archived)) {
                    removeThread(payload.chatId, payload.threadRootId)
                }
            }

            is RealtimeEvent.FriendRequestReceived,
            is RealtimeEvent.FriendRequestResolved,
            is RealtimeEvent.FriendshipRemoved,
            -> _friendRequestSignal.tryEmit(Unit)

            is RealtimeEvent.Notification -> _notificationEvents.tryEmit(event)

            else -> Unit
        }
        _realtimeEvents.tryEmit(event)
    }

    fun clear() {
        _chats.value = emptyList()
        _threads.value = emptyList()
        _messages.value = emptyMap()
        _connectionState.value = WsStatus.DISCONNECTED
        _unreadSummaries.value = emptyMap()
        _appBadgeCount.value = null
        _mainUnread.value = null
        _conversationStates.value = emptyMap()
        _readReceipts.value = emptyMap()
        _userPresence.value = emptyMap()
        _groupPresence.value = emptyMap()
        _presenceUpdate.value = 0
        _sessionInvalidated.value = null
        _pendingForward.value = null
        _chatSettings.value = null
        _notificationSettings.value = null
        _chatNotificationSettings.value = emptyMap()
        _groupSpeakingModes.value = emptyMap()
        _memberSpeakingModes.value = emptyMap()
        _stickerPackOrder.value = emptyList()
    }

    private fun sortMessages(list: List<MessageDto>): List<MessageDto> =
        list.sortedWith(compareBy({ it.createdAt.orEmpty() }, { it.id }))
}
