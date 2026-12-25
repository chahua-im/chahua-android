package net.paigu.chahua.ui.chat

import android.app.Application
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import net.paigu.chahua.data.AppLog
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.data.models.ChatDto
import net.paigu.chahua.data.models.MAX_BULK_DELETE_MESSAGES
import net.paigu.chahua.data.models.MAX_FORWARD_MESSAGES
import net.paigu.chahua.data.models.MessageMetadataInputDto
import net.paigu.chahua.data.models.LinkPreviewDto
import net.paigu.chahua.data.models.canForward
import net.paigu.chahua.data.models.canSelect
import net.paigu.chahua.data.LinkPreviewUrls
import net.paigu.chahua.data.ForwardPlaceholderRequiredException
import net.paigu.chahua.data.models.MemberSummaryDto
import net.paigu.chahua.data.models.FriendAddInfoResponse
import net.paigu.chahua.data.models.PinDto
import net.paigu.chahua.data.models.ReactionDto
import net.paigu.chahua.data.models.ReactionDetailResponse
import net.paigu.chahua.data.models.StickerPackDetailResponse
import net.paigu.chahua.data.models.StickerPackSummaryDto
import net.paigu.chahua.data.models.StickerDetailResponse
import net.paigu.chahua.data.models.StickerSummaryDto
import net.paigu.chahua.data.models.UploadUrlRequest
import net.paigu.chahua.data.outbox.OutboxAttachment
import net.paigu.chahua.data.outbox.OutboxEntry
import net.paigu.chahua.data.models.UserDto
import net.paigu.chahua.data.MAX_DISTINCT_REACTIONS_PER_MESSAGE
import net.paigu.chahua.data.MAX_REACTIONS_PER_USER_PER_MESSAGE
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.data.models.ListMessagesResponse
import net.paigu.chahua.data.realtime.ConversationRef
import net.paigu.chahua.data.realtime.GroupPresenceSnapshot
import net.paigu.chahua.data.realtime.MessageSyncEvent
import net.paigu.chahua.data.realtime.PresenceScope
import net.paigu.chahua.data.realtime.UserPresence
import net.paigu.chahua.R
import net.paigu.chahua.service.ChatMessagingService
import net.paigu.chahua.ui.media.VideoCompressor
import java.time.Instant
import java.util.UUID

/** 进入会话 / 离线向前翻页时每次从数据库读取的消息条数。 */
private const val LOCAL_MESSAGE_PAGE_SIZE = 50

/** 单张图片的上传上限：超过就拒绝发送，避免把超大原图塞进对象存储。 */
private const val MAX_IMAGE_BYTES = 20L * 1024 * 1024

/** 进入会话时最多向前补几页未读（每页 100 条）；只影响定位后往下阅读的连续长度。 */
private const val MAX_UNREAD_PAGES = 10

class ChatViewModel(application: Application) : AndroidViewModel(application) {

    private val api = AppGraph.api
    private val engine = AppGraph.engine
    private val store = AppGraph.store

    private val _chatId = MutableStateFlow<String?>(null)
    private val _threadId = MutableStateFlow<String?>(null)
    private val _pending = MutableStateFlow<List<PendingMessage>>(emptyList())

    /**
     * 队列记录里只有贴纸 ID，气泡要显示原图：发送贴纸时把摘要记在这里。
     *
     * 不持久化——重启后贴纸气泡退化成普通占位，服务端确认后立即被真实消息替换。
     */
    private val pendingStickers = mutableMapOf<String, StickerSummaryDto>()

    /** 把待发队列记录投影成气泡用的本地模型。 */
    private fun net.paigu.chahua.data.outbox.OutboxEntry.toPendingMessage(): PendingMessage =
        PendingMessage(
            clientGeneratedId = clientGeneratedId,
            text = text,
            attachmentLocalUri = attachments.firstOrNull()?.uri,
            createdAt = createdAt,
            replyToId = replyToId,
            attachmentKind = attachments.firstOrNull()?.kind ?: "image",
            attachmentCount = attachments.size.coerceAtLeast(1),
            sticker = pendingStickers[clientGeneratedId],
            state = state,
            uploadProgress = uploadProgress,
            error = error,
        )
    private val _uiState = MutableStateFlow(ChatUiState())
    private val _messages = MutableStateFlow<List<ChatItem>>(emptyList())
    private val _stickerPanel = MutableStateFlow(StickerPanelUiState())
    private val _stickerPreview = MutableStateFlow(StickerPreviewUiState())
    private val _mentionCandidates = MutableStateFlow<List<UserDto>>(emptyList())

    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()
    val messages: StateFlow<List<ChatItem>> = _messages.asStateFlow()
    val stickerPanel: StateFlow<StickerPanelUiState> = _stickerPanel.asStateFlow()
    val stickerPreview: StateFlow<StickerPreviewUiState> = _stickerPreview.asStateFlow()
    val mentionCandidates: StateFlow<List<UserDto>> = _mentionCandidates.asStateFlow()
    val connectionState = store.connectionState
    val latencyMs = AppGraph.engine.latencyMs
    val quickReactionEmojis: StateFlow<List<String>> = AppGraph.settings.settingsState
        .map { it.quickReactionEmojis() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppGraph.settings.snapshot().quickReactionEmojis())

    /** 跨页面存活的待转发状态（选择目标后可能跳到目标会话再确认发送）。 */
    val pendingForward = store.pendingForward

    /** 已加载的会话列表（转发目标选择器使用）。 */
    val chats: StateFlow<List<ChatDto>> = store.chats

    /** 私聊里对方可见的最后已读消息 ID；群聊或不可见时为 null。 */
    val readReceiptId: StateFlow<String?> = combine(store.readReceipts, _chatId) { receipts, chatId ->
        chatId?.let { receipts[it] }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** DM 对端 uid（在线状态订阅范围）。 */
    private val _peerUid = MutableStateFlow<Int?>(null)

    /** DM 对端的在线状态（`presence.watch` 的服务端快照）。 */
    val peerPresence: StateFlow<UserPresence?> = combine(store.userPresence, _peerUid) { presence, uid ->
        uid?.let { presence[it] }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** 群聊的成员数 / 在线人数。 */
    val groupPresence: StateFlow<GroupPresenceSnapshot?> = combine(store.groupPresence, _chatId) { presence, chatId ->
        chatId?.let { presence[it] }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** `presence.watch` 的调用方标识（切换会话时整体替换）。 */
    private val presenceOwner = Any()

    /** 未读 @ 提及的目标消息（新→旧），点一次跳到下一条更早的。 */
    private val _mentionJumpIds = MutableStateFlow<List<String>>(emptyList())
    val mentionJumpIds: StateFlow<List<String>> = _mentionJumpIds.asStateFlow()

    /** 有未读表态的目标消息（新→旧）。 */
    private val _reactionJumpIds = MutableStateFlow<List<String>>(emptyList())
    val reactionJumpIds: StateFlow<List<String>> = _reactionJumpIds.asStateFlow()

    /** 本次进入会话拿到的表态快照边界；离开时回传给 ack 接口。 */
    private var reactionReadThrough: String? = null

    /** 正在进行的表态 ack 标识（key|readThrough）；防重复请求。 */
    private var reactionAckInFlight: String? = null

    /** 已成功 ack 的会话/话题与时间边界；相同边界不重复提交。 */
    private var reactionAckedChatId: String? = null
    private var reactionAckedThreadId: String? = null
    private var reactionAckedThrough: String? = null

    /** 表态 ack 失败后的退避重试（1s→30s）。 */
    private var reactionAckRetryJob: Job? = null
    private var reactionAckAttempt: Int = 0

    /** `store.conversationStates` 的观察任务（切换会话时取消）。 */
    private var unreadStateJob: Job? = null

    /** 多选锚点：用于「选择到这里」扩选。 */
    private var selectionAnchor: String? = null

    /** 已随转发一起发送过的附言（避免占位确认重试时重复发一遍）。 */
    private var pendingForwardCommentSent = false

    /** 未读分隔线是否已在本次进入会话时取过（之后不再随阅读移动）。 */
    private var unreadDividerCaptured = false

    private var initialized = false
    private var currentKey: String? = null
    private var messageJob: Job? = null
    private var syncEventJob: Job? = null
    private var speakingJob: Job? = null
    private var outboxJob: Job? = null
    private var mentionSearchJob: Job? = null
    /** 进入会话时读取本地消息缓存（首屏秒开 / 离线可读）。 */
    private var cacheLoadJob: Job? = null

    /** `conversations.watchStates` 的调用方标识（页面销毁 / 切会话时释放）。 */
    private val watchStatesOwner = Any()

    /** 会话页是否在前台可见（不可见时收到的新消息保持未读）。 */
    private val _visible = MutableStateFlow(false)

    /** 最近一次已标记已读的消息 id，避免重复请求。 */
    private var lastMarkedReadId: String? = null

    /** 待补发的已读目标（合并短时间内的多次触发）。 */
    private var pendingReadId: String? = null
    private var readJob: Job? = null

    /** 由界面在 ON_RESUME / ON_PAUSE 时调用。 */
    fun setVisible(visible: Boolean) {
        _visible.value = visible
        if (!visible) {
            // 进后台 / 被覆盖：只确认本次已拿到的表态快照边界，不吞掉之后新到的表态。
            acknowledgeReactionsForSnapshot()
        } else if (_chatId.value != null) {
            // 回前台：补一次未读目标刷新，并重试上次未成功的表态 ack。
            refreshUnreadTargets()
            if (reactionReadThrough != null && !isReactionAcked() && reactionAckInFlight == null) {
                acknowledgeReactionsForSnapshot()
            }
        }
    }

    fun init(
        chatId: String,
        title: String,
        threadId: String?,
        replyCount: Long,
        initialMessageId: String? = null,
    ) {
        val key = "$chatId|${threadId.orEmpty()}"
        if (initialized && currentKey == key) return
        // 同页面复用 ViewModel 切换会话前，先给旧会话补一次表态边界 ack。
        if (initialized && _chatId.value != null) acknowledgeReactionsForSnapshot()
        currentKey = key
        initialized = true
        messageJob?.cancel()
        syncEventJob?.cancel()
        speakingJob?.cancel()
        outboxJob?.cancel()
        cacheLoadJob?.cancel()
        // 切换会话时丢弃上一个会话的已读状态与待发请求，避免串会话。
        readJob?.cancel()
        readJob = null
        lastMarkedReadId = null
        pendingReadId = null
        _chatId.value = chatId
        _threadId.value = threadId
        _peerUid.value = null
        _mentionJumpIds.value = emptyList()
        _reactionJumpIds.value = emptyList()
        reactionReadThrough = null
        reactionAckInFlight = null
        reactionAckedChatId = null
        reactionAckedThreadId = null
        reactionAckedThrough = null
        reactionAckAttempt = 0
        reactionAckRetryJob?.cancel()
        reactionAckRetryJob = null
        unreadStateJob?.cancel()
        // 切换会话时先释放上一个会话的在线状态订阅。
        AppGraph.presence.unwatch(presenceOwner)
        _pending.value = emptyList()
        _messages.value = emptyList()
        _mentionCandidates.value = emptyList()
        _uiState.value = ChatUiState(
            threadMode = !threadId.isNullOrBlank(),
            threadReplyCount = replyCount,
            title = title,
        )
        selectionAnchor = null
        pendingForwardCommentSent = false
        unreadDividerCaptured = false
        // 消息增量同步：当前会话优先重放，并订阅它的绝对未读/已读状态。
        AppGraph.messageSync.setPriorityChat(chatId)
        AppGraph.conversationWatches.watchStateScopes(
            watchStatesOwner,
            listOf(ConversationRef(chatId = chatId, threadId = threadId)),
        )
        syncEventJob = viewModelScope.launch {
            AppGraph.messageSync.events.collect { event ->
                when (event) {
                    is MessageSyncEvent.Reset -> {
                        if (event.reset.chatId == chatId && event.reset.requiresWindowReload) {
                            // 本地窗口基于旧游标：删除/可见性变化无法增量修复，重新取一致快照。
                            loadMessages()
                        }
                    }
                    is MessageSyncEvent.Revoked -> Unit
                    is MessageSyncEvent.Resumed -> Unit
                }
            }
        }
        messageJob = viewModelScope.launch {
            combine(
                store.messagesFor(chatId, threadId),
                _pending,
                _visible,
            ) { serverList, pendingList, visible ->
                Triple(serverList, pendingList, visible)
            }.collect { (serverList, pendingList, visible) ->
                _messages.value = mergeChatItems(serverList, pendingList)
                // 会话页可见时把最新一条他人消息标记为已读：
                // 否则在会话已打开时收到的新消息只会让红点（未读数）一直留着。
                if (visible) {
                    serverList.lastOrNull { it.sender.uid != myUid() }?.let { markRead(it.id) }
                }
            }
        }
        // 群角色用于置顶等管理员操作，置顶列表用于横幅与取消置顶。
        viewModelScope.launch {
            runCatching { api.groupInfo(chatId) }
                .onSuccess { info ->
                    val dmTitle = if (info.kind == "dm") {
                        info.peer?.username?.takeIf { it.isNotBlank() }
                            ?: getString(R.string.chat_dm_user, info.peer?.uid ?: 0)
                    } else {
                        null
                    }
                    _uiState.value = _uiState.value.copy(
                        myRole = info.myRole,
                        isDm = info.kind == "dm",
                        peer = info.peer,
                        title = dmTitle ?: if (title.isBlank() || title == chatId) info.name else title,
                        speakingMode = info.speakingMode,
                        mySpeakingMode = info.mySpeakingMode
                            ?: net.paigu.chahua.data.models.SpeakingMode.UNRESTRICTED,
                        effectiveSpeakingMode = info.effectiveSpeakingMode ?: info.speakingMode,
                        canViewMembershipMessages = info.membershipMessagePolicy?.canView ?: true,
                    )
                    if (info.kind == "dm") {
                        // 私聊已读回执：进入会话时取一次对端可见游标，之后靠事件 + REST 刷新。
                        runCatching { api.readReceipt(chatId, threadId) }
                            .onSuccess { receipt -> store.setReadReceipt(chatId, receipt.lastReadMessageId) }
                        info.peer?.uid?.let { peerUid ->
                            _peerUid.value = peerUid
                            AppGraph.presence.watch(presenceOwner, PresenceScope(userIds = listOf(peerUid)))
                        }
                    } else {
                        // 群聊：订阅聚合在线人数（成员数 / 在线数），标题第二行直接展示。
                        AppGraph.presence.watch(presenceOwner, PresenceScope(chatIds = listOf(chatId)))
                    }
                    refreshUnreadTargets()
                }
            refreshPins(chatId)
        }
        hydrateMessageCache(chatId, threadId)
        loadMessages()
        initialMessageId?.let { jumpToMessage(it) }
        // 待发队列：当前会话的本地气泡直接由队列投影，切走会话再回来、进程重启后都还在。
        outboxJob?.cancel()
        outboxJob = viewModelScope.launch {
            AppGraph.outbox.entries.collect { entries ->
                _pending.value = entries
                    .filter { it.chatId == chatId && it.threadId == threadId }
                    .sortedBy { it.createdAt }
                    .map { it.toPendingMessage() }
            }
        }
        // 发言权限：群级事件与「我的成员级事件」到达时立刻更新输入区可用性。
        speakingJob = viewModelScope.launch {
            combine(
                store.groupSpeakingModes,
                store.memberSpeakingModes,
            ) { groups, members -> groups[chatId] to members["$chatId:${myUid()}"] }
                .collect { (groupEvent, memberEvent) ->
                    if (groupEvent == null && memberEvent == null) return@collect
                    val current = _uiState.value
                    val group = groupEvent?.speakingMode ?: current.speakingMode
                    val mine = memberEvent?.speakingMode ?: current.mySpeakingMode
                    val role = memberEvent?.role ?: current.myRole
                    _uiState.value = current.copy(
                        speakingMode = group,
                        mySpeakingMode = mine,
                        effectiveSpeakingMode = effectiveSpeakingMode(role, group, mine),
                    )
                }
        }
        // 定向通知（@ / 回复 / 表态）到达时刷新跳转目标列表。
        viewModelScope.launch {
            store.notificationEvents.collect { event ->
                val payload = event.payload
                val sameChat = payload.chatId == _chatId.value
                val sameThread = (payload.threadRootId ?: "") == (_threadId.value ?: "")
                if (sameChat && sameThread) refreshUnreadTargets()
            }
        }
        // 服务端 `watchStates` 的绝对状态：计数归零时立刻收掉本地残留下的跳转目标/角标。
        unreadStateJob = viewModelScope.launch {
            store.conversationStates.collect { states ->
                val state = states["$chatId:${threadId.orEmpty()}"] ?: return@collect
                if (!state.accessible) return@collect
                if (state.unreadMentions == 0L) _mentionJumpIds.value = emptyList()
                if (state.unreadReactions == 0L) _reactionJumpIds.value = emptyList()
                if (state.unreadMentions > 0L && _mentionJumpIds.value.isEmpty()) {
                    refreshUnreadTargets()
                }
            }
        }
    }

    // ---- 未读 @ / 表态跳转 ----

    /** 重新拉取未读 @ 与未读表态的目标消息（群聊才有 @）。 */
    fun refreshUnreadTargets() {
        viewModelScope.launch { loadUnreadTargets() }
    }

    private suspend fun loadUnreadTargets() {
        val chatId = _chatId.value ?: return
        val threadId = _threadId.value
        val currentRead = currentLastReadMessageId(chatId, threadId)
        if (!_uiState.value.isDm) {
            runCatching { api.unreadMentions(chatId, threadId) }
                .onSuccess { resp ->
                    _mentionJumpIds.value = resp.messageIds
                        .filter { id ->
                            val value = id.toLongOrNull()
                            value != null && (currentRead == null || value > currentRead)
                        }
                        .distinct()
                        .sortedByDescending { it.toLongOrNull() ?: 0L }
                }
        } else {
            _mentionJumpIds.value = emptyList()
        }
        runCatching { api.unreadReactions(chatId, threadId, after = reactionReadThrough) }
            .onSuccess { resp ->
                resp.readThrough?.let { reactionReadThrough = it }
                _reactionJumpIds.value = (resp.messageIds + _reactionJumpIds.value)
                    .distinct()
                    .sortedByDescending { it.toLongOrNull() ?: 0L }
            }
    }

    /** 当前会话/话题在 store 里已知的已读消息 ID（数字形式；未知返回 null）。 */
    private fun currentLastReadMessageId(chatId: String, threadId: String?): Long? {
        val raw = if (threadId.isNullOrBlank()) {
            store.chats.value.firstOrNull { it.id == chatId }?.lastReadMessageId
        } else {
            store.threads.value
                .firstOrNull { it.chatId == chatId && it.threadRootMessage?.id == threadId }
                ?.lastReadMessageId
        }
        return raw?.toLongOrNull()
    }

    /** 已读游标推进后从本地 @ 候选里摘掉 `<= readThrough` 的提及（与 PWA dismissReadThrough 一致）。 */
    private fun dismissMentionsReadThrough(readThrough: String?) {
        val cutoff = readThrough?.toLongOrNull() ?: return
        _mentionJumpIds.value = _mentionJumpIds.value.filter { id ->
            val value = id.toLongOrNull() ?: return@filter false
            value > cutoff
        }
    }

    /** 跳到下一条未读 @；跳完即从候选里移除（与 Web 端一致）。 */
    fun jumpToNextMention() {
        val target = _mentionJumpIds.value.lastOrNull() ?: return
        _mentionJumpIds.value = _mentionJumpIds.value - target
        jumpToMessage(target)
        // 提及跟已读游标走：跳到目标即上报已读，服务端据此把该提及移出未读列表。
        markRead(target)
    }

    /** 跳到下一条有未读表态的消息。 */
    fun jumpToNextReaction() {
        val target = _reactionJumpIds.value.lastOrNull() ?: return
        _reactionJumpIds.value = _reactionJumpIds.value - target
        jumpToMessage(target)
        if (_reactionJumpIds.value.isEmpty()) {
            // 本次快照里所有表态目标都看过了：用快照边界推进表态游标。
            acknowledgeReactionsForSnapshot()
        }
    }

    /** 重新拉取置顶消息列表。 */
    fun refreshPins(chatId: String? = null) {
        val target = chatId ?: _chatId.value ?: return
        val threadRootId = _threadId.value
        viewModelScope.launch {
            runCatching {
                if (threadRootId.isNullOrBlank()) {
                    api.pins(target)
                } else {
                    api.threadPins(target, threadRootId)
                }
            }
                .onSuccess { resp ->
                    _uiState.value = _uiState.value.copy(pins = resp.pins)
                }
        }
    }

    /** 置顶 / 取消置顶一条消息（仅管理员）。 */
    fun togglePin(message: MessageDto, onDone: (String) -> Unit, onError: (String) -> Unit) {
        val chatId = _chatId.value ?: return
        val existing = _uiState.value.pins.firstOrNull { it.message.id == message.id }
        viewModelScope.launch {
            val result = if (existing == null) {
                runCatching { api.createPin(chatId, message.id) }
            } else {
                runCatching {
                    api.deletePin(chatId, existing.id)
                    null
                }
            }
            result
                .onSuccess {
                    refreshPins(chatId)
                    onDone(
                        getString(
                            if (existing == null) {
                                R.string.chat_pinned
                            } else {
                                R.string.chat_unpinned
                            },
                        ),
                    )
                }
                .onFailure {
                    onError(it.message ?: getString(R.string.chat_action_failed))
                }
        }
    }

    /** 收藏消息。 */
    fun saveMessage(messageId: String, onDone: (String) -> Unit, onError: (String) -> Unit) {
        viewModelScope.launch {
            runCatching { api.saveMessage(messageId) }
                .onSuccess { onDone(getString(R.string.chat_saved_message)) }
                .onFailure { onError(it.message ?: getString(R.string.chat_action_failed)) }
        }
    }

    /** 收藏 / 取消收藏贴纸。 */
    fun setStickerFavorite(
        stickerId: String,
        favorite: Boolean,
        onDone: (String) -> Unit,
        onError: (String) -> Unit,
        sticker: StickerSummaryDto? = null,
    ) {
        viewModelScope.launch {
            val result = if (favorite) {
                runCatching { api.favoriteSticker(stickerId) }
            } else {
                runCatching { api.unfavoriteSticker(stickerId) }
            }
            result
                .onSuccess {
                    store.applyStickerFavorite(stickerId, favorite)
                    val favoriteSummary = if (favorite) {
                        sticker?.copy(isFavorited = true) ?: findStickerSummary(stickerId)
                    } else {
                        null
                    }
                    _stickerPanel.value = applyStickerFavoriteToPanel(
                        panel = _stickerPanel.value,
                        stickerId = stickerId,
                        sticker = favoriteSummary,
                        favorite = favorite,
                    )
                    onDone(
                        getString(
                            if (favorite) {
                                R.string.chat_sticker_favorited
                            } else {
                                R.string.chat_sticker_unfavorited
                            },
                        ),
                    )
                }
                .onFailure { onError(it.message ?: getString(R.string.chat_action_failed)) }
        }
    }

    // ---- 聊天内贴纸预览 ----

    /** 打开贴纸预览并加载贴纸详情（含所属贴纸包）。 */
    fun loadStickerPreview(stickerId: String) {
        val current = _stickerPreview.value
        if (current.stickerId == stickerId && current.detail != null) return
        _stickerPreview.value = StickerPreviewUiState(stickerId = stickerId, loading = true)
        viewModelScope.launch {
            runCatching { api.stickerDetail(stickerId) }
                .onSuccess { detail ->
                    _stickerPreview.value = StickerPreviewUiState(
                        stickerId = stickerId,
                        detail = detail,
                        subscribed = detail.packs.firstOrNull()?.isSubscribed == true,
                    )
                }
                .onFailure {
                    _stickerPreview.value = StickerPreviewUiState(
                        stickerId = stickerId,
                        error = it.message ?: getString(R.string.chat_action_failed),
                    )
                }
        }
    }

    fun dismissStickerPreview() {
        _stickerPreview.value = StickerPreviewUiState()
    }

    /** 预览内收藏 / 取消收藏（乐观更新，失败回滚）。 */
    fun toggleStickerFavoriteFromPreview() {
        val state = _stickerPreview.value
        val detail = state.detail ?: return
        if (state.busyFavorite) return
        val favorite = !detail.isFavorited
        _stickerPreview.value = state.copy(
            busyFavorite = true,
            detail = detail.copy(isFavorited = favorite),
        )
        viewModelScope.launch {
            runCatching {
                if (favorite) api.favoriteSticker(detail.id)
                else api.unfavoriteSticker(detail.id)
            }
                .onSuccess {
                    store.applyStickerFavorite(detail.id, favorite)
                    val favoriteSummary = StickerSummaryDto(
                        id = detail.id,
                        media = detail.media,
                        emoji = detail.emoji,
                        name = detail.name,
                        description = detail.description,
                        createdAt = detail.createdAt,
                        isFavorited = favorite,
                    )
                    _stickerPanel.value = applyStickerFavoriteToPanel(
                        panel = _stickerPanel.value,
                        stickerId = detail.id,
                        sticker = favoriteSummary,
                        favorite = favorite,
                    )
                    _stickerPreview.value = _stickerPreview.value.copy(busyFavorite = false)
                }
                .onFailure {
                    _stickerPreview.value = _stickerPreview.value.copy(
                        busyFavorite = false,
                        detail = detail,
                        error = it.message ?: getString(R.string.chat_action_failed),
                    )
                }
        }
    }

    /** 预览内订阅 / 取消订阅第一个所属贴纸包（乐观更新，失败回滚）。 */
    fun toggleStickerPackSubscriptionFromPreview() {
        val state = _stickerPreview.value
        val pack = state.detail?.packs?.firstOrNull() ?: return
        if (state.busySubscribe) return
        val subscribed = !state.subscribed
        _stickerPreview.value = state.copy(
            busySubscribe = true,
            subscribed = subscribed,
        )
        viewModelScope.launch {
            runCatching {
                if (subscribed) api.subscribeStickerPack(pack.id)
                else api.unsubscribeStickerPack(pack.id)
            }
                .onSuccess {
                    _stickerPanel.value = _stickerPanel.value.copy(
                        packs = _stickerPanel.value.packs.map {
                            if (it.id == pack.id) it.copy(isSubscribed = subscribed) else it
                        },
                    )
                    _stickerPreview.value = _stickerPreview.value.copy(busySubscribe = false)
                }
                .onFailure {
                    _stickerPreview.value = _stickerPreview.value.copy(
                        busySubscribe = false,
                        subscribed = state.subscribed,
                        error = it.message ?: getString(R.string.chat_action_failed),
                    )
                }
        }
    }

    /** 从用户资料弹窗发起私聊：查找与 uid 的既有 DM 会话并跳转。 */
    fun openDmWith(
        uid: Int,
        onFound: (chatId: String, title: String) -> Unit,
        onError: (String) -> Unit,
    ) {
        viewModelScope.launch {
            runCatching {
                store.chats.value.firstOrNull { it.kind == "dm" && it.peer?.uid == uid }
                    ?: api.chats(limit = 100).chats
                        .firstOrNull { it.kind == "dm" && it.peer?.uid == uid }
            }
                .onSuccess { dm ->
                    if (dm == null) {
                        onError(getString(R.string.chat_dm_unavailable))
                    } else {
                        onFound(
                            dm.id,
                            dm.peer?.username?.takeIf { it.isNotBlank() } ?: dm.name ?: dm.id,
                        )
                    }
                }
                .onFailure { onError(it.message ?: getString(R.string.chat_dm_unavailable)) }
        }
    }

    /** 判断 uid 是否已经是当前用户的好友。 */
    fun isFriendWith(uid: Int, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val isFriend = runCatching { api.friends().friends }
                .getOrNull()
                ?.any { it.user.uid == uid } == true
            onResult(isFriend)
        }
    }

    /** 目标用户的好友验证要求；失败返回 null。 */
    suspend fun friendAddInfo(uid: Int): FriendAddInfoResponse? =
        runCatching { api.friendAddInfo(uid) }.getOrNull()

    /** 发送好友请求；成功返回 true，失败时写入错误信息并返回 false。 */
    suspend fun sendFriendRequest(uid: Int, message: String?): Boolean {
        return runCatching { api.createFriendRequest(uid, message) }
            .onFailure {
                _uiState.value = _uiState.value.copy(
                    error = it.message ?: getString(R.string.chat_action_failed),
                )
            }
            .isSuccess
    }

    /** 根据当前消息缓存构造贴纸摘要（用于收藏后同步到收藏面板）。 */
    private fun findStickerSummary(stickerId: String): StickerSummaryDto? {
        val message = _messages.value.asSequence()
            .mapNotNull { (it as? ChatItem.Server)?.message }
            .firstOrNull { it.sticker?.id == stickerId }
        val media = message?.sticker?.media ?: return null
        return StickerSummaryDto(
            id = stickerId,
            media = media,
            emoji = message.sticker?.emoji.orEmpty(),
            name = message.sticker?.name,
            description = message.sticker?.description,
            createdAt = message.sticker?.createdAt,
            isFavorited = true,
        )
    }

    /**
     * 先用 SQLite 本地缓存渲染最近消息，再让网络加载合并进来。
     *
     * 只读不写：消息写穿由 AppGraph 的全局观察器负责，所以后台收到的新消息、
     * 离开聊天页之后的变化也会落库；这里不再随 ViewModel 销毁丢失。
     */
    private fun hydrateMessageCache(chatId: String, threadId: String?) {
        val account = AppGraph.messageCacheAccount()
        cacheLoadJob = viewModelScope.launch {
            val cached = AppGraph.localCache.loadRecentMessages(
                account,
                chatId,
                threadId,
                limit = 100,
            )
            if (cached.isEmpty()) return@launch
            val timeline = AppGraph.store.timelineKey(chatId, threadId)
            if (!AppGraph.store.messages.value[timeline].isNullOrEmpty()) return@launch
            AppGraph.store.setMessages(chatId, threadId, cached)
            AppLog.d("ChatCache", "hydrated ${cached.size} cached messages for $timeline")
        }
    }

    fun loadMessages() {
        val chatId = _chatId.value ?: return
        val threadId = _threadId.value
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                loading = true,
                initialScrollPending = true,
                error = null,
            )
            runCatching {
                // 优先用 messageSync.page 取“与游标一致”的快照；不支持时退回 REST 历史。
                syncPage(chatId, threadId, max = 100) ?: api.messages(chatId = chatId, threadId = threadId, max = 100)
            }
                .onSuccess { resp ->
                    // 与本地完整历史合并，而不是用最新一页覆盖掉缓存里更早的消息。
                    store.appendMessages(chatId, threadId, resp.messages)
                    // 先取「第一条未读」再上报已读：markRead() 成功后会把本地未读数清零、
                    // 已读位置推到最新，顺序反过来时定位会随网络时序偶发失效。
                    val target = resolveInitialScrollTarget(chatId, threadId)
                    // 没有未读时 target 为 null，不能把「已取过」标记置位，
                    // 否则会话数据稍后才就绪（首个 loadMessages 拿不到 lastRead）时，
                    // 分隔线就永远不会出现。
                    if (!unreadDividerCaptured && target != null) {
                        unreadDividerCaptured = true
                        _uiState.value = _uiState.value.copy(unreadDividerBeforeId = target)
                    }
                    val currentTarget = _uiState.value.scrollToMessageId
                    val scrollTarget = currentTarget ?: target
                    _uiState.value = _uiState.value.copy(
                        hasNewer = resp.newerCursor != null,
                        scrollToMessageId = scrollTarget,
                        // 有定位目标时挡住吸底，等 scrollToMessageId 消费完再放开。
                        initialScrollPending = scrollTarget != null,
                    )
                    resp.messages.lastOrNull()?.let { markRead(it.id) }
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        error = it.message,
                        initialScrollPending = false,
                    )
                }
            _uiState.value = _uiState.value.copy(loading = false)
        }
    }

    /**
     * 向下补页：把比当前窗口更新的一批消息取回来（跳进历史后再回到最新时使用）。
     *
     * 与 [loadOlder] 对称，优先走与游标一致的消息同步页，失败回退 REST。
     */
    fun loadNewer() {
        val chatId = _chatId.value ?: return
        val threadId = _threadId.value
        val current = store.messages.value[store.timelineKey(chatId, threadId)].orEmpty()
        val newest = current.lastOrNull() ?: return
        if (_uiState.value.loadingNewer) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(loadingNewer = true)
            val cachedNewer = runCatching {
                AppGraph.localCache.loadMessagesAfter(
                    AppGraph.messageCacheAccount(),
                    chatId,
                    threadId,
                    newest.createdAt.orEmpty(),
                    newest.id,
                    LOCAL_MESSAGE_PAGE_SIZE,
                )
            }.getOrDefault(emptyList())
            if (cachedNewer.isNotEmpty()) {
                store.appendMessages(chatId, threadId, cachedNewer)
                _uiState.value = _uiState.value.copy(loadingNewer = false)
                return@launch
            }
            runCatching {
                syncPage(chatId, threadId, after = newest.id, max = 50)
                    ?: api.messages(chatId = chatId, threadId = threadId, after = newest.id, max = 50)
            }
                .onSuccess { resp ->
                    if (resp.messages.isNotEmpty()) {
                        store.appendMessages(chatId, threadId, resp.messages)
                        resp.messages.lastOrNull()?.let { markRead(it.id) }
                    }
                    _uiState.value = _uiState.value.copy(hasNewer = resp.newerCursor != null)
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(error = it.message)
                }
            _uiState.value = _uiState.value.copy(loadingNewer = false)
        }
    }

    fun loadOlder() {
        val chatId = _chatId.value ?: return
        val threadId = _threadId.value
        val current = store.messages.value[store.timelineKey(chatId, threadId)].orEmpty()
        val oldest = current.firstOrNull() ?: return
        if (_uiState.value.loadingOlder) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(loadingOlder = true)
            val cachedOlder = runCatching {
                AppGraph.localCache.loadMessagesBefore(
                    AppGraph.messageCacheAccount(),
                    chatId,
                    threadId,
                    oldest.createdAt.orEmpty(),
                    oldest.id,
                    LOCAL_MESSAGE_PAGE_SIZE,
                )
            }.getOrDefault(emptyList())
            if (cachedOlder.isNotEmpty()) {
                store.appendMessages(chatId, threadId, cachedOlder)
                _uiState.value = _uiState.value.copy(loadingOlder = false)
                return@launch
            }
            runCatching {
                syncPage(chatId, threadId, before = oldest.id, max = 50)
                    ?: api.messages(chatId = chatId, threadId = threadId, before = oldest.id, max = 50)
            }
                .onSuccess { resp ->
                    if (resp.messages.isNotEmpty()) {
                        store.appendMessages(chatId, threadId, resp.messages)
                    }
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(error = it.message)
                }
            _uiState.value = _uiState.value.copy(loadingOlder = false)
        }
    }

    /**
     * 取消息同步页；同步未启用 / 尚未 resume / 超时 / 被撤销时返回 null，由调用方回退 REST。
     */
    private suspend fun syncPage(
        chatId: String,
        threadId: String?,
        before: String? = null,
        after: String? = null,
        around: String? = null,
        max: Int = 100,
    ): ListMessagesResponse? {
        val sync = AppGraph.messageSync
        if (!sync.isSupported) return null
        return runCatching {
            sync.page(
                chatId = chatId,
                threadId = threadId,
                before = before,
                after = after,
                around = around,
                max = max,
            )?.page
        }.getOrNull()
    }

    fun setReplyTarget(message: MessageDto?) {
        _uiState.value = _uiState.value.copy(replyTarget = message)
    }

    fun dismissError() {
        _uiState.value = _uiState.value.copy(error = null)
    }

    /** 消费一次性成功提示（界面 toast 后调用）。 */
    fun consumeNotice() {
        _uiState.value = _uiState.value.copy(notice = null)
    }

    // ---- 链接预览（草稿阶段） ----

    /**
     * 草稿正文变化时刷新链接预览：只对新增的 URL 走一次 `messages.previewLinks`
     * （实时通道未连接时静默失败；发送仍会带上 enabled 意图交给服务端抓取）。
     */
    fun loadDraftLinkPreviews(text: String) {
        val chatId = _chatId.value ?: return
        val urls = LinkPreviewUrls.extract(text)
        if (urls.isEmpty()) {
            if (_uiState.value.linkPreviews.isNotEmpty()) {
                _uiState.value = _uiState.value.copy(linkPreviews = emptyMap())
            }
            return
        }
        val known = _uiState.value.linkPreviews.keys
        val stale = _uiState.value.linkPreviews.filterKeys { it !in urls }
        if (stale.isNotEmpty()) {
            _uiState.value = _uiState.value.copy(linkPreviews = _uiState.value.linkPreviews - stale.keys)
        }
        val missing = urls.filterNot { it in known }
        if (missing.isEmpty()) return
        viewModelScope.launch {
            val previews = engine.previewLinks(chatId, missing) ?: return@launch
            val merged = _uiState.value.linkPreviews + previews.associateBy { it.url }
            _uiState.value = _uiState.value.copy(linkPreviews = merged.filterKeys { it in urls })
        }
    }

    /** 开启 / 关闭某条链接的预览。 */
    fun toggleLinkPreview(url: String) {
        val disabled = _uiState.value.disabledLinkPreviews
        _uiState.value = _uiState.value.copy(
            disabledLinkPreviews = if (url in disabled) disabled - url else disabled + url,
        )
    }

    /** 发送时提交的链接预览元数据；没有可预览链接时为 null。 */
    private fun draftMetadata(text: String?): MessageMetadataInputDto? =
        LinkPreviewUrls.metadataFor(text, _uiState.value.disabledLinkPreviews)

    // ---- 多选 ----

    /** 进入多选模式；带 [messageId] 时同时选中该条。 */
    fun enterSelection(messageId: String? = null) {
        selectionAnchor = messageId
        _uiState.value = _uiState.value.copy(
            selectionMode = true,
            selectedIds = messageId?.let { setOf(it) } ?: emptySet(),
            replyTarget = null,
            forwardPickerOpen = false,
        )
    }

    fun exitSelection() {
        selectionAnchor = null
        _uiState.value = _uiState.value.copy(selectionMode = false, selectedIds = emptySet())
    }

    fun toggleSelection(messageId: String) {
        val current = _uiState.value.selectedIds
        val next = if (messageId in current) current - messageId else current + messageId
        if (next.size > MAX_BULK_DELETE_MESSAGES) {
            setError(getString(R.string.chat_selection_select_limit, MAX_BULK_DELETE_MESSAGES))
            return
        }
        selectionAnchor = messageId
        _uiState.value = _uiState.value.copy(selectedIds = next)
    }

    /**
     * 「选择到这里」：把锚点到目标之间的可选中消息并入选区（跳过系统消息与已删除）。
     */
    fun extendSelectionTo(messageId: String) {
        val anchorId = selectionAnchor ?: return
        val list = _messages.value.mapNotNull { (it as? ChatItem.Server)?.message }
        val anchorIndex = list.indexOfFirst { it.id == anchorId }
        val targetIndex = list.indexOfFirst { it.id == messageId }
        if (anchorIndex < 0 || targetIndex < 0) return
        val range = if (anchorIndex <= targetIndex) {
            list.subList(anchorIndex, targetIndex + 1)
        } else {
            list.subList(targetIndex, anchorIndex + 1)
        }
        val ids = range.filter { it.canSelect }.map { it.id }
        val merged = _uiState.value.selectedIds + ids
        if (merged.size > MAX_BULK_DELETE_MESSAGES) {
            setError(getString(R.string.chat_selection_select_limit, MAX_BULK_DELETE_MESSAGES))
        }
        selectionAnchor = messageId
        _uiState.value = _uiState.value.copy(selectedIds = merged)
    }

    /** 选中的消息（按时间顺序）。 */
    fun selectedMessages(): List<MessageDto> {
        val ids = _uiState.value.selectedIds
        return _messages.value.mapNotNull { (it as? ChatItem.Server)?.message }
            .filter { it.id in ids }
            .sortedBy { it.id.toLongOrNull() ?: 0L }
    }

    /**
     * 批量撤回选中的消息（服务端一次事务，最多 100 条）。
     *
     * 已撤回的消息在重试时视为成功；`complete=false` 说明元数据还没对齐，补拉一次窗口。
     */
    fun recallSelected() {
        val chatId = _chatId.value ?: return
        val threadId = _threadId.value
        val ids = _uiState.value.selectedIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            runCatching { api.bulkDeleteMessages(chatId, ids) }
                .onSuccess { payload ->
                    store.removeMessages(chatId, threadId, ids)
                    payload.threadRootIds?.forEach { rootId -> store.removeMessages(chatId, rootId, ids) }
                    exitSelection()
                    setNotice(getString(R.string.chat_selection_recalled, ids.size))
                    if (payload.complete != true) loadMessages()
                }
                .onFailure {
                    setError(getString(R.string.chat_selection_recall_failed, it.message))
                }
        }
    }

    // ---- 转发 ----

    /** 从消息菜单发起单条转发：先选目标会话。 */
    fun startForward(message: MessageDto) = startForward(listOf(message))

    /** 从多选 / 消息菜单发起转发：校验后打开目标选择器。 */
    fun startForward(messages: List<MessageDto>) {
        val chatId = _chatId.value ?: return
        val sources = messages
            .filter { it.canForward && it.chatId == chatId }
            .distinctBy { it.id }
            .sortedBy { it.id.toLongOrNull() ?: 0L }
        if (sources.isEmpty()) {
            setError(getString(R.string.chat_forward_invalid))
            return
        }
        if (sources.size > MAX_FORWARD_MESSAGES) {
            setError(getString(R.string.chat_selection_limit, MAX_FORWARD_MESSAGES))
            return
        }
        store.setPendingForward(sources, chatId, _threadId.value)
        pendingForwardCommentSent = false
        _uiState.value = _uiState.value.copy(
            forwardPickerOpen = true,
            selectionMode = false,
            selectedIds = emptySet(),
            forwardPlaceholderConfirm = null,
        )
        selectionAnchor = null
    }

    /** 已有多选结果时直接转发这批消息。 */
    fun forwardSelection() = startForward(selectedMessages())

    fun openForwardPicker() {
        if (store.pendingForward.value == null) return
        _uiState.value = _uiState.value.copy(forwardPickerOpen = true)
    }

    fun closeForwardPicker() {
        _uiState.value = _uiState.value.copy(forwardPickerOpen = false)
    }

    /**
     * 选定转发目标；目标会话/话题由调用方负责跳转（同会话时直接留在本页输入附言）。
     */
    fun chooseForwardTarget(targetChatId: String, targetThreadId: String?) {
        val pending = store.pendingForward.value ?: return
        store.setPendingForward(pending.sources, targetChatId, targetThreadId)
        pendingForwardCommentSent = false
        _uiState.value = _uiState.value.copy(forwardPickerOpen = false)
    }

    fun cancelPendingForward() {
        store.clearPendingForward()
        pendingForwardCommentSent = false
        _uiState.value = _uiState.value.copy(forwardPickerOpen = false, forwardPlaceholderConfirm = null)
    }

    /** 当前会话是否就是待转发目标（决定输入区是否进入「附言」模式）。 */
    fun pendingForwardForCurrent(): PendingForward? {
        val pending = store.pendingForward.value ?: return null
        return pending.takeIf {
            it.targetChatId == _chatId.value && it.targetThreadId == _threadId.value
        }
    }

    /**
     * 提交待转发：先发附言（若填写），再转发来源消息。
     *
     * 服务端要求确认占位替换时把原因写入 [ChatUiState.forwardPlaceholderConfirm]，
     * 界面确认后调用 [confirmForwardPlaceholders] 重试。
     */
    fun sendPendingForward(comment: String) {
        val pending = store.pendingForward.value ?: return
        submitForward(pending, comment.trim(), allowPlaceholders = false)
    }

    /** 用户确认「占位替换」后继续转发（附言已发过则不再重复）。 */
    fun confirmForwardPlaceholders() {
        val pending = store.pendingForward.value ?: return
        _uiState.value = _uiState.value.copy(forwardPlaceholderConfirm = null)
        submitForward(pending, "", allowPlaceholders = true)
    }

    fun dismissForwardPlaceholderConfirm() {
        _uiState.value = _uiState.value.copy(forwardPlaceholderConfirm = null)
    }

    private fun submitForward(pending: PendingForward, comment: String, allowPlaceholders: Boolean) {
        if (pending.sources.isEmpty()) return
        viewModelScope.launch {
            try {
                if (comment.isNotBlank() && !pendingForwardCommentSent) {
                    engine.sendMessage(
                        chatId = pending.targetChatId,
                        text = comment,
                        replyRootId = pending.targetThreadId,
                        metadata = draftMetadata(comment),
                    ).getOrThrow()
                    pendingForwardCommentSent = true
                }
                engine.forward(
                    destinationChatId = pending.targetChatId,
                    threadId = pending.targetThreadId,
                    messages = pending.sources,
                    allowPlaceholders = allowPlaceholders,
                )
                    .onSuccess {
                        store.clearPendingForward()
                        pendingForwardCommentSent = false
                        _uiState.value = _uiState.value.copy(
                            forwardPlaceholderConfirm = null,
                            notice = getString(R.string.chat_forward_done),
                        )
                    }
                    .onFailure { error ->
                        if (error is ForwardPlaceholderRequiredException) {
                            _uiState.value = _uiState.value.copy(
                                forwardPlaceholderConfirm = error.reason.name,
                            )
                        } else {
                            setError(getString(R.string.chat_forward_failed, error.message))
                        }
                    }
            } catch (e: Exception) {
                setError(getString(R.string.chat_forward_failed, e.message))
            }
        }
    }

    private fun setError(message: String) {
        _uiState.value = _uiState.value.copy(error = message)
    }

    private fun setNotice(message: String) {
        _uiState.value = _uiState.value.copy(notice = message)
    }

    fun myUid(): Int = AppGraph.session.snapshot().me?.uid ?: -1

    fun myUser(): UserDto = AppGraph.session.snapshot().me?.let {
        UserDto(uid = it.uid, avatarUrl = it.avatarUrl, name = it.username)
    } ?: UserDto(uid = -1)

    /**
     * 群级与个人限制合并后的有效发言模式（管理员豁免）。
     *
     * 与服务端 `speaking::effective_mode` 同规则：取枚举序更大（更严格）的一档。
     */
    private fun effectiveSpeakingMode(role: String?, groupMode: String, memberMode: String): String {
        if (role == net.paigu.chahua.data.models.ROLE_ADMIN) {
            return net.paigu.chahua.data.models.SpeakingMode.UNRESTRICTED
        }
        val order = net.paigu.chahua.data.models.SpeakingMode.all
        val groupIndex = order.indexOf(groupMode).coerceAtLeast(0)
        val memberIndex = order.indexOf(memberMode).coerceAtLeast(0)
        return order[maxOf(groupIndex, memberIndex)]
    }

    /** 发言受限时输入框的占位文案；不受限返回 null。 */
    fun speakingPlaceholderRes(): Int? {
        val state = _uiState.value
        val mode = state.effectiveSpeakingMode
        val groupMode = state.speakingMode
        return when {
            state.threadMode && mode != net.paigu.chahua.data.models.SpeakingMode.READ_ONLY -> null
            !state.threadMode && groupMode == net.paigu.chahua.data.models.SpeakingMode.THREADS_ONLY &&
                mode == net.paigu.chahua.data.models.SpeakingMode.THREADS_ONLY ->
                R.string.speaking_placeholder_threads_only
            !state.threadMode && mode == net.paigu.chahua.data.models.SpeakingMode.REPLIES_ONLY ->
                R.string.speaking_placeholder_replies_only
            mode == net.paigu.chahua.data.models.SpeakingMode.READ_ONLY ->
                R.string.speaking_placeholder_read_only
            mode == net.paigu.chahua.data.models.SpeakingMode.THREADS_ONLY ->
                R.string.speaking_placeholder_threads_only
            else -> null
        }
    }

    /** 当前是否可以发送（话题内回复只看「禁止发言」）。 */
    fun canSendHere(): Boolean = !_uiState.value.speakingBlocked

    /** 被发言权限挡住时给一次提示。 */
    fun notifySpeakingBlocked() {
        setNotice(getString(speakingPlaceholderRes() ?: R.string.speaking_placeholder_read_only))
    }

    /**
     * 把发送失败的错误转成用户能懂的文案。
     *
     * 服务端在发言受限时返回 403 + `{"code":"speakingRestricted","effectiveSpeakingMode":…}`，
     * 这里识别出来并换成当前有效模式对应的说明。
     */
    private fun sendFailureText(error: Throwable): String {
        val raw = error.message.orEmpty()
        if (raw.contains("speakingRestricted")) {
            val mode = net.paigu.chahua.data.models.SpeakingMode.all
                .firstOrNull { raw.contains("effectiveSpeakingMode\":\"$it") }
                ?: _uiState.value.effectiveSpeakingMode
            val res = when (mode) {
                net.paigu.chahua.data.models.SpeakingMode.THREADS_ONLY ->
                    R.string.speaking_placeholder_threads_only
                net.paigu.chahua.data.models.SpeakingMode.REPLIES_ONLY ->
                    R.string.speaking_placeholder_replies_only
                else -> R.string.speaking_placeholder_read_only
            }
            return getString(R.string.chat_send_failed, getString(res))
        }
        return getString(R.string.chat_send_failed, raw)
    }

    /** 恢复当前会话的输入草稿（正文 + 回复目标）。 */
    suspend fun loadDraft(): net.paigu.chahua.data.ChatDraftState =
        AppGraph.settings.chatDraftState(_chatId.value.orEmpty(), _threadId.value)

    /** 保存草稿；不传 [replyToId] 时沿用当前回复目标。 */
    suspend fun saveDraft(text: String, replyToId: String? = _uiState.value.replyTarget?.id) =
        AppGraph.settings.saveChatDraft(
            chatId = _chatId.value.orEmpty(),
            threadId = _threadId.value,
            text = text,
            replyToId = replyToId,
        )

    /** 发送文字消息：入队后由待发队列负责上传/发送/重试。 */
    fun sendText(text: String) {
        val chatId = _chatId.value ?: return
        val reply = _uiState.value.replyTarget
        val threadId = _threadId.value
        AppGraph.outbox.submit(
            AppGraph.outbox.textEntry(
                chatId = chatId,
                threadId = threadId,
                text = text,
                replyToId = reply?.id,
                metadata = draftMetadata(text),
            ),
        )
        _uiState.value = _uiState.value.copy(replyTarget = null)
    }

    /**
     * 「＋1」：把 [message] 的正文用自己的账号原样再发一遍。
     *
     * 不引用原消息、不带附件；在话题里打开时发进同一个话题。
     * 正文里的 `@[uid:N]` 提及会原样带上，由服务端重新解析。
     */
    fun repeatMessage(message: MessageDto) {
        val text = message.message?.takeIf { it.isNotBlank() } ?: return
        val chatId = _chatId.value ?: return
        val threadId = _threadId.value
        AppGraph.outbox.submit(
            AppGraph.outbox.textEntry(
                chatId = chatId,
                threadId = threadId,
                text = text,
                replyToId = null,
            ),
        )
    }

    /** 重试一条失败的待发消息。 */
    fun retryPending(clientGeneratedId: String) {
        AppGraph.outbox.retry(clientGeneratedId)
    }

    /** 撤回一条还没发出去的待发消息。 */
    fun cancelPending(clientGeneratedId: String) {
        AppGraph.outbox.cancel(clientGeneratedId)
    }

    /** 选择图片后：上传到对象存储，再以附件形式发送消息。 */    /** 从输入框发送：可带文字 + 附件草稿，也可只发送文字。 */
    fun sendDraft(text: String, attachment: DraftAttachment?) {
        if (text.isBlank() && attachment == null) return
        if (attachment == null) {
            sendText(text)
        } else {
            sendAttachment(text, attachment)
        }
    }

    fun jumpToMessage(messageId: String) {
        val chatId = _chatId.value ?: return
        val threadId = _threadId.value
        val current = store.messages.value[store.timelineKey(chatId, threadId)].orEmpty()
        _uiState.value = _uiState.value.copy(highlightMessageId = messageId)
        if (current.any { it.id == messageId }) {
            _uiState.value = _uiState.value.copy(scrollToMessageId = messageId)
            return
        }
        viewModelScope.launch {
            runCatching {
                syncPage(chatId, threadId, around = messageId, max = 60)
                    ?: api.messages(chatId = chatId, threadId = threadId, around = messageId, max = 60)
            }
                .onSuccess { resp ->
                    store.appendMessages(chatId, threadId, resp.messages)
                    _uiState.value = _uiState.value.copy(scrollToMessageId = messageId)
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        error = getString(R.string.chat_action_failed, it.message),
                        highlightMessageId = null,
                    )
                }
        }
    }

    /** 高亮动画播完后清掉标记。 */
    fun clearHighlight() {
        if (_uiState.value.highlightMessageId != null) {
            _uiState.value = _uiState.value.copy(highlightMessageId = null)
        }
    }

    fun clearScrollTarget() {
        _uiState.value = _uiState.value.copy(
            scrollToMessageId = null,
            initialScrollPending = false,
        )
    }

    /**
     * 通用附件发送：把附件描述交给待发队列，上传与发送都由队列负责。
     *
     * 服务端规则：`text` 消息只能带图片/视频；普通文件必须用 `file` 消息类型，
     * 且 `file` 消息不能附带文字。因此「文件 + 文字」会拆成两条记录，先文字后文件。
     */
    fun sendAttachment(text: String, attachment: DraftAttachment) {
        val chatId = _chatId.value ?: return
        val reply = _uiState.value.replyTarget
        val threadId = _threadId.value
        viewModelScope.launch {
            val prepared = runCatching { describeAttachment(attachment) }.getOrElse { error ->
                _uiState.value = _uiState.value.copy(error = sendFailureText(error))
                return@launch
            }
            if (attachment.kind == "image" && (prepared.size ?: 0L) > MAX_IMAGE_BYTES) {
                _uiState.value = _uiState.value.copy(error = getString(R.string.chat_image_too_large))
                return@launch
            }
            val isFile = attachment.kind == "file"
            if (isFile && text.isNotBlank()) {
                AppGraph.outbox.submit(
                    AppGraph.outbox.textEntry(
                        chatId = chatId,
                        threadId = threadId,
                        text = text.trim(),
                        replyToId = reply?.id,
                    ),
                )
            }
            AppGraph.outbox.submit(
                OutboxEntry(
                    clientGeneratedId = AppGraph.outbox.newClientGeneratedId(),
                    chatId = chatId,
                    threadId = threadId,
                    messageType = if (isFile) "file" else "text",
                    text = if (isFile) null else text.ifBlank { null },
                    replyToId = reply?.id,
                    attachments = listOf(prepared),
                    metadata = if (isFile) null else draftMetadata(text),
                    createdAt = Instant.now().toString(),
                ),
            )
            _uiState.value = _uiState.value.copy(replyTarget = null)
        }
    }

    /** 多张图片合并为一条消息发送：一条记录带全部附件，队列上传完再一次提交。 */
    fun sendImagesBatch(text: String, images: List<DraftAttachment>) {
        if (images.isEmpty()) return
        val chatId = _chatId.value ?: return
        val reply = _uiState.value.replyTarget
        val threadId = _threadId.value
        viewModelScope.launch {
            val prepared = images.mapNotNull { draft ->
                runCatching { describeAttachment(draft) }.getOrNull()
            }
            if (prepared.isEmpty()) {
                _uiState.value = _uiState.value.copy(error = getString(R.string.chat_read_file_failed))
                return@launch
            }
            if (prepared.any { (it.size ?: 0L) > MAX_IMAGE_BYTES }) {
                _uiState.value = _uiState.value.copy(error = getString(R.string.chat_image_too_large))
                return@launch
            }
            AppGraph.outbox.submit(
                OutboxEntry(
                    clientGeneratedId = AppGraph.outbox.newClientGeneratedId(),
                    chatId = chatId,
                    threadId = threadId,
                    messageType = "text",
                    text = text.ifBlank { null },
                    replyToId = reply?.id,
                    attachments = prepared,
                    metadata = draftMetadata(text),
                    createdAt = Instant.now().toString(),
                ),
            )
            _uiState.value = _uiState.value.copy(replyTarget = null)
        }
    }

    /** 直接发送贴纸消息，不改变输入框中的文字。 */
    fun sendSticker(sticker: StickerSummaryDto) {
        val chatId = _chatId.value ?: return
        val reply = _uiState.value.replyTarget
        val threadId = _threadId.value
        val entry = OutboxEntry(
            clientGeneratedId = AppGraph.outbox.newClientGeneratedId(),
            chatId = chatId,
            threadId = threadId,
            messageType = "sticker",
            stickerId = sticker.id,
            replyToId = reply?.id,
            createdAt = Instant.now().toString(),
        )
        // 队列的记录只有贴纸 ID，本地气泡要显示原图，所以临时记住这次的贴纸摘要。
        pendingStickers[entry.clientGeneratedId] = sticker
        AppGraph.outbox.submit(entry)
        _uiState.value = _uiState.value.copy(replyTarget = null)
    }

    /** 读取附件的元数据（名称、MIME、尺寸），不改动字节内容。 */
    private suspend fun describeAttachment(attachment: DraftAttachment): OutboxAttachment {
        val resolver = getApplication<Application>().contentResolver
        val uri = Uri.parse(attachment.uriString)
        val mime = attachment.mimeType.ifBlank {
            resolver.getType(uri) ?: "application/octet-stream"
        }
        val name = attachment.fileName.ifBlank {
            queryDisplayName(uri) ?: "file_${System.currentTimeMillis()}"
        }
        val size = querySize(uri)
        val bounds = if (attachment.kind == "image") {
            runCatching {
                resolver.openInputStream(uri)?.use { it.readBytes() }?.let { imageBounds(it) }
            }.getOrNull()
        } else {
            null
        }
        return OutboxAttachment(
            uri = attachment.uriString,
            name = name,
            mimeType = mime,
            kind = attachment.kind,
            width = bounds?.first,
            height = bounds?.second,
            size = size,
        )
    }

    /** 压缩视频到本地缓存，完成后通过回调返回 file:// Uri。 */
    fun compressVideo(uriString: String, onReady: (String) -> Unit, onError: (String) -> Unit) {
        VideoCompressor.compress(getApplication(), uriString, viewModelScope, onReady, onError)
    }

    // ---- 表情面板 ----

    fun loadStickerPanel() {
        if (_stickerPanel.value.loadingPacks) return
        viewModelScope.launch {
            _stickerPanel.value = _stickerPanel.value.copy(loadingPacks = true, error = null)
            runCatching {
                val owned = api.ownedStickerPacks().packs
                val subscribed = api.subscribedStickerPacks().packs
                val favorites = api.favoriteStickers().stickers
                val ownedIds = owned.mapTo(HashSet()) { it.id }
                Triple(
                    owned + subscribed.filterNot { it.id in ownedIds },
                    favorites,
                    AppGraph.session.snapshot().me?.stickerPackOrder.orEmpty(),
                )
            }
                .onSuccess { (packs, favorites, order) ->
                    val sorted = sortPacksByOrder(packs, order)
                    _stickerPanel.value = _stickerPanel.value.copy(
                        favorites = favorites,
                        packs = sorted,
                        selectedPackId = sorted.firstOrNull()?.id,
                        loadingPacks = false,
                    )
                }
                .onFailure {
                    _stickerPanel.value = _stickerPanel.value.copy(
                        loadingPacks = false,
                        error = it.message,
                    )
                }
        }
    }

    fun selectStickerPack(packId: String) {
        val state = _stickerPanel.value
        if (state.details.containsKey(packId)) {
            _stickerPanel.value = state.copy(selectedPackId = packId)
            return
        }
        if (state.loadingPackId == packId) return
        viewModelScope.launch {
            _stickerPanel.value = state.copy(loadingPackId = packId, error = null)
            runCatching { api.stickerPackDetail(packId) }
                .onSuccess { detail ->
                    val current = _stickerPanel.value
                    _stickerPanel.value = current.copy(
                        details = current.details + (packId to detail),
                        selectedPackId = packId,
                        loadingPackId = null,
                    )
                }
                .onFailure {
                    _stickerPanel.value = _stickerPanel.value.copy(
                        loadingPackId = null,
                        error = it.message,
                    )
                }
        }
    }

    fun dismissStickerError() {
        _stickerPanel.value = _stickerPanel.value.copy(error = null)
    }

    /** 输入 @ 后按当前输入内容检索群成员，作为 @ 候选。*/
    fun searchMentionCandidates(query: String) {
        val chatId = _chatId.value ?: return
        mentionSearchJob?.cancel()
        mentionSearchJob = viewModelScope.launch {
            runCatching {
                api.members(
                    chatId = chatId,
                    limit = 20,
                    q = query.trim().takeIf { it.isNotBlank() },
                )
            }
                .onSuccess { resp ->
                    _mentionCandidates.value = resp.members.map {
                        UserDto(
                            uid = it.uid,
                            avatarUrl = it.avatarUrl,
                            name = it.username,
                        )
                    }
                }
                .onFailure {
                    _mentionCandidates.value = emptyList()
                }
        }
    }

    fun clearMentionCandidates() {
        _mentionCandidates.value = emptyList()
    }

    private fun removePending(clientGeneratedId: String?) {
        if (clientGeneratedId == null) return
        _pending.update { it.filterNot { p -> p.clientGeneratedId == clientGeneratedId } }
    }

    fun toggleReaction(message: MessageDto, emoji: String) {
        val chatId = _chatId.value ?: return
        val existing = message.reactions.firstOrNull { it.emoji == emoji }
        val add = existing?.reactedByMe != true

        if (add) {
            val myReactionCount = message.reactions.count { it.reactedByMe == true }
            if (myReactionCount >= MAX_REACTIONS_PER_USER_PER_MESSAGE) {
                _uiState.value = _uiState.value.copy(
                    error = getString(R.string.chat_reaction_limit, MAX_REACTIONS_PER_USER_PER_MESSAGE),
                )
                return
            }
            if (existing == null && message.reactions.size >= MAX_DISTINCT_REACTIONS_PER_MESSAGE) {
                _uiState.value = _uiState.value.copy(
                    error = getString(R.string.chat_reaction_distinct_limit, MAX_DISTINCT_REACTIONS_PER_MESSAGE),
                )
                return
            }
            viewModelScope.launch { AppGraph.settings.addRecentReaction(emoji) }
        }

        val newReactions = buildList {
            addAll(message.reactions)
            if (add) {
                val index = indexOfFirst { it.emoji == emoji }
                if (index >= 0) {
                    val current = this[index]
                    this[index] = current.copy(count = current.count + 1, reactedByMe = true)
                } else {
                    add(ReactionDto(emoji = emoji, count = 1, reactedByMe = true))
                }
            } else {
                val index = indexOfFirst { it.emoji == emoji }
                if (index >= 0) {
                    val current = this[index]
                    if (current.count <= 1) removeAt(index) else {
                        this[index] = current.copy(count = current.count - 1, reactedByMe = false)
                    }
                }
            }
        }
        // 乐观更新：立即上屏，请求失败时静默回滚（等待 WS reactionUpdated 覆盖）
        store.onReactionUpdate(chatId, message.id, newReactions)
        viewModelScope.launch {
            runCatching {
                if (add) api.addReaction(chatId, message.id, emoji)
                else api.removeReaction(chatId, message.id, emoji)
            }.onFailure {
                store.onReactionUpdate(chatId, message.id, message.reactions)
            }
        }
    }

    /** 发送语音消息：上传音频附件后以 messageType=audio 发送。 */
    fun sendVoice(
        uriString: String,
        mimeType: String,
        fileName: String,
        onDone: () -> Unit,
    ) {
        val chatId = _chatId.value ?: return
        val threadId = _threadId.value
        viewModelScope.launch {
            try {
                val context = getApplication<Application>()
                val uri = Uri.parse(uriString)
                val resolver = context.contentResolver
                val name = fileName.ifBlank {
                    queryDisplayName(uri) ?: "voice_${System.currentTimeMillis()}.m4a"
                }
                val fileSize = querySize(uri)
                    ?: resolver.openInputStream(uri)?.use { it.readBytes().size.toLong() }
                    ?: 0L
                val upload = api.uploadUrl(
                    UploadUrlRequest(
                        filename = name,
                        contentType = mimeType,
                        size = fileSize,
                    ),
                )
                api.uploadStream(
                    uploadUrl = upload.uploadUrl,
                    headers = upload.uploadHeaders,
                    content = {
                        resolver.openInputStream(uri)
                            ?: throw IllegalStateException(getString(R.string.chat_read_file_failed))
                    },
                    contentType = mimeType,
                    contentLength = fileSize.takeIf { it > 0 },
                )
                engine.sendMessage(
                    chatId = chatId,
                    text = null,
                    replyRootId = threadId,
                    attachmentIds = listOf(upload.attachmentId),
                    messageType = "audio",
                )
                    .onFailure {
                        _uiState.value = _uiState.value.copy(
                            error = sendFailureText(it),
                        )
                    }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    error = sendFailureText(e),
                )
            } finally {
                onDone()
            }
        }
    }

    /** 拉取表态详情；失败时返回 null，由详情弹窗展示空态。 */
    suspend fun reactionDetails(messageId: String): ReactionDetailResponse? {
        val chatId = _chatId.value ?: return null
        return runCatching { api.reactionDetails(chatId, messageId) }.getOrNull()
    }

    fun deleteMessage(message: MessageDto, onSuccess: (() -> Unit)? = null) {
        val chatId = _chatId.value ?: return
        viewModelScope.launch {
            runCatching {
                api.deleteMessage(chatId, message.id)
                store.removeMessages(chatId, _threadId.value, listOf(message.id))
                refreshAroundMessage(message.id)
            }.onFailure {
                _uiState.value = _uiState.value.copy(error = getString(R.string.chat_delete_failed, it.message))
            }.onSuccess {
                onSuccess?.invoke()
            }
        }
    }

    fun editMessage(
        messageId: String,
        newText: String,
        attachmentIds: List<String> = emptyList(),
    ) {
        val chatId = _chatId.value ?: return
        viewModelScope.launch {
            runCatching {
                api.editMessage(chatId, messageId, newText, attachmentIds)
            }
                .onSuccess { updated ->
                    store.onMessageUpdated(updated)
                    refreshAroundMessage(messageId)
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        error = getString(R.string.chat_action_failed, it.message),
                    )
                }
        }
    }

    /** 归档当前话题并从活跃话题列表移除。*/
    fun archiveCurrentThread(onDone: () -> Unit = {}) {
        val chatId = _chatId.value ?: return
        val threadId = _threadId.value ?: return
        viewModelScope.launch {
            runCatching {
                api.archiveThread(chatId, threadId)
                store.removeThread(chatId, threadId)
            }
                .onSuccess { onDone() }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        error = getString(R.string.chat_action_failed, it.message),
                    )
                }
        }
    }

    /** 取消归档当前话题。*/
    fun unarchiveCurrentThread(onDone: () -> Unit = {}) {
        val chatId = _chatId.value ?: return
        val threadId = _threadId.value ?: return
        viewModelScope.launch {
            runCatching {
                api.unarchiveThread(chatId, threadId)
            }
                .onSuccess { onDone() }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        error = getString(R.string.chat_action_failed, it.message),
                    )
                }
        }
    }

    private suspend fun refreshAroundMessage(messageId: String) {
        val chatId = _chatId.value ?: return
        val threadId = _threadId.value
        runCatching {
            api.messages(
                chatId = chatId,
                threadId = threadId,
                around = messageId,
                max = 40,
            )
        }.onSuccess { resp ->
            store.appendMessages(chatId, threadId, resp.messages)
        }
    }

    /**
     * 进入会话后，定位到最后一次已读位置之后的第一条未读；必要时分页把未读消息补齐。
     *
     * 未读数可能上千，分页只是为了把消息补进时间线：目标始终是**第一页**的第一条，
     * 不能被后续分页覆盖，否则未读越多、定位偏移越远（会落到第 N 页的开头）。
     */
    private suspend fun resolveInitialScrollTarget(chatId: String, threadId: String?): String? {
        val lastRead: String?
        val unread: Long
        if (threadId.isNullOrBlank()) {
            val chat = store.chats.value.firstOrNull { it.id == chatId }
                ?: runCatching { api.chats(limit = 100) }
                    .getOrNull()
                    ?.chats
                    ?.firstOrNull { it.id == chatId }
                    ?.also { store.setChats(store.chats.value + it) }
            lastRead = chat?.lastReadMessageId
            unread = chat?.unreadCount ?: 0L
        } else {
            val thread = store.threads.value.firstOrNull {
                it.chatId == chatId && it.threadRootMessage?.id == threadId
            }
            lastRead = thread?.lastReadMessageId
            unread = thread?.unreadCount ?: 0L
        }
        if (unread <= 0) return null

        var cursor = lastRead ?: "0"
        var firstUnread: String? = null
        repeat(MAX_UNREAD_PAGES) {
            val resp = api.messages(chatId = chatId, after = cursor, threadId = threadId, max = 100)
            if (resp.messages.isEmpty()) return firstUnread
            store.appendMessages(chatId, threadId, resp.messages)
            // 只有第一页的第一条是「第一条未读」，后面几页只是把消息补进时间线。
            if (firstUnread == null) firstUnread = resp.messages.first().id
            if (resp.messages.size < 100) return firstUnread
            cursor = resp.messages.last().id
        }
        return firstUnread
    }

    override fun onCleared() {
        cacheLoadJob?.cancel()
        unreadStateJob?.cancel()
        reactionAckRetryJob?.cancel()
        AppGraph.conversationWatches.unwatchStateScopes(watchStatesOwner)
        AppGraph.presence.unwatch(presenceOwner)
        // 离开会话时推进表态游标：只确认本次快照边界内的表态，失败保留游标下次重试。
        acknowledgeReactionsForSnapshot()
        _chatId.value?.let { AppGraph.messageSync.clearPriorityChat(it) }
        super.onCleared()
    }

    // ---- 表态已读（ack） ----

    private fun isReactionAcked(): Boolean =
        reactionAckedChatId == _chatId.value &&
            reactionAckedThreadId == _threadId.value &&
            reactionAckedThrough == reactionReadThrough &&
            reactionReadThrough != null

    /**
     * 用当前表态快照边界发 `POST /chats/{id}/reactions/read`。
     *
     * - 只确认快照里的 `readThrough`，不吞掉之后新到的表态；
     * - 同一作用域 + 同一边界不重复发；失败保留边界并按 1s→30s 退避重试；
     * - 成功回执立刻写回本地表态未读（`ChatStore.applyReactionRead`），剩余 >0 时
     *   重拉一次增量目标（`after = 上次边界`）。
     */
    fun acknowledgeReactionsForSnapshot() {
        val chatId = _chatId.value ?: return
        val threadId = _threadId.value
        val readThrough = reactionReadThrough ?: return
        if (isReactionAcked()) return
        val scope = "${chatId}|${threadId.orEmpty()}"
        val ackKey = "$scope|$readThrough"
        if (reactionAckInFlight == ackKey) return
        reactionAckInFlight = ackKey
        // 用 AppGraph.scope 而非 viewModelScope：离开页面/清空 ViewModel 后仍要能发完。
        AppGraph.scope.launch {
            runCatching {
                api.acknowledgeReactions(
                    chatId,
                    readThrough = readThrough,
                    threadId = threadId,
                )
            }
                .onSuccess { resp ->
                    if (reactionAckInFlight == ackKey) reactionAckInFlight = null
                    if (_chatId.value == chatId && _threadId.value == threadId) {
                        reactionAckAttempt = 0
                        reactionAckRetryJob?.cancel()
                        reactionAckRetryJob = null
                        reactionAckedChatId = chatId
                        reactionAckedThreadId = threadId
                        reactionAckedThrough = readThrough
                    }
                    store.applyReactionRead(chatId, threadId, resp.unreadReactions)
                    if (_chatId.value == chatId && _threadId.value == threadId) {
                        if (resp.unreadReactions == 0L) {
                            _reactionJumpIds.value = emptyList()
                        } else if (_visible.value) {
                            // 服务端确认边界后还有更新的表态：只取边界之后的新增。
                            refreshUnreadTargets()
                        }
                    }
                }
                .onFailure { error ->
                    if (reactionAckInFlight == ackKey) reactionAckInFlight = null
                    AppLog.w(
                        "ReactionAck",
                        "acknowledgeReactions failed for scope=$chatId thread=$threadId readThrough=$readThrough: ${error.message}",
                    )
                    scheduleReactionAckRetry()
                }
        }
    }

    private fun scheduleReactionAckRetry() {
        if (reactionAckRetryJob?.isActive == true) return
        val chatId = _chatId.value ?: return
        val attempt = reactionAckAttempt.coerceAtMost(5)
        reactionAckAttempt = attempt + 1
        val delayMs = minOf(1_000L shl attempt, 30_000L)
        reactionAckRetryJob = AppGraph.scope.launch {
            delay(delayMs)
            if (_chatId.value == chatId && _visible.value) acknowledgeReactionsForSnapshot()
        }
    }

    private fun getString(id: Int, vararg args: Any?): String =
        getApplication<Application>().getString(id, *args)

    /**
     * 标记会话 / 话题已读，并同步本地未读数与系统通知。
     * 消息密集时会被多次触发，这里合并成串行请求，避免请求风暴。
     */
    private fun markRead(lastMessageId: String) {
        val chatId = _chatId.value ?: return
        // 已读游标只进不退：比最近一次已上报目标更旧/相同的目标不重复提交。
        val lastRaw = lastMarkedReadId
        val last = lastRaw?.toLongOrNull()
        val targetValue = lastMessageId.toLongOrNull()
        if (last != null && (targetValue == null || targetValue <= last)) return
        if (lastMessageId == lastMarkedReadId) return
        pendingReadId = lastMessageId
        if (readJob?.isActive == true) return
        val threadId = _threadId.value
        readJob = viewModelScope.launch {
            while (true) {
                val target = pendingReadId ?: break
                pendingReadId = null
                lastMarkedReadId = target
                if (threadId.isNullOrBlank()) {
                    runCatching { api.markChatRead(chatId, target) }
                        .onSuccess {
                            // 去重记录保留“已提交的目标”，不回退到服务端游标：目标可能是
                            // 被服务端跳过的隐藏系统消息，游标会停在它前面，回退会反复重发。
                            keepReportedReadTarget(target)
                            store.markChatRead(
                                chatId,
                                it.lastReadMessageId ?: target,
                                it.unreadCount,
                                unreadMentions = it.unreadMentions,
                                unreadReactions = it.unreadReactions,
                            )
                            dismissMentionsReadThrough(it.lastReadMessageId ?: target)
                            cancelNotification(ChatMessagingService.chatNotificationId(chatId))
                        }
                        .onFailure { error ->
                            // 失败回滚去重标记，下一次可见性/消息变化会重试。
                            if (lastMarkedReadId == target) lastMarkedReadId = lastRaw
                            AppLog.w(
                                "MarkRead",
                                "markChatRead failed chat=$chatId target=$target: ${error.message}",
                            )
                        }
                } else {
                    runCatching { api.markThreadRead(threadId, target) }
                        .onSuccess {
                            keepReportedReadTarget(target)
                            store.markThreadRead(
                                chatId,
                                threadId,
                                it.unreadCount,
                                lastReadMessageId = it.lastReadMessageId ?: target,
                                unreadMentions = it.unreadMentions,
                                unreadReactions = it.unreadReactions,
                            )
                            dismissMentionsReadThrough(it.lastReadMessageId ?: target)
                            cancelNotification(ChatMessagingService.threadNotificationId(chatId, threadId))
                        }
                        .onFailure { error ->
                            if (lastMarkedReadId == target) lastMarkedReadId = lastRaw
                            AppLog.w(
                                "MarkRead",
                                "markThreadRead failed chat=$chatId thread=$threadId target=$target: ${error.message}",
                            )
                        }
                }
                delay(200)
            }
        }
    }

    /** 已读上报成功后保持单调的去重目标（只进不退）。 */
    private fun keepReportedReadTarget(target: String) {
        val current = lastMarkedReadId?.toLongOrNull()
        val reported = target.toLongOrNull()
        if (current == null || (reported != null && reported >= current)) lastMarkedReadId = target
    }

    /** 已读后撤掉该会话/话题的系统通知，避免与应用内状态不一致。 */
    private fun cancelNotification(notificationId: Int) {
        runCatching {
            NotificationManagerCompat.from(getApplication()).cancel(notificationId)
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            getApplication<Application>().contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun querySize(uri: Uri): Long? {
        return try {
            getApplication<Application>().contentResolver.query(
                uri,
                arrayOf(OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
            }
                ?: getApplication<Application>().contentResolver
                    .openAssetFileDescriptor(uri, "r")
                    ?.use { descriptor ->
                        descriptor.length.takeIf { it >= 0 }
                    }
        } catch (e: Exception) {
            null
        }
    }

    private fun imageBounds(bytes: ByteArray): Pair<Int?, Int?> {
        return try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            options.outWidth to options.outHeight
        } catch (e: Exception) {
            null to null
        }
    }
}

private fun <T> MutableStateFlow<List<T>>.update(transform: (List<T>) -> List<T>) {
    this.value = transform(this.value)
}
