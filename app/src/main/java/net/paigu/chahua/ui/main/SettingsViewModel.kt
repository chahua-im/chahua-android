package net.paigu.chahua.ui.main

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.core.BatteryOptimization
import net.paigu.chahua.R
import net.paigu.chahua.data.CacheLimits
import net.paigu.chahua.data.CacheCatalog
import net.paigu.chahua.data.UpdateChecker
import net.paigu.chahua.data.VideoCache
import net.paigu.chahua.data.VideoThumbnail
import net.paigu.chahua.data.VoiceCache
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
)

data class FriendVerificationUiState(
    val loading: Boolean = false,
    val saving: Boolean = false,
    val mode: String = "direct",
    val question: String = "",
    val message: String? = null,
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

    private val _friendVerificationState = MutableStateFlow(FriendVerificationUiState())
    val friendVerificationState: StateFlow<FriendVerificationUiState> =
        _friendVerificationState.asStateFlow()

    private val _updateState = MutableStateFlow(UpdateUiState())
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    val sessionState = AppGraph.session.sessionState
    val settingsState = AppGraph.settings.settingsState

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

    fun setPinnedReactions(reactions: List<String>) {
        viewModelScope.launch { AppGraph.settings.setPinnedReactions(reactions) }
    }

    fun setLogLevel(key: String) {
        viewModelScope.launch { AppGraph.settings.setLogLevel(key) }
    }

    /** 拉取当前用户的好友验证设置。 */
    fun loadFriendVerification() {
        if (_friendVerificationState.value.loading) return
        viewModelScope.launch {
            _friendVerificationState.value = _friendVerificationState.value.copy(
                loading = true,
                message = null,
            )
            runCatching { AppGraph.api.friendSettings() }
                .onSuccess { settings ->
                    _friendVerificationState.value = FriendVerificationUiState(
                        mode = settings.mode,
                        question = settings.question.orEmpty(),
                    )
                }
                .onFailure {
                    _friendVerificationState.value = _friendVerificationState.value.copy(
                        loading = false,
                        message = getString(R.string.friend_verification_load_failed),
                    )
                }
        }
    }

    /** 删除列表中的某个服务器；若删除的是当前地址则自动切换到剩余第一个并重连。 */
    fun removeServerUrl(url: String) {
        viewModelScope.launch {
            val wasActive = AppGraph.session.snapshot().serverUrl == url
            runCatching { AppGraph.session.removeServerUrl(url) }
                .onSuccess {
                    if (wasActive) {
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

    /** 保存好友验证设置（mode: direct | need_message | question | forbid）。 */
    fun saveFriendVerification(mode: String, question: String) {
        if (_friendVerificationState.value.saving) return
        viewModelScope.launch {
            _friendVerificationState.value = _friendVerificationState.value.copy(
                saving = true,
                mode = mode,
                question = question,
                message = null,
            )
            runCatching {
                AppGraph.api.updateFriendSettings(
                    mode = mode,
                    question = if (mode == "question") question.trim() else null,
                )
            }
                .onSuccess {
                    _friendVerificationState.value = _friendVerificationState.value.copy(
                        saving = false,
                        message = getString(R.string.friend_verification_saved),
                    )
                }
                .onFailure {
                    _friendVerificationState.value = _friendVerificationState.value.copy(
                        saving = false,
                        message = getString(R.string.friend_verification_save_failed, it.message),
                    )
                }
        }
    }

    fun dismissFriendVerificationMessage() {
        _friendVerificationState.value = _friendVerificationState.value.copy(message = null)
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
            withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
                // 视频缓存的索引在 databases/ 下：必须逐个删除资源（索引+分片一起清），
                // 再删缓存目录，最后重开，否则会留下"索引说已缓存、文件没了"的脏条目。
                VideoCache.clearAll()
                VoiceCache.clearAll()
                CacheCatalog.clear()
                AppGraph.imageLoader.diskCache?.clear()
                AppGraph.imageLoader.memoryCache?.clear()
                AppGraph.stableImageLoader.diskCache?.clear()
                AppGraph.stableImageLoader.memoryCache?.clear()
                VideoThumbnail.clearMemory()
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

    fun deleteCacheFile(entry: CacheFileEntry) {
        viewModelScope.launch {
            val deleted = runCatching {
                withContext(Dispatchers.IO) { CacheInventory.delete(getApplication(), entry) }
            }.getOrDefault(false)
            reloadCacheFiles(
                message = getString(
                    if (deleted) R.string.settings_cache_file_deleted else R.string.settings_cache_file_delete_failed,
                ),
            )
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
            AppGraph.session.clear()
            AppGraph.store.clear()
            _uiState.value = _uiState.value.copy(loggedOut = true)
        }
    }

    private suspend fun folderSize(file: File): Long = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext 0L
        file.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun getString(id: Int, vararg args: Any?): String =
        getApplication<Application>().getString(id, *args)
}
