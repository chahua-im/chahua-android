package net.paigu.chahua.data

import android.content.Context
import android.content.res.Configuration
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.Locale

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "chahua_settings",
)

/**
 * 会话草稿的完整快照：正文 + 回复目标 + 保存时间。
 *
 * 回复目标只存消息 ID：恢复草稿时消息可能不在当前窗口里，UI 层按已加载消息尽力还原。
 */
@kotlinx.serialization.Serializable
data class ChatDraftState(
    val text: String = "",
    val replyToId: String? = null,
    val savedAt: Long = 0L,
) {
    val isEmpty: Boolean get() = text.isBlank() && replyToId == null
}

enum class AppLanguage(val code: String, val displayNameRes: Int) {
    SYSTEM("", net.paigu.chahua.R.string.settings_language_system),
    ZH_CN("zh-CN", net.paigu.chahua.R.string.settings_language_simplified),
    ZH_TW("zh-TW", net.paigu.chahua.R.string.settings_language_traditional),
    EN("en", net.paigu.chahua.R.string.settings_language_english),
    ;

    companion object {
        fun from(code: String): AppLanguage = entries.firstOrNull { it.code == code } ?: SYSTEM
    }
}

enum class ThemeColorOption(val key: String, val displayNameRes: Int) {
    SYSTEM("system", net.paigu.chahua.R.string.settings_theme_system),
    CUSTOM("custom", net.paigu.chahua.R.string.settings_theme_custom),
    GREEN("green", net.paigu.chahua.R.string.settings_theme_green),
    BLUE("blue", net.paigu.chahua.R.string.settings_theme_blue),
    PURPLE("purple", net.paigu.chahua.R.string.settings_theme_purple),
    ORANGE("orange", net.paigu.chahua.R.string.settings_theme_orange),
    PINK("pink", net.paigu.chahua.R.string.settings_theme_pink),
    ;

    companion object {
        fun from(key: String): ThemeColorOption = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

enum class ThemeModeOption(val key: String, val displayNameRes: Int) {
    SYSTEM("system", net.paigu.chahua.R.string.settings_theme_mode_system),
    LIGHT("light", net.paigu.chahua.R.string.settings_theme_mode_light),
    DARK("dark", net.paigu.chahua.R.string.settings_theme_mode_dark),
    ;

    companion object {
        fun from(key: String): ThemeModeOption = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

enum class FontSizeOption(val key: String, val scale: Float, val displayNameRes: Int) {
    SMALL("small", 0.85f, net.paigu.chahua.R.string.settings_font_small),
    NORMAL("normal", 1f, net.paigu.chahua.R.string.settings_font_normal),
    LARGE("large", 1.15f, net.paigu.chahua.R.string.settings_font_large),
    EXTRA_LARGE("extra_large", 1.35f, net.paigu.chahua.R.string.settings_font_extra_large),
    ;

    companion object {
        fun from(key: String): FontSizeOption = entries.firstOrNull { it.key == key } ?: NORMAL
    }
}

/**
 * 开发者设置里可选的推送方式。
 *
 * - [AUTO]：前台服务（WebSocket）弹通知，进程被回收时由 FCM 兜底（默认）。
 * - [WEBSOCKET]：只用前台服务，取消 FCM 订阅。
 * - [FCM]：只认 FCM 通知，本地不弹；用来验证 FCM 是否真的送达。
 */
enum class PushMethodOption(val key: String, val displayNameRes: Int) {
    AUTO("auto", net.paigu.chahua.R.string.settings_push_method_auto),
    WEBSOCKET("websocket", net.paigu.chahua.R.string.settings_push_method_websocket),
    FCM("fcm", net.paigu.chahua.R.string.settings_push_method_fcm),
    ;

    /** 该方式是否需要维持 FCM 订阅（[WEBSOCKET] 会退订）。 */
    val usesFcm: Boolean get() = this != WEBSOCKET

    /** 是否由前台服务在本地弹通知。 */
    val showsLocalNotifications: Boolean get() = this != FCM

    companion object {
        fun from(key: String): PushMethodOption = entries.firstOrNull { it.key == key } ?: AUTO
    }
}

/**
 * 应用内点击外部链接时的打开方式。
 *
 * 站内链接（`chahua.app`）也走这里：App Links 开着时系统会把 `ACTION_VIEW` 交回本 App，
 * 关掉后就是普通网页，不需要单独判断。
 */
enum class LinkOpenModeOption(val key: String, val displayNameRes: Int) {
    /** 系统默认浏览器（原来的行为）。 */
    BROWSER("browser", net.paigu.chahua.R.string.settings_link_open_browser),

    /** Chrome Custom Tabs：借浏览器内核，但保留应用内观感，链接不离开本应用。 */
    CUSTOM_TABS("custom_tabs", net.paigu.chahua.R.string.settings_link_open_custom_tabs),
    ;

    companion object {
        fun from(key: String): LinkOpenModeOption = entries.firstOrNull { it.key == key } ?: BROWSER
    }
}

data class AppSettings(
    val showAllTab: Boolean = true,    val hideThreadsInAllTab: Boolean = true,
    val sortAllByLatest: Boolean = true,
    val fontSizeKey: String = FontSizeOption.NORMAL.key,
    val themeColor: String = ThemeColorOption.SYSTEM.key,
    val customThemeColor: String = "",
    val themeMode: String = ThemeModeOption.SYSTEM.key,
    val language: String = AppLanguage.SYSTEM.code,
    val notificationsEnabled: Boolean = true,
    val persistentNotificationEnabled: Boolean = true,
    val batteryOptimizationPromptDismissed: Boolean = false,
    val enterToSend: Boolean = true,
    /** 回复消息时自动在输入框插入对原消息发送者的 @提及（回复自己的消息时不插入）。 */
    val replyWithMention: Boolean = false,
    /** 点击聊天标题栏快速回到消息顶部。 */
    val tapTitleToScrollTop: Boolean = true,
    /** 长按菜单里的「＋1」（把该条消息内容用自己的账号再发一遍）。 */
    val plusOneEnabled: Boolean = false,
    /** 进入聊天后自动预缓存停留查看的视频（关闭可省流量）。 */
    val videoPrecacheEnabled: Boolean = true,
    /** 计费网络（移动网络）下也自动预缓存视频；关闭后只在非计费网络下自动缓存。 */
    val videoPrecacheOnMetered: Boolean = true,
    /** 进入 App 后在后台自动预缓存表情包（收藏、自建与订阅的表情）。 */
    val stickerPrecacheEnabled: Boolean = true,
    /** 计费网络下也自动预缓存表情包；默认关闭以省流量。 */
    val stickerPrecacheOnMetered: Boolean = false,
    /** 普通聊天图片缓存上限（MB），不含表情包与头像的独立无上限缓存。 */
    val chatImageCacheLimitMb: Int = CacheLimits.DEFAULT_CHAT_IMAGE_MB,
    /** 视频缓存上限（MB）。 */
    val videoCacheLimitMb: Int = CacheLimits.DEFAULT_VIDEO_MB,
    /** 语音消息缓存上限（MB）。 */
    val voiceCacheLimitMb: Int = CacheLimits.DEFAULT_VOICE_MB,
    val developerEnabled: Boolean = false,
    val showUidInChat: Boolean = false,
    val showLatency: Boolean = false,
    val showAvatarsInMessages: Boolean = true,
    val pinnedReactions: List<String> = DEFAULT_PINNED_REACTIONS,
    val recentReactions: List<String> = DEFAULT_RECENT_REACTIONS,
    val logLevel: String = LogLevelOption.INFO.key,
    /** 开发者设置里的推送方式，默认自动（前台服务 + FCM 兜底）。 */
    val pushMethod: String = PushMethodOption.AUTO.key,
    /** 语音消息播放倍速（1.0 / 1.5 / 2.0），跨会话记忆。 */
    val voicePlaybackSpeed: Float = 1f,
    /**
     * 高级设置：出错时把一份脱敏诊断写入应用日志。
     *
     * 诊断内容会出现在开发者菜单的日志查看器里，方便用户复制给开发者排查。
     */
    val showDiagnosticsOnError: Boolean = false,
    /** 发送前压缩图片（大图缩放并转 WebP；动图不压）。 */
    val compressImages: Boolean = true,
    /** 应用内点链接时怎么打开，见 [LinkOpenModeOption]。 */
    val linkOpenMode: String = LinkOpenModeOption.BROWSER.key,
    /** 站内链接（App Links）开关：关掉后浏览器点链接会直接打开网页。 */
    val appLinksEnabled: Boolean = true,
) {
    /** 快捷表情条：设置里钉住的优先，其余取最近用过的，最多 [MAX_PINNED_REACTIONS] 个。 */
    fun quickReactionEmojis(): List<String> =
        (pinnedReactions + recentReactions.filterNot { it in pinnedReactions })
            .take(MAX_PINNED_REACTIONS)

    /** 解析后的推送方式。 */
    val pushMethodOption: PushMethodOption get() = PushMethodOption.from(pushMethod)
}

/**
 * 应用设置管理：外观（全部标签、字体大小、主题色）、语言、通知开关。
 * 与登录会话（SessionManager）分开存储，避免退出登录时清除用户偏好。
 */
class SettingsManager(context: Context) {

    private object Keys {
        val SHOW_ALL_TAB = booleanPreferencesKey("show_all_tab")
        val HIDE_THREADS_IN_ALL_TAB = booleanPreferencesKey("hide_threads_in_all_tab")
        val SORT_ALL_BY_LATEST = booleanPreferencesKey("sort_all_by_latest")
        val FONT_SIZE = stringPreferencesKey("font_size")
        val THEME_COLOR = stringPreferencesKey("theme_color")
        val CUSTOM_THEME_COLOR = stringPreferencesKey("custom_theme_color")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LANGUAGE = stringPreferencesKey("language")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val PERSISTENT_NOTIFICATION_ENABLED = booleanPreferencesKey("persistent_notification_enabled")
        val BATTERY_OPTIMIZATION_PROMPT_DISMISSED =
            booleanPreferencesKey("battery_optimization_prompt_dismissed")
        val ENTER_TO_SEND = booleanPreferencesKey("enter_to_send")
        val REPLY_WITH_MENTION = booleanPreferencesKey("reply_with_mention")
        val TAP_TITLE_SCROLL_TOP = booleanPreferencesKey("tap_title_scroll_top")
        val PLUS_ONE_ENABLED = booleanPreferencesKey("plus_one_enabled")
        val VIDEO_PRECACHE_ENABLED = booleanPreferencesKey("video_precache_enabled")
        val VIDEO_PRECACHE_ON_METERED = booleanPreferencesKey("video_precache_on_metered")
        val STICKER_PRECACHE_ENABLED = booleanPreferencesKey("sticker_precache_enabled")
        val STICKER_PRECACHE_ON_METERED = booleanPreferencesKey("sticker_precache_on_metered")
        val CHAT_IMAGE_CACHE_LIMIT_MB = intPreferencesKey("chat_image_cache_limit_mb")
        val VIDEO_CACHE_LIMIT_MB = intPreferencesKey("video_cache_limit_mb")
        val VOICE_CACHE_LIMIT_MB = intPreferencesKey("voice_cache_limit_mb")
        val DEVELOPER_ENABLED = booleanPreferencesKey("developer_enabled")
        val SHOW_UID_IN_CHAT = booleanPreferencesKey("show_uid_in_chat")
        val SHOW_LATENCY = booleanPreferencesKey("show_latency")
        val SHOW_AVATARS_IN_MESSAGES = booleanPreferencesKey("show_avatars_in_messages")
        val PINNED_REACTIONS = stringPreferencesKey("pinned_reactions")
        val RECENT_REACTIONS = stringPreferencesKey("recent_reactions")
        val LOG_LEVEL = stringPreferencesKey("log_level")
        val PUSH_METHOD = stringPreferencesKey("push_method")
        val VOICE_PLAYBACK_SPEED = stringPreferencesKey("voice_playback_speed")
        val SHOW_DIAGNOSTICS_ON_ERROR = booleanPreferencesKey("show_diagnostics_on_error")
        val COMPRESS_IMAGES = booleanPreferencesKey("compress_images")
        val LINK_OPEN_MODE = stringPreferencesKey("link_open_mode")
        val APP_LINKS_ENABLED = booleanPreferencesKey("app_links_enabled")
    }

    private companion object {
        /** 列表分隔符：表情符号中不会出现，用于在单个字符串中保序存储。 */
        const val LIST_SEPARATOR = "\u001F"
    }

    private val appContext = context.applicationContext
    private val prefs = appContext.settingsDataStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val settingsState: Flow<AppSettings> = prefs.data.map { p ->
        AppSettings(
            showAllTab = p[Keys.SHOW_ALL_TAB] ?: true,
            hideThreadsInAllTab = p[Keys.HIDE_THREADS_IN_ALL_TAB] ?: true,
            sortAllByLatest = p[Keys.SORT_ALL_BY_LATEST] ?: true,
            fontSizeKey = p[Keys.FONT_SIZE] ?: FontSizeOption.NORMAL.key,
            themeColor = p[Keys.THEME_COLOR] ?: ThemeColorOption.SYSTEM.key,
            customThemeColor = p[Keys.CUSTOM_THEME_COLOR] ?: "",
            themeMode = p[Keys.THEME_MODE] ?: ThemeModeOption.SYSTEM.key,
            language = p[Keys.LANGUAGE] ?: AppLanguage.SYSTEM.code,
            notificationsEnabled = p[Keys.NOTIFICATIONS_ENABLED] ?: true,
            persistentNotificationEnabled = p[Keys.PERSISTENT_NOTIFICATION_ENABLED] ?: true,
            batteryOptimizationPromptDismissed =
                p[Keys.BATTERY_OPTIMIZATION_PROMPT_DISMISSED] ?: false,
            enterToSend = p[Keys.ENTER_TO_SEND] ?: true,
            replyWithMention = p[Keys.REPLY_WITH_MENTION] ?: false,
            tapTitleToScrollTop = p[Keys.TAP_TITLE_SCROLL_TOP] ?: true,
            plusOneEnabled = p[Keys.PLUS_ONE_ENABLED] ?: false,
            videoPrecacheEnabled = p[Keys.VIDEO_PRECACHE_ENABLED] ?: true,
            videoPrecacheOnMetered = p[Keys.VIDEO_PRECACHE_ON_METERED] ?: true,
            stickerPrecacheEnabled = p[Keys.STICKER_PRECACHE_ENABLED] ?: true,
            stickerPrecacheOnMetered = p[Keys.STICKER_PRECACHE_ON_METERED] ?: false,
            chatImageCacheLimitMb = CacheLimits.normalizeMb(
                p[Keys.CHAT_IMAGE_CACHE_LIMIT_MB] ?: CacheLimits.DEFAULT_CHAT_IMAGE_MB,
            ),
            videoCacheLimitMb = CacheLimits.normalizeMb(
                p[Keys.VIDEO_CACHE_LIMIT_MB] ?: CacheLimits.DEFAULT_VIDEO_MB,
            ),
            voiceCacheLimitMb = CacheLimits.normalizeMb(
                p[Keys.VOICE_CACHE_LIMIT_MB] ?: CacheLimits.DEFAULT_VOICE_MB,
            ),
            developerEnabled = p[Keys.DEVELOPER_ENABLED] ?: false,
            showUidInChat = p[Keys.SHOW_UID_IN_CHAT] ?: false,
            showLatency = p[Keys.SHOW_LATENCY] ?: false,
            showAvatarsInMessages = p[Keys.SHOW_AVATARS_IN_MESSAGES] ?: true,
            compressImages = p[Keys.COMPRESS_IMAGES] ?: true,
            pinnedReactions = normalizePinnedReactions(
                decodeList(p[Keys.PINNED_REACTIONS]) ?: DEFAULT_PINNED_REACTIONS,
            ),
            recentReactions = normalizeRecentReactions(
                decodeList(p[Keys.RECENT_REACTIONS]) ?: DEFAULT_RECENT_REACTIONS,
            ),
            logLevel = p[Keys.LOG_LEVEL] ?: LogLevelOption.INFO.key,
            pushMethod = p[Keys.PUSH_METHOD] ?: PushMethodOption.AUTO.key,
            voicePlaybackSpeed = normalizeVoiceSpeed(p[Keys.VOICE_PLAYBACK_SPEED]),
            showDiagnosticsOnError = p[Keys.SHOW_DIAGNOSTICS_ON_ERROR] ?: false,
            linkOpenMode = p[Keys.LINK_OPEN_MODE] ?: LinkOpenModeOption.BROWSER.key,
            appLinksEnabled = p[Keys.APP_LINKS_ENABLED] ?: true,
        )
    }

    /** 非挂起场景（如 Activity.attachBaseContext 应用语言）读取的最近快照。 */
    @Volatile
    private var snapshot: AppSettings = runBlocking { settingsState.first() }

    init {
        AppLog.minLevel = LogLevelOption.from(snapshot.logLevel)
        scope.launch {
            settingsState.collect {
                snapshot = it
                AppLog.minLevel = LogLevelOption.from(it.logLevel)
            }
        }
    }

    suspend fun current(): AppSettings = settingsState.first()

    /**
     * 会话输入草稿。
     *
     * 存储键带上「服务器 host + 账号 uid」，同一设备切换账号不会看到上一个账号的草稿；
     * 值里除正文外还保留回复目标与被保存的时间。
     */
    suspend fun saveChatDraft(
        chatId: String,
        threadId: String?,
        text: String,
        replyToId: String? = null,
    ) {
        val key = draftKey(chatId, threadId)
        prefs.edit { store ->
            if (text.isBlank() && replyToId == null) {
                store.remove(key)
            } else {
                store[key] = ApiJson.instance.encodeToString(
                    ChatDraftState.serializer(),
                    ChatDraftState(
                        text = text,
                        replyToId = replyToId,
                        savedAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    /** 只取草稿正文（不关心回复上下文时的便捷入口）。 */
    suspend fun chatDraft(chatId: String, threadId: String?): String =
        chatDraftState(chatId, threadId).text

    /**
     * 取完整草稿：正文 + 回复目标 + 保存时间。
     *
     * 旧版本存的是裸文本，解码失败时按正文处理，不做数据迁移。
     */
    suspend fun chatDraftState(chatId: String, threadId: String?): ChatDraftState {
        val raw = prefs.data.first()[draftKey(chatId, threadId)].orEmpty()
        if (raw.isBlank()) return ChatDraftState()
        return runCatching {
            ApiJson.instance.decodeFromString(ChatDraftState.serializer(), raw)
        }.getOrElse { ChatDraftState(text = raw) }
    }

    private fun draftKey(chatId: String, threadId: String?): Preferences.Key<String> =
        stringPreferencesKey(
            "chat_draft_${draftAccountKey()}_${chatId}|${threadId.orEmpty()}",
        )

    /** 草稿的账号隔离键：服务器 host + uid，取不到时退化为固定前缀。 */
    private fun draftAccountKey(): String =
        runCatching { net.paigu.chahua.core.AppGraph.messageCacheAccount() }
            .getOrDefault("default")

    fun snapshot(): AppSettings = snapshot

    suspend fun setShowAllTab(enabled: Boolean) {
        prefs.edit { it[Keys.SHOW_ALL_TAB] = enabled }
        snapshot = snapshot.copy(showAllTab = enabled)
    }

    suspend fun setHideThreadsInAllTab(enabled: Boolean) {
        prefs.edit { it[Keys.HIDE_THREADS_IN_ALL_TAB] = enabled }
        snapshot = snapshot.copy(hideThreadsInAllTab = enabled)
    }

    suspend fun setSortAllByLatest(enabled: Boolean) {
        prefs.edit { it[Keys.SORT_ALL_BY_LATEST] = enabled }
        snapshot = snapshot.copy(sortAllByLatest = enabled)
    }

    suspend fun setFontSize(key: String) {
        val normalized = FontSizeOption.from(key).key
        prefs.edit { it[Keys.FONT_SIZE] = normalized }
        snapshot = snapshot.copy(fontSizeKey = normalized)
    }

    suspend fun setThemeColor(key: String) {
        val normalized = ThemeColorOption.from(key).key
        prefs.edit { it[Keys.THEME_COLOR] = normalized }
        snapshot = snapshot.copy(themeColor = normalized)
    }

    suspend fun setCustomThemeColor(hex: String) {
        val normalized = hex.trim().removePrefix("#")
        prefs.edit { it[Keys.CUSTOM_THEME_COLOR] = normalized }
        snapshot = snapshot.copy(customThemeColor = normalized)
    }

    suspend fun setThemeMode(key: String) {
        val normalized = ThemeModeOption.from(key).key
        prefs.edit { it[Keys.THEME_MODE] = normalized }
        snapshot = snapshot.copy(themeMode = normalized)
    }

    suspend fun setLanguage(code: String) {
        val normalized = AppLanguage.from(code).code
        prefs.edit { it[Keys.LANGUAGE] = normalized }
        snapshot = snapshot.copy(language = normalized)
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        prefs.edit { it[Keys.NOTIFICATIONS_ENABLED] = enabled }
        snapshot = snapshot.copy(notificationsEnabled = enabled)
    }

    suspend fun setPersistentNotificationEnabled(enabled: Boolean) {
        prefs.edit { it[Keys.PERSISTENT_NOTIFICATION_ENABLED] = enabled }
        snapshot = snapshot.copy(persistentNotificationEnabled = enabled)
    }

    suspend fun setBatteryOptimizationPromptDismissed(dismissed: Boolean) {
        prefs.edit { it[Keys.BATTERY_OPTIMIZATION_PROMPT_DISMISSED] = dismissed }
        snapshot = snapshot.copy(batteryOptimizationPromptDismissed = dismissed)
    }

    suspend fun setEnterToSend(enabled: Boolean) {
        prefs.edit { it[Keys.ENTER_TO_SEND] = enabled }
        snapshot = snapshot.copy(enterToSend = enabled)
    }

    suspend fun setReplyWithMention(enabled: Boolean) {
        prefs.edit { it[Keys.REPLY_WITH_MENTION] = enabled }
        snapshot = snapshot.copy(replyWithMention = enabled)
    }

    suspend fun setTapTitleToScrollTop(enabled: Boolean) {
        prefs.edit { it[Keys.TAP_TITLE_SCROLL_TOP] = enabled }
        snapshot = snapshot.copy(tapTitleToScrollTop = enabled)
    }

    suspend fun setPlusOneEnabled(enabled: Boolean) {
        prefs.edit { it[Keys.PLUS_ONE_ENABLED] = enabled }
        snapshot = snapshot.copy(plusOneEnabled = enabled)
    }

    suspend fun setVideoPrecacheEnabled(enabled: Boolean) {
        prefs.edit { it[Keys.VIDEO_PRECACHE_ENABLED] = enabled }
        snapshot = snapshot.copy(videoPrecacheEnabled = enabled)
    }

    suspend fun setVideoPrecacheOnMetered(enabled: Boolean) {
        prefs.edit { it[Keys.VIDEO_PRECACHE_ON_METERED] = enabled }
        snapshot = snapshot.copy(videoPrecacheOnMetered = enabled)
    }

    suspend fun setStickerPrecacheEnabled(enabled: Boolean) {
        prefs.edit { it[Keys.STICKER_PRECACHE_ENABLED] = enabled }
        snapshot = snapshot.copy(stickerPrecacheEnabled = enabled)
    }

    suspend fun setStickerPrecacheOnMetered(enabled: Boolean) {
        prefs.edit { it[Keys.STICKER_PRECACHE_ON_METERED] = enabled }
        snapshot = snapshot.copy(stickerPrecacheOnMetered = enabled)
    }

    suspend fun setChatImageCacheLimitMb(limitMb: Int) {
        val normalized = CacheLimits.normalizeMb(limitMb)
        prefs.edit { it[Keys.CHAT_IMAGE_CACHE_LIMIT_MB] = normalized }
        snapshot = snapshot.copy(chatImageCacheLimitMb = normalized)
    }

    suspend fun setVideoCacheLimitMb(limitMb: Int) {
        val normalized = CacheLimits.normalizeMb(limitMb)
        prefs.edit { it[Keys.VIDEO_CACHE_LIMIT_MB] = normalized }
        snapshot = snapshot.copy(videoCacheLimitMb = normalized)
    }

    suspend fun setVoiceCacheLimitMb(limitMb: Int) {
        val normalized = CacheLimits.normalizeMb(limitMb)
        prefs.edit { it[Keys.VOICE_CACHE_LIMIT_MB] = normalized }
        snapshot = snapshot.copy(voiceCacheLimitMb = normalized)
    }

    suspend fun setDeveloperEnabled(enabled: Boolean) {
        prefs.edit { it[Keys.DEVELOPER_ENABLED] = enabled }
        snapshot = snapshot.copy(developerEnabled = enabled)
    }

    suspend fun setShowUidInChat(enabled: Boolean) {
        prefs.edit { it[Keys.SHOW_UID_IN_CHAT] = enabled }
        snapshot = snapshot.copy(showUidInChat = enabled)
    }

    suspend fun setShowLatency(enabled: Boolean) {
        prefs.edit { it[Keys.SHOW_LATENCY] = enabled }
        snapshot = snapshot.copy(showLatency = enabled)
    }

    suspend fun setShowAvatarsInMessages(enabled: Boolean) {
        prefs.edit { it[Keys.SHOW_AVATARS_IN_MESSAGES] = enabled }
        snapshot = snapshot.copy(showAvatarsInMessages = enabled)
    }

    /** 发送前是否压缩图片。 */
    suspend fun setCompressImages(enabled: Boolean) {
        prefs.edit { it[Keys.COMPRESS_IMAGES] = enabled }
        snapshot = snapshot.copy(compressImages = enabled)
    }

    /** 链接打开方式（[LinkOpenModeOption.key]）。 */
    suspend fun setLinkOpenMode(key: String) {
        prefs.edit { it[Keys.LINK_OPEN_MODE] = key }
        snapshot = snapshot.copy(linkOpenMode = key)
    }

    /**
     * 站内链接总开关：偏好与组件状态一起写。
     *
     * 组件状态是系统级持久化的，重启/升级后仍然生效；关掉后浏览器点 `chahua.app`
     * 链接不会再有「用应用打开」的提示，直接打开网页。
     */
    suspend fun setAppLinksEnabled(enabled: Boolean) {
        prefs.edit { it[Keys.APP_LINKS_ENABLED] = enabled }
        AppLinksComponent.applyState(appContext, enabled)
        snapshot = snapshot.copy(appLinksEnabled = enabled)
    }

    /** 保存钉住的快捷表态（去重并限制最多 [MAX_PINNED_REACTIONS] 个）。 */
    suspend fun setPinnedReactions(reactions: List<String>) {
        val normalized = normalizePinnedReactions(reactions)
        prefs.edit { it[Keys.PINNED_REACTIONS] = encodeList(normalized) }
        snapshot = snapshot.copy(pinnedReactions = normalized)
    }

    /** 记录一次最近使用表态；钉住的表态不再重复记录。 */
    suspend fun addRecentReaction(emoji: String) {
        if (emoji.isBlank() || emoji in snapshot.pinnedReactions) return
        val normalized = normalizeRecentReactions(listOf(emoji) + snapshot.recentReactions)
        prefs.edit { it[Keys.RECENT_REACTIONS] = encodeList(normalized) }
        snapshot = snapshot.copy(recentReactions = normalized)
    }

    suspend fun setLogLevel(key: String) {
        val normalized = LogLevelOption.from(key).key
        prefs.edit { it[Keys.LOG_LEVEL] = normalized }
        snapshot = snapshot.copy(logLevel = normalized)
        AppLog.minLevel = LogLevelOption.from(normalized)
    }

    suspend fun setPushMethod(key: String) {
        val normalized = PushMethodOption.from(key).key
        prefs.edit { it[Keys.PUSH_METHOD] = normalized }
        snapshot = snapshot.copy(pushMethod = normalized)
    }

    /** 语音播放倍速：只接受 1.0 / 1.5 / 2.0，其他值回落到 1.0。 */
    suspend fun setVoicePlaybackSpeed(speed: Float) {
        val normalized = normalizeVoiceSpeed(speed.toString())
        prefs.edit { it[Keys.VOICE_PLAYBACK_SPEED] = normalized.toString() }
        snapshot = snapshot.copy(voicePlaybackSpeed = normalized)
    }

    suspend fun setShowDiagnosticsOnError(enabled: Boolean) {
        prefs.edit { it[Keys.SHOW_DIAGNOSTICS_ON_ERROR] = enabled }
        snapshot = snapshot.copy(showDiagnosticsOnError = enabled)
    }

    private fun normalizePinnedReactions(reactions: List<String>?): List<String> =
        reactions.orEmpty().distinct().filter { it.isNotBlank() }.take(MAX_PINNED_REACTIONS)

    private fun normalizeRecentReactions(reactions: List<String>?): List<String> =
        reactions.orEmpty().distinct().filter { it.isNotBlank() }.take(MAX_RECENT_REACTIONS)

    private fun encodeList(list: List<String>): String = list.joinToString(LIST_SEPARATOR)

private fun decodeList(value: String?): List<String>? =
    value?.takeIf { it.isNotEmpty() }?.split(LIST_SEPARATOR)
}

/** 当前设置和网络状态下，是否允许自动预缓存表情包。 */
fun AppSettings.shouldAutoPrecacheStickers(meteredNetwork: Boolean): Boolean =
    stickerPrecacheEnabled && (!meteredNetwork || stickerPrecacheOnMetered)

/** 语音倍速只允许 1.0 / 1.5 / 2.0。 */
internal fun normalizeVoiceSpeed(raw: String?): Float {
    val value = raw?.toFloatOrNull() ?: 1f
    return when {
        value >= 1.9f -> 2f
        value >= 1.4f -> 1.5f
        else -> 1f
    }
}

/** 按用户选择的语言包装 Context，使 stringResource 等读取对应语言资源。 */
object AppLocale {
    fun wrap(context: Context, languageCode: String): Context {
        val locale = parseLocale(languageCode) ?: return context
        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        return context.createConfigurationContext(config)
    }

    fun parseLocale(code: String): Locale? = when (code) {
        "zh-CN" -> Locale.SIMPLIFIED_CHINESE
        "zh-TW" -> Locale.TRADITIONAL_CHINESE
        "en" -> Locale.ENGLISH
        else -> null
    }
}
