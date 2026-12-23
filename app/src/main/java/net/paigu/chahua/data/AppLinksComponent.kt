package net.paigu.chahua.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import net.paigu.chahua.BuildConfig

/**
 * 站内链接（App Links）的总开关。
 *
 * 清单里带 `autoVerify` 的过滤器挂在 `activity-alias`（`.ui.splash.DeepLinkEntry`，
 * 目标仍是 `SplashActivity`）上：Android 只能按组件禁用 intent-filter，
 * 把过滤器留在 SplashActivity 里就只能连启动器一起关掉，所以拆出这个别名组件。
 *
 * 关掉之后系统解析不到本 App，浏览器点 `chahua.app` 链接会直接打开网页，
 * 不会再弹「用应用打开」；启动器入口和手动打开 App 不受影响。
 */
object AppLinksComponent {

    private const val ALIAS_CLASS = "net.paigu.chahua.ui.splash.DeepLinkEntry"

    fun component(): ComponentName = ComponentName(BuildConfig.APPLICATION_ID, ALIAS_CLASS)

    fun isEnabled(context: Context): Boolean =
        context.packageManager.getComponentEnabledSetting(component()) !=
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED

    /** 写入组件状态；失败（例如被加固/受管设备限制）只记日志，不打断设置页。 */
    fun applyState(context: Context, enabled: Boolean) {
        val state = if (enabled) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        runCatching {
            context.packageManager.setComponentEnabledSetting(
                component(),
                state,
                PackageManager.DONT_KILL_APP,
            )
        }.onFailure {
            AppLog.w("AppLinks", "toggle failed: ${it.javaClass.simpleName}: ${it.message.orEmpty()}")
        }
    }
}
