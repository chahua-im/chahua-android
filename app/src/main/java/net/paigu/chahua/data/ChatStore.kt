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
import net.paigu.chahua.data.models.ChatDto
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.data.models.ReactionDto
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
     */
    fun onNewMessage(msg: MessageDto, bumpUnread: Boolean = true) {
        val key = timelineKey(msg.chatId, msg.replyRootId)
        _messages.update { current ->
            val existing = current[key].orEmpty()
            val merged = (existing + msg).associateBy { it.id }.values.toList()
            current + (key to sortMessages(merged))
        }
        // 会话列表：更新最后一条消息预览与未读数
        _chats.update { chats ->
            chats.map { chat ->
                if (chat.id == msg.chatId) {
                    val isMine = msg.sender.uid == currentUid()
                    val isThreadReply = !msg.replyRootId.isNullOrBlank()
                    chat.copy(
                        lastMessage = if (msg.isDeleted) chat.lastMessage else msg.toPreview(),
                        lastMessageAt = msg.createdAt ?: chat.lastMessageAt,
                        unreadCount = if (!bumpUnread || isMine || isThreadReply) {
                            chat.unreadCount
                        } else {
                            chat.unreadCount + 1
                        },
                    )
                } else chat
            }
        }
        _threads.update { threads ->
            if (msg.replyRootId.isNullOrBlank()) threads
            else threads.map { t ->
                if (t.chatId == msg.chatId && t.threadRootMessage?.id == msg.replyRootId) {
                    val isMine = msg.sender.uid == currentUid()
                    t.copy(
                        replyCount = t.replyCount + 1,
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

    fun onChatArchiveState(chatId: String, archived: Boolean) {
        _chats.update { chats ->
            chats.map { if (it.id == chatId) it.copy(archived = archived) else it }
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

    fun markChatRead(chatId: String, lastReadMessageId: String?, unreadCount: Long) {
        _chats.update { chats ->
            chats.map {
                if (it.id == chatId) {
                    it.copy(lastReadMessageId = lastReadMessageId, unreadCount = unreadCount)
                } else it
            }
        }
    }

    fun markThreadRead(chatId: String, threadRootId: String, unreadCount: Long) {
        _threads.update { threads ->
            threads.map {
                if (it.chatId == chatId && it.threadRootMessage?.id == threadRootId) {
                    it.copy(unreadCount = unreadCount)
                } else it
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
                        lastReadMessageId = state.lastReadMessageId ?: chat.lastReadMessageId,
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

    fun applyPresenceSnapshot(payload: PresenceSnapshot) {
        if (payload.users.isNotEmpty()) {
            _userPresence.value = _userPresence.value + payload.users.associateBy { it.uid }
        }
        if (payload.groups.isNotEmpty()) {
            _groupPresence.value = _groupPresence.value + payload.groups.associateBy { it.chatId }
        }
    }

    fun applyPresenceUpdate(payload: PresenceUpdate) {
        _presenceUpdate.value = payload.activeConnections
    }

    /** 服务端判定会话失效（`session.invalidated`）。 */
    fun setSessionInvalidated(reason: String?) {
        _sessionInvalidated.value = reason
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
    }

    private fun sortMessages(list: List<MessageDto>): List<MessageDto> =
        list.sortedWith(compareBy({ it.createdAt.orEmpty() }, { it.id }))
}

private fun <T> MutableStateFlow<T>.update(transform: (T) -> T) {
    this.value = transform(this.value)
}
