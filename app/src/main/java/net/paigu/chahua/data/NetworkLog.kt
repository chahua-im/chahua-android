package net.paigu.chahua.data

import java.util.ArrayDeque
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Interceptor
import okhttp3.Response

/**
 * 一条 API 请求记录（只在内存里，重启即清空）。
 *
 * 不含请求体与响应体正文；只有失败响应保留最多 1KB 的片段用于排查。
 */
data class NetworkLogEntry(
    val timeMillis: Long,
    val method: String,
    val url: String,
    val status: Int?,
    val durationMs: Long,
    val requestBytes: Long?,
    val responseBytes: Long?,
    /** 网络异常或非 2xx 的说明；成功为 null。 */
    val error: String? = null,
    /** 失败响应体片段（已脱敏链接里的敏感参数）。 */
    val bodySnippet: String? = null,
    /**
     * 由 [NetworkLogStore] 分配的单调递增序号。
     *
     * 并发请求常在同一毫秒内完成，[timeMillis] 不足以唯一标识一条记录；
     * 日志列表以它作为 LazyColumn 的稳定 key。
     */
    val seq: Long = 0L,
)

/**
 * 网络日志环形缓冲：只记录经过 [NetworkLoggingInterceptor] 的 API 请求。
 *
 * 图片/视频等 Coil 请求不经过这里，避免把媒体流刷满缓冲。
 */
object NetworkLogStore {

    const val MAX_ENTRIES = 500

    private val buffer = ArrayDeque<NetworkLogEntry>(MAX_ENTRIES)
    private val lock = Any()
    private val _entries = MutableStateFlow<List<NetworkLogEntry>>(emptyList())

    /** 进程内单调递增，清空缓冲后继续累加，保证 key 不会被复用。 */
    private var nextSeq = 0L

    /** 最近的请求记录（旧 → 新）。 */
    val entries: StateFlow<List<NetworkLogEntry>> = _entries.asStateFlow()

    fun record(entry: NetworkLogEntry) {
        synchronized(lock) {
            while (buffer.size >= MAX_ENTRIES) buffer.removeFirst()
            buffer.addLast(entry.copy(seq = nextSeq++))
            _entries.value = buffer.toList()
        }
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _entries.value = emptyList()
        }
    }
}

/** 记录 API 请求：方法、脱敏 URL、状态码、耗时与大小。 */
class NetworkLoggingInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val startedAt = System.nanoTime()
        return try {
            val response = chain.proceed(request)
            val duration = (System.nanoTime() - startedAt) / 1_000_000
            val failed = response.code != 101 && !response.isSuccessful
            NetworkLogStore.record(
                NetworkLogEntry(
                    timeMillis = System.currentTimeMillis(),
                    method = request.method,
                    url = redactUrl(request.url.toString()),
                    status = response.code,
                    durationMs = duration,
                    requestBytes = request.body?.contentLength()?.takeIf { it >= 0 },
                    responseBytes = response.body?.contentLength()?.takeIf { it >= 0 },
                    error = if (failed) "HTTP ${response.code} ${response.message}".trim() else null,
                    bodySnippet = if (failed) {
                        runCatching { response.peekBody(MAX_SNIPPET).string().trim() }
                            .getOrNull()
                            ?.takeIf { it.isNotEmpty() }
                    } else {
                        null
                    },
                ),
            )
            response
        } catch (e: Exception) {
            val duration = (System.nanoTime() - startedAt) / 1_000_000
            NetworkLogStore.record(
                NetworkLogEntry(
                    timeMillis = System.currentTimeMillis(),
                    method = request.method,
                    url = redactUrl(request.url.toString()),
                    status = null,
                    durationMs = duration,
                    requestBytes = request.body?.contentLength()?.takeIf { it >= 0 },
                    responseBytes = null,
                    error = "${e.javaClass.simpleName}: ${e.message.orEmpty()}",
                ),
            )
            throw e
        }
    }

    private companion object {
        const val MAX_SNIPPET = 1024L
    }
}

/** 查询串里需要脱敏的键（大小写不敏感）。 */
private val SENSITIVE_QUERY_KEYS = setOf(
    "token",
    "ticket",
    "jwt",
    "authorization",
    "auth",
    "authkey",
    "password",
    "secret",
    "code",
)

/**
 * 把 URL 查询串里的敏感值替换成 `***`。
 *
 * 纯字符串处理（不依赖 OkHttp），便于单测；路径与其余参数原样保留。
 */
fun redactUrl(url: String): String {
    val queryIndex = url.indexOf('?')
    if (queryIndex < 0) return url
    val base = url.substring(0, queryIndex)
    val query = url.substring(queryIndex + 1)
    val redacted = query.split('&').joinToString("&") { part ->
        val eq = part.indexOf('=')
        if (eq <= 0) {
            part
        } else {
            val key = part.substring(0, eq)
            if (key.lowercase() in SENSITIVE_QUERY_KEYS) {
                "$key=***"
            } else {
                part
            }
        }
    }
    return "$base?$redacted"
}
