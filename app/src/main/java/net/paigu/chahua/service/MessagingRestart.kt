package net.paigu.chahua.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.data.AppLog

/**
 * 后台消息 Service 的保活重启。
 *
 * 国产 ROM 在「最近任务」里划掉卡片时会连进程一起清理，`START_STICKY` 不保证真的
 * 被重新拉起，WebSocket 断开后本地推送就静默失效了。这里做两件系统允许的事：
 *
 * 1. 划卡瞬间（[ChatMessagingService.onTaskRemoved]）再请求一次启动；
 * 2. 用一个精确闹钟在几秒后兜底重试一次，覆盖进程被杀后启动请求丢失的情况；
 * 3. 开机 / 应用升级后（[BootReceiver]）重新拉起。
 *
 * 系统仍然可能拒绝后台启动前台服务（Android 12+ 的后台限制），所有调用都做了
 * 兜底，失败只记日志；真正稳定还需要用户在系统设置里允许自启动 / 关闭省电限制。
 */
object MessagingRestart {

    private const val TAG = "MessagingRestart"
    private const val REQUEST_CODE = 4102
    private const val RETRY_DELAY_MS = 3_000L

    /** 预约一次兜底重启（重复调用会覆盖上一次）。 */
    fun schedule(context: Context) {
        val appContext = context.applicationContext
        val alarm = appContext.getSystemService(AlarmManager::class.java) ?: return
        val pendingIntent = PendingIntent.getBroadcast(
            appContext,
            REQUEST_CODE,
            Intent(appContext, MessagingRestartReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val triggerAt = SystemClock.elapsedRealtime() + RETRY_DELAY_MS
        runCatching {
            // Android 12+ 没拿到精确闹钟权限时退化成非精确闹钟，晚一点总比没有好。
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarm.canScheduleExactAlarms()) {
                alarm.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pendingIntent)
            } else {
                alarm.setExactAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAt,
                    pendingIntent,
                )
            }
        }.onFailure { AppLog.w(TAG, "schedule failed: ${it.javaClass.simpleName}: ${it.message}") }
    }

    /** 有登录态且未关闭后台推送时，重新请求启动 Service。 */
    fun restart(context: Context) {
        val appContext = context.applicationContext
        if (!AppGraph.session.snapshot().hasSession) return
        runCatching {
            ContextCompat.startForegroundService(
                appContext,
                Intent(appContext, ChatMessagingService::class.java),
            )
        }.onFailure {
            AppLog.w(TAG, "restart rejected: ${it.javaClass.simpleName}: ${it.message}")
        }
    }
}

/** 兜底闹钟到期后重新拉起后台消息 Service。 */
class MessagingRestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        MessagingRestart.restart(context)
    }
}

/** 开机 / 应用升级后重新拉起后台消息 Service（需要 RECEIVE_BOOT_COMPLETED）。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON",
            -> MessagingRestart.restart(context)
        }
    }
}
