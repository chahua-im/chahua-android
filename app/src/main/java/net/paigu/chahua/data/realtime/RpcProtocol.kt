package net.paigu.chahua.data.realtime

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/**
 * 协议管理层依赖的最小调用面；由 [RpcConnection] 实现，单测里用假实现替代 socket。
 */
interface RpcCaller {
    suspend fun call(method: String, params: JsonElement? = null): JsonElement?
}

/**
 * 单次 JSON-RPC 调用失败。
 *
 * [code] 使用服务端 `RpcErrorCode`（见后端 `src/rpc/error.rs`）：
 * 1001 = 未认证 / 会话被撤销；1503 = 服务暂时不可用；1429 = 过载；-32602 = 参数错误。
 */
class RpcCallException(
    val code: Int,
    override val message: String,
    val data: JsonElement? = null,
) : Exception("JSON-RPC $code: $message")

/** 解析后的服务端下行帧。 */
sealed interface RpcIncomingFrame {

    /** 对某个 [RpcProtocol] 请求的响应。 */
    data class Response(
        val id: String,
        /** 成功时的 `result`；服务端可显式返回 `null`（如 `messageSync.resume` 返回 `{}`）。 */
        val result: JsonElement?,
        /** 失败时的错误；与 [result] 二选一。 */
        val error: RpcCallException?,
    ) : RpcIncomingFrame

    /** 服务端事件通知，如 `events.messageSyncBatch`、`session.invalidated`。 */
    data class Notification(
        val method: String,
        val params: JsonElement?,
    ) : RpcIncomingFrame

    /** 无法解析 / 不符合 JSON-RPC 2.0 信封的帧（连接应被视为协议错误）。 */
    data object Invalid : RpcIncomingFrame
}

/**
 * JSON-RPC 2.0 帧编解码。
 *
 * 只实现本项目用到的子集：命名参数、字符串请求 id、单条响应与通知（不发批量请求）。
 * 服务端错误码与信封校验规则见后端 `src/rpc/protocol.rs`。
 */
object RpcProtocol {

    const val VERSION = 1

    /** 服务端错误码：未认证 / 会话被撤销。 */
    const val CODE_UNAUTHORIZED = 1001

    /** 服务端错误码：服务暂时不可用（可重连）。 */
    const val CODE_UNAVAILABLE = 1503

    /** 服务端错误码：过载（可重试）。 */
    const val CODE_OVERLOADED = 1429

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        explicitNulls = false
    }

    /** 构造一个带字符串 id 的请求帧。 */
    fun request(id: String, method: String, params: JsonElement? = null): String {
        val frame = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", method)
            if (params != null && params !is JsonNull) put("params", params)
        }
        return frame.toString()
    }

    /**
     * 解析服务端下行文本帧。
     *
     * 通知不能带 id/result/error；响应必须恰好带 result 或 error 之一。
     * 其余情况一律返回 [RpcIncomingFrame.Invalid]，由调用方关闭连接（与 PWA 行为一致）。
     */
    fun parse(text: String): RpcIncomingFrame {
        val value: JsonElement = try {
            json.parseToJsonElement(text)
        } catch (_: Exception) {
            return RpcIncomingFrame.Invalid
        }
        val envelope = value as? JsonObject ?: return RpcIncomingFrame.Invalid
        if (envelope["jsonrpc"]?.let { (it as? JsonPrimitive)?.contentOrNull } != "2.0") {
            return RpcIncomingFrame.Invalid
        }

        val methodElement = envelope["method"]
        if (methodElement != null) {
            val method = (methodElement as? JsonPrimitive)?.contentOrNull
                ?: return RpcIncomingFrame.Invalid
            if (envelope.containsKey("id") ||
                envelope.containsKey("result") ||
                envelope.containsKey("error")
            ) {
                return RpcIncomingFrame.Invalid
            }
            return RpcIncomingFrame.Notification(method, envelope["params"])
        }

        if (!envelope.containsKey("id")) return RpcIncomingFrame.Invalid
        val id = envelope["id"].toRequestId() ?: return RpcIncomingFrame.Invalid
        if (envelope.containsKey("params")) return RpcIncomingFrame.Invalid
        val hasResult = envelope.containsKey("result")
        val hasError = envelope.containsKey("error")
        if (hasResult == hasError) return RpcIncomingFrame.Invalid

        if (hasError) {
            val error = envelope["error"] as? JsonObject ?: return RpcIncomingFrame.Invalid
            val code = (error["code"] as? JsonPrimitive)?.intOrNull
                ?: return RpcIncomingFrame.Invalid
            val message = (error["message"] as? JsonPrimitive)?.contentOrNull
                ?: return RpcIncomingFrame.Invalid
            return RpcIncomingFrame.Response(
                id = id,
                result = null,
                error = RpcCallException(code, message, error["data"]),
            )
        }
        return RpcIncomingFrame.Response(id = id, result = envelope["result"], error = null)
    }

    /** 把响应 id（字符串或数字）规范成字符串；其他形状视为非法。 */
    private fun JsonElement?.toRequestId(): String? = when (this) {
        is JsonPrimitive -> contentOrNull
        else -> null
    }
}
