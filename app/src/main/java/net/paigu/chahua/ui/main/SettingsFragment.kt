package net.paigu.chahua.ui.main

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.window.embedding.SplitController
import kotlin.math.roundToInt
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import net.paigu.chahua.BuildConfig
import net.paigu.chahua.R
import net.paigu.chahua.data.AppLanguage
import net.paigu.chahua.data.LinkOpenModeOption
import net.paigu.chahua.data.FontSizeOption
import net.paigu.chahua.data.LogLevelOption
import net.paigu.chahua.data.SessionManager
import net.paigu.chahua.data.ThemeColorOption
import net.paigu.chahua.data.ThemeModeOption
import net.paigu.chahua.data.models.StickerPackSummaryDto
import net.paigu.chahua.data.models.SavedMessageDto
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.ui.auth.AuthActivity
import net.paigu.chahua.ui.chat.ChatActivity
import net.paigu.chahua.ui.common.AuthAsyncImage
import net.paigu.chahua.ui.common.EmptyState
import net.paigu.chahua.ui.common.UserAvatar
import net.paigu.chahua.ui.common.formatListTime
import net.paigu.chahua.ui.common.messagePreviewText
import net.paigu.chahua.ui.theme.ChahuaTheme
import java.text.BreakIterator
import java.util.Locale
import kotlinx.coroutines.flow.distinctUntilChanged

class SettingsFragment : Fragment() {

    companion object {
        /** 由 MainActivity 传入的初始页名（`SettingsPage.name`），用于深链直达。 */
        const val ARG_INITIAL_PAGE = "initial_page"
    }

    private val viewModel: SettingsViewModel by viewModels()
    private val stickersViewModel: StickersViewModel by viewModels()
    private val savedMessagesViewModel: SavedMessagesViewModel by viewModels()
    private val privacyViewModel: PrivacyViewModel by viewModels()
    private val notificationSettingsViewModel: NotificationSettingsViewModel by viewModels()
    private val chatSettingsViewModel: ChatSettingsViewModel by viewModels()
    private val stickerDiscoveryViewModel: StickerDiscoveryViewModel by viewModels()
    private val logViewerViewModel: LogViewerViewModel by viewModels()

    override fun onCreateView(
        inflater: android.view.LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val embeddingSupported =
            SplitController.getInstance(requireContext()).splitSupportStatus ==
                SplitController.SplitSupportStatus.SPLIT_AVAILABLE
        val host = activity as? MainActivity
        // 深链直达时由 MainActivity 通过 arguments 指定初始页；未知页名回落主页。
        val initialPage = arguments?.getString(ARG_INITIAL_PAGE)
            ?.let { name -> runCatching { SettingsPage.valueOf(name) }.getOrNull() }
            ?: SettingsPage.HOME

        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                ChahuaTheme {
                    val wideFallback =
                        !embeddingSupported && LocalConfiguration.current.screenWidthDp >= 840
                    val settingsContent: @Composable () -> Unit = {
                        SettingsScreen(
                            viewModel = viewModel,
                            stickersViewModel = stickersViewModel,
                            savedMessagesViewModel = savedMessagesViewModel,
                            privacyViewModel = privacyViewModel,
                            notificationSettingsViewModel = notificationSettingsViewModel,
                            chatSettingsViewModel = chatSettingsViewModel,
                            stickerDiscoveryViewModel = stickerDiscoveryViewModel,
                            logViewerViewModel = logViewerViewModel,
                            onLoggedOut = {
                                startActivity(
                                    Intent(requireContext(), AuthActivity::class.java).addFlags(
                                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK,
                                    ),
                                )
                            },
                            onAddAccount = {
                                // 新增账号只需要打开登录页；登录成功后 AuthActivity 会以新账号
                                // 回到主界面，旧账号仍留在本机账号列表里。
                                startActivity(Intent(requireContext(), AuthActivity::class.java))
                            },
                            initialPage = initialPage,
                        )
                    }
                    if (wideFallback) {
                        WideFallbackFrame(
                            selectedTab = host?.selectedTab ?: 1,
                            onSelectTab = { tab -> host?.selectTab(tab) },
                            leftContent = settingsContent,
                            rightContent = {
                                EmptyState(
                                    text = stringResource(R.string.chat_select_from_list),
                                    modifier = Modifier.fillMaxSize(),
                                )
                            },
                        )
                    } else {
                        settingsContent()
                    }
                }
            }
        }
    }
}

internal enum class SettingsPage(val titleRes: Int) {
    HOME(R.string.tab_settings),
    GENERAL(R.string.settings_general),
    CHAT(R.string.settings_chat),
    SAVED_MESSAGES(R.string.settings_saved_messages),
    CACHE(R.string.settings_cache),
    CACHE_FILES(R.string.settings_cache_files_title),
    LANGUAGE(R.string.settings_language),
    APPEARANCE(R.string.settings_appearance),
    STICKERS(R.string.settings_emoji_stickers),
    STICKER_PACK(R.string.settings_emoji_stickers),
    STICKER_DISCOVERY(R.string.sticker_discovery_title),
    NOTIFICATIONS(R.string.settings_notifications),
    FRIEND_VERIFICATION(R.string.settings_friend_verification),
    NOTIFICATION_CATEGORY(R.string.settings_notifications),
    ADVANCED(R.string.settings_advanced),
    PRIVACY(R.string.settings_privacy),
    BLOCKED_USERS(R.string.privacy_blocked_users),
    PRESENCE(R.string.privacy_presence),
    READ_RECEIPTS(R.string.privacy_receipts_title),
    DEVELOPER(R.string.settings_developer),
    APP_LOGS(R.string.dev_app_logs),
    NETWORK_LOGS(R.string.dev_network_logs),
}

@Composable
private fun SettingsScreen(
    viewModel: SettingsViewModel,
    stickersViewModel: StickersViewModel,
    savedMessagesViewModel: SavedMessagesViewModel,
    privacyViewModel: PrivacyViewModel,
    notificationSettingsViewModel: NotificationSettingsViewModel,
    chatSettingsViewModel: ChatSettingsViewModel,
    stickerDiscoveryViewModel: StickerDiscoveryViewModel,
    logViewerViewModel: LogViewerViewModel,
    onLoggedOut: () -> Unit,
    onAddAccount: () -> Unit,
    /** 深链直达：进入设置页时直接落到这一页（`/chats/saved` → 收藏消息）。 */
    initialPage: SettingsPage = SettingsPage.HOME,
) {
    val uiState by viewModel.uiState.collectAsState()
    val sessionState by viewModel.sessionState.collectAsState(initial = SessionManager.SessionState())
    val accounts by viewModel.accountsState.collectAsState()
    val settings by viewModel.settingsState.collectAsState(initial = AppGraph.settings.snapshot())
    val updateState by viewModel.updateState.collectAsState()
    val context = LocalContext.current

    var pageName by rememberSaveable { mutableStateOf(initialPage.name) }
    var selectedPackId by rememberSaveable { mutableStateOf<String?>(null) }
    var notificationCategory by rememberSaveable { mutableStateOf(NotificationCategory.GROUP) }
    // 账号切换底部弹窗的显隐（点设置主页的账号卡片打开）。
    var accountSwitcherOpen by rememberSaveable { mutableStateOf(false) }

    // 页面名来自 rememberSaveable：升级后枚举项可能变化，未知值回落到主页而不是崩溃。
    val page = remember(pageName) {
        runCatching { SettingsPage.valueOf(pageName) }.getOrDefault(SettingsPage.HOME)
    }
    // BackHandler 的回调可能捕获到旧的一次组合，这里始终读取最新页面状态。
    val currentPage by rememberUpdatedState(page)

    LaunchedEffect(uiState.loggedOut) {
        if (uiState.loggedOut) onLoggedOut()
    }

    fun navigate(target: SettingsPage) {
        pageName = target.name
    }

    // 系统返回键与顶栏返回箭头行为一致：子页面逐级返回，设置主页不拦截，
    // 由 MainActivity 负责切回主页（聊天）。
    fun navigateBack() {
        when (currentPage) {
            SettingsPage.GENERAL,
            SettingsPage.CHAT,
            SettingsPage.APPEARANCE,
            SettingsPage.SAVED_MESSAGES,
            SettingsPage.STICKERS,
            SettingsPage.NOTIFICATIONS,
            SettingsPage.PRIVACY,
            SettingsPage.ADVANCED,
            SettingsPage.DEVELOPER -> navigate(SettingsPage.HOME)
            SettingsPage.NOTIFICATION_CATEGORY -> navigate(SettingsPage.NOTIFICATIONS)
            SettingsPage.FRIEND_VERIFICATION,
            SettingsPage.BLOCKED_USERS,
            SettingsPage.PRESENCE,
            SettingsPage.READ_RECEIPTS -> navigate(SettingsPage.PRIVACY)
            SettingsPage.CACHE,
            SettingsPage.LANGUAGE -> navigate(SettingsPage.GENERAL)
            SettingsPage.CACHE_FILES -> navigate(SettingsPage.CACHE)
            SettingsPage.STICKER_PACK -> {
                selectedPackId = null
                navigate(SettingsPage.STICKERS)
            }
            SettingsPage.STICKER_DISCOVERY -> navigate(SettingsPage.STICKERS)
            SettingsPage.APP_LOGS,
            SettingsPage.NETWORK_LOGS -> navigate(SettingsPage.DEVELOPER)
            SettingsPage.HOME -> Unit
        }
    }

    BackHandler(
        enabled = currentPage != SettingsPage.HOME,
        onBack = ::navigateBack,
    )

    // 每个设置子页面的滚动位置按页面名保存：返回上一页时恢复原来的滚动位置，
    // 而不是重新从顶部开始。页面参数（贴纸包、通知分类）不参与 key，
    // 因为进入这些页面必然经过它们的上级页面，不会出现同名页面互相覆盖。
    val pageStateHolder = rememberSaveableStateHolder()

    AnimatedContent(
        targetState = page,
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            (fadeIn(tween(durationMillis = 220)) +
                slideInHorizontally(tween(durationMillis = 220)) { it / 12 })
                .togetherWith(fadeOut(tween(durationMillis = 120)))
        },
        label = "settingsPage",
    ) { targetPage ->
        pageStateHolder.SaveableStateProvider(targetPage.name) {
        when (targetPage) {
        SettingsPage.HOME -> {
            HomeScreen(
                sessionState = sessionState,
                developerEnabled = settings.developerEnabled,
                onOpenGeneral = { navigate(SettingsPage.GENERAL) },
                onOpenChatSettings = { navigate(SettingsPage.CHAT) },
                onOpenSavedMessages = { navigate(SettingsPage.SAVED_MESSAGES) },
                onOpenAppearance = { navigate(SettingsPage.APPEARANCE) },
                onOpenStickers = { navigate(SettingsPage.STICKERS) },
                onOpenNotifications = { navigate(SettingsPage.NOTIFICATIONS) },
                onOpenPrivacy = { navigate(SettingsPage.PRIVACY) },
                onOpenAdvanced = { navigate(SettingsPage.ADVANCED) },
                onOpenDeveloper = { navigate(SettingsPage.DEVELOPER) },
                onRevealDeveloper = { viewModel.setDeveloperEnabled(true) },
                onAccountClick = { accountSwitcherOpen = true },
                onLogout = viewModel::logout,
            )
            if (accountSwitcherOpen) {
                AccountSwitcherSheet(
                    accounts = accounts,
                    currentKey = sessionState.accounts.firstOrNull { it.active }?.key,
                    onSelect = { key ->
                        // 切换成功后收起弹窗；失败时保留弹窗，Toast 由 ViewModel 统一提示。
                        viewModel.switchAccount(key) { ok ->
                            if (ok) accountSwitcherOpen = false
                        }
                    },
                    onRemove = { key -> viewModel.removeAccount(key) },
                    onAddAccount = {
                        // 新增账号：打开登录页，登录成功后以新账号身份回到主界面。
                        accountSwitcherOpen = false
                        onAddAccount()
                    },
                    onManage = {
                        // 管理已经内联到每行的「退出该账号」，不单独开管理页。
                    },
                    onDismiss = { accountSwitcherOpen = false },
                )
            }
        }
        SettingsPage.GENERAL -> GeneralScreen(
            currentLanguage = AppLanguage.from(settings.language),
            enterToSend = settings.enterToSend,
            showAvatarsInMessages = settings.showAvatarsInMessages,
            compressImages = settings.compressImages,
            replyWithMention = settings.replyWithMention,
            tapTitleToScrollTop = settings.tapTitleToScrollTop,
            plusOneEnabled = settings.plusOneEnabled,
            videoPrecacheEnabled = settings.videoPrecacheEnabled,
            videoPrecacheOnMetered = settings.videoPrecacheOnMetered,
            linkOpenMode = LinkOpenModeOption.from(settings.linkOpenMode),
            appLinksEnabled = settings.appLinksEnabled,
            updateState = updateState,
            onCheckForUpdates = viewModel::checkForUpdates,
            onDismissUpdateDialog = viewModel::dismissUpdateDialog,
            onDismissUpdateMessage = viewModel::dismissUpdateMessage,
            onBack = { navigate(SettingsPage.HOME) },
            onOpenLanguage = { navigate(SettingsPage.LANGUAGE) },
            onOpenCache = { navigate(SettingsPage.CACHE) },
            onEnterToSendChange = viewModel::setEnterToSend,
            onShowAvatarsInMessagesChange = viewModel::setShowAvatarsInMessages,
            onCompressImagesChange = viewModel::setCompressImages,
            onReplyWithMentionChange = viewModel::setReplyWithMention,
            onTapTitleToScrollTopChange = viewModel::setTapTitleToScrollTop,
            onPlusOneEnabledChange = viewModel::setPlusOneEnabled,
            onVideoPrecacheEnabledChange = viewModel::setVideoPrecacheEnabled,
            onVideoPrecacheOnMeteredChange = viewModel::setVideoPrecacheOnMetered,
            onLinkOpenModeChange = viewModel::setLinkOpenMode,
            onAppLinksEnabledChange = viewModel::setAppLinksEnabled,
        )
        SettingsPage.CHAT -> ChatSettingsScreen(
            viewModel = chatSettingsViewModel,
            onBack = { navigate(SettingsPage.HOME) },
        )
        SettingsPage.SAVED_MESSAGES -> SavedMessagesScreen(
            viewModel = savedMessagesViewModel,
            onBack = { navigate(SettingsPage.HOME) },
            onOpenMessage = { saved ->
                if (saved.canLocateContext) {
                    val title = saved.chat?.name ?: saved.originalChatId
                    val threadRootId = saved.originalThreadRootId
                    val intent = if (threadRootId != null) {
                        ChatActivity.createThreadIntent(
                            context = context,
                            chatId = saved.originalChatId,
                            title = title,
                            threadRootId = threadRootId,
                            replyCount = 0L,
                            messageId = saved.originalMessageId,
                        )
                    } else {
                        ChatActivity.createIntent(
                            context = context,
                            chatId = saved.originalChatId,
                            title = title,
                            messageId = saved.originalMessageId,
                        )
                    }
                    context.startActivity(intent)
                }
            },
        )
        SettingsPage.CACHE -> CacheScreen(
            viewModel = viewModel,
            onBack = { navigate(SettingsPage.GENERAL) },
            onOpenFiles = { navigate(SettingsPage.CACHE_FILES) },
        )
        SettingsPage.CACHE_FILES -> CacheFilesScreen(
            viewModel = viewModel,
            onBack = { navigate(SettingsPage.CACHE) },
        )
        SettingsPage.LANGUAGE -> LanguageScreen(
            currentCode = settings.language,
            onSelect = { code ->
                viewModel.setLanguage(code) {
                    context.findActivity()?.recreate()
                }
            },
            onBack = { navigate(SettingsPage.GENERAL) },
        )
        SettingsPage.APPEARANCE -> AppearanceScreen(
            settings = settings,
            onShowAllTabChange = viewModel::setShowAllTab,
            onHideThreadsInAllTabChange = viewModel::setHideThreadsInAllTab,
            onSortAllByLatestChange = viewModel::setSortAllByLatest,
            onFontSizeChange = viewModel::setFontSize,
            onThemeColorChange = viewModel::setThemeColor,
            onThemeModeChange = viewModel::setThemeMode,
            onCustomThemeColorChange = viewModel::setCustomThemeColor,
            onBack = { navigate(SettingsPage.HOME) },
        )
        SettingsPage.STICKERS -> StickerPacksScreen(
            stickersViewModel = stickersViewModel,
            pinnedReactions = settings.pinnedReactions,
            onPinnedReactionsChange = viewModel::setPinnedReactions,
            stickerPrecacheEnabled = settings.stickerPrecacheEnabled,
            stickerPrecacheOnMetered = settings.stickerPrecacheOnMetered,
            onStickerPrecacheEnabledChange = viewModel::setStickerPrecacheEnabled,
            onStickerPrecacheOnMeteredChange = viewModel::setStickerPrecacheOnMetered,
            onBack = { navigate(SettingsPage.HOME) },
            onOpenPack = { packId ->
                selectedPackId = packId
                navigate(SettingsPage.STICKER_PACK)
            },
            onOpenDiscovery = { navigate(SettingsPage.STICKER_DISCOVERY) },
        )
        SettingsPage.STICKER_PACK -> {
            val packId = selectedPackId
            if (packId == null) {
                LaunchedEffect(Unit) { navigate(SettingsPage.STICKERS) }
            } else {
                StickerPackDetailScreen(
                    packId = packId,
                    stickersViewModel = stickersViewModel,
                    myUid = sessionState.me?.uid ?: -1,
                    onBack = {
                        selectedPackId = null
                        navigate(SettingsPage.STICKERS)
                    },
                )
            }
        }
        SettingsPage.STICKER_DISCOVERY -> StickerDiscoveryScreen(
            viewModel = stickerDiscoveryViewModel,
            onOpenPack = { packId ->
                selectedPackId = packId
                navigate(SettingsPage.STICKER_PACK)
            },
            onBack = { navigate(SettingsPage.STICKERS) },
        )
        SettingsPage.NOTIFICATIONS -> NotificationsScreen(
            settings = settings,
            notificationViewModel = notificationSettingsViewModel,
            onNotificationsEnabledChange = viewModel::setNotificationsEnabled,
            onPersistentNotificationEnabledChange = viewModel::setPersistentNotificationEnabled,
            onRequestIgnoreBatteryOptimization = viewModel::requestIgnoreBatteryOptimization,
            onOpenCategory = { kind ->
                notificationCategory = kind
                navigate(SettingsPage.NOTIFICATION_CATEGORY)
            },
            onBack = { navigate(SettingsPage.HOME) },
        )
        SettingsPage.NOTIFICATION_CATEGORY -> NotificationCategoryScreen(
            kind = notificationCategory,
            viewModel = notificationSettingsViewModel,
            onBack = { navigate(SettingsPage.NOTIFICATIONS) },
        )
        SettingsPage.FRIEND_VERIFICATION -> FriendVerificationScreen(
            viewModel = privacyViewModel,
            onBack = { navigate(SettingsPage.PRIVACY) },
        )
        SettingsPage.ADVANCED -> AdvancedSettingsScreen(
            viewModel = viewModel,
            onBack = { navigate(SettingsPage.HOME) },
        )
        SettingsPage.PRIVACY -> PrivacyScreen(
            viewModel = privacyViewModel,
            onOpenBlocks = { navigate(SettingsPage.BLOCKED_USERS) },
            onOpenFriendVerification = { navigate(SettingsPage.FRIEND_VERIFICATION) },
            onOpenPresence = { navigate(SettingsPage.PRESENCE) },
            onOpenReceipts = { navigate(SettingsPage.READ_RECEIPTS) },
            onBack = { navigate(SettingsPage.HOME) },
        )
        SettingsPage.BLOCKED_USERS -> BlockedUsersScreen(
            viewModel = privacyViewModel,
            onBack = { navigate(SettingsPage.PRIVACY) },
        )
        SettingsPage.PRESENCE -> PresenceSettingsScreen(
            viewModel = privacyViewModel,
            onBack = { navigate(SettingsPage.PRIVACY) },
        )
        SettingsPage.READ_RECEIPTS -> ReadReceiptSettingsScreen(
            viewModel = privacyViewModel,
            onBack = { navigate(SettingsPage.PRIVACY) },
        )
        SettingsPage.DEVELOPER -> DeveloperScreen(
            viewModel = viewModel,
            sessionState = sessionState,
            settings = settings,
            onBack = { navigate(SettingsPage.HOME) },
            onCloseDeveloper = {
                viewModel.setDeveloperEnabled(false)
                navigate(SettingsPage.HOME)
            },
            onOpenAppLogs = { navigate(SettingsPage.APP_LOGS) },
            onOpenNetworkLogs = { navigate(SettingsPage.NETWORK_LOGS) },
        )
        SettingsPage.APP_LOGS -> AppLogViewerScreen(
            viewModel = logViewerViewModel,
            onBack = { navigate(SettingsPage.DEVELOPER) },
        )
        SettingsPage.NETWORK_LOGS -> NetworkLogViewerScreen(
            viewModel = logViewerViewModel,
            onBack = { navigate(SettingsPage.DEVELOPER) },
        )
        }
        }
    }
}
