package net.paigu.chahua.data

import net.paigu.chahua.core.AppGraph
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * 请求出错时输出错误日志到 Logcat，方便排查服务器访问问题。
 * 覆盖两种情况：
 * - 网络异常（IO 异常，如超时、连接失败、DNS 错误）；
 * - 非 2xx 的 HTTP 错误响应（附带响应体片段）。
 */
class ErrorLoggingInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        return try {
            val response = chain.proceed(request)
            if (response.code != 101 && !response.isSuccessful) {
                val body = try {
                    response.peekBody(MAX_BODY_SNIPPET).string().trim()
                } catch (_: Exception) {
                    ""
                }
                AppLog.e(
                    TAG,
                    "HTTP ${response.code} ${request.method} ${request.url}" +
                        if (body.isBlank()) " (${response.message})" else ": $body",
                )
            }
            logDiagnosticsIfEnabled()
            response
        } catch (e: IOException) {
            AppLog.e(TAG, "网络请求失败 ${request.method} ${request.url}", e)
            logDiagnosticsIfEnabled()
            throw e
        }
    }

    /**
     * 「高级 → 出错时记录诊断信息」打开时，把一份脱敏诊断写进应用日志。
     *
     * 日志查看器会展示这条记录，用户可以直接复制；诊断不包含 URL 查询串里的凭据，
     * 服务器地址在此函数里已被截断到 host。
     */
    private fun logDiagnosticsIfEnabled() {
        runCatching {
            if (!AppGraph.settings.snapshot().showDiagnosticsOnError) return
            AppLog.e("ChahuaDiagnostics", Diagnostics.format(Diagnostics.collect()))
        }
    }

    private companion object {
        const val TAG = "ChahuaApi"
        const val MAX_BODY_SNIPPET = 1024L
    }
}
