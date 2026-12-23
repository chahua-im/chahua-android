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

/** 好友验证模式（服务端 `FriendAddVerificationMode` 的序列化值）。 */
object FriendVerificationMode {
    const val DIRECT = "direct"
    const val NEED_MESSAGE = "need_message"
    const val QUESTION = "question"
    const val FORBID = "forbid"

    /** 与 PWA 的 `maxLength(100)` 一致。 */
    const val QUESTION_MAX_LENGTH = 100

    val ALL = listOf(DIRECT, NEED_MESSAGE, QUESTION, FORBID)
}

/** 好友验证设置快照（模式 + 问题）。 */
data class FriendVerificationSettings(
    val mode: String = FriendVerificationMode.DIRECT,
    val question: String = "",
)

/**
 * 好友验证页状态：`applied` 是服务端已确认的值，`draft` 是界面上的草稿。
 *
 * 语义与 PWA 的 friend-verification 页一致：
 * - 非「回答问题」模式选中即保存；
 * - 「回答问题」模式由顶栏「保存」提交，保存成功后离开本页；
 * - 保存失败时草稿回滚到 `applied`，只保留「保存失败，请重试」提示。
 */
data class FriendVerificationUiState(
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val failed: Boolean = false,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val saveFailed: Boolean = false,
    val applied: FriendVerificationSettings = FriendVerificationSettings(),
    val draft: FriendVerificationSettings = FriendVerificationSettings(),
) {
    /** 脏检查：模式变化，或问题模式下问题文本与已保存值不同。 */
    val dirty: Boolean
        get() = draft.mode != applied.mode ||
            (draft.mode == FriendVerificationMode.QUESTION && draft.question.trim() != applied.question)

    /** 问题模式下必填且不超过 100 字。 */
    val questionValid: Boolean
        get() = draft.question.trim().isNotEmpty() &&
            draft.question.length <= FriendVerificationMode.QUESTION_MAX_LENGTH
}

data class PrivacyUiState(
    val loadingHome: Boolean = false,
    val blocksLoading: Boolean = false,
    /** 是否已经成功拿到过一次拉黑列表：区分「加载中」和「确实没人」。 */
    val blocksLoaded: Boolean = false,
    val blocks: List<BlockEntry> = emptyList(),
    val blocksFailed: Boolean = false,
    /** 好友验证模式与问题：隐私首页摘要读 [FriendVerificationUiState.applied]。 */
    val friend: FriendVerificationUiState = FriendVerificationUiState(),
    val presence: PresenceSettingsResponse? = null,
    /** 服务端已确认的在线状态设置：保存失败时回滚到这里。 */
    val presenceApplied: PresenceSettingsResponse? = null,
    /** 最近一次请求保存的可见性：保存失败后「重试」重新提交它。 */
    val presenceRequested: String? = null,
    val presenceLoading: Boolean = false,
    val presenceFailed: Boolean = false,
    val presenceSaving: Boolean = false,
    val presenceSaved: Boolean = false,
    val presenceSaveFailed: Boolean = false,
    val receipt: ReadReceiptSettingsResponse? = null,
    /** 服务端已确认的已读回执设置：保存失败时回滚到这里。 */
    val receiptApplied: ReadReceiptSettingsResponse? = null,
    /** 最近一次请求保存的可见性：保存失败后「重试」重新提交它。 */
    val receiptRequested: String? = null,
    val receiptLoading: Boolean = false,
    val receiptFailed: Boolean = false,
    val receiptSaving: Boolean = false,
    val receiptSaveFailed: Boolean = false,
    /** key 为 [PrivacyExceptionKind]；null 表示尚未加载。 */
    val exceptions: Map<String, List<PrivacyException>> = emptyMap(),
    val exceptionsFailed: Map<String, Boolean> = emptyMap(),
    /** 保存例外失败：只在底部提示，不打断页内其它操作。 */
    val exceptionsSaveFailed: Map<String, Boolean> = emptyMap(),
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
        loadFriendSettings()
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
                        blocksLoaded = true,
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

    // ---- 好友验证 ----

    /** 拉取好友验证设置；成功时 `applied` 与 `draft` 一起重置为该值。 */
    fun loadFriendSettings() {
        val friend = _uiState.value.friend
        if (friend.loading) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                friend = friend.copy(
                    loading = true,
                    failed = false,
                    // 重新进入页面时先清掉上一次的「已保存」：否则问题模式下加载失败
                    // 会命中「保存成功就返回」的判断，把页面直接弹回去。
                    saved = false,
                    saveFailed = false,
                ),
            )
            runCatching { api.friendSettings() }
                .onSuccess { settings ->
                    val applied = FriendVerificationSettings(
                        mode = settings.mode,
                        question = settings.question.orEmpty(),
                    )
                    _uiState.value = _uiState.value.copy(
                        friend = _uiState.value.friend.copy(
                            loading = false,
                            loaded = true,
                            failed = false,
                            saving = false,
                            saved = false,
                            saveFailed = false,
                            applied = applied,
                            draft = applied,
                        ),
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        friend = _uiState.value.friend.copy(loading = false, failed = true),
                    )
                }
        }
    }

    /** 选择验证模式：非「回答问题」模式选中即保存，与 PWA 一致。 */
    fun chooseFriendMode(mode: String) {
        val friend = _uiState.value.friend
        if (friend.loading || friend.saving || friend.failed) return
        if (mode == friend.draft.mode) return
        _uiState.value = _uiState.value.copy(
            friend = friend.copy(
                draft = friend.draft.copy(mode = mode),
                saved = false,
                saveFailed = false,
            ),
        )
        if (mode != FriendVerificationMode.QUESTION) saveFriendSettings()
    }

    /** 「回答问题」模式的问题草稿；输入上限与 PWA 的 `maxlength=100` 一致。 */
    fun editFriendQuestion(text: String) {
        val friend = _uiState.value.friend
        if (friend.loading || friend.saving || friend.failed) return
        _uiState.value = _uiState.value.copy(
            friend = friend.copy(
                draft = friend.draft.copy(
                    question = text.take(FriendVerificationMode.QUESTION_MAX_LENGTH),
                ),
                saved = false,
                saveFailed = false,
            ),
        )
    }

    /** 提交草稿；问题模式下由顶栏「保存」触发，非问题模式由 [chooseFriendMode] 触发。 */
    fun saveFriendSettings() {
        val friend = _uiState.value.friend
        if (friend.loading || friend.saving || friend.failed) return
        if (friend.draft.mode == FriendVerificationMode.QUESTION && !friend.questionValid) return
        val draft = friend.draft
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                friend = friend.copy(saving = true, saved = false, saveFailed = false),
            )
            runCatching {
                api.updateFriendSettings(
                    mode = draft.mode,
                    question = if (draft.mode == FriendVerificationMode.QUESTION) draft.question.trim() else null,
                )
            }
                .onSuccess { settings ->
                    val applied = FriendVerificationSettings(
                        mode = settings.mode,
                        question = settings.question.orEmpty(),
                    )
                    _uiState.value = _uiState.value.copy(
                        friend = _uiState.value.friend.copy(
                            saving = false,
                            saved = true,
                            saveFailed = false,
                            applied = applied,
                            draft = applied,
                        ),
                    )
                }
                .onFailure {
                    // 失败回滚草稿：界面继续显示服务端已确认的模式，只留「保存失败」提示。
                    val current = _uiState.value.friend
                    _uiState.value = _uiState.value.copy(
                        friend = current.copy(
                            saving = false,
                            saveFailed = true,
                            draft = current.applied,
                        ),
                    )
                }
        }
    }

    /** 放弃未保存的修改（离开页面时二次确认后调用）。 */
    fun discardFriendDraft() {
        val friend = _uiState.value.friend
        _uiState.value = _uiState.value.copy(
            friend = friend.copy(draft = friend.applied, saved = false, saveFailed = false),
        )
    }

    // ---- 在线状态 / 已读回执 ----

    fun loadPresence() {
        if (_uiState.value.presenceLoading) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(presenceLoading = true, presenceFailed = false)
            runCatching { api.presenceSettings() }
                .onSuccess {
                    _uiState.value = _uiState.value.copy(
                        presenceLoading = false,
                        presence = it,
                        presenceApplied = it,
                        presenceRequested = it.visibility,
                        presenceSaving = false,
                        presenceSaved = false,
                        presenceSaveFailed = false,
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(presenceLoading = false, presenceFailed = true)
                }
            loadExceptions(PrivacyExceptionKind.PRESENCE)
        }
    }

    /** 选择在线状态可见性：先乐观更新，保存失败再回滚到已确认值。 */
    fun choosePresenceVisibility(visibility: String) {
        val current = _uiState.value
        if (current.presenceSaving || current.presenceLoading) return
        if (visibility == current.presence?.visibility) return
        savePresenceVisibility(visibility)
    }

    /** 保存失败后按 PWA 的「重试」重新提交上次请求的可见性。 */
    fun retryPresenceSave() {
        val requested = _uiState.value.presenceRequested ?: return
        savePresenceVisibility(requested)
    }

    private fun savePresenceVisibility(visibility: String) {
        if (_uiState.value.presenceSaving) return
        val current = _uiState.value
        viewModelScope.launch {
            _uiState.value = current.copy(
                presenceSaving = true,
                presenceRequested = visibility,
                presence = current.presence?.copy(visibility = visibility),
                presenceSaved = false,
                presenceSaveFailed = false,
            )
            runCatching { api.updatePresenceSettings(visibility) }
                .onSuccess { saved ->
                    _uiState.value = _uiState.value.copy(
                        presenceSaving = false,
                        presence = saved,
                        presenceApplied = saved,
                        presenceRequested = saved.visibility,
                        presenceSaved = true,
                    )
                    // 可见性变化会影响已缓存的在线状态：立刻重取快照。
                    AppGraph.presence.refresh()
                }
                .onFailure {
                    val latest = _uiState.value
                    _uiState.value = latest.copy(
                        presenceSaving = false,
                        presence = latest.presenceApplied,
                        presenceSaved = false,
                        presenceSaveFailed = true,
                    )
                }
        }
    }

    fun loadReceipt() {
        if (_uiState.value.receiptLoading) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(receiptLoading = true, receiptFailed = false)
            runCatching { api.readReceiptSettings() }
                .onSuccess {
                    _uiState.value = _uiState.value.copy(
                        receiptLoading = false,
                        receipt = it,
                        receiptApplied = it,
                        receiptRequested = it.visibility,
                        receiptSaving = false,
                        receiptSaveFailed = false,
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(receiptLoading = false, receiptFailed = true)
                }
            loadExceptions(PrivacyExceptionKind.READ_RECEIPTS)
        }
    }

    /** 开关语义（与 PWA 的 toggle 一致）：开启 = friends，关闭 = nobody。 */
    fun setReceiptEnabled(enabled: Boolean) {
        setReceiptVisibility(if (enabled) "friends" else "nobody")
    }

    fun setReceiptVisibility(visibility: String) {
        val current = _uiState.value
        if (current.receiptSaving || current.receiptLoading) return
        if (visibility == current.receipt?.visibility) return
        viewModelScope.launch {
            _uiState.value = current.copy(
                receiptSaving = true,
                receiptRequested = visibility,
                receipt = current.receipt?.copy(visibility = visibility),
                receiptSaveFailed = false,
            )
            runCatching { api.updateReadReceiptSettings(visibility) }
                .onSuccess { saved ->
                    _uiState.value = _uiState.value.copy(
                        receiptSaving = false,
                        receipt = saved,
                        receiptApplied = saved,
                        receiptRequested = saved.visibility,
                    )
                    // 可见性变化会让已缓存的 DM 已读游标失效：清空后进会话重新拉取。
                    AppGraph.store.invalidateReadReceipts()
                }
                .onFailure {
                    val latest = _uiState.value
                    _uiState.value = latest.copy(
                        receiptSaving = false,
                        receipt = latest.receiptApplied,
                        receiptSaveFailed = true,
                    )
                }
        }
    }

    /** 保存失败后重新提交上次请求的可见性。 */
    fun retryReceiptSave() {
        val requested = _uiState.value.receiptRequested ?: return
        setReceiptVisibility(requested)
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
     * [onSaved] 只在写入成功后回调，界面用它收起好友选择器。
     */
    fun setException(
        kind: String,
        user: MemberSummaryDto,
        share: Boolean?,
        onSaved: () -> Unit = {},
    ) {
        val key = exceptionBusyKey(kind, user.uid)
        if (key in _uiState.value.exceptionBusy) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                exceptionBusy = _uiState.value.exceptionBusy + key,
                exceptionsSaveFailed = _uiState.value.exceptionsSaveFailed - kind,
            )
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
                        exceptionsSaveFailed = _uiState.value.exceptionsSaveFailed - kind,
                    )
                    onSaved()
                    // 在线状态例外会影响已缓存的可见性；已读回执由服务端事件逐 DM 失效。
                    if (kind == PrivacyExceptionKind.PRESENCE) AppGraph.presence.refresh()
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        exceptionBusy = _uiState.value.exceptionBusy - key,
                        exceptionsSaveFailed = _uiState.value.exceptionsSaveFailed + (kind to true),
                    )
                }
        }
    }

    fun clearExceptions(kind: String) {
        if ("clear:$kind" in _uiState.value.exceptionBusy) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                exceptionBusy = _uiState.value.exceptionBusy + "clear:$kind",
                exceptionsSaveFailed = _uiState.value.exceptionsSaveFailed - kind,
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
                        exceptionsSaveFailed = _uiState.value.exceptionsSaveFailed + (kind to true),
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
