package net.paigu.chahua.data.realtime

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import net.paigu.chahua.data.ApiJson
import net.paigu.chahua.data.ChatStore

/**
 * 未读汇总 / 显式会话状态的实时订阅。
 *
 * 服务端语义（后端 `docs/message-sync.md` 与 `services/unread`）：
 * - `conversations.watchUnread` 的响应是“连接级绝对计数”，`full` 发布替换整份快照，
 *   增量按视图 key 合并；视图定义由客户端自由命名。
 * - `conversations.watchStates` 只对显式列出的会话返回绝对状态，便于按行刷新未读/提及/表态。
 * - 每次重新发布都会换新的 `requestId`，旧 requestId 的事件必须忽略。
 */
class ConversationWatchManager(
    private val store: ChatStore,
    private val scope: CoroutineScope,
) {

    companion object {
        private const val MAX_STATE_SCOPES = 512
        private const val RETRY_INITIAL_MS = 1_000L
        private const val RETRY_MAX_MS = 30_000L
    }

    private data class WatchBackoff(val attempt: Int = 0) {
        val delayMs: Long
            get() = minOf(RETRY_INITIAL_MS * (1L shl attempt.coerceAtMost(5)), RETRY_MAX_MS)
    }

    private val json = ApiJson.instance

    private var caller: RpcCaller? = null

    @Volatile
    private var generation = 0

    @Volatile
    private var unreadViews: List<ConversationView> = emptyList()

    @Volatile
    private var appBadge = true
    private var unreadRequestId = 0L
    private var unreadFullReceived = false
    private var unreadBackoff = WatchBackoff()
    private var unreadRetryJob: Job? = null

    @Volatile
    private var stateScopes: List<ConversationRef> = emptyList()
    private val stateConsumers = LinkedHashMap<Any, List<ConversationRef>>()
    private var selectedStateKeys: Set<String> = emptySet()
    private var statesRequestId = 0L
    private var statesFullReceived = false
    private var statesBackoff = WatchBackoff()
    private var statesRetryJob: Job? = null

    /** RPC 认证成功后重新订阅全部视图。 */
    fun onAuthenticated(caller: RpcCaller) {
        val gen = ++generation
        this.caller = caller
        unreadBackoff = WatchBackoff()
        statesBackoff = WatchBackoff()
        publishUnread(gen)
        publishStates(gen)
    }

    fun onDisconnected() {
        generation += 1
        this.caller = null
        unreadRetryJob?.cancel()
        statesRetryJob?.cancel()
        unreadFullReceived = false
        statesFullReceived = false
    }

    fun reset() {
        generation += 1
        caller = null
        unreadRetryJob?.cancel()
        statesRetryJob?.cancel()
        unreadViews = emptyList()
        synchronized(this) {
            stateConsumers.clear()
            stateScopes = emptyList()
        }
        selectedStateKeys = emptySet()
        unreadRequestId = 0
        statesRequestId = 0
        store.clearConversationUnread()
        store.clearConversationStates()
    }

    /** 设置底部标签 / 归档入口需要的统计视图（仅在变化时重新发布）。 */
    fun setUnreadViews(views: List<ConversationView>, includeAppBadge: Boolean = true) {
        if (views == unreadViews && includeAppBadge == appBadge) return
        unreadViews = views
        appBadge = includeAppBadge
        unreadBackoff = WatchBackoff()
        publishUnread(generation)
    }

    /**
     * 以调用方为所有者登记需要精确未读的会话；多个页面（列表 + 打开的会话）的并集会被 watch。
     * 同一个 owner 再次调用会整体替换自己的范围。
     */
    @Synchronized
    fun watchStateScopes(owner: Any, scopes: List<ConversationRef>) {
        stateConsumers[owner] = scopes
        recomputeStateScopes()
    }

    /** 释放某个调用方的会话范围（页面销毁 / 切换会话）。 */
    @Synchronized
    fun unwatchStateScopes(owner: Any) {
        if (stateConsumers.remove(owner) == null) return
        recomputeStateScopes()
    }

    @Synchronized
    private fun recomputeStateScopes() {
        val next = stateConsumers.values
            .flatten()
            .associateBy { it.key }
            .values
            .sortedBy { it.key }
            .take(MAX_STATE_SCOPES)
        if (next.map { it.key } == stateScopes.map { it.key }) return
        stateScopes = next
        statesBackoff = WatchBackoff()
        publishStates(generation)
    }

    /** 处理一条未读 / 会话状态通知，返回是否属于本管理器。 */
    fun onNotification(type: String, params: JsonElement?): Boolean {
        return when (type) {
            WsEventType.CONVERSATION_UNREAD -> {
                val payload = decode(ConversationUnreadPayload.serializer(), params) ?: return true
                if (payload.requestId != unreadRequestId) return true
                if (!payload.full && !unreadFullReceived) return true
                if (payload.full) {
                    unreadFullReceived = true
                    unreadBackoff = WatchBackoff()
                }
                store.applyConversationUnread(payload)
                true
            }

            WsEventType.CONVERSATION_UNREAD_ERROR -> {
                val payload = decode(ConversationUnreadErrorPayload.serializer(), params) ?: return true
                if (payload.requestId == unreadRequestId) scheduleUnreadRetry()
                true
            }

            WsEventType.CONVERSATION_STATES -> {
                val payload = decode(ConversationStatesPayload.serializer(), params) ?: return true
                if (payload.requestId != statesRequestId) return true
                if (!payload.full && !statesFullReceived) return true
                if (payload.full) {
                    statesFullReceived = true
                    statesBackoff = WatchBackoff()
                }
                val selected = payload.states.filter { selectedStateKeys.contains(it.key) }
                store.applyConversationStates(
                    ConversationStatesPayload(
                        requestId = payload.requestId,
                        full = payload.full,
                        states = selected,
                    ),
                )
                true
            }

            WsEventType.CONVERSATION_STATES_ERROR -> {
                val payload = decode(ConversationStatesErrorPayload.serializer(), params) ?: return true
                if (payload.requestId == statesRequestId) scheduleStatesRetry()
                true
            }

            else -> false
        }
    }

    // ---- 发布 ----

    private fun publishUnread(gen: Int) {
        val rpc = caller ?: return
        unreadRetryJob?.cancel()
        val views = unreadViews
        val requestId = ++unreadRequestId
        unreadFullReceived = false
        scope.launch {
            val result = runCatching {
                rpc.call(
                    "conversations.watchUnread",
                    encode(
                        ConversationsWatchUnreadParams.serializer(),
                        ConversationsWatchUnreadParams(requestId, views, appBadge),
                    ),
                )
            }
            if (gen != generation || requestId != unreadRequestId) return@launch
            if (result.isFailure) scheduleUnreadRetry()
        }
    }

    private fun publishStates(gen: Int) {
        val rpc = caller ?: return
        statesRetryJob?.cancel()
        val scopes = stateScopes
        val requestId = ++statesRequestId
        statesFullReceived = false
        selectedStateKeys = scopes.mapTo(mutableSetOf()) { it.key }
        // 空列表即取消订阅；服务端收到空列表会释放 watch，不再推送。
        scope.launch {
            val result = runCatching {
                rpc.call(
                    "conversations.watchStates",
                    encode(
                        ConversationsWatchStatesParams.serializer(),
                        ConversationsWatchStatesParams(requestId, scopes),
                    ),
                )
            }
            if (gen != generation || requestId != statesRequestId) return@launch
            if (result.isFailure) scheduleStatesRetry()
        }
    }

    private fun scheduleUnreadRetry() {
        val gen = generation
        if (unreadRetryJob?.isActive == true) return
        val delayMs = unreadBackoff.delayMs
        unreadBackoff = WatchBackoff(unreadBackoff.attempt + 1)
        unreadRetryJob = scope.launch {
            delay(delayMs)
            if (!scope.isActive || gen != generation) return@launch
            publishUnread(gen)
        }
    }

    private fun scheduleStatesRetry() {
        val gen = generation
        if (statesRetryJob?.isActive == true) return
        val delayMs = statesBackoff.delayMs
        statesBackoff = WatchBackoff(statesBackoff.attempt + 1)
        statesRetryJob = scope.launch {
            delay(delayMs)
            if (!scope.isActive || gen != generation) return@launch
            publishStates(gen)
        }
    }

    private fun <T> decode(
        serializer: kotlinx.serialization.DeserializationStrategy<T>,
        params: JsonElement?,
    ): T? {
        if (params == null) return null
        return try {
            json.decodeFromJsonElement(serializer, params)
        } catch (_: Exception) {
            null
        }
    }

    private fun <T> encode(
        serializer: kotlinx.serialization.SerializationStrategy<T>,
        value: T,
    ): JsonElement = json.encodeToJsonElement(serializer, value)
}

/**
 * 本应用的底部标签 / 归档入口对应的服务端统计视图。
 *
 * 视图 key 只用于客户端把发布合并回同一份快照，服务端不解释其含义。
 */
object ConversationViews {

    const val KEY_ALL = "all"
    const val KEY_ALL_WITH_THREADS = "all-with-threads"
    const val KEY_GROUP = "group"
    const val KEY_THREADS = "threads"
    const val KEY_FRIENDS = "friends"

    private val MAIN_CATEGORIES = listOf(ConversationCategory.GROUP, ConversationCategory.DM)
    private val THREAD_CATEGORIES = listOf(ConversationCategory.GROUP_THREAD, ConversationCategory.DM_THREAD)

    /**
     * @param showThreadsInAllTab 是否把话题计入“全部”标签（与 PWA 的 showThreadsInMessages 等价）。
     */
    fun forTabs(showThreadsInAllTab: Boolean): List<ConversationView> {
        val result = mutableListOf<ConversationView>()
        for (archived in listOf(false, true)) {
            val suffix = if (archived) "-archived" else ""
            result += ConversationView(
                key = KEY_GROUP + suffix,
                selector = ConversationSelector(
                    categories = listOf(ConversationCategory.GROUP),
                    archived = archived,
                ),
            )
            result += ConversationView(
                key = KEY_THREADS + suffix,
                selector = ConversationSelector(
                    categories = THREAD_CATEGORIES,
                    archived = archived,
                ),
            )
            result += ConversationView(
                key = KEY_FRIENDS + suffix,
                selector = ConversationSelector(
                    categories = listOf(ConversationCategory.DM),
                    archived = archived,
                ),
            )
            val allCategories = if (showThreadsInAllTab) MAIN_CATEGORIES + THREAD_CATEGORIES else MAIN_CATEGORIES
            result += ConversationView(
                key = (if (showThreadsInAllTab) KEY_ALL_WITH_THREADS else KEY_ALL) + suffix,
                selector = ConversationSelector(categories = allCategories, archived = archived),
            )
        }
        return result
    }
}
