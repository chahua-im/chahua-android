package net.paigu.chahua.ui.main

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.paigu.chahua.R
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.data.models.NotificationDefaultsResponse
import net.paigu.chahua.data.models.NotificationExceptionEntry

/** 通知分类（服务端 `GroupKind` 的序列化值）。 */
object NotificationCategory {
    const val GROUP = "group"
    const val DM = "dm"
}

/** 单个分类的例外列表状态。 */
data class NotificationCategoryState(
    val rows: List<NotificationExceptionEntry> = emptyList(),
    val totalCount: Long = 0,
    val nextCursor: String? = null,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val failed: Boolean = false,
)

data class NotificationSettingsUiState(
    val defaults: NotificationDefaultsResponse? = null,
    val defaultsLoading: Boolean = false,
    val defaultsFailed: Boolean = false,
    val defaultsSaving: Boolean = false,
    val categories: Map<String, NotificationCategoryState> = emptyMap(),
    /** 正在改设置的会话 ID。 */
    val busyChatId: String? = null,
    val clearingKind: String? = null,
    val message: String? = null,
) {
    fun category(kind: String): NotificationCategoryState =
        categories[kind] ?: NotificationCategoryState()
}

class NotificationSettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val api = AppGraph.api

    private val _uiState = MutableStateFlow(NotificationSettingsUiState())
    val uiState: StateFlow<NotificationSettingsUiState> = _uiState.asStateFlow()

    fun dismissMessage() {
        _uiState.value = _uiState.value.copy(message = null)
    }

    // ---- 账号默认值 ----

    fun loadDefaults() {
        if (_uiState.value.defaultsLoading) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(defaultsLoading = true, defaultsFailed = false)
            runCatching { api.notificationDefaults() }
                .onSuccess {
                    _uiState.value = _uiState.value.copy(defaultsLoading = false, defaults = it)
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(defaultsLoading = false, defaultsFailed = true)
                }
        }
    }

    /**
     * 设置某一类会话的默认通知开关。
     *
     * [enabled] 为 true 表示默认接收通知（服务端字段是「默认静音」，需取反）。
     */
    fun setDefault(kind: String, enabled: Boolean) {
        if (_uiState.value.defaultsSaving) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(defaultsSaving = true)
            runCatching {
                if (kind == NotificationCategory.GROUP) {
                    api.updateNotificationDefaults(groupMuted = !enabled)
                } else {
                    api.updateNotificationDefaults(directMuted = !enabled)
                }
            }
                .onSuccess { saved ->
                    _uiState.value = _uiState.value.copy(defaultsSaving = false, defaults = saved)
                    // 默认值变化会影响例外列表的判定（跟随默认的会话状态会变）。
                    loadCategory(kind, force = true)
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        defaultsSaving = false,
                        message = getString(R.string.notification_save_failed, it.message.orEmpty()),
                    )
                }
        }
    }

    // ---- 分类例外 ----

    fun loadCategory(kind: String, force: Boolean = false) {
        val current = _uiState.value.category(kind)
        if (current.loading) return
        if (!force && current.rows.isNotEmpty()) return
        viewModelScope.launch {
            updateCategory(kind) { it.copy(loading = true, failed = false) }
            runCatching { api.notificationExceptions(kind, limit = PAGE_SIZE) }
                .onSuccess { page ->
                    updateCategory(kind) {
                        it.copy(
                            loading = false,
                            rows = page.exceptions,
                            totalCount = page.totalCount,
                            nextCursor = page.nextCursor,
                        )
                    }
                }
                .onFailure {
                    updateCategory(kind) { it.copy(loading = false, failed = true) }
                }
        }
    }

    fun loadMore(kind: String) {
        val current = _uiState.value.category(kind)
        val cursor = current.nextCursor ?: return
        if (current.loading || current.loadingMore) return
        viewModelScope.launch {
            updateCategory(kind) { it.copy(loadingMore = true) }
            runCatching { api.notificationExceptions(kind, after = cursor, limit = PAGE_SIZE) }
                .onSuccess { page ->
                    updateCategory(kind) {
                        it.copy(
                            loadingMore = false,
                            rows = (it.rows + page.exceptions).distinctBy { row -> row.chatId },
                            totalCount = page.totalCount,
                            nextCursor = page.nextCursor,
                        )
                    }
                }
                .onFailure {
                    updateCategory(kind) { it.copy(loadingMore = false) }
                }
        }
    }

    /**
     * 修改单个会话的通知模式。
     *
     * 成功后立即刷新该分类列表：服务端会把「跟随默认」的会话从例外里移除。
     */
    fun setChatMode(chatId: String, kind: String, mode: String, durationSeconds: Long? = null) {
        if (_uiState.value.busyChatId != null) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(busyChatId = chatId)
            runCatching { api.updateChatNotificationSetting(chatId, mode, durationSeconds) }
                .onSuccess { saved ->
                    _uiState.value = _uiState.value.copy(busyChatId = null, message = null)
                    AppGraph.store.setChatMuted(chatId, saved.mutedUntil)
                    loadCategory(kind, force = true)
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        busyChatId = null,
                        message = getString(R.string.notification_save_failed, it.message.orEmpty()),
                    )
                }
        }
    }

    /** 清空某一类的所有例外（全部恢复跟随账号默认值）。 */
    fun clearCategory(kind: String) {
        if (_uiState.value.clearingKind != null) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(clearingKind = kind)
            runCatching { api.clearNotificationExceptions(kind) }
                .onSuccess { cleared ->
                    _uiState.value = _uiState.value.copy(clearingKind = null)
                    updateCategory(kind) {
                        it.copy(rows = emptyList(), totalCount = 0, nextCursor = null)
                    }
                    cleared.chatIds.forEach { chatId ->
                        AppGraph.store.setChatMuted(chatId, null)
                    }
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        clearingKind = null,
                        message = getString(R.string.notification_save_failed, it.message.orEmpty()),
                    )
                }
        }
    }

    private fun updateCategory(kind: String, transform: (NotificationCategoryState) -> NotificationCategoryState) {
        _uiState.value = _uiState.value.copy(
            categories = _uiState.value.categories + (kind to transform(_uiState.value.category(kind))),
        )
    }

    private fun getString(id: Int, vararg args: Any?): String =
        getApplication<Application>().getString(id, *args)

    private companion object {
        const val PAGE_SIZE = 20
    }
}
