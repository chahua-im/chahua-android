package net.paigu.chahua.ui.main

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.graphics.Insets
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.window.embedding.SplitController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.paigu.chahua.R
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.core.BatteryOptimization
import net.paigu.chahua.data.AppLocale
import net.paigu.chahua.data.UpdateChecker
import net.paigu.chahua.ui.theme.ChahuaTheme
import net.paigu.chahua.ui.theme.setUpEdgeToEdge

/**
 * 主框架：底部导航栏（聊天 / 设置），内容区由两个 Fragment 承载。
 * Fragment 容器使用标准 XML 布局，确保初始提交与状态恢复时容器始终可查。
 */
class MainActivity : FragmentActivity() {

    internal var selectedTab by mutableIntStateOf(0)
        private set

    /** 开屏阶段当前展示的 Compose 弹窗。 */
    private var startupDialog by mutableStateOf<StartupDialog?>(null)

    /** 当前有弹窗展示时，暂存后续待展示的开屏弹窗。 */
    private var queuedStartupDialog: StartupDialog? = null

    private var updatePromptChecked = false

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase, AppGraph.settings.snapshot().language))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setUpEdgeToEdge()
        setContentView(R.layout.activity_main)

        // 全局底栏可见时，Fragment 内容区不会延伸到系统导航栏后面；
        // 去掉 navigationBars 的底部 inset，避免 Scaffold 再次给内容加 padding。
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.fragment_container)) { _, insets ->
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            val bottomBarVisible =
                findViewById<View>(R.id.main_bottom_bar).visibility == View.VISIBLE
            if (nav.bottom > 0 && bottomBarVisible) {
                WindowInsetsCompat.Builder(insets)
                    .setInsets(
                        WindowInsetsCompat.Type.navigationBars(),
                        Insets.of(nav.left, nav.top, nav.right, 0),
                    )
                    .build()
            } else {
                insets
            }
        }

        if (savedInstanceState != null) {
            selectedTab = savedInstanceState.getInt(KEY_SELECTED_TAB, 0)
        }
        // 深链直达设置子页（例如 /chats/saved → 收藏消息）：切到设置 tab 并指定初始页。
        // 只认首次创建，旋转重建时沿用已保存的 Fragment 状态。
        val initialSettingsPage = intent?.getStringExtra(EXTRA_SETTINGS_PAGE)
            ?.takeIf { it.isNotBlank() && savedInstanceState == null }
        if (initialSettingsPage != null) {
            selectedTab = 1
        }

        findViewById<ComposeView>(R.id.main_bottom_bar).setContent {
            ChahuaTheme {
                MainBottomBar(
                    selectedTab = selectedTab,
                    onSelectTab = { selectTab(it) },
                )
            }
        }

        findViewById<ComposeView>(R.id.startup_dialog_host).setContent {
            ChahuaTheme {
                StartupDialogHost(
                    dialog = startupDialog,
                    onDismiss = ::dismissStartupDialog,
                    onDownload = ::openUpdateDownload,
                    onRequestIgnoreBatteryOptimization = {
                        dismissStartupDialog()
                        // 直接弹系统授权框（ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS），
                        // 用户一步同意即可，无需再跳设置页手动查找本应用。
                        BatteryOptimization.requestIgnore(this@MainActivity)
                    },
                    onNeverAskBatteryAgain = {
                        dismissStartupDialog()
                        // 永不提示：记住选择，之后启动不再弹窗。
                        AppGraph.scope.launch {
                            AppGraph.settings.setBatteryOptimizationPromptDismissed(true)
                        }
                    },
                )
            }
        }

        // 容器来自 XML，Activity 恢复时 FragmentManager 会自动还原 Fragment；
        // 首次启动才手动提交初始 Fragment（不做转场动画，主界面直接出现）。
        if (savedInstanceState == null) {
            showFragment(selectedTab, animate = false, initialPage = initialSettingsPage)
        }
        updateBottomBarVisibility()

        // 返回键规则：设置页先回主页（聊天），主页再次返回才退出 App。
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (selectedTab == 1) {
                        selectTab(0)
                    } else {
                        finish()
                    }
                }
            },
        )

        requestNotificationPermissionIfNeeded()
        maybeShowBatteryOptimizationPrompt()
        maybeCheckForUpdates()
        AppGraph.startMessaging(this)
        // 进入 App 后立即在后台预热当前账号的表情包，表情面板打开即可秒显。
        AppGraph.startStickerPrecache()
        // 登录态下补齐 FCM 推送订阅，进程被回收后仍能收到新消息通知。
        AppGraph.registerPushNotifications()

        // 服务端撤销会话（session.invalidated）后，清空任务栈回到登录页：
        // 否则后续 REST 全部 401，界面却停留在主界面。
        lifecycleScope.launch {
            AppGraph.store.sessionInvalidated.collect { reason ->
                if (reason == null || isFinishing || isDestroyed) return@collect
                val intent = Intent(this@MainActivity, net.paigu.chahua.ui.auth.AuthActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                startActivity(intent)
                finish()
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateBottomBarVisibility()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_SELECTED_TAB, selectedTab)
    }

    internal fun selectTab(tab: Int) {
        selectedTab = tab
        showFragment(tab)
        updateBottomBarVisibility()
    }

    private fun showFragment(tab: Int, animate: Boolean = true, initialPage: String? = null) {
        val fragment: Fragment = if (tab == 0) {
            ChatFragment()
        } else {
            SettingsFragment().apply {
                if (initialPage != null) {
                    arguments = bundleOf(SettingsFragment.ARG_INITIAL_PAGE to initialPage)
                }
            }
        }
        supportFragmentManager
            .beginTransaction()
            .apply {
                if (animate) {
                    setCustomAnimations(
                        R.anim.fragment_fade_in,
                        R.anim.fragment_fade_out,
                    )
                }
            }
            .replace(R.id.fragment_container, fragment)
            .commit()
    }

    /** 不支持 Activity Embedding 的宽屏设备：聊天页由 Fragment 内双栏接管，隐藏全局底部栏，由左栏自行渲染。 */
    private fun updateBottomBarVisibility() {
        val wideFallback = !isActivityEmbeddingSupported() &&
            resources.configuration.screenWidthDp >= 840
        findViewById<View>(R.id.main_bottom_bar).visibility =
            if (wideFallback) View.GONE else View.VISIBLE
    }

    private fun isActivityEmbeddingSupported(): Boolean =
        SplitController.getInstance(this).splitSupportStatus ==
            SplitController.SplitSupportStatus.SPLIT_AVAILABLE

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /** 启动时检测电池优化：未豁免且用户未选择“永不提示”时弹窗提示。 */
    private fun maybeShowBatteryOptimizationPrompt() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        if (BatteryOptimization.isIgnoringBatteryOptimizations(this)) return
        if (AppGraph.settings.snapshot().batteryOptimizationPromptDismissed) return
        showStartupDialog(StartupDialog.Battery)
    }

    /** 启动时静默检查 GitHub 最新版本，发现新版本时弹窗提示（本次进程只检查一次）。 */
    private fun maybeCheckForUpdates() {
        if (updatePromptChecked) return
        updatePromptChecked = true
        AppGraph.scope.launch {
            val result = runCatching { UpdateChecker.checkLatest() }.getOrNull() ?: return@launch
            if (!result.available) return@launch
            withContext(Dispatchers.Main) {
                if (isFinishing || isDestroyed) return@withContext
                showStartupDialog(StartupDialog.Update(result))
            }
        }
    }

    /** 空闲时直接展示；已有弹窗打开时暂存，等当前弹窗关闭后再展示。 */
    private fun showStartupDialog(dialog: StartupDialog) {
        if (startupDialog == null) {
            startupDialog = dialog
        } else {
            queuedStartupDialog = dialog
        }
    }

    private fun dismissStartupDialog() {
        startupDialog = queuedStartupDialog.also { queuedStartupDialog = null }
    }

    /** 点击“下载”后打开下载地址，并关闭更新弹窗。 */
    private fun openUpdateDownload(downloadUrl: String) {
        dismissStartupDialog()
        if (downloadUrl.isNotBlank()) {
            runCatching {
                startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }

    companion object {
        private const val KEY_SELECTED_TAB = "selected_tab"

        /**
         * 深链直达设置子页：值是 `SettingsPage.name`（例如 `SAVED_MESSAGES`）。
         *
         * 目前由 `/chats/saved` 使用：Splash 解析到收藏消息后带着它拉起主界面。
         */
        const val EXTRA_SETTINGS_PAGE = "settings_page"
    }
}
