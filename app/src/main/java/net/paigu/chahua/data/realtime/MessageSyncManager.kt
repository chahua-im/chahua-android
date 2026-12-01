package net.paigu.chahua.data.realtime

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import net.paigu.chahua.data.ApiJson
import net.paigu.chahua.data.ChatStore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** 消息增量同步向 UI 暴露的事件（页内窗口需要据此重载/清理）。 */
sealed interface MessageSyncEvent {

    /** 游标被服务端替换；[MessageSyncReset.requiresWindowReload] 为 true 时旧本地窗口不可信。 */
    data class Reset(val reset: MessageSyncReset) : MessageSyncEvent

    /** 账号已不是该会话成员：丢弃本地数据。 */
    data class Revoked(val revoked: MessageSyncRevoked) : MessageSyncEvent

    /** 当前连接完成 resume / 页面请求重新可用。 */
    data class Resumed(val generation: Int) : MessageSyncEvent
}

/**
 * 消息增量同步客户端（协议见后端 `docs/message-sync.md`）。
 *
 * 职责：
 * - 按持久化的每会话游标发送 `messageSync.resume` 清单；
 * - 应用 `messageSyncBatch`（upsert / delete）到 [ChatStore]，按序安装新游标；
 * - 处理 `messageSyncReady` / `Reset` / `Revoked`；
 * - 为打开中的会话提供 `messageSync.page` 一致快照。
 *
 * 线程模型：所有状态变更都在 [Mutex] 内完成。`resume` 持锁等待控制调用响应，
 * 通知消费方会短暂等待锁；响应在 OkHttp 回调线程直接完成，不依赖通知消费方，因此不会死锁。
 */
class MessageSyncManager(
    private val cursorStore: SyncCursorStore,
    private val store: ChatStore,
    private val scope: CoroutineScope,
) {

    companion object {
        private const val CHUNK_SIZE = 128
        private const val PAGE_TIMEOUT_MS = 15_000L

        /** 页面等待 resume 的上限：超过就回退 REST，避免首屏被大 manifest 的 resume 拖住。 */
        private const val PAGE_RESUME_WAIT_MS = 3_000L
        private const val PERSIST_DEBOUNCE_MS = 250L
    }

    private val json = ApiJson.instance
    private val mutex = Mutex()

    /** 当前账号；切换账号会清空内存游标。 */
    @Volatile
    private var uid: Int? = null

    private val cursors = ConcurrentHashMap<String, String>()
    private val covered = ConcurrentHashMap.newKeySet<String>()
    private val caughtUp = ConcurrentHashMap.newKeySet<String>()

    private data class PendingPage(
        val chatId: String,
        val deferred: CompletableDeferred<MessageSyncPageResult?>,
    )

    private val pendingPages = HashMap<Long, PendingPage>()
    private val pageRequestIds = AtomicLong(0)

    private var connection: RpcCaller? = null

    @Volatile
    private var generation = 0

    @Volatile
    private var syncEnabled = false

    @Volatile
    private var resumeDeferred: CompletableDeferred<Boolean>? = null

    @Volatile
    private var resumed = false

    @Volatile
    private var priorityChatId: String? = null
    private var persistJob: Job? = null

    private val _events = MutableSharedFlow<MessageSyncEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<MessageSyncEvent> = _events.asSharedFlow()

    /** 服务端与本地状态不一致（游标错位等）时请求上层重建连接。 */
    @Volatile
    var onConnectionRequired: (() -> Unit)? = null

    /** 当前是否协商并启用了增量同步（未启用时退回 REST 历史 + 旧事件）。 */
    val isSupported: Boolean get() = syncEnabled

    /** resume 是否已完成，页面请求只有在此之后才允许发送。 */
    val isResumed: Boolean get() = resumed && syncEnabled

    /** 当前账号下是否已为该会话建立连续游标。 */
    fun isCovered(chatId: String): Boolean = covered.contains(chatId)

    fun canNotify(chatId: String): Boolean = !syncEnabled || caughtUp.contains(chatId)

    fun cursorFor(chatId: String): String? = cursors[chatId]

    /** 打开会话时把该会话设为下次 resume 的优先会话（优先重放）。 */
    fun setPriorityChat(chatId: String?) {
        priorityChatId = chatId
    }

    fun clearPriorityChat(chatId: String?) {
        if (priorityChatId == chatId) priorityChatId = null
    }

    /**
     * RPC 会话建立后调用（由连接协程串行调用）。为 true 时异步执行 resume；
     * 未协商成功则回到 REST 历史模式。
     */
    suspend fun onAuthenticated(uid: Int, caller: RpcCaller, negotiated: Boolean) {
        var gen = 0
        var shouldResume = false
        mutex.withLock {
            generation += 1
            gen = generation
            connection = caller
            syncEnabled = negotiated
            resumed = false
            resumeDeferred?.complete(false)
            resumeDeferred = null
            if (!negotiated) {
                covered.clear()
                caughtUp.clear()
                return
            }
            if (this@MessageSyncManager.uid != uid) {
                this@MessageSyncManager.uid = uid
                cursors.clear()
                cursors.putAll(cursorStore.load(uid))
                covered.clear()
                caughtUp.clear()
            }
            resumeDeferred = CompletableDeferred()
            shouldResume = true
        }
        if (shouldResume) scope.launch { resume(gen) }
    }

    /** 连接断开：保留游标，停止接收并让等待中的页面请求失败。 */
    suspend fun onDisconnected() {
        mutex.withLock {
            generation += 1
            connection = null
            resumed = false
            resumeDeferred?.complete(false)
            resumeDeferred = null
            covered.clear()
            caughtUp.clear()
            val snapshot = cursors.toMap()
            for (pending in pendingPages.values) pending.deferred.complete(null)
            pendingPages.clear()
            persistJob?.cancel()
            uid?.let { cursorStore.save(it, snapshot) }
        }
    }

    /** 退出登录 / 切换账号：丢弃全部内存游标（可选清除持久化）。 */
    suspend fun reset(clearPersisted: Boolean = false) {
        mutex.withLock {
            generation += 1
            connection = null
            resumed = false
            resumeDeferred?.complete(false)
            resumeDeferred = null
            syncEnabled = false
            covered.clear()
            caughtUp.clear()
            for (pending in pendingPages.values) pending.deferred.complete(null)
            pendingPages.clear()
            persistJob?.cancel()
            val oldUid = uid
            uid = null
            cursors.clear()
            if (clearPersisted && oldUid != null) cursorStore.clear(oldUid)
        }
    }

    /**
     * 处理一条消息同步通知。
     *
     * @return true 表示该通知属于消息同步协议（调用方不应再交给旧事件分发）。
     */
    suspend fun onNotification(type: String, params: JsonElement?): Boolean {
        return when (type) {
            WsEventType.MESSAGE_SYNC_HELLO -> true
            WsEventType.MESSAGE_SYNC_RESUMED -> true
            WsEventType.MESSAGE_SYNC_BATCH -> {
                val batch = decode(MessageSyncBatch.serializer(), params)
                if (batch == null) {
                    protocolBroken("invalid messageSyncBatch")
                } else {
                    applyBatch(batch)
                }
                true
            }

            WsEventType.MESSAGE_SYNC_READY -> {
                val ready = decode(MessageSyncReady.serializer(), params)
                if (ready == null) {
                    protocolBroken("invalid messageSyncReady")
                } else {
                    mutex.withLock {
                        val installed = cursors[ready.chatId]
                        if (installed == null || installed != ready.cursor) {
                            protocolBroken("messageSyncReady cursor mismatch")
                        } else {
                            covered.add(ready.chatId)
                            caughtUp.add(ready.chatId)
                        }
                    }
                }
                true
            }

            WsEventType.MESSAGE_SYNC_RESET -> {
                val reset = decode(MessageSyncReset.serializer(), params)
                if (reset == null) {
                    protocolBroken("invalid messageSyncReset")
                } else {
                    applyReset(reset)
                }
                true
            }

            WsEventType.MESSAGE_SYNC_REVOKED -> {
                val revoked = decode(MessageSyncRevoked.serializer(), params)
                if (revoked == null) {
                    protocolBroken("invalid messageSyncRevoked")
                } else {
                    applyRevoked(revoked)
                }
                true
            }

            WsEventType.MESSAGE_SYNC_PAGE_RESULT -> {
                val result = decode(MessageSyncPageResult.serializer(), params)
                if (result == null) {
                    protocolBroken("invalid messageSyncPageResult")
                } else {
                    receivePage(result)
                }
                true
            }

            else -> false
        }
    }

    /**
     * 请求一个与当前游标一致的历史窗口。
     *
     * @return 同步不可用 / 超时 / 被撤销时返回 null，调用方应退回 REST 历史。
     */
    suspend fun page(
        chatId: String,
        threadId: String? = null,
        before: String? = null,
        after: String? = null,
        around: String? = null,
        max: Int? = 100,
    ): MessageSyncPageResult? {
        val caller = mutex.withLock {
            if (!syncEnabled || generation == 0) return null
            connection
        } ?: return null
        if (!awaitResume()) return null

        val requestId = pageRequestIds.incrementAndGet()
        val deferred = CompletableDeferred<MessageSyncPageResult?>()
        mutex.withLock { pendingPages[requestId] = PendingPage(chatId, deferred) }
        val params = MessageSyncPageParams(
            requestId = requestId,
            chatId = chatId,
            threadId = threadId?.takeIf { it.isNotBlank() },
            before = before,
            after = after,
            around = around,
            max = max,
        )
        try {
            caller.call("messageSync.page", encode(MessageSyncPageParams.serializer(), params))
        } catch (_: Exception) {
            mutex.withLock { pendingPages.remove(requestId) }
            return null
        }
        val result = withTimeoutOrNull(PAGE_TIMEOUT_MS) { deferred.await() }
        mutex.withLock { pendingPages.remove(requestId) }
        return result
    }

    // ---- 内部实现 ----

    private suspend fun awaitResume(): Boolean {
        val deferred = mutex.withLock { resumeDeferred } ?: return false
        return withTimeoutOrNull(PAGE_RESUME_WAIT_MS) {
            runCatching { deferred.await() }.getOrDefault(false)
        } ?: false
    }

    /**
     * 执行 resume。
     *
     * 关键点：**网络调用期间不持有 mutex**。服务端会在一次 resume 内先把所有 per-chat
     * 事件（Reset/Batch/Ready）发完，再返回 `{}`；如果持锁等待，通知消费者会被饿死，
     * 大量会话（>1024 帧）时会撑爆通知队列并导致重连风暴。这里只在快照 manifest 和
     * 提交最终状态时短暂加锁，通知可以并发应用。
     */
    private suspend fun resume(gen: Int) {
        val plan = mutex.withLock {
            if (gen != generation) return
            val caller = connection ?: return
            if (!syncEnabled) return
            val manifest = cursors.map { (chatId, cursor) ->
                MessageSyncChat(chatId = chatId, cursor = cursor)
            }
            caller to manifest
        }
        val (caller, manifest) = plan
        val chunks = if (manifest.isEmpty()) listOf(emptyList()) else manifest.chunked(CHUNK_SIZE)
        try {
            for ((index, chunk) in chunks.withIndex()) {
                if (gen != generation) return
                val last = index == chunks.lastIndex
                val params = MessageSyncResumeParams(
                    chats = chunk,
                    last = last,
                    priorityChatId = if (last) priorityChatId else null,
                )
                caller.call(
                    "messageSync.resume",
                    encode(MessageSyncResumeParams.serializer(), params),
                )
            }
            mutex.withLock {
                if (gen == generation) {
                    resumed = true
                    resumeDeferred?.complete(true)
                    _events.tryEmit(MessageSyncEvent.Resumed(gen))
                }
            }
        } catch (e: Exception) {
            mutex.withLock {
                if (gen != generation) return
                resumed = false
                // 老服务端/未启用消息同步：降级为旧事件 + REST 历史，不反复重连。
                if (e is RpcCallException && e.code == -32602 &&
                    e.message.contains("not enabled", ignoreCase = true)
                ) {
                    syncEnabled = false
                }
                resumeDeferred?.complete(false)
            }
            if (gen == generation && syncEnabled) requestReconnect()
        }
    }

    private suspend fun applyBatch(batch: MessageSyncBatch) {
        mutex.withLock {
            val installed = cursors[batch.chatId]
            if (installed == null || installed != batch.from) {
                protocolBroken("messageSyncBatch from mismatch for ${batch.chatId}")
                return
            }
            // 先应用全部变更，再安装新游标（协议要求）。
            applyChanges(batch)
            cursors[batch.chatId] = batch.to
            covered.add(batch.chatId)
            caughtUp.add(batch.chatId)
            schedulePersist()
        }
    }

    private fun applyChanges(batch: MessageSyncBatch) {
        for (change in batch.changes) {
            if (change.isUpsert) {
                val message = change.message ?: continue
                if (change.appeared && !message.isDeleted) {
                    // 增量同步下未读以服务端汇总为准，不在本地累加。
                    store.onNewMessage(message, bumpUnread = false)
                } else {
                    store.onMessageUpdated(message)
                }
            } else if (change.isDelete) {
                val messageId = change.messageId ?: continue
                store.removeMessages(batch.chatId, change.threadRootId, listOf(messageId))
            }
        }
    }

    private suspend fun applyReset(reset: MessageSyncReset) {
        mutex.withLock {
            cursors[reset.chatId] = reset.cursor
            covered.remove(reset.chatId)
            caughtUp.add(reset.chatId)
            schedulePersist()
        }
        _events.tryEmit(MessageSyncEvent.Reset(reset))
    }

    private suspend fun applyRevoked(revoked: MessageSyncRevoked) {
        mutex.withLock {
            cursors.remove(revoked.chatId)
            covered.remove(revoked.chatId)
            caughtUp.remove(revoked.chatId)
            schedulePersist()
        }
        store.removeChat(revoked.chatId)
        _events.tryEmit(MessageSyncEvent.Revoked(revoked))
    }

    private suspend fun receivePage(result: MessageSyncPageResult) {
        var cursorMatched = false
        var chatMatched = false
        val pending = mutex.withLock {
            val entry = pendingPages.remove(result.requestId)
            if (entry != null) {
                chatMatched = entry.chatId == result.chatId
                if (chatMatched) {
                    // 与 PWA 一致：只有真正返回了 page 时才要求 at 等于已安装游标；
                    // page 为 null（未附加/不可访问）是合法的空结果。
                    cursorMatched = if (result.page != null) {
                        val installed = cursors[result.chatId]
                        result.at != null && installed != null && installed == result.at
                    } else {
                        true
                    }
                }
            }
            entry
        } ?: return
        if (!chatMatched || !cursorMatched) {
            // 响应与请求的会话/游标不一致：不能把别的会话快照当成本次请求的结果。
            protocolBroken("messageSyncPageResult does not match the request")
            pending.deferred.complete(null)
            return
        }
        pending.deferred.complete(result)
    }

    private fun schedulePersist() {
        val currentUid = uid ?: return
        persistJob?.cancel()
        persistJob = scope.launch {
            delay(PERSIST_DEBOUNCE_MS)
            val snapshot = cursors.toMap()
            cursorStore.save(currentUid, snapshot)
        }
    }

    private fun protocolBroken(message: String) {
        requestReconnect()
        AppLogSink.log(message)
    }

    private fun requestReconnect() {
        val callback = onConnectionRequired ?: return
        scope.launch { callback.invoke() }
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

/** 协议错误日志出口；保持此类可在 JVM 单测中运行（不依赖 Android Log）。 */
internal object AppLogSink {
    @Volatile
    var sink: (String) -> Unit = {}

    fun log(message: String) {
        runCatching { sink(message) }
    }
}
