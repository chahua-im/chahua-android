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
import net.paigu.chahua.data.models.BlockEntry
import net.paigu.chahua.data.models.MemberSummaryDto
import net.paigu.chahua.data.models.PresenceSettingsResponse
import net.paigu.chahua.data.models.PrivacyException
import net.paigu.chahua.data.models.ReadReceiptSettingsResponse

/** 隐私例外类别（服务端 `PrivacyExceptionKind` 的序列化值）。 */
object PrivacyExceptionKind {
    const val PRESENCE = "presence"
    const val READ_RECEIPTS = "readReceipts"
}

data class PrivacyUiState(
    val loadingHome: Boolean = false,
    val blocksLoading: Boolean = false,
    val blocks: List<BlockEntry> = emptyList(),
    val blocksFailed: Boolean = false,
    /** 好友验证模式（隐私首页摘要用）：direct | need_message | question | forbid。 */
    val friendMode: String? = null,
    val presence: PresenceSettingsResponse? = null,
    val presenceLoading: Boolean = false,
    val presenceFailed: Boolean = false,
    val presenceSaving: Boolean = false,
    val receipt: ReadReceiptSettingsResponse? = null,
    val receiptLoading: Boolean = false,
    val receiptFailed: Boolean = false,
    val receiptSaving: Boolean = false,
    /** key 为 [PrivacyExceptionKind]；null 表示尚未加载。 */
    val exceptions: Map<String, List<PrivacyException>> = emptyMap(),
    val exceptionsFailed: Map<String, Boolean> = emptyMap(),
    /** 正在保存的操作 key（类别 + uid，见 [exceptionBusyKey]）。 */
    val exceptionBusy: Set<String> = emptySet(),
    val friends: List<MemberSummaryDto> = emptyList(),
    val friendsLoading: Boolean = false,
    val friendsFailed: Boolean = false,
    val message: String? = null,
)

class PrivacyViewModel(application: Application) : AndroidViewModel(application) {

    private val api = AppGraph.api

    private val _uiState = MutableStateFlow(PrivacyUiState())
    val uiState: StateFlow<PrivacyUiState> = _uiState.asStateFlow()

    /** 首页四行摘要各自独立加载，任一失败不影响其它行。 */
    fun loadHome() {
        loadBlocks()
        loadFriendMode()
        loadPresence()
        loadReceipt()
    }

    fun dismissMessage() {
        _uiState.value = _uiState.value.copy(message = null)
    }

    // ---- 拉黑 ----

    fun loadBlocks() {
        if (_uiState.value.blocksLoading) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(blocksLoading = true, blocksFailed = false)
            runCatching { api.blocks().blocks }
                .onSuccess {
                    _uiState.value = _uiState.value.copy(
                        blocksLoading = false,
                        blocks = it,
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(blocksLoading = false, blocksFailed = true)
                }
        }
    }

    fun unblock(uid: Int) {
        val key = exceptionBusyKey("block", uid)
        if (key in _uiState.value.exceptionBusy) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(exceptionBusy = _uiState.value.exceptionBusy + key)
            runCatching { api.unblockUser(uid) }
                .onSuccess {
                    _uiState.value = _uiState.value.copy(
                        exceptionBusy = _uiState.value.exceptionBusy - key,
                        blocks = _uiState.value.blocks.filterNot { it.user.uid == uid },
                        message = getString(R.string.privacy_unblocked),
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        exceptionBusy = _uiState.value.exceptionBusy - key,
                        message = getString(R.string.privacy_save_failed, it.message.orEmpty()),
                    )
                }
        }
    }

    private fun loadFriendMode() {
        viewModelScope.launch {
            runCatching { api.friendSettings().mode }
                .onSuccess { mode -> _uiState.value = _uiState.value.copy(friendMode = mode) }
        }
    }

    // ---- 在线状态 / 已读回执 ----

    fun loadPresence() {
        if (_uiState.value.presenceLoading) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(presenceLoading = true, presenceFailed = false)
            runCatching { api.presenceSettings() }
                .onSuccess { _uiState.value = _uiState.value.copy(presenceLoading = false, presence = it) }
                .onFailure {
                    _uiState.value = _uiState.value.copy(presenceLoading = false, presenceFailed = true)
                }
            loadExceptions(PrivacyExceptionKind.PRESENCE)
        }
    }

    fun setPresenceVisibility(visibility: String) {
        val current = _uiState.value
        if (current.presenceSaving) return
        viewModelScope.launch {
            _uiState.value = current.copy(
                presenceSaving = true,
                presence = current.presence?.copy(visibility = visibility),
            )
            runCatching { api.updatePresenceSettings(visibility) }
                .onSuccess { saved ->
                    _uiState.value = _uiState.value.copy(presenceSaving = false, presence = saved)
                    // 可见性变化会影响已缓存的在线状态：立刻重取快照。
                    AppGraph.presence.refresh()
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        presenceSaving = false,
                        presence = current.presence,
                        message = getString(R.string.privacy_save_failed, it.message.orEmpty()),
                    )
                }
        }
    }

    fun loadReceipt() {
        if (_uiState.value.receiptLoading) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(receiptLoading = true, receiptFailed = false)
            runCatching { api.readReceiptSettings() }
                .onSuccess { _uiState.value = _uiState.value.copy(receiptLoading = false, receipt = it) }
                .onFailure {
                    _uiState.value = _uiState.value.copy(receiptLoading = false, receiptFailed = true)
                }
            loadExceptions(PrivacyExceptionKind.READ_RECEIPTS)
        }
    }

    fun setReceiptVisibility(visibility: String) {
        val current = _uiState.value
        if (current.receiptSaving) return
        viewModelScope.launch {
            _uiState.value = current.copy(
                receiptSaving = true,
                receipt = current.receipt?.copy(visibility = visibility),
            )
            runCatching { api.updateReadReceiptSettings(visibility) }
                .onSuccess { saved ->
                    _uiState.value = _uiState.value.copy(receiptSaving = false, receipt = saved)
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        receiptSaving = false,
                        receipt = current.receipt,
                        message = getString(R.string.privacy_save_failed, it.message.orEmpty()),
                    )
                }
        }
    }

    // ---- 隐私例外 ----

    fun loadExceptions(kind: String) {
        viewModelScope.launch {
            runCatching { api.privacyExceptions(kind).exceptions }
                .onSuccess {
                    _uiState.value = _uiState.value.copy(
                        exceptions = _uiState.value.exceptions + (kind to it),
                        exceptionsFailed = _uiState.value.exceptionsFailed - kind,
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        exceptionsFailed = _uiState.value.exceptionsFailed + (kind to true),
                    )
                }
        }
    }

    /**
     * 设置/取消某个好友的例外。
     *
     * [share] 为 null 表示删除例外（恢复跟随全局策略）。
     */
    fun setException(kind: String, user: MemberSummaryDto, share: Boolean?) {
        val key = exceptionBusyKey(kind, user.uid)
        if (key in _uiState.value.exceptionBusy) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(exceptionBusy = _uiState.value.exceptionBusy + key)
            val override = when (share) {
                null -> "inherit"
                true -> "share"
                false -> "hide"
            }
            runCatching {
                if (kind == PrivacyExceptionKind.PRESENCE) {
                    api.updateFriendPresenceOverride(user.uid, override)
                } else {
                    api.updateFriendReadReceiptOverride(user.uid, override)
                }
            }
                .onSuccess {
                    val rows = _uiState.value.exceptions[kind].orEmpty()
                    val next = rows.filterNot { it.user.uid == user.uid } +
                        listOfNotNull(share?.let { PrivacyException(user = user, share = it) })
                    _uiState.value = _uiState.value.copy(
                        exceptionBusy = _uiState.value.exceptionBusy - key,
                        exceptions = _uiState.value.exceptions + (kind to next.sortedBy { it.user.uid }),
                    )
                    // 在线状态例外会影响已缓存的可见性；已读回执由服务端事件逐 DM 失效。
                    if (kind == PrivacyExceptionKind.PRESENCE) AppGraph.presence.refresh()
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        exceptionBusy = _uiState.value.exceptionBusy - key,
                        message = getString(R.string.privacy_save_failed, it.message.orEmpty()),
                    )
                }
        }
    }

    fun clearExceptions(kind: String) {
        if ("clear:$kind" in _uiState.value.exceptionBusy) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                exceptionBusy = _uiState.value.exceptionBusy + "clear:$kind",
            )
            runCatching { api.clearPrivacyExceptions(kind) }
                .onSuccess {
                    _uiState.value = _uiState.value.copy(
                        exceptionBusy = _uiState.value.exceptionBusy - "clear:$kind",
                        exceptions = _uiState.value.exceptions + (kind to emptyList()),
                    )
                    if (kind == PrivacyExceptionKind.PRESENCE) AppGraph.presence.refresh()
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        exceptionBusy = _uiState.value.exceptionBusy - "clear:$kind",
                        message = getString(R.string.privacy_save_failed, it.message.orEmpty()),
                    )
                }
        }
    }

    fun loadFriends() {
        if (_uiState.value.friendsLoading) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(friendsLoading = true, friendsFailed = false)
            runCatching { api.friends().friends.map { it.user } }
                .onSuccess {
                    _uiState.value = _uiState.value.copy(friendsLoading = false, friends = it)
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(friendsLoading = false, friendsFailed = true)
                }
        }
    }

    /** 例外保存中的 key：kind + uid，避免不同类别互相串状态。 */
    fun exceptionBusyKey(kind: String, uid: Int): String = "$kind:$uid"

    private fun getString(id: Int, vararg args: Any?): String =
        getApplication<Application>().getString(id, *args)
}
