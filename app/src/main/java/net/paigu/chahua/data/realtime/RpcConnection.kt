package net.paigu.chahua.data.realtime

import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import net.paigu.chahua.data.ApiJson
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 连接尝试失败：握手被拒、socket 无法建立或认证失败。 */
open class RpcConnectionException(message: String, cause: Throwable? = null) :
    IOException(message, cause)

/**
 * 一条已协商的 JSON-RPC WebSocket 连接。
 *
 * 职责边界：
 * - 负责 socket 生命周期、帧编解码、请求 / 响应关联、通知分发；
 * - 不负责重连、心跳、会话状态机与业务事件处理（由 [net.paigu.chahua.data.ChatEngine] 负责）。
 *
 * 响应在 OkHttp 回调线程里直接完成对应的 [CompletableDeferred]，通知通过 [onNotification]
 * 回调交给上层串行处理。这样上层的“单线程消费通知”与“等待调用响应”不会互相死锁。
 */
class RpcConnection(
    private val okHttpClient: OkHttpClient,
    private val url: String,
    private val onNotification: (RpcIncomingFrame.Notification) -> Unit,
    private val onClosed: (Throwable?) -> Unit,
    private val onProtocolError: (String) -> Unit,
) : RpcCaller {

    companion object {
        private const val HANDSHAKE_ID = "handshake"
        private const val HANDSHAKE_TIMEOUT_MS = 30_000L
        private const val DEFAULT_CALL_TIMEOUT_MS = 30_000L

        /** 与后端 `MAX_FRAME_BYTES` 对齐的简易上限，避免异常大帧拖垮解析。 */
        private const val MAX_FRAME_BYTES = 64 * 1024 * 1024
    }

    private val json = ApiJson.instance
    private val requestIds = AtomicLong(0)
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JsonElement?>>()
    private val closed = AtomicBoolean(false)
    private val handshake = CompletableDeferred<SessionOpenResult>()

    @Volatile
    private var socket: WebSocket? = null

    @Volatile
    private var closeNotified = false

    @Volatile
    private var protocolFailure: String? = null

    val isOpen: Boolean get() = !closed.get() && socket != null

    /** 已协商的会话信息；只在 [open] 成功后可用。 */
    @Volatile
    var session: SessionOpenResult? = null
        private set

    /**
     * 建立 socket 并完成 `session.open` 握手。
     *
     * 调用方必须在异常后丢弃本对象（连接不可复用）。[messageSync] 为 true 时请求消息增量同步，
     * 实际是否启用看返回结果里的 `messageSync` 回显。
     */
    suspend fun open(
        ticket: String,
        appVersion: String,
        messageSync: Boolean = true,
    ): SessionOpenResult {
        val request = Request.Builder().url(url).build()
        val webSocket = okHttpClient.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    socket = webSocket
                    val params = buildJsonObject {
                        put("protocolVersion", RpcProtocol.VERSION)
                        put("token", ticket)
                        put("appVersion", appVersion)
                        if (messageSync) put("messageSync", 1)
                    }
                    sendInternal(HANDSHAKE_ID, "session.open", params)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    receive(text)
                }

                override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) {
                    protocolViolation("binary frames are not supported")
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(code, reason)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    terminate(IOException("RPC socket closed: $code $reason"))
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    terminate(t)
                }
            },
        )
        socket = webSocket

        val result = try {
            withTimeout(HANDSHAKE_TIMEOUT_MS) { handshake.await() }
        } catch (e: TimeoutCancellationException) {
            terminate(IOException("RPC session.open timed out"))
            throw RpcConnectionException("RPC session.open timed out", e)
        } catch (e: Exception) {
            terminate(e)
            throw when (e) {
                is RpcConnectionException -> e
                else -> RpcConnectionException(e.message ?: "RPC session.open failed", e)
            }
        }
        session = result
        return result
    }

    /** 发起一次带响应等待的调用（默认超时）。 */
    override suspend fun call(method: String, params: JsonElement?): JsonElement? =
        callWithTimeout(method, params, DEFAULT_CALL_TIMEOUT_MS)

    /** 发起一次带响应等待的调用。 */
    suspend fun callWithTimeout(
        method: String,
        params: JsonElement? = null,
        timeoutMs: Long = DEFAULT_CALL_TIMEOUT_MS,
    ): JsonElement? {
        if (!isOpen) throw RpcConnectionException("RPC socket is closed")
        val id = "c${requestIds.incrementAndGet()}"
        val deferred = CompletableDeferred<JsonElement?>()
        pending[id] = deferred
        try {
            sendInternal(id, method, params)
            return withTimeout(timeoutMs) { deferred.await() }
        } catch (e: TimeoutCancellationException) {
            throw RpcConnectionException("RPC request $method timed out", e)
        } finally {
            pending.remove(id)
        }
    }

    /**
     * 发送一次不等待结果的调用（如 `session.setAppState`）。
     *
     * 仍然登记请求 id，以便服务端响应到达时被正确吞掉；调用方不关心结果。
     */
    fun callNoWait(method: String, params: JsonElement? = null) {
        if (!isOpen) return
        val id = "n${requestIds.incrementAndGet()}"
        val deferred = CompletableDeferred<JsonElement?>()
        pending[id] = deferred
        // 独立等待，避免未消费的 deferred 泄漏；失败无需上报。
        deferred.invokeOnCompletion { pending.remove(id) }
        runCatching { sendInternal(id, method, params) }
    }

    /** 主动关闭连接（不会再触发重连，由上层决定）。 */
    fun close() {
        closed.set(true)
        socket?.close(1000, "client close")
        socket = null
        failAllPending(IOException("RPC connection closed by client"))
        notifyClosed(null)
    }

    private fun sendInternal(id: String, method: String, params: JsonElement?) {
        val webSocket = socket ?: throw RpcConnectionException("RPC socket is not connected")
        val text = RpcProtocol.request(id, method, params)
        if (text.length > MAX_FRAME_BYTES) throw RpcConnectionException("RPC frame too large")
        if (!webSocket.send(text)) {
            throw RpcConnectionException("RPC socket failed while sending $method")
        }
    }

    private fun receive(text: String) {
        if (text.length > MAX_FRAME_BYTES) {
            protocolViolation("RPC frame exceeds the byte budget")
            return
        }
        when (val frame = RpcProtocol.parse(text)) {
            is RpcIncomingFrame.Notification -> {
                if (frame.method == SessionNotification.INVALIDATED &&
                    frame.params?.isInvalidatedReason() == true
                ) {
                    // 会话被撤销：先让连接进入关闭流程，再把通知交给上层，保证后续调用失败。
                    closed.set(true)
                }
                onNotification(frame)
            }

            is RpcIncomingFrame.Response -> {
                if (frame.id == HANDSHAKE_ID) {
                    handleHandshakeResponse(frame)
                } else {
                    val deferred = pending.remove(frame.id) ?: return
                    val error = frame.error
                    if (error != null) {
                        deferred.completeExceptionally(error)
                    } else {
                        deferred.complete(frame.result)
                    }
                }
            }

            RpcIncomingFrame.Invalid -> protocolViolation("invalid JSON-RPC frame")
        }
    }

    private fun handleHandshakeResponse(frame: RpcIncomingFrame.Response) {
        val error = frame.error
        if (error != null) {
            handshake.completeExceptionally(
                if (error.code == RpcProtocol.CODE_UNAUTHORIZED) {
                    RpcUnauthorizedException(error)
                } else {
                    RpcConnectionException("session.open failed: ${error.message}")
                },
            )
            return
        }
        val result = frame.result as? JsonObject
        if (result == null) {
            handshake.completeExceptionally(RpcConnectionException("invalid session.open result"))
            return
        }
        val decoded = try {
            json.decodeFromJsonElement(SessionOpenResult.serializer(), result)
        } catch (e: Exception) {
            handshake.completeExceptionally(RpcConnectionException("invalid session.open result", e))
            return
        }
        if (decoded.protocolVersion != RpcProtocol.VERSION) {
            handshake.completeExceptionally(RpcConnectionException("unsupported RPC protocol version"))
            return
        }
        if (!decoded.authenticated) {
            handshake.completeExceptionally(
                RpcUnauthorizedException(
                    RpcCallException(RpcProtocol.CODE_UNAUTHORIZED, "session.open returned anonymous"),
                ),
            )
            return
        }
        handshake.complete(decoded)
    }

    private fun protocolViolation(message: String) {
        if (protocolFailure != null) return
        protocolFailure = message
        onProtocolError(message)
        socket?.close(1002, "protocol error")
        terminate(IOException(message))
    }

    private fun terminate(cause: Throwable?) {
        if (!closed.compareAndSet(false, true)) {
            // 已经标记关闭：仍需确保 pending 调用不会挂到超时。
            failAllPending(cause ?: IOException("RPC socket is closed"))
            notifyClosed(cause)
            return
        }
        socket = null
        failAllPending(cause ?: IOException("RPC socket is closed"))
        if (!handshake.isCompleted) {
            handshake.completeExceptionally(cause ?: IOException("RPC socket closed"))
        }
        notifyClosed(cause)
    }

    private fun failAllPending(cause: Throwable) {
        val snapshot = pending.entries.toList()
        pending.clear()
        for ((_, deferred) in snapshot) {
            deferred.completeExceptionally(cause)
        }
    }

    private fun notifyClosed(cause: Throwable?) {
        if (closeNotified) return
        closeNotified = true
        onClosed(cause)
    }
}

/** `session.open` 明确返回未认证：凭据无效，不应原样重试。 */
class RpcUnauthorizedException(val rpcError: RpcCallException) :
    RpcConnectionException("RPC session is not authenticated")

private fun JsonElement?.isInvalidatedReason(): Boolean =
    (this as? JsonPrimitive)?.contentOrNull == "revoked"
