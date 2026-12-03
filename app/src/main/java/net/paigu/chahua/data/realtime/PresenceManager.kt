package net.paigu.chahua.data.realtime

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import net.paigu.chahua.data.ApiJson
import net.paigu.chahua.data.ChatStore

/** 一次 presence 订阅范围：可见用户 + 可见群。 */
@Serializable
data class PresenceScope(
    val userIds: List<Int> = emptyList(),
    val chatIds: List<String> = emptyList(),
) {
    val isEmpty: Boolean get() = userIds.isEmpty() && chatIds.isEmpty()
}

@Serializable
private data class PresenceWatchParams(
    val requestId: Long,
    val userIds: List<Int>,
    val chatIds: List<String>,
)

/**
 * 在线状态订阅（`presence.watch`）。
 *
 * 服务端语义（后端 `services/presence.rs` / `dto/ws.rs`）：
 * - 该调用**替换**当前连接上的整个 watch 范围，空数组等于取消订阅；
 * - 响应是绝对快照 `events.presenceSnapshot`，回显 `requestId`；
 * - 隐私过滤后隐藏只给 `lastSeenBucket` 且 `online=false`（不代表离线）。
 *
 * 多个页面（聊天标题、会话列表、资料弹窗）各自登记范围，这里取并集后发布，
 * 每次重新发布换新 `requestId`，旧 requestId 的快照必须忽略。
 */
class PresenceManager(
    private val store: ChatStore,
    private val scope: CoroutineScope,
) {

    companion object {
        /** 与 Web 端一致的上限：服务端对超出部分不做保证。 */
        private const val MAX_WATCHED_USERS = 100
        private const val MAX_WATCHED_GROUPS = 4
        private const val RETRY_INITIAL_MS = 1_000L
        private const val RETRY_MAX_MS = 30_000L
    }

    private data class WatchBackoff(val attempt: Int = 0) {
        val delayMs: Long
            get() = minOf(RETRY_INITIAL_MS * (1L shl attempt.coerceAtMost(5)), RETRY_MAX_MS)
    }

    private val json = ApiJson.instance

    @Volatile
    private var caller: RpcCaller? = null

    @Volatile
    private var generation = 0

    private val consumers = LinkedHashMap<Any, PresenceScope>()

    @Volatile
    private var watchedUsers: List<Int> = emptyList()

    @Volatile
    private var watchedGroups: List<String> = emptyList()

    private var requestId = 0L
    private var backoff = WatchBackoff()
    private var retryJob: Job? = null

    /** RPC 认证成功后按当前登记范围重新发布。 */
    fun onAuthenticated(caller: RpcCaller) {
        val gen = ++generation
        this.caller = caller
        backoff = WatchBackoff()
        publish(gen)
    }

    fun onDisconnected() {
        generation += 1
        caller = null
        retryJob?.cancel()
        // 断线期间的在线状态会过期：直接清掉，重连后按登记范围重新取快照。
        store.clearPresence()
    }

    fun reset() {
        generation += 1
        caller = null
        retryJob?.cancel()
        synchronized(this) { consumers.clear() }
        watchedUsers = emptyList()
        watchedGroups = emptyList()
        requestId = 0
        store.clearPresence()
    }

    /**
     * 隐私策略变化后强制重新取一次快照。
     *
     * 与 [recompute] 不同：即使观察范围没变也会换新 `requestId` 重新发布，
     * 否则服务端不会重算（例如把自己的在线状态从「所有人」改成「仅好友」，
     * 对方看到的状态需要立刻失效重取）。断线时只清本地缓存，重连握手会重新发布。
     */
    @Synchronized
    fun refresh() {
        store.clearPresence()
        backoff = WatchBackoff()
        publish(generation)
    }

    /** 以调用方为所有者登记要观察的范围；同一 owner 再次调用会整体替换自己的范围。 */
    @Synchronized
    fun watch(owner: Any, scope: PresenceScope) {
        consumers[owner] = scope
        recompute()
    }

    /** 释放某个调用方的范围。 */
    @Synchronized
    fun unwatch(owner: Any) {
        if (consumers.remove(owner) == null) return
        recompute()
    }

    @Synchronized
    private fun recompute() {
        val users = LinkedHashSet<Int>()
        val groups = LinkedHashSet<String>()
        for (scope in consumers.values) {
            users += scope.userIds
            groups += scope.chatIds
        }
        val nextUsers = users.take(MAX_WATCHED_USERS)
        val nextGroups = groups.take(MAX_WATCHED_GROUPS)
        if (nextUsers == watchedUsers && nextGroups == watchedGroups) return
        watchedUsers = nextUsers
        watchedGroups = nextGroups
        // 范围缩小时立刻丢弃范围外的旧状态；服务端不会为已取消的 scope 补发快照。
        store.retainPresence(nextUsers.toSet(), nextGroups.toSet())
        backoff = WatchBackoff()
        publish(generation)
    }

    /** 处理一条通知，返回是否属于本管理器。 */
    fun onNotification(type: String, params: JsonElement?): Boolean {
        if (type != WsEventType.PRESENCE_SNAPSHOT) return false
        val payload = decode(params) ?: return true
        // 旧 requestId 的快照是过期视图，直接丢弃。
        if (payload.requestId != null && payload.requestId != requestId) return true
        backoff = WatchBackoff()
        store.applyPresenceSnapshot(
            payload = payload,
            watchedUserIds = watchedUsers.toSet(),
            watchedChatIds = watchedGroups.toSet(),
        )
        return true
    }

    private fun publish(gen: Int) {
        val rpc = caller ?: return
        retryJob?.cancel()
        val users = watchedUsers
        val groups = watchedGroups
        val id = ++requestId
        scope.launch {
            val result = runCatching {
                rpc.call(
                    "presence.watch",
                    json.encodeToJsonElement(
                        PresenceWatchParams.serializer(),
                        PresenceWatchParams(requestId = id, userIds = users, chatIds = groups),
                    ),
                )
            }
            if (gen != generation || id != requestId) return@launch
            if (result.isFailure) scheduleRetry(gen)
        }
    }

    private fun scheduleRetry(gen: Int) {
        if (retryJob?.isActive == true) return
        val delayMs = backoff.delayMs
        backoff = WatchBackoff(backoff.attempt + 1)
        retryJob = scope.launch {
            delay(delayMs)
            if (!scope.isActive || gen != generation) return@launch
            publish(gen)
        }
    }

    private fun decode(params: JsonElement?): PresenceSnapshot? {
        if (params == null) return null
        return try {
            json.decodeFromJsonElement(PresenceSnapshot.serializer(), params)
        } catch (_: Exception) {
            null
        }
    }
}
