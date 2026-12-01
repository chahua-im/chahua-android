package net.paigu.chahua.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.serializer
import net.paigu.chahua.data.models.BulkDeletedDto
import net.paigu.chahua.data.models.ChatArchiveStateDto
import net.paigu.chahua.data.models.CreateMessageBody
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.data.models.ReactionUpdateDto
import net.paigu.chahua.data.models.ThreadUpdateDto
import net.paigu.chahua.data.realtime.ConversationWatchManager
import net.paigu.chahua.data.realtime.MessageSyncManager
import net.paigu.chahua.data.realtime.PresenceSnapshot
import net.paigu.chahua.data.realtime.PresenceUpdate
import net.paigu.chahua.data.realtime.RpcConnection
import net.paigu.chahua.data.realtime.RpcConnectionException
import net.paigu.chahua.data.realtime.RpcIncomingFrame
import net.paigu.chahua.data.realtime.RpcUnauthorizedException
import net.paigu.chahua.data.realtime.SessionLifecyclePayload
import net.paigu.chahua.data.realtime.SessionNotification
import net.paigu.chahua.data.realtime.WsEventType
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.UUID
import kotlin.math.min
import kotlin.random.Random

/**
 * 实时引擎（运行在后台 Service 内）：使用 JSON-RPC 通道替换旧的 ticket + 旧事件协议。
 *
 * - 通过 `session.open`（`messageSync: 1`）认证并协商消息增量同步；
 * - 每 10s 一次 `session.ping` 心跳，指数退避重连（1s 起、上限 30s + 抖动）；
 * - 消息同步、未读汇总、会话状态分别交给 [MessageSyncManager] / [ConversationWatchManager]；
 * - `session.invalidated` 会清空登录态并通过 [onSessionInvalidated] 通知上层；
 * - 未协商到消息同步时退回旧事件（`events.message` 等）+ REST 历史，保持兼容。
 */
class ChatEngine(
    private val apiClient: ApiClient,
    private val api: ChatApi,
    private val store: ChatStore,
    private val messageSync: MessageSyncManager,
    private val conversationWatches: ConversationWatchManager,
    private val appVersion: String = "",
    private val latencyEnabled: () -> Boolean = { false },
    /** 会话被服务端撤销时的清理回调（清登录态、停止重连等），由 AppGraph 注入。 */
    private val onSessionInvalidated: suspend (String) -> Unit = {},
    /** 收到需要刷新会话列表元数据的事件（入群、话题订阅变化等）时触发。 */
    private val onConversationListStale: () -> Unit = {},
) {
    companion object {
        private const val HEARTBEAT_ACTIVE_MS = 10_000L
        private const val HEARTBEAT_IDLE_MS = 30_000L
        private const val PING_TIMEOUT_MS = 20_000L
    }

    private val json = ApiJson.instance
    private val client: OkHttpClient = apiClient.okHttpClient
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var runJob: Job? = null
    private var pingJob: Job? = null

    /**
     * 串行化连接生命周期：旧连接的清理（游标落库、状态复位）必须先于新连接握手，
     * 否则重连过快时旧的 onDisconnected 可能清掉新连接刚建立的同步状态。
     */
    private val connectionLifecycle = kotlinx.coroutines.sync.Mutex()

    @Volatile
    private var activeConnection: RpcConnection? = null

    @Volatile
    private var stopped = true

    /** 应用是否在前台（影响心跳里上报的 state）。 */
    @Volatile
    var appActive: Boolean = true

    /** 连接建立（含重连成功）后触发的回调（用于刷新会话列表元数据）。 */
    @Volatile
    var onConnected: (() -> Unit)? = null

    private val _latencyMs = MutableStateFlow<Long?>(null)

    /** 最近一次 ping/pong 往返延迟（毫秒）；尚未测得或未连接时为 null。 */
    val latencyMs: StateFlow<Long?> = _latencyMs.asStateFlow()

    @Volatile
    private var lastPongAt: Long = 0

    init {
        messageSync.onConnectionRequired = { reconnectNow() }
        // 协议层错误日志复用应用日志。
        AppLogSinkBridge.install()
    }

    fun start() {
        if (!stopped) return
        stopped = false
        _latencyMs.value = null
        runJob = scope.launch { connectionLoop() }
    }

    fun stop() {
        stopped = true
        runJob?.cancel()
        pingJob?.cancel()
        activeConnection?.close()
        activeConnection = null
        lastPongAt = 0
        _latencyMs.value = null
        store.setConnectionState(WsStatus.DISCONNECTED)
    }

    fun reconnectNow() {
        if (stopped) return
        runJob?.cancel()
        pingJob?.cancel()
        activeConnection?.close()
        activeConnection = null
        lastPongAt = 0
        _latencyMs.value = null
        store.setConnectionState(WsStatus.DISCONNECTED)
        runJob = scope.launch { connectionLoop() }
    }

    fun setAppState(state: String) {
        if (state == "active" || state == "inactive") {
            appActive = state == "active"
        }
        val connection = activeConnection ?: return
        if (stopped) return
        scope.launch {
            runCatching {
                connection.call(
                    "session.setAppState",
                    json.encodeToJsonElement(
                        net.paigu.chahua.data.realtime.AppStateParams.serializer(),
                        net.paigu.chahua.data.realtime.AppStateParams(state),
                    ),
                )
            }
        }
    }

    /**
     * 回前台时调用：后台可能被系统冻结导致 socket 假死。
     * 距上次成功心跳超过 30s 时直接重建连接；否则空操作（心跳循环继续）。
     */
    fun onForeground() {
        if (stopped) return
        val stale = System.currentTimeMillis() - lastPongAt > 30_000L
        if (stale && store.connectionState.value == WsStatus.CONNECTED) {
            reconnectNow()
        }
    }

    /** 发送文本消息（话题内回复时自动走话题回复端点）。 */
    suspend fun sendMessage(
        chatId: String,
        text: String?,
        replyToId: String? = null,
        replyRootId: String? = null,
        attachmentIds: List<String> = emptyList(),
        messageType: String = "text",
        stickerId: String? = null,
        clientGeneratedId: String? = null,
    ): Result<MessageDto> {
        val cgid = clientGeneratedId ?: "android-${UUID.randomUUID()}"
        val body = CreateMessageBody(
            message = text,
            messageType = messageType,
            stickerId = stickerId,
            clientGeneratedId = cgid,
            replyToId = replyToId,
            replyRootId = replyRootId,
            attachmentIds = attachmentIds,
        )
        return runCatching {
            val msg = if (replyRootId.isNullOrBlank()) {
                api.sendMessage(chatId, body)
            } else {
                api.sendThreadReply(chatId, replyRootId, body)
            }
            store.onNewMessage(msg)
            msg
        }
    }

    private suspend fun connectionLoop() {
        var attempt = 0
        while (scope.isActive && !stopped) {
            store.setConnectionState(WsStatus.CONNECTING)
            val ticket = try {
                api.wsTicket()
            } catch (e: ApiException) {
                if (e.statusCode == 401) {
                    handleInvalidated("unauthorized")
                    break
                }
                AppLog.w("ChatEngine", "get ticket failed: ${e.message}")
                store.setError("连接失败: ${e.message}")
                delay(backoff(attempt++))
                continue
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.w("ChatEngine", "get ticket failed: ${e.message}")
                store.setError("连接失败: ${e.message}")
                delay(backoff(attempt++))
                continue
            }

            val opened = connectionLifecycle.withLock { openConnection(ticket) }
            if (stopped) break
            if (opened) {
                attempt = 0
            } else {
                delay(backoff(attempt++))
            }
        }
    }

    /**
     * 建立一次 RPC 连接，阻塞直到连接关闭。
     *
     * @return true 表示握手成功过（退避计数应清零）。
     */
    private suspend fun openConnection(ticket: String): Boolean {
        val closedSignal = CompletableDeferred<Throwable?>()
        val notifications = Channel<RpcIncomingFrame.Notification>(capacity = 1024)
        val overflow = java.util.concurrent.atomic.AtomicBoolean(false)
        val connection = RpcConnection(
            okHttpClient = client,
            url = wsUrl(),
            onNotification = {
                // 不静默丢帧：队列打满说明消费端长期阻塞，直接重建连接、从游标恢复。
                if (!notifications.trySend(it).isSuccess && overflow.compareAndSet(false, true)) {
                    closedSignal.complete(IOException("RPC notification queue overflow"))
                }
            },
            onClosed = { cause -> if (!closedSignal.isCompleted) closedSignal.complete(cause) },
            onProtocolError = { message -> AppLog.w("ChatEngine", "RPC protocol error: $message") },
        )
        // 通知消费者：严格 FIFO 处理，允许挂起（例如等待同步控制调用响应）。
        val consumer = scope.launch {
            for (notification in notifications) {
                try {
                    handleNotification(notification)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLog.w("ChatEngine", "handle ${notification.method} failed: ${e.message}")
                }
            }
        }
        var connected = false
        var ping: Job? = null
        try {
            val session = try {
                connection.open(ticket = ticket, appVersion = appVersion, messageSync = true)
            } catch (e: RpcUnauthorizedException) {
                handleInvalidated("unauthorized")
                return false
            } catch (e: RpcConnectionException) {
                AppLog.w("ChatEngine", "rpc open failed: ${e.message}")
                store.setError("连接失败: ${e.message}")
                return false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.w("ChatEngine", "rpc open failed: ${e.message}")
                store.setError("连接失败: ${e.message}")
                return false
            }

            connected = true
            activeConnection = connection
            lastPongAt = System.currentTimeMillis()
            store.setConnectionState(WsStatus.CONNECTED)
            store.setError(null)
            AppLog.d("ChatEngine", "RPC connected (messageSync=${session.syncEnabled})")

            messageSync.onAuthenticated(session.uid ?: -1, connection, session.syncEnabled)
            conversationWatches.onAuthenticated(connection)
            sendAppStateNow(connection)
            onConnected?.invoke()

            ping = scope.launch { pingLoop(connection) }
            val cause = closedSignal.await()
            if (cause != null && cause !is CancellationException) {
                AppLog.d("ChatEngine", "RPC closed: ${cause.message}")
            }
        } catch (e: CancellationException) {
            throw e
        } finally {
            ping?.cancel()
            activeConnection = null
            // 先关闭 socket：让挂起的 RPC 调用（含 resume）立即失败，
            // 避免清理阶段被 30s 的调用超时拖住；再让同步管理器落库游标并断开。
            connection.close()
            notifications.close()
            consumer.cancel()
            // 清理必须执行：即使连接协程被 reconnectNow()/stop() 取消，
            // 也要让同步管理器进入断开状态。
            withContext(NonCancellable) {
                if (connected) {
                    messageSync.onDisconnected()
                    conversationWatches.onDisconnected()
                }
                store.setConnectionState(WsStatus.DISCONNECTED)
                _latencyMs.value = null
                lastPongAt = 0
            }
        }
        return connected
    }

    private suspend fun handleNotification(notification: RpcIncomingFrame.Notification) {
        val method = notification.method
        if (method == SessionNotification.INVALIDATED) {
            val reason = decode<SessionLifecyclePayload>(notification.params)?.reason ?: "revoked"
            handleInvalidated(reason)
            return
        }
        if (method == SessionNotification.UNAVAILABLE) {
            // 服务端会随即关闭连接；这里只记录原因，重连循环会重新握手。
            val reason = decode<SessionLifecyclePayload>(notification.params)?.reason.orEmpty()
            AppLog.w("ChatEngine", "RPC session unavailable: $reason")
            return
        }
        if (!method.startsWith("events.")) return
        val type = method.removePrefix("events.")
        if (messageSync.onNotification(type, notification.params)) return
        if (conversationWatches.onNotification(type, notification.params)) return
        handleLegacyEvent(type, notification.params)
    }

    /**
     * 旧事件（未协商消息同步时的消息事件，或与消息无关的实时事件）。
     *
     * 消息同步协商成功后服务端不再发送消息类旧事件；此时本地未读以服务端汇总为准。
     */
    private suspend fun handleLegacyEvent(type: String, payload: JsonElement?) {
        when (type) {
            WsEventType.MESSAGE -> decode<MessageDto>(payload)?.let {
                store.onNewMessage(it, bumpUnread = !messageSync.isSupported)
            }

            WsEventType.MESSAGE_UPDATED -> decode<MessageDto>(payload)?.let { store.onMessageUpdated(it) }
            WsEventType.MESSAGE_DELETED -> decode<MessageDto>(payload)?.let {
                store.onMessageDeleted(it.chatId, it.replyRootId, it.id)
            }

            WsEventType.MESSAGES_BULK_DELETED -> decode<BulkDeletedDto>(payload)?.let { bulk ->
                // 批量撤回/删除：主时间线与涉及的话题时间线都清理（payload 只给出受影响的根消息列表）。
                store.removeMessages(bulk.chatId, null, bulk.messageIds)
                bulk.threadRootIds?.forEach { rootId ->
                    store.removeMessages(bulk.chatId, rootId, bulk.messageIds)
                }
            }

            WsEventType.REACTION_UPDATED -> decode<ReactionUpdateDto>(payload)?.let {
                store.onReactionUpdate(it.chatId, it.messageId, it.reactions)
            }

            WsEventType.THREAD_UPDATE -> decode<ThreadUpdateDto>(payload)?.let { store.onThreadUpdate(it) }

            WsEventType.CHAT_ARCHIVE_STATE_CHANGED -> decode<ChatArchiveStateDto>(payload)?.let {
                store.onChatArchiveState(it.chatId, it.archived, it.mutedUntil)
            }

            WsEventType.PRESENCE_UPDATE -> decode<PresenceUpdate>(payload)?.let {
                store.applyPresenceUpdate(it)
            }

            WsEventType.PRESENCE_SNAPSHOT -> decode<PresenceSnapshot>(payload)?.let {
                store.applyPresenceSnapshot(it)
            }

            WsEventType.CHAT_MEMBERSHIP_CHANGED,
            WsEventType.THREAD_MEMBERSHIP_CHANGED,
            -> onConversationListStale()

            else -> {
                // 其余事件（置顶、已读回执、通知设置、好友、发言权限等）由
                // AppGraph 注入的额外分发器处理；未接线时安全忽略。
                extraEventDispatcher?.invoke(type, payload)
            }
        }
    }

    /**
     * Stage 0 之外的旧事件统一入口；由 AppGraph 接到 `RealtimeEvents.decode` + `ChatStore`。
     * 在模型解码器落地前保持为空实现，保证引擎可以独立编译。
     */
    @Volatile
    var extraEventDispatcher: ((String, JsonElement?) -> Unit)? = null

    private suspend fun handleInvalidated(reason: String) {
        if (store.sessionInvalidated.value != null) return
        stopped = true
        // 会话失效清理必须不可中断：本函数的调用方是通知消费者协程，
        // 而关闭连接会触发 openConnection 的 finally 去 cancel 该消费者。
        // 先完成清登录态 / 清数据 / 清游标，再关闭 socket。
        withContext(NonCancellable) {
            runCatching { onSessionInvalidated(reason) }
                .onFailure { AppLog.w("ChatEngine", "session cleanup failed: ${it.message}") }
        }
        pingJob?.cancel()
        activeConnection?.close()
        activeConnection = null
        store.setConnectionState(WsStatus.DISCONNECTED)
        store.setError("登录状态已失效，请重新登录")
        AppLog.w("ChatEngine", "session invalidated: $reason")
        store.setSessionInvalidated(reason)
    }

    private fun sendAppStateNow(connection: RpcConnection) {
        scope.launch {
            runCatching {
                connection.call(
                    "session.setAppState",
                    json.encodeToJsonElement(
                        net.paigu.chahua.data.realtime.AppStateParams.serializer(),
                        net.paigu.chahua.data.realtime.AppStateParams(if (appActive) "active" else "inactive"),
                    ),
                )
            }
        }
    }

    private suspend fun pingLoop(connection: RpcConnection) {
        while (scope.isActive && !stopped) {
            delay(if (latencyEnabled()) 5_000L else HEARTBEAT_IDLE_MS)
            val state = if (appActive) "active" else "inactive"
            val params = json.encodeToJsonElement(PingParams.serializer(), PingParams(state))
            val startedAt = System.nanoTime()
            try {
                connection.callWithTimeout("session.ping", params, PING_TIMEOUT_MS)
                val elapsed = (System.nanoTime() - startedAt) / 1_000_000
                lastPongAt = System.currentTimeMillis()
                _latencyMs.value = elapsed
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 心跳失败通常是连接已断开；等待 closedSignal 触发重连。
                AppLog.w("ChatEngine", "ping failed: ${e.message}")
                if (System.currentTimeMillis() - lastPongAt > HEARTBEAT_ACTIVE_MS * 6) {
                    connection.close()
                }
            }
        }
    }

    private fun wsUrl(): String {
        val base = apiClient.baseUrl()
        return when {
            base.startsWith("https://") -> "wss://${base.removePrefix("https://")}/ws"
            base.startsWith("http://") -> "ws://${base.removePrefix("http://")}/ws"
            else -> "ws://$base/ws"
        }
    }

    private fun backoff(attempt: Int): Long {
        val base = if (attempt <= 0) 0L else min(30_000L, 1_000L * (1L shl min(attempt, 5)))
        return base + Random.nextLong(0, 1_000)
    }

    private inline fun <reified T> decode(payload: JsonElement?): T? {
        if (payload == null) return null
        return try {
            json.decodeFromJsonElement(serializer(), payload)
        } catch (e: Exception) {
            null
        }
    }

    @Serializable
    data class PingParams(val state: String)
}

internal object AppLogSinkBridge {
    @Volatile
    private var installed = false

    fun install() {
        if (installed) return
        installed = true
        net.paigu.chahua.data.realtime.AppLogSink.sink = { message -> AppLog.w("MessageSync", message) }
    }
}
