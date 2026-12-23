package net.paigu.chahua.data.realtime

import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import net.paigu.chahua.data.ApiJson
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 单测里所有等待的上限；真实时间超时只用于防挂起，正常路径不会触发。 */
private const val RPC_TEST_TIMEOUT_MS = 10_000L

/**
 * [RpcConnection] 的线上行为测试：用 [MockWebServer] 的 WebSocket upgrade 模拟服务端。
 *
 * 服务端不发真实业务响应，而是由测试按帧逐一断言请求并回包，因此不依赖真实网络时序；
 * 所有等待都用 `withTimeout` + `Channel`/`CompletableDeferred` 包裹，避免挂起。
 */
class RpcConnectionTest {

    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient
    private lateinit var frames: Channel<JsonObject>
    private lateinit var serverSocket: CompletableDeferred<WebSocket>

    @Before
    fun setUp() {
        frames = Channel(Channel.UNLIMITED)
        serverSocket = CompletableDeferred()
        server = MockWebServer()
        server.enqueue(
            MockResponse().withWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        serverSocket.complete(webSocket)
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        val element = runCatching {
                            ApiJson.instance.parseToJsonElement(text)
                        }.getOrNull() ?: return
                        val obj = element as? JsonObject ?: return
                        frames.trySend(obj)
                    }

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(code, reason)
                    }
                },
            ),
        )
        server.start()
        client = OkHttpClient()
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
        client.connectionPool.evictAll()
        frames.close()
    }

    // ---- 握手 ----

    @Test
    fun openSendsSessionOpenAndReturnsSyncEnabledSession() = runBlocking {
        withTimeout(RPC_TEST_TIMEOUT_MS) {
            val recorder = Recorder()
            val connection = newConnection(recorder)
            try {
                val openFuture = async { connection.open(ticket = "ticket-1", appVersion = "1.5.1") }
                val handshake = nextFrame()
                assertEquals("handshake", handshake.string("id"))
                assertEquals("session.open", handshake.string("method"))
                val params = handshake.obj("params")
                assertEquals(RpcProtocol.VERSION, params.int("protocolVersion"))
                assertEquals("ticket-1", params.string("token"))
                assertEquals("1.5.1", params.string("appVersion"))
                assertEquals(1, params.int("messageSync"))

                send(handshakeSuccess(handshake.string("id")))
                val session = openFuture.await()

                assertTrue(session.syncEnabled)
                assertTrue(session.authenticated)
                assertEquals(1, session.protocolVersion)
                assertEquals(7, session.uid)
                assertEquals("c", session.clientId)
                assertTrue(connection.isOpen)
                assertEquals(session, connection.session)
            } finally {
                connection.close()
            }
        }
    }

    @Test
    fun openThrowsUnauthorizedWhenServerRejectsCredentials() = runBlocking {
        withTimeout(RPC_TEST_TIMEOUT_MS) {
            val recorder = Recorder()
            val connection = newConnection(recorder)
            try {
                val outcome = async { runCatching { connection.open("bad-ticket", "1.5.1") } }
                val handshake = nextFrame()
                send(rpcError(handshake.string("id"), RpcProtocol.CODE_UNAUTHORIZED, "unauthenticated"))

                val failure = outcome.await().exceptionOrNull()
                assertTrue(
                    "expected RpcUnauthorizedException but was $failure",
                    failure is RpcUnauthorizedException,
                )
                assertEquals(1, recorder.closedCount.get())
                assertNull(connection.session)
                assertFalse(connection.isOpen)
            } finally {
                connection.close()
            }
        }
    }

    @Test
    fun openThrowsConnectionExceptionWhenServerReturnsAnonymousSession() = runBlocking {
        withTimeout(RPC_TEST_TIMEOUT_MS) {
            val recorder = Recorder()
            val connection = newConnection(recorder)
            try {
                val outcome = async { runCatching { connection.open("ticket", "1.5.1") } }
                val handshake = nextFrame()
                send(
                    rpcResult(
                        handshake.string("id"),
                        """{"protocolVersion":1,"authenticated":false}""",
                    ),
                )

                val failure = outcome.await().exceptionOrNull()
                assertTrue(
                    "expected RpcConnectionException but was $failure",
                    failure is RpcConnectionException,
                )
                assertNull(connection.session)
            } finally {
                connection.close()
            }
        }
    }

    @Test
    fun openThrowsWhenServerNegotiatesUnsupportedProtocolVersion() = runBlocking {
        withTimeout(RPC_TEST_TIMEOUT_MS) {
            val recorder = Recorder()
            val connection = newConnection(recorder)
            try {
                val outcome = async { runCatching { connection.open("ticket", "1.5.1") } }
                val handshake = nextFrame()
                send(
                    rpcResult(
                        handshake.string("id"),
                        """{"protocolVersion":99,"authenticated":true,"uid":7,"messageSync":1}""",
                    ),
                )

                val failure = outcome.await().exceptionOrNull()
                assertTrue(
                    "expected RpcConnectionException but was $failure",
                    failure is RpcConnectionException,
                )
                assertEquals("unsupported RPC protocol version", failure!!.message)
                assertNull(connection.session)
            } finally {
                connection.close()
            }
        }
    }

    // ---- 调用 / 响应关联 ----

    @Test
    fun callSendsRequestAndReturnsMatchingResult() = runBlocking {
        withTimeout(RPC_TEST_TIMEOUT_MS) {
            val recorder = Recorder()
            val connection = newConnection(recorder)
            try {
                performOpen(connection)
                val callFuture = async {
                    connection.call("session.ping", buildJsonObject { put("state", "active") })
                }
                val request = nextFrame()
                assertEquals("session.ping", request.string("method"))
                assertTrue(request.string("id").startsWith("c"))
                assertEquals("active", request.obj("params").string("state"))

                send(rpcResult(request.string("id"), """{"pong":true}"""))
                val result = callFuture.await()

                assertEquals(buildJsonObject { put("pong", true) }, result)
            } finally {
                connection.close()
            }
        }
    }

    @Test
    fun callThrowsRpcCallExceptionWithServerCodeAndMessage() = runBlocking {
        withTimeout(RPC_TEST_TIMEOUT_MS) {
            val recorder = Recorder()
            val connection = newConnection(recorder)
            try {
                performOpen(connection)
                val callFuture = async { runCatching { connection.call("session.setAppState") } }
                val request = nextFrame()
                send(
                    rpcError(
                        request.string("id"),
                        RpcProtocol.CODE_UNAVAILABLE,
                        "service unavailable",
                    ),
                )

                val failure = callFuture.await().exceptionOrNull()
                assertTrue("expected RpcCallException but was $failure", failure is RpcCallException)
                val rpc = failure as RpcCallException
                assertEquals(RpcProtocol.CODE_UNAVAILABLE, rpc.code)
                assertEquals("service unavailable", rpc.message)
            } finally {
                connection.close()
            }
        }
    }

    @Test
    fun concurrentCallsAreMatchedByRequestId() = runBlocking {
        withTimeout(RPC_TEST_TIMEOUT_MS) {
            val recorder = Recorder()
            val connection = newConnection(recorder)
            try {
                performOpen(connection)
                val first = async { connection.call("first.method") }
                val second = async { connection.call("second.method") }

                // 服务端乱序回包：先回第二个请求。
                val byMethod = listOf(nextFrame(), nextFrame()).associateBy { it.string("method") }
                val firstId = byMethod.getValue("first.method").string("id")
                val secondId = byMethod.getValue("second.method").string("id")
                assertNotEquals(firstId, secondId)

                send(rpcResult(secondId, """{"which":"second"}"""))
                send(rpcResult(firstId, """{"which":"first"}"""))

                val firstResult = first.await()!!.jsonObject.string("which")
                val secondResult = second.await()!!.jsonObject.string("which")
                assertEquals("first", firstResult)
                assertEquals("second", secondResult)
            } finally {
                connection.close()
            }
        }
    }

    // ---- 通知分发 ----

    @Test
    fun notificationIsDispatchedToCallback() = runBlocking {
        withTimeout(RPC_TEST_TIMEOUT_MS) {
            val recorder = Recorder()
            val connection = newConnection(recorder)
            try {
                performOpen(connection)
                send(
                    """{"jsonrpc":"2.0","method":"events.presenceUpdate","params":{"activeConnections":3}}""",
                )

                val notification = recorder.nextNotification()
                assertEquals("events.presenceUpdate", notification.method)
                assertEquals(3, notification.params!!.jsonObject.getValue("activeConnections").jsonPrimitive.int)
                assertTrue(connection.isOpen)
            } finally {
                connection.close()
            }
        }
    }

    @Test
    fun sessionInvalidatedNotificationLetsUpperLayerCloseAndBlocksCalls() = runBlocking {
        withTimeout(RPC_TEST_TIMEOUT_MS) {
            val recorder = Recorder()
            val connection = newConnection(recorder)
            // 与 ChatEngine 一致：上层收到 session.invalidated 后主动关闭连接。
            recorder.onNotificationHook = { notification ->
                if (notification.method == SessionNotification.INVALIDATED) connection.close()
            }
            try {
                performOpen(connection)
                send(
                    """{"jsonrpc":"2.0","method":"session.invalidated","params":{"reason":"revoked"}}""",
                )

                val notification = recorder.nextNotification()
                assertEquals(SessionNotification.INVALIDATED, notification.method)
                assertEquals("revoked", notification.params!!.jsonObject.string("reason"))
                // hook 在通知入队前执行，因此这里 closedCount 已经稳定。
                assertEquals(1, recorder.closedCount.get())
                assertFalse(connection.isOpen)

                val failure = runCatching { connection.call("session.ping") }.exceptionOrNull()
                assertTrue(
                    "expected RpcConnectionException but was $failure",
                    failure is RpcConnectionException,
                )
            } finally {
                connection.close()
            }
        }
    }

    @Test
    fun sessionInvalidatedNotificationIsForwardedWithoutSelfClosing() = runBlocking {
        withTimeout(RPC_TEST_TIMEOUT_MS) {
            val recorder = Recorder()
            val connection = newConnection(recorder)
            try {
                performOpen(connection)
                send(
                    """{"jsonrpc":"2.0","method":"session.invalidated","params":{"reason":"revoked"}}""",
                )

                val notification = recorder.nextNotification()
                assertEquals(SessionNotification.INVALIDATED, notification.method)
                assertEquals("revoked", notification.params!!.jsonObject.string("reason"))
                // 审计修复后：RpcConnection 只保证通知 FIFO 送达，不自行标记 closed；
                // 关闭由上层（ChatEngine.handleInvalidated）决定。
                assertTrue(connection.isOpen)
                assertEquals(0, recorder.closedCount.get())

                connection.close()
                assertEquals(1, recorder.closedCount.get())
            } finally {
                connection.close()
            }
        }
    }

    // ---- 协议错误 ----

    @Test
    fun nonJsonFrameTriggersProtocolErrorAndClosesConnection() = runBlocking {
        withTimeout(RPC_TEST_TIMEOUT_MS) {
            val recorder = Recorder()
            val connection = newConnection(recorder)
            try {
                performOpen(connection)
                send("this is definitely not json")

                assertEquals("invalid JSON-RPC frame", recorder.nextProtocolError())
                val cause = recorder.nextClosedCause()
                assertTrue("expected IOException but was $cause", cause is IOException)
                assertFalse(connection.isOpen)
            } finally {
                connection.close()
            }
        }
    }

    @Test
    fun nonRpcJsonFrameTriggersProtocolErrorAndClosesConnection() = runBlocking {
        withTimeout(RPC_TEST_TIMEOUT_MS) {
            val recorder = Recorder()
            val connection = newConnection(recorder)
            try {
                performOpen(connection)
                send("""{"hello":"world"}""")

                assertEquals("invalid JSON-RPC frame", recorder.nextProtocolError())
                val cause = recorder.nextClosedCause()
                assertTrue("expected IOException but was $cause", cause is IOException)
                assertFalse(connection.isOpen)
            } finally {
                connection.close()
            }
        }
    }

    // ---- 主动关闭 ----

    @Test
    fun closeNotifiesOnceAndFailsPendingCalls() = runBlocking {
        withTimeout(RPC_TEST_TIMEOUT_MS) {
            val recorder = Recorder()
            val connection = newConnection(recorder)
            try {
                performOpen(connection)
                val pending = async { runCatching { connection.call("slow.method") } }
                // 确保请求已经发出并登记为 pending。
                nextFrame()

                connection.close()
                val failure = pending.await().exceptionOrNull()
                assertTrue("expected IOException but was $failure", failure is IOException)
                assertEquals(1, recorder.closedCount.get())

                // 重复 close 不应重复回调 onClosed。
                connection.close()
                assertEquals(1, recorder.closedCount.get())

                val afterClose = runCatching { connection.call("after.close") }.exceptionOrNull()
                assertTrue(
                    "expected RpcConnectionException but was $afterClose",
                    afterClose is RpcConnectionException,
                )
            } finally {
                connection.close()
            }
        }
    }

    // ---- 辅助 ----

    private fun newConnection(recorder: Recorder): RpcConnection = RpcConnection(
        okHttpClient = client,
        url = server.url("/rpc").toString(),
        onNotification = recorder::onNotification,
        onClosed = recorder::onClosed,
        onProtocolError = recorder::onProtocolError,
    )

    /** 完成 session.open 握手（服务端回显认证成功），返回 open() 的结果。 */
    private suspend fun CoroutineScope.performOpen(connection: RpcConnection): SessionOpenResult {
        val openFuture = async { connection.open(ticket = "ticket-open", appVersion = "1.5.1") }
        val handshake = nextFrame()
        send(handshakeSuccess(handshake.string("id")))
        return openFuture.await()
    }

    private suspend fun nextFrame(): JsonObject =
        withTimeout(RPC_TEST_TIMEOUT_MS) { frames.receive() }

    private suspend fun send(text: String) {
        val socket = withTimeout(RPC_TEST_TIMEOUT_MS) { serverSocket.await() }
        assertTrue("server socket rejected frame", socket.send(text))
    }

    private fun handshakeSuccess(id: String): String = rpcResult(
        id,
        """{"protocolVersion":1,"authenticated":true,"uid":7,"clientId":"c","messageSync":1}""",
    )

    private fun rpcResult(id: String, resultJson: String): String =
        """{"jsonrpc":"2.0","id":"$id","result":$resultJson}"""

    private fun rpcError(id: String, code: Int, message: String): String =
        """{"jsonrpc":"2.0","id":"$id","error":{"code":$code,"message":"$message"}}"""

    private fun JsonObject.string(key: String): String =
        getValue(key).jsonPrimitive.content

    private fun JsonObject.int(key: String): Int =
        getValue(key).jsonPrimitive.int

    private fun JsonObject.obj(key: String): JsonObject =
        getValue(key).jsonObject

    /** 回调记录器；Channel 用于跨线程等待，closedCount 用于断言 onClosed 恰好一次。 */
    private class Recorder {

        @Volatile
        var onNotificationHook: ((RpcIncomingFrame.Notification) -> Unit)? = null

        private val notifications = Channel<RpcIncomingFrame.Notification>(Channel.UNLIMITED)
        private val protocolErrors = Channel<String>(Channel.UNLIMITED)
        private val closedCauses = Channel<Throwable?>(Channel.UNLIMITED)

        val closedCount = AtomicInteger(0)

        fun onNotification(notification: RpcIncomingFrame.Notification) {
            onNotificationHook?.invoke(notification)
            notifications.trySend(notification)
        }

        fun onProtocolError(message: String) {
            protocolErrors.trySend(message)
        }

        fun onClosed(cause: Throwable?) {
            closedCount.incrementAndGet()
            closedCauses.trySend(cause)
        }

        suspend fun nextNotification(): RpcIncomingFrame.Notification =
            withTimeout(RPC_TEST_TIMEOUT_MS) { notifications.receive() }

        suspend fun nextProtocolError(): String =
            withTimeout(RPC_TEST_TIMEOUT_MS) { protocolErrors.receive() }

        suspend fun nextClosedCause(): Throwable? =
            withTimeout(RPC_TEST_TIMEOUT_MS) { closedCauses.receive() }
    }
}
