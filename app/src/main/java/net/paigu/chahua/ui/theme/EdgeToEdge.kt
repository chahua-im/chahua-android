package net.paigu.chahua.ui.theme

import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.annotation.ColorInt
import androidx.core.view.WindowCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import net.paigu.chahua.data.AppLog

/**
 * 全应用统一的 edge-to-edge 入口。
 *
 * 直接调 `enableEdgeToEdge()` 会在两类国产 ROM 上翻车：
 *
 * 1. 默认的 navigationBarStyle 是 `SystemBarStyle.auto(...)`，它在 API 29+ 会把
 *    `Window#isNavigationBarContrastEnforced` 置为 true。系统于是会在手势小白条
 *    后面铺一层对比度底衬（浅色主题接近纯白），页面内容到不了这一条，看上去就是
 *    “小白条不沉浸”。所以这里改成完全透明并显式关掉对比度底衬。
 *
 * 2. API 30 之前没有 `Window#setDecorFitsSystemWindows`，只能靠
 *    `SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN` / `SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION`。
 *    JOYUI 等 ROM 上这两个 flag 会缺席，内容被限制在系统栏之内。这里显式补上，
 *    不依赖库内部的实现细节。
 *
 * 3. MIUI / JOYUI（小米平板、黑鲨）在键盘弹出收起、分屏/magic window、任务栏、
 *    系统栏配色切换之后，会把窗口的 systemUiVisibility（API 29 及以下）或
 *    navigationBarColor / decorFits 状态重置回默认值。`enableEdgeToEdge()` 只在
 *    onCreate 里跑一次，之后没人补，于是同一台设备上“偶尔”正常、“偶尔”失效。
 *    这里在反复触发的位置（回到前台、窗口重新布局）检查并按需重放。
 *
 * 之所以可以反复重放，是因为只在状态确实被改坏时才写窗口属性：
 * 写入相同值不会触发 relayout，也就不会和系统互相打架。
 */
private const val TAG = "ChahuaEdgeToEdge"

/** API 26-28 上的虚拟导航键需要一层底色，否则浅色页面上按键会看不见。 */
@ColorInt
private const val LEGACY_LIGHT_NAVIGATION_BAR_SCRIM = 0xe6ffffff.toInt()

@ColorInt
private const val LEGACY_DARK_NAVIGATION_BAR_SCRIM = 0x801b1b1b.toInt()

/** 真正让内容铺到系统栏后面的那三个 flag（API 30 之前由系统栏透明色配合使用）。 */
private const val LEGACY_EDGE_TO_EDGE_FLAGS =
    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION

/**
 * 在 `onCreate` 里调用一次：初始化 edge-to-edge，并挂上后续的自动修复。
 *
 * 之后应用内不再需要额外调用；MediaViewerActivity 这类自己隐藏系统栏的页面
 * 也不会被这里重新显示出来，这里只负责配色、对比度与窗口 fit 状态。
 */
fun ComponentActivity.setUpEdgeToEdge() {
    enableEdgeToEdge(
        statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        navigationBarStyle = SystemBarStyle.auto(
            LEGACY_LIGHT_NAVIGATION_BAR_SCRIM,
            LEGACY_DARK_NAVIGATION_BAR_SCRIM,
        ),
    )
    applyEdgeToEdgeWindowState()

    // 键盘展开/收起、任务栏出现、分屏尺寸变化都会重新布局；MIUI 系 ROM 往往就在
    // 这个过程中把状态改回去，所以布局一变化就检查一次。
    window.decorView.viewTreeObserver.addOnGlobalLayoutListener {
        if (window.edgeToEdgeWindowStateNeedsRepair()) {
            AppLog.d(TAG, "窗口状态被系统重置，重新应用 edge-to-edge")
            applyEdgeToEdgeWindowState()
        }
    }

    // 从后台回来、弹出系统对话框、切换深色模式后也补一次。
    // decorFits 状态没有可靠的读取方式（API 30+ 不支持回读），所以这里无条件重放；
    // 写目标和当前值一致时不会触发 relayout，代价可以忽略。
    lifecycle.addObserver(object : DefaultLifecycleObserver {
        override fun onResume(owner: LifecycleOwner) {
            applyEdgeToEdgeWindowState()
        }
    })
}

/** 把窗口改回“全屏铺满 + 系统栏透明”的目标状态。 */
@Suppress("DEPRECATION")
private fun ComponentActivity.applyEdgeToEdgeWindowState() {
    val window = window
    // API 30+ 走 Window#setDecorFitsSystemWindows；更老的版本这里等价于补上
    // LAYOUT_FULLSCREEN / LAYOUT_HIDE_NAVIGATION。两条路径都要显式再设一次：
    // 上面的 GlobalLayout/onResume 观察者可能比 ROM 的重置晚一步。
    WindowCompat.setDecorFitsSystemWindows(window, false)
    window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        // 关掉系统给系统栏加的对比度底衬（小白条底下那层白/黑）。
        window.isStatusBarContrastEnforced = false
        window.isNavigationBarContrastEnforced = false
    } else {
        // API 30 之前只能靠 legacy flag。
        window.decorView.systemUiVisibility =
            window.decorView.systemUiVisibility or LEGACY_EDGE_TO_EDGE_FLAGS
    }

    window.statusBarColor = Color.TRANSPARENT
    window.navigationBarColor = navigationBarColorFor(window)
}

/** 目标导航栏色：API 29+ 全透明让内容透出，老系统留 scrim 保证按键可见。 */
@Suppress("DEPRECATION")
private fun navigationBarColorFor(window: Window): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        Color.TRANSPARENT
    } else {
        val nightMode = window.decorView.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK
        if (nightMode == Configuration.UI_MODE_NIGHT_YES) {
            LEGACY_DARK_NAVIGATION_BAR_SCRIM
        } else {
            LEGACY_LIGHT_NAVIGATION_BAR_SCRIM
        }
    }

/** 只在状态确实偏离目标时才返回 true，避免和系统的 insets/布局互相触发。 */
@Suppress("DEPRECATION")
private fun Window.edgeToEdgeWindowStateNeedsRepair(): Boolean {
    if (navigationBarColor != navigationBarColorFor(this)) return true
    if (statusBarColor != Color.TRANSPARENT) return true
    // API 35 起对比度底衬属性被忽略，读到的值没有参考意义，不再参与判断。
    if (Build.VERSION.SDK_INT in Build.VERSION_CODES.Q until Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        if (isNavigationBarContrastEnforced || isStatusBarContrastEnforced) return true
    }
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
        val flags = decorView.systemUiVisibility
        if (flags and LEGACY_EDGE_TO_EDGE_FLAGS != LEGACY_EDGE_TO_EDGE_FLAGS) return true
    }
    return false
}
