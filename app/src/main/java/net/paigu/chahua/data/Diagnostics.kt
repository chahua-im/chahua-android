package net.paigu.chahua.data

import android.os.Build
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import net.paigu.chahua.BuildConfig
import net.paigu.chahua.core.AppGraph

/**
 * 脱敏诊断信息。
 *
 * 只包含定位问题必需的事实（版本、设备、服务器、登录主体、连接与推送状态），
 * **不包含** JWT、FCM 令牌、消息内容与好友关系；服务器地址只保留 host 级信息，
 * 避免把带鉴权参数的地址贴到 issue 里。
 */
data class DiagnosticsSnapshot(
    val appVersion: String,
    val versionCode: Long,
    val device: String,
    val androidVersion: String,
    val serverHost: String,
    val uid: Int?,
    val authMode: String,
    val connectionState: String,
    val latencyMs: Long?,
    val logLevel: String,
    val pushMethod: String,
    val fcmConfigured: Boolean?,
    val fcmTokenState: String?,
    val backendSubscribed: Boolean?,
    val lastError: String?,
    val timestampMillis: Long = System.currentTimeMillis(),
)

object Diagnostics {

    private val formatter: DateTimeFormatter = DateTimeFormatter
        .ofPattern("yyyy-MM-dd HH:mm:ss")
        .withZone(ZoneId.systemDefault())

    /** 纯格式化：单测直接吃这个函数，不依赖 Android 运行时。 */
    fun format(snapshot: DiagnosticsSnapshot): String = buildString {
        appendLine("Chahua Android diagnostics")
        appendLine("time: ${formatter.format(Instant.ofEpochMilli(snapshot.timestampMillis))}")
        appendLine("app: ${snapshot.appVersion} (${snapshot.versionCode})")
        appendLine("device: ${snapshot.device}")
        appendLine("android: ${snapshot.androidVersion}")
        appendLine("server: ${snapshot.serverHost}")
        appendLine("uid: ${snapshot.uid ?: "-"}")
        appendLine("auth: ${snapshot.authMode}")
        appendLine("connection: ${snapshot.connectionState}")
        appendLine("latency: ${snapshot.latencyMs?.let { "${it}ms" } ?: "-"}")
        appendLine("log level: ${snapshot.logLevel}")
        appendLine("push method: ${snapshot.pushMethod}")
        appendLine("fcm configured: ${snapshot.fcmConfigured?.toString() ?: "-"}")
        appendLine("fcm token: ${snapshot.fcmTokenState ?: "-"}")
        appendLine("push subscribed: ${snapshot.backendSubscribed?.toString() ?: "-"}")
        append("last error: ${snapshot.lastError?.lineSequence()?.firstOrNull() ?: "-"}")
    }

    /** 采集当前进程状态。调用方保证已登录（未登录时 uid 为 null）。 */
    fun collect(): DiagnosticsSnapshot {
        val session = AppGraph.session.snapshot()
        val settings = AppGraph.settings.snapshot()
        val push = AppGraph.pushRegistration.diagnostics.value
        return DiagnosticsSnapshot(
            appVersion = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE.toLong(),
            device = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            serverHost = hostOf(session.serverUrl),
            uid = session.me?.uid,
            authMode = if (session.isJwt) "JWT" else "UID",
            connectionState = AppGraph.store.connectionState.value.name,
            latencyMs = AppGraph.engine.latencyMs.value,
            logLevel = settings.logLevel,
            pushMethod = settings.pushMethod,
            fcmConfigured = push.fcmConfigured,
            fcmTokenState = push.tokenState.name,
            backendSubscribed = push.backendSubscribed,
            lastError = AppGraph.store.lastError.value ?: push.lastError,
        )
    }

    /**
     * 从服务器地址里只取 host[:port]。
     *
     * 用户可能在地址里带查询串或路径，这里统一截断，避免把路径里的信息带出去。
     */
    fun hostOf(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return "-"
        val withoutScheme = trimmed
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("wss://")
            .removePrefix("ws://")
        return withoutScheme.substringBefore('/').substringBefore('?').ifBlank { "-" }
    }
}
