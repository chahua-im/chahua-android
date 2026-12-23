package net.paigu.chahua.ui.main

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.R
import net.paigu.chahua.data.local.ChatListSyncClock
import net.paigu.chahua.data.models.FriendRequestHistoryEntryDto
import net.paigu.chahua.data.models.FriendResponse
import net.paigu.chahua.data.realtime.ConversationRef
import net.paigu.chahua.data.realtime.ConversationViews
import net.paigu.chahua.data.realtime.PresenceScope

class ChatListViewModel(application: Application) : AndroidViewModel(application) {

    private val api = AppGraph.api
    private val store = AppGraph.store

    val chats = store.chats
    val threads = store.threads
    val latencyMs = AppGraph.engine.latencyMs

    /** 服务端发布的各标签未读汇总（取代客户端 sumOf）。 */
    val unreadSummaries = store.unreadSummaries
    val appBadgeCount = store.appBadgeCount

    /** `conversations.watchStates` 的调用方标识；列表可见范围变化时整体替换。 */
    private val realtimeOwner = Any()

    /** `presence.watch` 的调用方标识：列表里私聊对端的在线状态。 */
    private val presenceOwner = Any()

    private val _archivedChats = MutableStateFlow<List<net.paigu.chahua.data.models.ChatDto>>(emptyList())
    val archivedChats: StateFlow<List<net.paigu.chahua.data.models.ChatDto>> = _archivedChats.asStateFlow()

    private val _archivedThreads = MutableStateFlow<List<net.paigu.chahua.data.models.ThreadDto>>(emptyList())
    val archivedThreads: StateFlow<List<net.paigu.chahua.data.models.ThreadDto>> = _archivedThreads.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _friends = MutableStateFlow<List<FriendResponse>>(emptyList())
    val friends: StateFlow<List<FriendResponse>> = _friends.asStateFlow()

    private val _requests = MutableStateFlow<List<FriendRequestHistoryEntryDto>>(emptyList())
    val requests: StateFlow<List<FriendRequestHistoryEntryDto>> = _requests.asStateFlow()

    private val _pendingCount = MutableStateFlow(0L)
    val pendingCount: StateFlow<Long> = _pendingCount.asStateFlow()

    private val _friendsLoading = MutableStateFlow(false)
    val friendsLoading: StateFlow<Boolean> = _friendsLoading.asStateFlow()

    private val _friendsError = MutableStateFlow<String?>(null)
    val friendsError: StateFlow<String?> = _friendsError.asStateFlow()

    private val _workingRequestId = MutableStateFlow<String?>(null)
    val workingRequestId: StateFlow<String?> = _workingRequestId.asStateFlow()

    init {
        // 先用磁盘缓存铺底：冷启动 / 切标签时列表立刻有内容，网络返回后再覆盖。
        viewModelScope.launch { restoreFromCache() }
        // 列表数据或归档数据变化时，把“可见的会话行”同步给 watchStates，
        // 由服务端返回这些会话的绝对未读（含静音、提及、表态规则）。
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(
                store.chats,
                store.threads,
                _archivedChats,
                _archivedThreads,
            ) { chats, threads, archivedChats, archivedThreads ->
                listOf(chats, threads, archivedChats, archivedThreads)
            }
                .collect { refreshRealtimeWatches() }
        }
        // 好友请求实时事件：刷新待处理数（列表页红点）。
        viewModelScope.launch {
            store.friendRequestSignal.collect { refreshPendingCount() }
        }
    }

    /** 按当前设置与列表内容重新发布未读视图和显式会话状态 watch。 */
    fun refreshRealtimeWatches() {
        val settings = AppGraph.settings.snapshot()
        AppGraph.conversationWatches.setUnreadViews(
            ConversationViews.forTabs(showThreadsInAllTab = !settings.hideThreadsInAllTab),
            includeAppBadge = true,
        )
        AppGraph.conversationWatches.watchStateScopes(realtimeOwner, visibleStateScopes())
        AppGraph.presence.watch(presenceOwner, PresenceScope(userIds = dmPeerUids()))
    }

    /** 列表里所有 DM 对端 uid（去重后交给 `presence.watch`，服务端会按隐私过滤）。 */
    private fun dmPeerUids(): List<Int> =
        (store.chats.value + _archivedChats.value)
            .asSequence()
            .filter { it.kind == "dm" }
            .mapNotNull { it.peer?.uid }
            .distinct()
            .toList()

    private fun visibleStateScopes(): List<ConversationRef> {
        val scopes = ArrayList<ConversationRef>()
        store.chats.value.forEach { scopes += ConversationRef(chatId = it.id) }
        store.threads.value.forEach { thread ->
            thread.threadRootMessage?.id?.let {
                scopes += ConversationRef(chatId = thread.chatId, threadId = it)
            }
        }
        _archivedChats.value.forEach { scopes += ConversationRef(chatId = it.id) }
        _archivedThreads.value.forEach { thread ->
            thread.threadRootMessage?.id?.let {
                scopes += ConversationRef(chatId = thread.chatId, threadId = it)
            }
        }
        return scopes
    }

    private val _requestsLoading = MutableStateFlow(false)
    val requestsLoading: StateFlow<Boolean> = _requestsLoading.asStateFlow()

    /**
     * 用磁盘缓存铺底。
     *
     * 主页 Fragment 切标签会重建 ViewModel：
     * - 群聊 / 话题在进程级 store 里，同一账号每进程只读一次盘；
     * - 归档列表是 ViewModel 自己的状态，每次重建都从磁盘恢复（否则窗口内的
     *   「跳过请求」会让归档入口空掉）。
     */
    private suspend fun restoreFromCache() {
        val key = AppGraph.messageCacheAccount()

        if (restoredAccountKey != key) {
            restoredAccountKey = key
            val cached = runCatching { AppGraph.localCache.loadChats(key) }.getOrNull()
            if (cached != null) {
                if (store.chats.value.isEmpty() && cached.chats.isNotEmpty()) {
                    store.setChats(cached.chats)
                }
                if (store.threads.value.isEmpty() && cached.threads.isNotEmpty()) {
                    store.setThreads(cached.threads)
                }
                // 故意不标记新鲜度：冷启动仍要回源一次（列表已先上屏，不阻塞），
                // 只有真正请求成功后计时才生效，之后的标签切换才不重复请求。
            }
        }

        val archived = runCatching { AppGraph.localCache.loadArchived(key) }.getOrNull()
        if (archived != null) {
            if (_archivedChats.value.isEmpty()) _archivedChats.value = archived.chats
            if (_archivedThreads.value.isEmpty()) _archivedThreads.value = archived.threads
        }

        val friends = runCatching { AppGraph.localCache.loadFriends(key) }.getOrNull()
        if (friends != null) {
            if (_friends.value.isEmpty()) _friends.value = friends.friends
            if (_pendingCount.value == 0L) _pendingCount.value = friends.pendingCount
        }
        val requests = runCatching { AppGraph.localCache.loadFriendRequests(key) }.getOrNull()
        if (requests != null) {
            if (_requests.value.isEmpty()) _requests.value = requests.requests
        }
        val latestPending = when {
            friends == null -> requests?.pendingCount
            requests == null -> friends.pendingCount
            requests.savedAt >= friends.savedAt -> requests.pendingCount
            else -> friends.pendingCount
        }
        if (latestPending != null && _pendingCount.value == 0L) {
            _pendingCount.value = latestPending
        }
    }

    fun loadChats(force: Boolean = false) {
        val key = AppGraph.messageCacheAccount()
        // 缓存里已有会话且还在新鲜度窗口内：切标签 / 重进主页都不再请求。
        if (!force && store.chats.value.isNotEmpty() && ChatListSyncClock.chatsFresh(key)) {
            loadArchived()
            return
        }
        viewModelScope.launch {
            _loading.value = true
            runCatching { store.setChats(api.chats(limit = 100).chats) }
                .onSuccess {
                    _error.value = null
                    ChatListSyncClock.markChats(key)
                    runCatching {
                        AppGraph.localCache.saveChats(key, store.chats.value, store.threads.value)
                    }
                }
                .onFailure { _error.value = it.message }
            _loading.value = false
        }
        loadArchived()
    }

    fun loadThreads(force: Boolean = false) {
        val key = AppGraph.messageCacheAccount()
        if (!force && store.threads.value.isNotEmpty() && ChatListSyncClock.threadsFresh(key)) {
            loadArchived()
            return
        }
        viewModelScope.launch {
            _loading.value = true
            runCatching { store.setThreads(api.threads(limit = 100).threads) }
                .onSuccess {
                    _error.value = null
                    ChatListSyncClock.markThreads(key)
                    runCatching {
                        AppGraph.localCache.saveChats(key, store.chats.value, store.threads.value)
                    }
                }
                .onFailure { _error.value = it.message }
            _loading.value = false
        }
        loadArchived()
    }

    /** “全部”标签：同时加载群组与话题，群组在前、话题在后展示。 */
    fun loadAll(force: Boolean = false) {
        val key = AppGraph.messageCacheAccount()
        val chatsFresh = store.chats.value.isNotEmpty() && ChatListSyncClock.chatsFresh(key)
        val threadsFresh = store.threads.value.isNotEmpty() && ChatListSyncClock.threadsFresh(key)
        if (!force && chatsFresh && threadsFresh) {
            loadArchived()
            return
        }
        viewModelScope.launch {
            _loading.value = true
            runCatching {
                // 只补真正过期的部分：另一个标签刚拉过就不必重复请求。
                if (!chatsFresh) {
                    store.setChats(api.chats(limit = 100).chats)
                    ChatListSyncClock.markChats(key)
                }
                if (!threadsFresh) {
                    store.setThreads(api.threads(limit = 100).threads)
                    ChatListSyncClock.markThreads(key)
                }
            }
                .onSuccess {
                    _error.value = null
                    runCatching {
                        AppGraph.localCache.saveChats(key, store.chats.value, store.threads.value)
                    }
                }
                .onFailure { _error.value = it.message }
            _loading.value = false
        }
        loadArchived()
    }

    /** 拉取已归档的群聊与话题，用于话题列表顶部的“已归档”入口。 */
    fun loadArchived(force: Boolean = false) {
        val key = AppGraph.messageCacheAccount()
        if (!force && ChatListSyncClock.archivedFresh(key)) return
        viewModelScope.launch {
            runCatching {
                val chatsResp = api.chats(limit = 100, archived = true)
                val threadsResp = api.threads(limit = 100, archived = true)
                _archivedChats.value = chatsResp.chats
                _archivedThreads.value = threadsResp.threads
            }.onSuccess {
                ChatListSyncClock.markArchived(key)
                runCatching {
                    AppGraph.localCache.saveArchived(
                        key,
                        _archivedChats.value,
                        _archivedThreads.value,
                    )
                }
            }
        }
    }

    // ---- 好友 ----

    /** 加载好友列表与待处理请求数。 */
    fun loadFriends(force: Boolean = false) {
        if (_friendsLoading.value) return
        viewModelScope.launch {
            _friendsLoading.value = true
            _friendsError.value = null
            // 好友页按“全部”页的会话样式展示（最后一条消息、时间、未读），
            // 只有会话列表不在新鲜度窗口内才补一次请求：切标签不再重复拉。
            val accountKey = AppGraph.messageCacheAccount()
            if (!force && _friends.value.isNotEmpty() && ChatListSyncClock.friendsFresh(accountKey)) {
                _friendsLoading.value = false
                return@launch
            }
            if (!ChatListSyncClock.chatsFresh(accountKey)) {
                runCatching { store.setChats(api.chats(limit = 100).chats) }
                    .onSuccess { ChatListSyncClock.markChats(accountKey) }
            }
            runCatching {
                val friendsResp = api.friends()
                val countResp = api.pendingFriendRequestCount()
                friendsResp.friends to countResp.pendingIncomingCount
            }
                .onSuccess { (list, count) ->
                    _friends.value = list
                    _pendingCount.value = count
                    ChatListSyncClock.markFriends(accountKey)
                    runCatching {
                        AppGraph.localCache.saveFriends(accountKey, list, count)
                    }
                }
                .onFailure {
                    _friendsError.value = it.message
                }
            _friendsLoading.value = false
        }
    }

    /** 加载好友请求历史（双向）。 */
    fun loadFriendRequests(force: Boolean = false) {
        if (_requestsLoading.value) return
        viewModelScope.launch {
            _requestsLoading.value = true
            _friendsError.value = null
            val accountKey = AppGraph.messageCacheAccount()
            if (!force && _requests.value.isNotEmpty() && ChatListSyncClock.requestsFresh(accountKey)) {
                _requestsLoading.value = false
                return@launch
            }
            runCatching {
                val requestsResp = api.friendRequests()
                val countResp = api.pendingFriendRequestCount()
                requestsResp.requests to countResp.pendingIncomingCount
            }
                .onSuccess { (list, count) ->
                    _requests.value = list
                    _pendingCount.value = count
                    ChatListSyncClock.markRequests(accountKey)
                    runCatching {
                        AppGraph.localCache.saveFriendRequests(accountKey, list, count)
                    }
                }
                .onFailure {
                    _friendsError.value = it.message
                }
            _requestsLoading.value = false
        }
    }

    /** 接受好友请求，成功后本地刷新状态。 */
    fun acceptRequest(requestId: String) {
        if (_workingRequestId.value != null) return
        viewModelScope.launch {
            _workingRequestId.value = requestId
            runCatching { api.acceptFriendRequest(requestId) }
                .onSuccess {
                    updateRequestAfterDecision(requestId, "accepted")
                    val accountKey = AppGraph.messageCacheAccount()
                    runCatching {
                        AppGraph.localCache.saveFriendRequests(
                            accountKey,
                            _requests.value,
                            _pendingCount.value,
                        )
                    }
                    refreshPendingCount()
                }
                .onFailure {
                    _friendsError.value = it.message
                }
            _workingRequestId.value = null
        }
    }

    /** 拒绝好友请求。 */
    fun rejectRequest(requestId: String) {
        if (_workingRequestId.value != null) return
        viewModelScope.launch {
            _workingRequestId.value = requestId
            runCatching { api.rejectFriendRequest(requestId) }
                .onSuccess {
                    updateRequestAfterDecision(requestId, "rejected")
                    val accountKey = AppGraph.messageCacheAccount()
                    runCatching {
                        AppGraph.localCache.saveFriendRequests(
                            accountKey,
                            _requests.value,
                            _pendingCount.value,
                        )
                    }
                    refreshPendingCount()
                }
                .onFailure {
                    _friendsError.value = it.message
                }
            _workingRequestId.value = null
        }
    }

    /** 从成员资料发起私聊：查找与 uid 的既有 DM 会话并跳转。 */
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
                        onError(getApplication<Application>().getString(R.string.chat_dm_unavailable))
                    } else {
                        onFound(
                            dm.id,
                            dm.peer?.username?.takeIf { it.isNotBlank() } ?: dm.name ?: dm.id,
                        )
                    }
                }
                .onFailure {
                    onError(it.message ?: getApplication<Application>().getString(R.string.chat_dm_unavailable))
                }
        }
    }

    private fun updateRequestAfterDecision(requestId: String, status: String) {
        _requests.value = _requests.value.map { entry ->
            if (entry.id == requestId) {
                entry.copy(status = status)
            } else {
                entry
            }
        }
    }

    /** 刷新待处理好友请求数（好友标签红点用；失败静默）。 */
    fun refreshPendingCount() {
        viewModelScope.launch {
            runCatching { api.pendingFriendRequestCount() }
                .onSuccess {
                    _pendingCount.value = it.pendingIncomingCount
                    runCatching {
                        AppGraph.localCache.savePendingCount(
                            AppGraph.messageCacheAccount(),
                            it.pendingIncomingCount,
                        )
                    }
                }
        }
    }

    fun dismissFriendsError() {
        _friendsError.value = null
    }

    override fun onCleared() {
        AppGraph.conversationWatches.unwatchStateScopes(realtimeOwner)
        AppGraph.presence.unwatch(presenceOwner)
        super.onCleared()
    }

    private companion object {
        /** 已经用磁盘缓存铺过底的账号：每个账号每个进程只恢复一次。 */
        @Volatile
        private var restoredAccountKey: String? = null
    }
}
