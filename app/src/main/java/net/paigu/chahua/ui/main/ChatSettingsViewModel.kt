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

data class ChatSettingsUiState(
    val loading: Boolean = false,
    val failed: Boolean = false,
    val saving: Boolean = false,
    val showMembershipMessages: Boolean = true,
    val showUnreadMessageCount: Boolean = false,
    val message: String? = null,
)

/**
 * 账号级聊天显示偏好（跨设备同步）。
 *
 * 真值在服务端 `user_extra`：本地只在会话里缓存最近一次 `GET /users/me` 的结果，
 * 每次打开页面都重新拉一次，避免多设备改设置后本地视图过期。
 */
class ChatSettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val api = AppGraph.api

    private val _uiState = MutableStateFlow(ChatSettingsUiState())
    val uiState: StateFlow<ChatSettingsUiState> = _uiState.asStateFlow()

    fun load() {
        if (_uiState.value.loading) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(loading = true, failed = false)
            runCatching { api.me() }
                .onSuccess { me ->
                    runCatching { AppGraph.session.setMe(me) }
                    _uiState.value = _uiState.value.copy(
                        loading = false,
                        showMembershipMessages = me.showMembershipMessages,
                        showUnreadMessageCount = me.showUnreadMessageCount,
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(loading = false, failed = true)
                }
        }
    }

    /** 群里是否显示成员进出消息。 */
    fun setShowMembershipMessages(enabled: Boolean) {
        val current = _uiState.value
        if (current.saving) return
        viewModelScope.launch {
            _uiState.value = current.copy(saving = true, showMembershipMessages = enabled)
            runCatching { api.updateChatSettings(showMembershipMessages = enabled) }
                .onSuccess { saved ->
                    _uiState.value = _uiState.value.copy(
                        saving = false,
                        showMembershipMessages = saved.showMembershipMessages,
                        showUnreadMessageCount = saved.showUnreadMessageCount,
                    )
                    refreshMe()
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        saving = false,
                        showMembershipMessages = current.showMembershipMessages,
                        message = getString(R.string.settings_save_failed, it.message.orEmpty()),
                    )
                }
        }
    }

    /** 未读口径：true 按消息条数，false 按会话数。 */
    fun setShowUnreadMessageCount(enabled: Boolean) {
        val current = _uiState.value
        if (current.saving) return
        viewModelScope.launch {
            _uiState.value = current.copy(saving = true, showUnreadMessageCount = enabled)
            runCatching { api.updateChatSettings(showUnreadMessageCount = enabled) }
                .onSuccess { saved ->
                    _uiState.value = _uiState.value.copy(
                        saving = false,
                        showMembershipMessages = saved.showMembershipMessages,
                        showUnreadMessageCount = saved.showUnreadMessageCount,
                    )
                    refreshMe()
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        saving = false,
                        showUnreadMessageCount = current.showUnreadMessageCount,
                        message = getString(R.string.settings_save_failed, it.message.orEmpty()),
                    )
                }
        }
    }

    fun dismissMessage() {
        _uiState.value = _uiState.value.copy(message = null)
    }

    /** 把合并后的账号快照写回会话，让依赖 `me` 的页面（角标口径等）同步。 */
    private suspend fun refreshMe() {
        runCatching { AppGraph.session.setMe(api.me()) }
    }

    private fun getString(id: Int, vararg args: Any?): String =
        getApplication<Application>().getString(id, *args)
}
