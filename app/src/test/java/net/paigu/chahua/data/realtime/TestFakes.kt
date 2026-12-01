package net.paigu.chahua.data.realtime

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * 单测共用的假实现（不是生产代码）：
 * - [FakeRpcCaller] 记录 `messageSync.*` / `conversations.*` 控制调用，便于断言方法名与参数；
 * - [FakeCursorStore] 在内存里保存每账号的游标快照，并记录 load/save/clear 调用。
 */

/** 一次被记录的 RPC 调用。 */
data class RecordedRpcCall(
    val method: String,
    val params: JsonElement?,
)

/**
 * 可配置的 [RpcCaller]。
 *
 * 默认对任何调用都立即返回空对象 `{}`（与后端控制调用返回 `{}` 的形状一致）。
 * [error] 非空时所有调用抛该异常；[suspendHook] 可在返回前挂起，用于模拟慢调用。
 */
class FakeRpcCaller : RpcCaller {

    val calls: MutableList<RecordedRpcCall> = mutableListOf()

    var response: JsonElement? = JsonObject(emptyMap())

    var error: Exception? = null

    var suspendHook: (suspend () -> Unit)? = null

    override suspend fun call(method: String, params: JsonElement?): JsonElement? {
        calls += RecordedRpcCall(method, params)
        suspendHook?.invoke()
        error?.let { throw it }
        return response
    }

    fun callsOf(method: String): List<RecordedRpcCall> = calls.filter { it.method == method }

    fun lastCall(method: String): RecordedRpcCall = calls.last { it.method == method }
}

/** 内存版 [SyncCursorStore]：按 uid 隔离，记录最近一次 save 的快照。 */
class FakeCursorStore(
    initial: Map<Int, Map<String, String>> = emptyMap(),
) : SyncCursorStore {

    private val data: MutableMap<Int, Map<String, String>> = mutableMapOf()

    init {
        initial.forEach { (uid, cursors) -> data[uid] = LinkedHashMap(cursors) }
    }

    val loadedUids: MutableList<Int> = mutableListOf()
    val savedSnapshots: MutableMap<Int, Map<String, String>> = mutableMapOf()
    val clearedUids: MutableList<Int> = mutableListOf()

    override suspend fun load(uid: Int): Map<String, String> {
        loadedUids += uid
        return data[uid]?.let { LinkedHashMap(it) }.orEmpty()
    }

    override suspend fun save(uid: Int, cursors: Map<String, String>) {
        val snapshot = LinkedHashMap(cursors)
        savedSnapshots[uid] = snapshot
        data[uid] = snapshot
    }

    override suspend fun clear(uid: Int) {
        clearedUids += uid
        data.remove(uid)
    }
}
