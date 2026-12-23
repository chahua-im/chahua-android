package net.paigu.chahua.data.realtime

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import net.paigu.chahua.data.ApiJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JSON-RPC 2.0 信封编解码测试。
 *
 * 真值参考后端 `src/rpc/protocol.rs`：请求 id 为字符串；通知不能带 id/result/error；
 * 响应必须恰好带 result 或 error 之一；不符合信封的帧必须被判定为 Invalid
 * （调用方据此关闭连接）。
 */
class RpcProtocolTest {

    private val json = ApiJson.instance

    private fun parseObject(text: String): JsonObject = json.parseToJsonElement(text).jsonObject

    // ---- request ----

    @Test
    fun requestBuildsEnvelopeWithParams() {
        val params = buildJsonObject { put("state", "active") }
        val frame = parseObject(RpcProtocol.request("req-1", "session.setAppState", params))

        assertEquals("2.0", frame.getValue("jsonrpc").jsonPrimitive.content)
        assertEquals("req-1", frame.getValue("id").jsonPrimitive.content)
        assertTrue(frame.getValue("id").jsonPrimitive.isString)
        assertEquals("session.setAppState", frame.getValue("method").jsonPrimitive.content)
        assertEquals(params, frame.getValue("params"))
        assertEquals(listOf("jsonrpc", "id", "method", "params"), frame.keys.toList())
    }

    @Test
    fun requestOmitsMissingParams() {
        val frame = parseObject(RpcProtocol.request("req-2", "session.ping"))

        assertEquals(listOf("jsonrpc", "id", "method"), frame.keys.toList())
        assertEquals("2.0", frame.getValue("jsonrpc").jsonPrimitive.content)
        assertEquals("req-2", frame.getValue("id").jsonPrimitive.content)
        assertTrue(frame.getValue("id").jsonPrimitive.isString)

        // 显式 JsonNull 参数也不会写出 params 字段。
        val explicitNull = parseObject(RpcProtocol.request("req-3", "session.ping", JsonNull))
        assertEquals(listOf("jsonrpc", "id", "method"), explicitNull.keys.toList())
    }

    // ---- 成功响应 ----

    @Test
    fun parseSuccessfulResponse() {
        val frame = RpcProtocol.parse(
            """{"jsonrpc":"2.0","id":"c1","result":{"protocolVersion":1,"ok":true}}""",
        )

        assertTrue(frame is RpcIncomingFrame.Response)
        val response = frame as RpcIncomingFrame.Response
        assertEquals("c1", response.id)
        assertNull(response.error)
        val result = response.result!!.jsonObject
        assertEquals(1, result.getValue("protocolVersion").jsonPrimitive.content.toInt())
        assertEquals("true", result.getValue("ok").jsonPrimitive.content)
    }

    @Test
    fun parseExplicitNullResultIsSuccessfulResponse() {
        val frame = RpcProtocol.parse("""{"jsonrpc":"2.0","id":"c2","result":null}""")

        assertTrue(frame is RpcIncomingFrame.Response)
        val response = frame as RpcIncomingFrame.Response
        assertEquals("c2", response.id)
        assertNull(response.error)
        assertEquals(JsonNull, response.result)
    }

    // ---- 错误响应 ----

    @Test
    fun parseErrorResponse() {
        val frame = RpcProtocol.parse(
            """{"jsonrpc":"2.0","id":"c3","error":{"code":1001,"message":"unauthenticated","data":{"reason":"revoked"}}}""",
        )

        assertTrue(frame is RpcIncomingFrame.Response)
        val response = frame as RpcIncomingFrame.Response
        assertEquals("c3", response.id)
        assertNull(response.result)
        val error = response.error!!
        assertEquals(1001, error.code)
        assertEquals("unauthenticated", error.message)
        assertEquals(
            "revoked",
            error.data!!.jsonObject.getValue("reason").jsonPrimitive.content,
        )
    }

    @Test
    fun parseErrorResponseWithoutData() {
        val frame = RpcProtocol.parse(
            """{"jsonrpc":"2.0","id":"c4","error":{"code":-32602,"message":"invalid params"}}""",
        )

        val error = (frame as RpcIncomingFrame.Response).error!!
        assertEquals(-32602, error.code)
        assertEquals("invalid params", error.message)
        assertNull(error.data)
    }

    // ---- 通知 ----

    @Test
    fun parseNotificationWithParams() {
        val frame = RpcProtocol.parse(
            """{"jsonrpc":"2.0","method":"events.presenceUpdate","params":{"activeConnections":3}}""",
        )

        assertTrue(frame is RpcIncomingFrame.Notification)
        val notification = frame as RpcIncomingFrame.Notification
        assertEquals("events.presenceUpdate", notification.method)
        assertEquals(
            3,
            notification.params!!.jsonObject.getValue("activeConnections").jsonPrimitive.content.toInt(),
        )
    }

    @Test
    fun parseNotificationWithoutParams() {
        val frame = RpcProtocol.parse("""{"jsonrpc":"2.0","method":"session.invalidated"}""")

        assertTrue(frame is RpcIncomingFrame.Notification)
        val notification = frame as RpcIncomingFrame.Notification
        assertEquals("session.invalidated", notification.method)
        assertNull(notification.params)
    }

    // ---- id 归一化 ----

    @Test
    fun parseNumericIdIsNormalizedToString() {
        val frame = RpcProtocol.parse("""{"jsonrpc":"2.0","id":42,"result":{}}""")

        assertTrue(frame is RpcIncomingFrame.Response)
        assertEquals("42", (frame as RpcIncomingFrame.Response).id)
    }

    // ---- 非法信封 ----

    @Test
    fun parseRejectsInvalidJson() {
        assertInvalid("not-json")
        assertInvalid("")
        assertInvalid("""{"jsonrpc":"2.0","id":"1","result":{""")
    }

    @Test
    fun parseRejectsNonObjectFrames() {
        assertInvalid("[]")
        assertInvalid("\"hello\"")
        assertInvalid("null")
    }

    @Test
    fun parseRejectsWrongJsonRpcVersion() {
        assertInvalid("""{"id":"1","result":{}}""")
        assertInvalid("""{"jsonrpc":"1.0","id":"1","result":{}}""")
        assertInvalid("""{"jsonrpc":"2.0.0","id":"1","result":{}}""")
    }

    @Test
    fun parseRejectsNotificationWithResponseFields() {
        assertInvalid("""{"jsonrpc":"2.0","method":"events.message","id":"1"}""")
        assertInvalid("""{"jsonrpc":"2.0","method":"events.message","result":{}}""")
        assertInvalid("""{"jsonrpc":"2.0","method":"events.message","error":{"code":1,"message":"x"}}""")
    }

    @Test
    fun parseRejectsNotificationWithoutUsableMethod() {
        assertInvalid("""{"jsonrpc":"2.0","method":null}""")
        assertInvalid("""{"jsonrpc":"2.0","method":{"name":"events.message"}}""")
    }

    @Test
    fun parseRejectsResponseWithoutId() {
        assertInvalid("""{"jsonrpc":"2.0","result":{}}""")
        assertInvalid("""{"jsonrpc":"2.0","error":{"code":1,"message":"x"}}""")
    }

    @Test
    fun parseRejectsResponseWithUnusableId() {
        assertInvalid("""{"jsonrpc":"2.0","id":null,"result":{}}""")
        assertInvalid("""{"jsonrpc":"2.0","id":[],"result":{}}""")
        assertInvalid("""{"jsonrpc":"2.0","id":{},"result":{}}""")
    }

    @Test
    fun parseRejectsResponseWithBothResultAndErrorOrNeither() {
        assertInvalid(
            """{"jsonrpc":"2.0","id":"1","result":{},"error":{"code":1,"message":"x"}}""",
        )
        assertInvalid("""{"jsonrpc":"2.0","id":"1"}""")
    }

    @Test
    fun parseRejectsResponseWithParams() {
        // 响应帧不允许携带 params（通知以外的字段组合都是协议错误）。
        assertInvalid("""{"jsonrpc":"2.0","id":"1","result":{},"params":{}}""")
    }

    @Test
    fun parseRejectsMalformedErrorObject() {
        assertInvalid("""{"jsonrpc":"2.0","id":"1","error":{}}""")
        assertInvalid("""{"jsonrpc":"2.0","id":"1","error":{"code":1}}""")
        assertInvalid("""{"jsonrpc":"2.0","id":"1","error":{"message":"x"}}""")
        assertInvalid("""{"jsonrpc":"2.0","id":"1","error":{"code":"abc","message":"x"}}""")
        assertInvalid("""{"jsonrpc":"2.0","id":"1","error":"boom"}""")
    }

    private fun assertInvalid(text: String) {
        val frame = RpcProtocol.parse(text)
        assertTrue("expected Invalid for <$text> but was $frame", frame is RpcIncomingFrame.Invalid)
    }
}
