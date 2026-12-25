package net.paigu.chahua.ui.main

import android.app.Application
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.core.BatteryOptimization
import net.paigu.chahua.R
import net.paigu.chahua.data.CacheLimits
import net.paigu.chahua.data.CacheCatalog
import net.paigu.chahua.data.LinkOpenModeOption
import net.paigu.chahua.data.SessionManager
import net.paigu.chahua.data.local.ChatListSyncClock
import net.paigu.chahua.data.UpdateChecker
import net.paigu.chahua.data.VideoCache
import net.paigu.chahua.data.VideoThumbnail
import net.paigu.chahua.data.VoiceCache
import net.paigu.chahua.ui.chat.components.VideoPlayback
import java.io.File

data class SettingsUiState(
    val message: String? = null,
    val loggedOut: Boolean = false,
)

data class CacheUiState(
    val totalBytes: Long = 0,
    val chatImageBytes: Long = 0,
    val stableImageBytes: Long = 0,
    val videoBytes: Long = 0,
    val voiceBytes: Long = 0,
    val computing: Boolean = false,
    val clearing: Boolean = false,
    val message: String? = null,
)

data class CacheFilesUiState(
    val entries: List<CacheFileEntry> = emptyList(),
    val loading: Boolean = false,
    val message: String? = null,
    val deleting: Boolean = false,
    val deleteCompleted: Int = 0,
    val deleteTotal: Int = 0,
)
data class UpdateUiState(
    val checking: Boolean = false,
    val updateAvailable: Boolean = false,
    val latestVersion: String = "",
    val releaseNotes: String = "",
    val downloadUrl: String = "",
    val message: String? = null,
)

class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private val _cacheState = MutableStateFlow(CacheUiState())
    val cacheState: StateFlow<CacheUiState> = _cacheState.asStateFlow()

    private val _cacheFilesState = MutableStateFlow(CacheFilesUiState())
    val cacheFilesState: StateFlow<CacheFilesUiState> = _cacheFilesState.asStateFlow()
    private val _updateState = MutableStateFlow(UpdateUiState())
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    /**
     * 已保存的账号列表（含当前账号）。
     *
     * 直接复用 [sessionState]：`SessionState.accounts` 已经带 active 标记，
     * 这样界面只有一个真相来源，不会出现列表和当前账号不同步。
     */
    val accountsState: StateFlow<List<SessionManager.AccountSummary>> = AppGraph.session.sessionState
        .map { it.accounts }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            AppGraph.session.snapshot().accounts,
        )

    val sessionState = AppGraph.session.sessionState
    val settingsState = AppGraph.settings.settingsState

    /** 开发者设置里展示的 FCM 状态。 */
    val pushDiagnostics = AppGraph.pushRegistration.diagnostics

    /** 添加一个 API 服务器到列表（不切换当前服务器）。 */
    fun addServerUrl(url: String) {
        viewModelScope.launch {
            runCatching { AppGraph.session.addServerUrl(url) }
                .onSuccess { added ->
                    _uiState.value = _uiState.value.copy(
                        message = getString(
                            if (added) R.string.settings_server_added else R.string.settings_server_exists,
                        ),
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        message = getString(R.string.settings_server_add_failed, it.message),
                    )
                }
        }
    }

    /** 切换到列表中的某个 API 服务器并重建实时连接。 */
    fun switchServerUrl(url: String) {
        viewModelScope.launch {
            runCatching {
                AppGraph.session.setServerUrl(url)
                // 换后端：旧服务器的同步游标与缓存消息都不可复用。
                runCatching { AppGraph.localCache.clearAll() }
                ChatListSyncClock.reset()
                AppGraph.messageSync.reset(clearPersisted = true)
                AppGraph.conversationWatches.reset()
                AppGraph.store.clear()
                AppGraph.engine.reconnectNow()
            }
                .onSuccess {
                    _uiState.value = _uiState.value.copy(
                        message = getString(R.string.settings_saved),
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        message = getString(R.string.settings_save_failed, it.message),
                    )
                }
        }
    }

    fun dismissMessage() {
        _uiState.value = _uiState.value.copy(message = null)
    }

    /**
     * 切换到同一设备上保存的另一个账号。
     *
     * 只清理「内存里的旧账号残留」：同步游标、会话监听、内存 store 与实时连接；
     * **不清消息磁盘缓存**——缓存目录本来就按 host+uid 隔离，切回来还能直接用。
     */
    fun switchAccount(key: String, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val target = AppGraph.session.snapshot().accounts.firstOrNull { it.key == key }
            val ok = runCatching {
                if (!AppGraph.session.switchAccount(key)) {
                    false
                } else {
                    AppGraph.messageSync.reset(clearPersisted = true)
                    AppGraph.conversationWatches.reset()
                    AppGraph.store.clear()
                    // 换账号后列表要用目标账号自己的缓存：新鲜度归零，重新走一次 restore/回源。
                    ChatListSyncClock.reset()
                    AppGraph.engine.reconnectNow()
                    // 切换后确保后台消息服务仍在运行（WebSocket 与推送都挂在它上面）；
                    // 服务启动失败不影响切换本身。
                    runCatching { AppGraph.startMessaging(getApplication()) }
                    true
                }
            }.getOrDefault(false)
            if (ok) {
                _uiState.value = _uiState.value.copy(message = getString(R.string.settings_saved))
                Toast.makeText(
                    getApplication(),
                    getString(R.string.accounts_switched, displayName(target)),
                    Toast.LENGTH_SHORT,
                ).show()
            } else {
                _uiState.value = _uiState.value.copy(
                    message = getString(R.string.accounts_switch_failed),
                )
                Toast.makeText(
                    getApplication(),
                    getString(R.string.accounts_switch_failed),
                    Toast.LENGTH_SHORT,
                ).show()
            }
            onDone(ok)
        }
    }

    /**
     * 从本机账号列表移除某个账号（「退出该账号」）。
     *
     * 移除当前账号时会话变成未登录，需要同样重建连接；移除其它账号不影响当前登录态，
     * 所以不做任何重置。
     */
    fun removeAccount(key: String) {
        viewModelScope.launch {
            val wasActive = AppGraph.session.snapshot().accounts
                .firstOrNull { it.key == key }?.active == true
            val remaining = runCatching { AppGraph.session.removeAccount(key) }.getOrDefault(-1)
            if (remaining < 0) {
                _uiState.value = _uiState.value.copy(
                    message = getString(R.string.accounts_switch_failed),
                )
                Toast.makeText(
                    getApplication(),
                    getString(R.string.accounts_switch_failed),
                    Toast.LENGTH_SHORT,
                ).show()
                return@launch
            }
            if (wasActive) {
                AppGraph.messageSync.reset(clearPersisted = true)
                AppGraph.conversationWatches.reset()
                AppGraph.store.clear()
                ChatListSyncClock.reset()
                AppGraph.engine.reconnectNow()
                if (remaining == 0) {
                    _uiState.value = _uiState.value.copy(loggedOut = true)
                    return@launch
                }
            }
            _uiState.value = _uiState.value.copy(message = getString(R.string.accounts_removed))
        }
    }

    /** 账号显示名：昵称为空时退回占位文案，避免 Toast / 列表出现空白。 */
    private fun displayName(account: SessionManager.AccountSummary?): String {
        val name = account?.username?.trim().orEmpty()
        return name.ifEmpty { getString(R.string.accounts_unknown_user) }
    }

    fun setShowAllTab(enabled: Boolean) {
        viewModelScope.launch { AppGraph.settings.setShowAllTab(enabled) }
    }

    fun setHideThreadsInAllTab(enabled: Boolean) {
        viewModelScope.launch { AppGraph.settings.setHideThreadsInAllTab(enabled) }
    }

    fun setSortAllByLatest(enabled: Boolean) {
        viewModelScope.launch { AppGraph.settings.setSortAllByLatest(enabled) }
    }

    fun setFontSize(key: String) {
        viewModelScope.launch { AppGraph.settings.setFontSize(key) }
    }

    fun setThemeColor(key: String) {
        viewModelScope.launch { AppGraph.settings.setThemeColor(key) }
    }

    fun setThemeMode(key: String) {
        viewModelScope.launch { AppGraph.settings.setThemeMode(key) }
    }

    fun setCustomThemeColor(hex: String) {
        viewModelScope.launch {
            AppGraph.settings.setCustomThemeColor(hex)
            AppGraph.settings.setThemeColor("custom")
        }
    }

    fun setLanguage(code: String, onApplied: (() -> Unit)? = null) {
        viewModelScope.launch {
            AppGraph.settings.setLanguage(code)
            onApplied?.invoke()
        }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { AppGraph.settings.setNotificationsEnabled(enabled) }
    }

    /** 常驻通知开关：只控制通知栏常驻通知的显示/隐藏，后台服务与推送不受影响。 */
    fun setPersistentNotificationEnabled(enabled: Boolean) {
        viewModelScope.launch {
            AppGraph.settings.setPersistentNotificationEnabled(enabled)
            AppGraph.setPersistentNotification(getApplication(), enabled)
        }
    }

    /** 调起系统授权框，请求允许应用忽略电池优化。 */
    fun requestIgnoreBatteryOptimization() {
        BatteryOptimization.requestIgnore(getApplication())
    }

    /** 检查 GitHub 最新版本；有更新时弹窗提示，无更新/失败时用 Toast 提示。 */
    fun checkForUpdates() {
        if (_updateState.value.checking) return
        viewModelScope.launch {
            _updateState.value = _updateState.value.copy(checking = true, message = null)
            runCatching { UpdateChecker.checkLatest() }
                .onSuccess { result ->
                    _updateState.value = _updateState.value.copy(
                        checking = false,
                        updateAvailable = result.available,
                        latestVersion = result.latestVersion,
                        releaseNotes = result.releaseNotes,
                        downloadUrl = result.downloadUrl,
                        message = if (result.available) {
                            null
                        } else {
                            getString(R.string.update_already_latest)
                        },
                    )
                }
                .onFailure {
                    _updateState.value = _updateState.value.copy(
                        checking = false,
                        message = getString(R.string.update_check_failed),
                    )
                }
        }
    }

    fun dismissUpdateDialog() {
        _updateState.value = _updateState.value.copy(updateAvailable = false)
    }

    fun dismissUpdateMessage() {
        _updateState.value = _updateState.value.copy(message = null)
    }

    fun setEnterToSend(enabled: Boolean) {
        viewModelScope.launch { AppGraph.settings.setEnterToSend(enabled) }
    }

    fun setReplyWithMention(enabled: Boolean) {
        viewModelScope.launch { AppGraph.settings.setReplyWithMention(enabled) }
    }

    fun setTapTitleToScrollTop(enabled: Boolean) {
        viewModelScope.launch { AppGraph.settings.setTapTitleToScrollTop(enabled) }
    }

    fun setPlusOneEnabled(enabled: Boolean) {
        viewModelScope.launch { AppGraph.settings.setPlusOneEnabled(enabled) }
    }

    fun setVideoPrecacheEnabled(enabled: Boolean) {
        viewModelScope.launch { AppGraph.settings.setVideoPrecacheEnabled(enabled) }
    }

    fun setVideoPrecacheOnMetered(enabled: Boolean) {
        viewModelScope.launch { AppGraph.settings.setVideoPrecacheOnMetered(enabled) }
    }

    fun setStickerPrecacheEnabled(enabled: Boolean) {
        viewModelScope.launch {
            AppGraph.settings.setStickerPrecacheEnabled(enabled)
            AppGraph.applyStickerPrecacheSettings()
        }
    }

    fun setStickerPrecacheOnMetered(enabled: Boolean) {
        viewModelScope.launch {
            AppGraph.settings.setStickerPrecacheOnMetered(enabled)
            AppGraph.applyStickerPrecacheSettings()
        }
    }

    fun setDeveloperEnabled(enabled: Boolean) {
        viewModelScope.launch { AppGraph.settings.setDeveloperEnabled(enabled) }
    }

    fun setShowUidInChat(enabled: Boolean) {
        viewModelScope.launch { AppGraph.settings.setShowUidInChat(enabled) }
    }

    fun setShowLatency(enabled: Boolean) {
        viewModelScope.launch { AppGraph.settings.setShowLatency(enabled) }
    }

    fun setShowAvatarsInMessages(enabled: Boolean) {
        viewModelScope.launch { AppGraph.settings.setShowAvatarsInMessages(enabled) }
    }

    fun setCompressImages(enabled: Boolean) {
        viewModelScope.launch { AppGraph.settings.setCompressImages(enabled) }
    }

    fun setLinkOpenMode(mode: LinkOpenModeOption) {
        viewModelScope.launch { AppGraph.settings.setLinkOpenMode(mode.key) }
    }

    fun setAppLinksEnabled(enabled: Boolean) {
        viewModelScope.launch { AppGraph.settings.setAppLinksEnabled(enabled) }
    }

    fun setPinnedReactions(reactions: List<String>) {
        viewModelScope.launch { AppGraph.settings.setPinnedReactions(reactions) }
    }

    fun setLogLevel(key: String) {
        viewModelScope.launch { AppGraph.settings.setLogLevel(key) }
    }

    /** 高级设置：出错时是否把脱敏诊断写入应用日志。 */
    fun setShowDiagnosticsOnError(enabled: Boolean) {
        viewModelScope.launch { AppGraph.settings.setShowDiagnosticsOnError(enabled) }
    }

    /** 生成一份可复制的脱敏诊断（不包含任何凭据或消息内容）。 */
    fun diagnosticsReport(): String = net.paigu.chahua.data.Diagnostics.format(
        net.paigu.chahua.data.Diagnostics.collect(),
    )

    /** 切换推送方式：立即对齐服务端订阅（仅 WebSocket 会退订 FCM）。 */
    fun setPushMethod(key: String) {
        viewModelScope.launch {
            AppGraph.settings.setPushMethod(key)
            runCatching { AppGraph.pushRegistration.applyMethod() }
                .onSuccess {
                    _uiState.value = _uiState.value.copy(message = getString(R.string.settings_saved))
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        message = getString(R.string.settings_save_failed, it.message),
                    )
                }
        }
    }

    /** 打开开发者设置时刷新展示状态（复用已缓存令牌，不重复请求 FCM）。 */
    fun loadPushDiagnostics() {
        viewModelScope.launch { AppGraph.pushRegistration.refresh(forceTokenFetch = false) }
    }

    /** 重新拉取 FCM 令牌并刷新展示状态（会触发一次 FCM 注册）。 */
    fun refreshPushDiagnostics() {
        viewModelScope.launch { AppGraph.pushRegistration.refresh(forceTokenFetch = true) }
    }

    /** 用当前令牌重新上报订阅，用于后台订阅被清理后的恢复。 */
    fun reRegisterPush() {
        viewModelScope.launch {
            AppGraph.pushRegistration.registerIfPossible(force = true)
            AppGraph.pushRegistration.refresh()
        }
    }

    /** 删除列表中的某个服务器；若删除的是当前地址则自动切换到剩余第一个并重连。 */
    fun removeServerUrl(url: String) {
        viewModelScope.launch {
            val wasActive = AppGraph.session.snapshot().serverUrl == url
            runCatching { AppGraph.session.removeServerUrl(url) }
                .onSuccess {
                    if (wasActive) {
                        runCatching { AppGraph.localCache.clearAll() }
                        ChatListSyncClock.reset()
                        AppGraph.messageSync.reset(clearPersisted = true)
                        AppGraph.conversationWatches.reset()
                        AppGraph.store.clear()
                        AppGraph.engine.reconnectNow()
                        _uiState.value = _uiState.value.copy(
                            message = getString(R.string.settings_saved),
                        )
                    } else {
                        _uiState.value = _uiState.value.copy(
                            message = getString(R.string.settings_server_removed),
                        )
                    }
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        message = getString(R.string.settings_server_add_failed, it.message),
                    )
                }
        }
    }

    fun loadCacheSize() {
        viewModelScope.launch {
            _cacheState.value = _cacheState.value.copy(computing = true, message = null)
            val app = getApplication<Application>()
            val total = folderSize(app.cacheDir)
            val chatImages = AppGraph.imageLoader.diskCache?.size ?: 0L
            val stableImages = AppGraph.stableImageLoader.diskCache?.size ?: 0L
            val video = VideoCache.cacheSpace()
            val voice = VoiceCache.cacheSpace()
            _cacheState.value = _cacheState.value.copy(
                totalBytes = total,
                chatImageBytes = chatImages,
                stableImageBytes = stableImages,
                videoBytes = video,
                voiceBytes = voice,
                computing = false,
            )
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            _cacheState.value = _cacheState.value.copy(clearing = true, message = null)
            VideoPlayback.onCacheInvalidated()
            withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
                // 视频缓存的索引在 databases/ 下：必须逐个删除资源（索引+分片一起清），
                // 再删缓存目录，最后重开，否则会留下"索引说已缓存、文件没了"的脏条目。
                VideoCache.clearAll()
                VoiceCache.clearAll()
                CacheCatalog.clear()
                AppGraph.localCache.clearAll()
                ChatListSyncClock.reset()
                AppGraph.imageLoader.diskCache?.clear()
                AppGraph.imageLoader.memoryCache?.clear()
                AppGraph.stableImageLoader.diskCache?.clear()
                AppGraph.stableImageLoader.memoryCache?.clear()
                VideoThumbnail.clearMemory()
                CachePreviewLoader.clearMemory()
                app.cacheDir.listFiles()?.forEach { child ->
                    child.deleteRecursively()
                }
                VideoCache.reopen(app)
            }
            loadCacheSize()
            _cacheState.value = _cacheState.value.copy(
                clearing = false,
                message = getString(R.string.settings_cache_cleared),
            )
        }
    }

    fun dismissCacheMessage() {
        _cacheState.value = _cacheState.value.copy(message = null)
    }

    fun loadCacheFiles() {
        viewModelScope.launch {
            _cacheFilesState.value = _cacheFilesState.value.copy(loading = true, message = null)
            runCatching {
                withContext(Dispatchers.IO) { CacheInventory.list(getApplication()) }
            }.onSuccess { entries ->
                _cacheFilesState.value = CacheFilesUiState(entries = entries, loading = false)
            }.onFailure { error ->
                _cacheFilesState.value = _cacheFilesState.value.copy(
                    loading = false,
                    message = getString(R.string.settings_cache_files_load_failed, error.message),
                )
            }
        }
    }

    fun deleteCacheFile(
        entry: CacheFileEntry,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        viewModelScope.launch {
            val deleted = runCatching {
                withContext(Dispatchers.IO) { CacheInventory.delete(getApplication(), entry) }
            }.getOrDefault(false)
            CachePreviewLoader.invalidate(entry.id)
            reloadCacheFiles(
                message = getString(
                    if (deleted) R.string.settings_cache_file_deleted else R.string.settings_cache_file_delete_failed,
                ),
            )
            loadCacheSize()
            onResult?.invoke(deleted)
        }
    }

    /** 多选删除：后台逐项走原有删除入口，主线程更新进度；部分失败不会伪装成全部成功。 */
    fun deleteCacheFiles(entries: List<CacheFileEntry>) {
        if (entries.isEmpty()) return
        viewModelScope.launch {
            _cacheFilesState.update {
                it.copy(
                    deleting = true,
                    deleteCompleted = 0,
                    deleteTotal = entries.size,
                    message = null,
                )
            }
            var deleted = 0
            var failed = 0
            entries.forEachIndexed { index, entry ->
                val ok = runCatching {
                    withContext(Dispatchers.IO) {
                        CacheInventory.delete(getApplication(), entry)
                    }
                }.getOrDefault(false)
                if (ok) {
                    deleted++
                    CachePreviewLoader.invalidate(entry.id)
                } else {
                    failed++
                }
                _cacheFilesState.update { it.copy(deleteCompleted = index + 1) }
            }
            val message = if (failed == 0) {
                getString(R.string.settings_cache_files_bulk_deleted, deleted)
            } else {
                getString(R.string.settings_cache_files_bulk_deleted_partial, deleted, failed)
            }
            reloadCacheFiles(message)
            loadCacheSize()
        }
    }

    fun deleteCacheCategory(category: CacheCategory) {
        viewModelScope.launch {
            val count = runCatching {
                withContext(Dispatchers.IO) {
                    CacheInventory.deleteCategory(getApplication(), category)
                }
            }.getOrDefault(0)
            CachePreviewLoader.clearMemory()
            reloadCacheFiles(
                message = getString(R.string.settings_cache_category_deleted, count),
            )
            loadCacheSize()
        }
    }

    fun dismissCacheFilesMessage() {
        _cacheFilesState.value = _cacheFilesState.value.copy(message = null)
    }

    private suspend fun reloadCacheFiles(message: String?) {
        val entries = runCatching {
            withContext(Dispatchers.IO) { CacheInventory.list(getApplication()) }
        }.getOrDefault(emptyList())
        _cacheFilesState.value = CacheFilesUiState(
            entries = entries,
            loading = false,
            message = message,
        )
    }

    /** 保存并立即应用聊天图片缓存上限（MB）。 */
    fun setChatImageCacheLimitMb(limitMb: Int) {
        val normalized = CacheLimits.normalizeMb(limitMb)
        viewModelScope.launch {
            runCatching {
                AppGraph.settings.setChatImageCacheLimitMb(normalized)
                withContext(Dispatchers.IO) { AppGraph.applyChatImageCacheLimit() }
            }.onSuccess {
                loadCacheSize()
            }.onFailure {
                _cacheState.value = _cacheState.value.copy(
                    message = getString(R.string.settings_cache_limit_apply_failed, it.message),
                )
            }
        }
    }

    /** 保存并立即应用视频缓存上限（MB）。 */
    fun setVideoCacheLimitMb(limitMb: Int) {
        val normalized = CacheLimits.normalizeMb(limitMb)
        viewModelScope.launch {
            runCatching {
                AppGraph.settings.setVideoCacheLimitMb(normalized)
                VideoPlayback.onCacheInvalidated()
                withContext(Dispatchers.IO) { AppGraph.applyVideoCacheLimit() }
            }.onSuccess {
                loadCacheSize()
            }.onFailure {
                _cacheState.value = _cacheState.value.copy(
                    message = getString(R.string.settings_cache_limit_apply_failed, it.message),
                )
            }
        }
    }

    /** 保存并立即应用语音缓存上限（MB）。 */
    fun setVoiceCacheLimitMb(limitMb: Int) {
        val normalized = CacheLimits.normalizeMb(limitMb)
        viewModelScope.launch {
            runCatching {
                AppGraph.settings.setVoiceCacheLimitMb(normalized)
                withContext(Dispatchers.IO) { AppGraph.applyVoiceCacheLimit() }
            }.onSuccess {
                loadCacheSize()
            }.onFailure {
                _cacheState.value = _cacheState.value.copy(
                    message = getString(R.string.settings_cache_limit_apply_failed, it.message),
                )
            }
        }
    }

    fun logout() {
        viewModelScope.launch {
            AppGraph.stopMessaging(getApplication())
            // 先退订推送再清会话（退订请求需要当前登录态），失败不影响退出。
            runCatching { AppGraph.pushRegistration.unregister() }
            val cacheAccount = AppGraph.messageCacheAccount()
            runCatching { AppGraph.localCache.clearAccount(cacheAccount) }
            ChatListSyncClock.reset()
            AppGraph.messageSync.reset(clearPersisted = true)
            AppGraph.conversationWatches.reset()
            AppGraph.session.clear()
            AppGraph.store.clear()
            // 退出登录只退出「当前这个账号」：本机还有别的账号时，直接把最近添加的
            // 那个恢复成登录态，不用回登录页重新输入密码；没有别的账号才跳登录页。
            val remaining = AppGraph.session.snapshot().accounts
            val next = remaining.lastOrNull()
            val switched = next != null &&
                runCatching { AppGraph.session.switchAccount(next.key) }.getOrDefault(false)
            if (next != null && switched) {
                AppGraph.messageSync.reset(clearPersisted = true)
                AppGraph.conversationWatches.reset()
                AppGraph.store.clear()
                AppGraph.engine.reconnectNow()
                // 退出时先停了后台服务，切到剩余账号后要把它重新拉起来。
                runCatching { AppGraph.startMessaging(getApplication()) }
                // 新账号还没有推送订阅，顺手补一次（失败静默，不影响切换）。
                runCatching { AppGraph.pushRegistration.registerIfPossible(force = true) }
                Toast.makeText(
                    getApplication(),
                    getString(R.string.accounts_switched, displayName(next)),
                    Toast.LENGTH_SHORT,
                ).show()
            } else {
                _uiState.value = _uiState.value.copy(loggedOut = true)
            }
        }
    }

    private suspend fun folderSize(file: File): Long = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext 0L
        file.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun getString(id: Int, vararg args: Any?): String =
        getApplication<Application>().getString(id, *args)
}
