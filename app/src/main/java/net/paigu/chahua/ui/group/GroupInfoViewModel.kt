package net.paigu.chahua.ui.group

import android.app.Application
import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.paigu.chahua.R
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.data.models.ChatAttachmentDto
import net.paigu.chahua.data.models.GroupInfoDto
import net.paigu.chahua.data.models.InviteResponse
import net.paigu.chahua.data.models.MemberDto
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.data.models.ROLE_ADMIN
import net.paigu.chahua.data.models.SavedMessageDto
import net.paigu.chahua.data.models.SpeakingMode
import net.paigu.chahua.data.models.UserDto
import java.time.Instant

enum class AttachmentFilter(val apiKind: String) {
    IMAGE("image"),
    VIDEO("video"),
    ALL("all"),
}

data class GroupInfoUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val info: GroupInfoDto? = null,
    val leaving: Boolean = false,
    val attachments: Map<AttachmentFilter, List<ChatAttachmentDto>> = emptyMap(),
    val attachmentCursors: Map<AttachmentFilter, String?> = emptyMap(),
    val loadingAttachments: Boolean = false,
    val loadingMoreAttachments: Boolean = false,
    val searchQuery: String = "",
    val searchResults: List<MessageDto> = emptyList(),
    val searching: Boolean = false,
    val searchError: String? = null,
    val savedMessages: List<SavedMessageDto> = emptyList(),
    val loadingSaved: Boolean = false,
    val members: List<MemberDto> = emptyList(),
    val membersLoading: Boolean = false,
    val membersLoadingMore: Boolean = false,
    val membersCursor: Int? = null,
    val membersSearchQuery: String = "",
    val canManageMembers: Boolean = false,
    /** 正在执行成员操作的目标 uid；用于行内 loading 与防重复点击。 */
    val mutatingUid: Int? = null,
    val saving: Boolean = false,
    val avatarUploading: Boolean = false,
    val invites: List<InviteResponse> = emptyList(),
    val loadingInvites: Boolean = false,
    val creatingInvite: Boolean = false,
    val sendingInvite: Boolean = false,
    /** 群级/成员级发言权限写入中。 */
    val speakingSaving: Boolean = false,
    /** 成员变动消息可见范围写入中。 */
    val membershipSaving: Boolean = false,
    val threads: List<MessageDto> = emptyList(),
    val threadsCursor: String? = null,
    val threadsLoaded: Boolean = false,
    val loadingThreads: Boolean = false,
    val loadingMoreThreads: Boolean = false,
    val participants: List<UserDto> = emptyList(),
    val participantsThreadId: String? = null,
    val participantsCursor: Int? = null,
    val loadingParticipants: Boolean = false,
    /** 用于「需先在该群」的邀请条件：我可选的群列表。 */
    val groups: List<net.paigu.chahua.data.models.GroupSelectorItem> = emptyList(),
    val groupsLoading: Boolean = false,
)

class GroupInfoViewModel(application: Application) : AndroidViewModel(application) {

    private val api = AppGraph.api
    private val store = AppGraph.store

    private val _uiState = MutableStateFlow(GroupInfoUiState())
    val uiState: StateFlow<GroupInfoUiState> = _uiState.asStateFlow()

    private var chatId: String? = null

    fun init(chatId: String) {
        if (this.chatId == chatId && _uiState.value.info != null) return
        this.chatId = chatId
        _uiState.value = GroupInfoUiState(loading = true)
        loadInfo()
        loadAttachments(AttachmentFilter.IMAGE)
        loadAttachments(AttachmentFilter.VIDEO)
    }

    fun loadInfo() {
        val chatId = chatId ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(loading = true, error = null)
            runCatching { api.groupInfo(chatId) }
                .onSuccess { info ->
                    store.setChatMuted(chatId, info.mutedUntil)
                    _uiState.value = _uiState.value.copy(
                        loading = false,
                        info = info,
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        loading = false,
                        error = it.message,
                    )
                }
        }
    }

    fun loadAttachments(filter: AttachmentFilter) {
        val chatId = chatId ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(loadingAttachments = true)
            runCatching { api.chatAttachments(chatId = chatId, kind = filter.apiKind, limit = 30) }
                .onSuccess { resp ->
                    val current = _uiState.value
                    _uiState.value = current.copy(
                        loadingAttachments = false,
                        attachments = current.attachments + (filter to resp.attachments),
                        attachmentCursors = current.attachmentCursors + (filter to resp.olderCursor),
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        loadingAttachments = false,
                        error = it.message,
                    )
                }
        }
    }

    fun loadMoreAttachments(filter: AttachmentFilter) {
        val chatId = chatId ?: return
        val cursor = _uiState.value.attachmentCursors[filter] ?: return
        if (_uiState.value.loadingMoreAttachments) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(loadingMoreAttachments = true)
            runCatching {
                api.chatAttachments(
                    chatId = chatId,
                    kind = filter.apiKind,
                    limit = 30,
                    before = cursor,
                )
            }
                .onSuccess { resp ->
                    val current = _uiState.value
                    val merged = (current.attachments[filter].orEmpty() + resp.attachments)
                        .distinctBy { it.id }
                    _uiState.value = current.copy(
                        loadingMoreAttachments = false,
                        attachments = current.attachments + (filter to merged),
                        attachmentCursors = current.attachmentCursors + (filter to resp.olderCursor),
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        loadingMoreAttachments = false,
                        error = it.message,
                    )
                }
        }
    }

    fun searchMessages(query: String) {
        val chatId = chatId ?: return
        val q = query.trim()
        if (q.length < 2) {
            _uiState.value = _uiState.value.copy(
                searchResults = emptyList(),
                searchError = getString(R.string.group_search_min_chars),
            )
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                searchQuery = q,
                searching = true,
                searchError = null,
            )
            runCatching {
                api.searchMessages(chatId = chatId, q = q, limit = 20, sort = "newest")
            }
                .onSuccess { resp ->
                    _uiState.value = _uiState.value.copy(
                        searching = false,
                        searchResults = resp.messages,
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        searching = false,
                        searchError = it.message,
                    )
                }
        }
    }

    fun clearSearch() {
        _uiState.value = _uiState.value.copy(
            searchQuery = "",
            searchResults = emptyList(),
            searchError = null,
        )
    }

    fun loadSavedMessages() {
        val chatId = chatId ?: return
        if (_uiState.value.loadingSaved) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(loadingSaved = true)
            runCatching { api.chatSavedMessages(chatId = chatId, limit = 50) }
                .onSuccess { resp ->
                    _uiState.value = _uiState.value.copy(
                        loadingSaved = false,
                        savedMessages = resp.savedMessages,
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        loadingSaved = false,
                        error = it.message,
                    )
                }
        }
    }

    fun loadMembers(query: String? = null) {
        val chatId = chatId ?: return
        viewModelScope.launch {
            val normalizedQuery = query?.trim().orEmpty()
            _uiState.value = _uiState.value.copy(
                membersLoading = true,
                membersSearchQuery = normalizedQuery,
            )
            runCatching {
                api.members(
                    chatId = chatId,
                    limit = 50,
                    q = normalizedQuery.takeIf { it.isNotBlank() },
                )
            }
                .onSuccess { resp ->
                    _uiState.value = _uiState.value.copy(
                        membersLoading = false,
                        members = resp.members,
                        membersCursor = resp.nextCursor,
                        canManageMembers = resp.canManageMembers,
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        membersLoading = false,
                        error = it.message,
                    )
                }
        }
    }

    fun loadMoreMembers() {
        val chatId = chatId ?: return
        val cursor = _uiState.value.membersCursor ?: return
        if (_uiState.value.membersLoading || _uiState.value.membersLoadingMore) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(membersLoadingMore = true)
            runCatching {
                api.members(
                    chatId = chatId,
                    limit = 50,
                    after = cursor,
                    q = _uiState.value.membersSearchQuery.takeIf { it.isNotBlank() },
                )
            }
                .onSuccess { resp ->
                    val current = _uiState.value
                    _uiState.value = current.copy(
                        membersLoadingMore = false,
                        members = (current.members + resp.members).distinctBy { it.uid },
                        membersCursor = resp.nextCursor,
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        membersLoadingMore = false,
                        error = it.message,
                    )
                }
        }
    }

    fun toggleMute(onResult: (Boolean) -> Unit) {
        val chatId = chatId ?: return
        val muted = isMutedUntil(_uiState.value.info?.mutedUntil)
        viewModelScope.launch {
            runCatching {
                val next = if (muted) {
                    api.unmuteChat(chatId)
                    null
                } else {
                    api.muteChat(chatId, durationSeconds = null).mutedUntil
                }
                store.setChatMuted(chatId, next)
                _uiState.value = _uiState.value.copy(
                    info = _uiState.value.info?.copy(mutedUntil = next),
                )
            }.onSuccess {
                onResult(true)
            }.onFailure {
                _uiState.value = _uiState.value.copy(error = it.message)
                onResult(false)
            }
        }
    }

    /**
     * 设置会话通知模式（跟随默认 / 永久通知 / 永久静音 / 临时静音）。
     *
     * 服务端返回合并后的绝对状态；同时把静音时间写回会话列表缓存，
     * 让列表与通知页立刻看到一致的结果。
     */
    fun setNotificationMode(
        mode: String,
        durationSeconds: Long?,
        onResult: (Boolean) -> Unit,
    ) {
        val chatId = chatId ?: return
        viewModelScope.launch {
            runCatching { api.updateChatNotificationSetting(chatId, mode, durationSeconds) }
                .onSuccess { saved ->
                    store.setChatMuted(chatId, saved.mutedUntil)
                    _uiState.value = _uiState.value.copy(
                        info = _uiState.value.info?.copy(
                            mutedUntil = saved.mutedUntil,
                            muteOverride = saved.muteOverride,
                            isMuted = saved.isMuted,
                        ),
                    )
                    onResult(true)
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(error = it.message)
                    onResult(false)
                }
        }
    }

    // ---- 群管理：成员变动消息可见范围 / 发言权限 ----

    /**
     * 更新成员变动消息可见范围（members / admins / nobody）。
     *
     * 服务端只在读取、实时扇出与未读统计时按策略过滤，消息本身始终落库，
     * 因此这里只需回写群资料快照。
     */
    fun setMembershipVisibility(visibility: String, onResult: (Boolean) -> Unit) {
        val chatId = chatId ?: return
        if (_uiState.value.membershipSaving) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(membershipSaving = true)
            runCatching {
                api.updateGroupInfo(
                    chatId = chatId,
                    body = net.paigu.chahua.data.models.UpdateGroupBody(
                        membershipMessageVisibility = visibility,
                    ),
                )
            }
                .onSuccess { info ->
                    store.setChatMuted(chatId, info.mutedUntil)
                    _uiState.value = _uiState.value.copy(
                        membershipSaving = false,
                        info = info,
                    )
                    onResult(true)
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        membershipSaving = false,
                        error = it.message,
                    )
                    onResult(false)
                }
        }
    }

    /** 更新群级发言权限（仅管理员）。[SpeakingMode.all] 的顺序即严格程度。 */
    fun setGroupSpeakingMode(mode: String, onResult: (Boolean) -> Unit) {
        val chatId = chatId ?: return
        val info = _uiState.value.info ?: return
        if (_uiState.value.speakingSaving) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(speakingSaving = true)
            runCatching { api.updateGroupSpeakingMode(chatId, mode) }
                .onSuccess { saved ->
                    _uiState.value = _uiState.value.copy(
                        speakingSaving = false,
                        info = info.copy(
                            speakingMode = saved.speakingMode,
                            effectiveSpeakingMode = effectiveMode(
                                role = info.myRole,
                                groupMode = saved.speakingMode,
                                memberMode = info.mySpeakingMode,
                            ),
                        ),
                    )
                    onResult(true)
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        speakingSaving = false,
                        error = it.message,
                    )
                    onResult(false)
                }
        }
    }

    /** 更新成员的个人发言限制；设为管理员会清除个人限制，由服务端处理。 */
    fun setMemberSpeakingMode(uid: Int, mode: String, onResult: (Boolean) -> Unit) {
        val chatId = chatId ?: return
        if (_uiState.value.mutatingUid != null) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(mutatingUid = uid)
            runCatching { api.updateMemberSpeakingMode(chatId, uid, mode) }
                .onSuccess { saved ->
                    val current = _uiState.value
                    _uiState.value = current.copy(
                        mutatingUid = null,
                        members = current.members.map { member ->
                            if (member.uid == uid) {
                                member.copy(role = saved.role ?: member.role, speakingMode = saved.speakingMode)
                            } else {
                                member
                            }
                        },
                        info = current.info?.takeIf { myUid() == uid }?.let { info ->
                            info.copy(
                                mySpeakingMode = saved.speakingMode,
                                effectiveSpeakingMode = saved.effectiveSpeakingMode,
                            )
                        } ?: current.info,
                    )
                    onResult(true)
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(mutatingUid = null, error = it.message)
                    onResult(false)
                }
        }
    }

    /** 设为/解除管理员。升级会清掉目标的个人发言限制，与服务端语义一致。 */
    fun setMemberRole(uid: Int, role: String, onResult: (Boolean) -> Unit) {
        val chatId = chatId ?: return
        if (_uiState.value.mutatingUid != null) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(mutatingUid = uid)
            runCatching { api.updateMemberRole(chatId, uid, role) }
                .onSuccess { updated ->
                    val current = _uiState.value
                    _uiState.value = current.copy(
                        mutatingUid = null,
                        members = current.members.map { if (it.uid == uid) updated else it },
                    )
                    onResult(true)
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(mutatingUid = null, error = it.message)
                    onResult(false)
                }
        }
    }

    /**
     * 移除成员（管理员）。
     *
     * [deleteMessages] 取 `last24h` / `all`，省略表示保留该成员的历史消息。
     */
    fun removeMember(uid: Int, deleteMessages: String?, onResult: (Boolean) -> Unit) {
        val chatId = chatId ?: return
        if (_uiState.value.mutatingUid != null) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(mutatingUid = uid)
            runCatching { api.removeMember(chatId, uid, deleteMessages) }
                .onSuccess {
                    val current = _uiState.value
                    _uiState.value = current.copy(
                        mutatingUid = null,
                        members = current.members.filterNot { it.uid == uid },
                    )
                    onResult(true)
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(mutatingUid = null, error = it.message)
                    onResult(false)
                }
        }
    }

    // ---- 群内话题 / 参与者 ----

    /** 拉群内话题首页；[refresh] 为 true 时丢弃已加载的页。 */
    fun loadThreads(refresh: Boolean = false) {
        val chatId = chatId ?: return
        if (_uiState.value.loadingThreads || _uiState.value.loadingMoreThreads) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(loadingThreads = true)
            runCatching { api.chatThreads(chatId = chatId, limit = 20) }
                .onSuccess { resp ->
                    val current = _uiState.value
                    _uiState.value = current.copy(
                        loadingThreads = false,
                        threadsLoaded = true,
                        threads = if (refresh) resp.threads else (current.threads + resp.threads)
                            .distinctBy { it.id },
                        threadsCursor = resp.nextCursor,
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(loadingThreads = false, error = it.message)
                }
        }
    }

    fun loadMoreThreads() {
        val chatId = chatId ?: return
        val cursor = _uiState.value.threadsCursor ?: return
        if (_uiState.value.loadingThreads || _uiState.value.loadingMoreThreads) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(loadingMoreThreads = true)
            runCatching { api.chatThreads(chatId = chatId, limit = 20, cursor = cursor) }
                .onSuccess { resp ->
                    val current = _uiState.value
                    _uiState.value = current.copy(
                        loadingMoreThreads = false,
                        threads = (current.threads + resp.threads).distinctBy { it.id },
                        threadsCursor = resp.nextCursor,
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(loadingMoreThreads = false, error = it.message)
                }
        }
    }

    /** 拉某个话题的参与者（作者集合）。 */
    fun loadParticipants(threadRootId: String) {
        val chatId = chatId ?: return
        if (_uiState.value.loadingParticipants) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                loadingParticipants = true,
                participantsThreadId = threadRootId,
            )
            runCatching { api.threadParticipants(chatId = chatId, threadRootId = threadRootId) }
                .onSuccess { resp ->
                    val current = _uiState.value
                    _uiState.value = current.copy(
                        loadingParticipants = false,
                        participants = resp.participants,
                        participantsCursor = resp.nextCursor,
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        loadingParticipants = false,
                        error = it.message,
                    )
                }
        }
    }

    fun loadMoreParticipants() {
        val chatId = chatId ?: return
        val threadRootId = _uiState.value.participantsThreadId ?: return
        val cursor = _uiState.value.participantsCursor ?: return
        if (_uiState.value.loadingParticipants) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(loadingParticipants = true)
            runCatching {
                api.threadParticipants(chatId, threadRootId, limit = 100, cursor = cursor)
            }
                .onSuccess { resp ->
                    val current = _uiState.value
                    _uiState.value = current.copy(
                        loadingParticipants = false,
                        participants = (current.participants + resp.participants).distinctBy { it.uid },
                        participantsCursor = resp.nextCursor,
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        loadingParticipants = false,
                        error = it.message,
                    )
                }
        }
    }

    fun clearParticipants() {
        _uiState.value = _uiState.value.copy(
            participants = emptyList(),
            participantsThreadId = null,
            participantsCursor = null,
        )
    }

    /** 拉「需先在该群」条件可选的群列表（我所在的群）。 */
    fun loadSelectableGroups() {
        if (_uiState.value.groupsLoading) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(groupsLoading = true)
            runCatching { api.groupSearch(limit = 100) }
                .onSuccess { resp ->
                    _uiState.value = _uiState.value.copy(
                        groupsLoading = false,
                        groups = resp.groups.filterNot { it.id == chatId },
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(groupsLoading = false, error = it.message)
                }
        }
    }

    /** 群级与个人限制取更严格者；管理员豁免。与服务端 `effective_mode` 同规则。 */
    private fun effectiveMode(role: String?, groupMode: String, memberMode: String?): String {
        if (role == ROLE_ADMIN) return SpeakingMode.UNRESTRICTED
        val member = memberMode ?: SpeakingMode.UNRESTRICTED
        val groupIndex = SpeakingMode.all.indexOf(groupMode)
        val memberIndex = SpeakingMode.all.indexOf(member)
        return SpeakingMode.all[maxOf(groupIndex, memberIndex).coerceAtLeast(0)]
    }

    private fun myUid(): Int = AppGraph.session.snapshot().me?.uid ?: -1

    /** 更新群名称与简介（管理员）。 */
    fun updateInfo(        name: String,
        description: String,
        onDone: () -> Unit,
        onError: (String) -> Unit,
    ) {
        val chatId = chatId ?: return
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) {
            onError(getString(R.string.group_name_required))
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(saving = true)
            runCatching {
                api.updateGroupInfo(
                    chatId = chatId,
                    body = net.paigu.chahua.data.models.UpdateGroupBody(
                        name = trimmedName,
                        description = description.trim(),
                    ),
                )
            }
                .onSuccess { info ->
                    store.setChatMuted(chatId, info.mutedUntil)
                    _uiState.value = _uiState.value.copy(saving = false, info = info)
                    onDone()
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(saving = false, error = it.message)
                    onError(it.message ?: getString(R.string.chat_action_failed))
                }
        }
    }

    /** 更换群头像：申请上传地址 -> 上传 -> 关联到群。 */
    fun uploadAvatar(
        uri: Uri,
        onDone: () -> Unit,
        onError: (String) -> Unit,
    ) {
        val chatId = chatId ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(avatarUploading = true)
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val resolver = getApplication<Application>().contentResolver
                    val name = queryDisplayName(resolver, uri) ?: "avatar_${System.currentTimeMillis()}"
                    val contentType = resolver.getType(uri) ?: "image/jpeg"
                    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException(getString(R.string.chat_read_file_failed))
                    Triple(name, contentType, bytes)
                }
            }
            result
                .onSuccess { (name, contentType, bytes) ->
                    val uploadResult = runCatching {
                        val upload = api.groupAvatarUploadUrl(
                            chatId = chatId,
                            filename = name,
                            contentType = contentType,
                            size = bytes.size.toLong(),
                        )
                        api.uploadFile(upload.uploadUrl, upload.uploadHeaders, bytes, contentType)
                        upload.imageId
                    }
                    uploadResult
                        .onSuccess { imageId ->
                            val patchResult = runCatching {
                                api.updateGroupInfo(
                                    chatId = chatId,
                                    body = net.paigu.chahua.data.models.UpdateGroupBody(
                                        avatarImageId = imageId,
                                    ),
                                )
                            }
                            _uiState.value = _uiState.value.copy(avatarUploading = false)
                            patchResult
                                .onSuccess { info ->
                                    _uiState.value = _uiState.value.copy(info = info)
                                    onDone()
                                }
                                .onFailure {
                                    _uiState.value = _uiState.value.copy(error = it.message)
                                    onError(it.message ?: getString(R.string.chat_action_failed))
                                }
                        }
                        .onFailure {
                            _uiState.value = _uiState.value.copy(avatarUploading = false)
                            onError(it.message ?: getString(R.string.chat_action_failed))
                        }
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(avatarUploading = false)
                    onError(it.message ?: getString(R.string.chat_action_failed))
                }
        }
    }

    /** 加载当前群的有效/全部邀请。 */
    fun loadInvites() {
        val chatId = chatId ?: return
        if (_uiState.value.loadingInvites) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(loadingInvites = true)
            runCatching { api.invites(groupId = chatId) }
                .onSuccess { resp ->
                    _uiState.value = _uiState.value.copy(
                        loadingInvites = false,
                        invites = resp.invites,
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        loadingInvites = false,
                        error = it.message,
                    )
                }
        }
    }

    /**
     * 创建邀请码。
     *
     * [inviteType] 取 `generic` / `targeted` / `membership`；有效期由 [expiresAt]
     * （RFC3339）表达，`null` 表示永久有效。
     */
    fun createInvite(
        inviteType: String = "generic",
        targetUid: Int? = null,
        requiredChatId: String? = null,
        expiresAt: String? = null,
        onCreated: (InviteResponse) -> Unit,
    ) {
        val chatId = chatId ?: return
        if (_uiState.value.creatingInvite) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(creatingInvite = true)
            runCatching {
                api.createInvite(
                    chatId = chatId,
                    inviteType = inviteType,
                    targetUid = targetUid,
                    requiredChatId = requiredChatId,
                    expiresAt = expiresAt,
                )
            }
                .onSuccess { invite ->
                    _uiState.value = _uiState.value.copy(
                        creatingInvite = false,
                        invites = listOf(invite) + _uiState.value.invites,
                    )
                    onCreated(invite)
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        creatingInvite = false,
                        error = it.message,
                    )
                }
        }
    }

    /**
     * 把邀请码作为邀请卡片发到指定会话（`POST /invites/send`）。
     *
     * 服务端校验：来源群必须是当前用户管理的群；目标会话要满足成员关系、
     * 好友关系与发言权限。[inviteId] 省略时会当场新建一条 generic 邀请。
     */
    fun sendInviteToChat(
        inviteId: String?,
        destinationChatId: String,
        onResult: (Boolean) -> Unit,
    ) {
        val chatId = chatId ?: return
        if (_uiState.value.sendingInvite) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(sendingInvite = true)
            runCatching {
                api.sendInviteMessage(
                    sourceChatId = chatId,
                    destinationChatId = destinationChatId,
                    inviteId = inviteId,
                    clientGeneratedId = "android-invite-${java.util.UUID.randomUUID()}",
                )
            }
                .onSuccess { resp ->
                    _uiState.value = _uiState.value.copy(
                        sendingInvite = false,
                        invites = if (_uiState.value.invites.any { it.id == resp.invite.id }) {
                            _uiState.value.invites
                        } else {
                            listOf(resp.invite) + _uiState.value.invites
                        },
                    )
                    onResult(true)
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        sendingInvite = false,
                        error = it.message,
                    )
                    onResult(false)
                }
        }
    }

    fun revokeInvite(inviteId: String) {
        viewModelScope.launch {
            runCatching { api.deleteInvite(inviteId) }
                .onSuccess {
                    _uiState.value = _uiState.value.copy(
                        invites = _uiState.value.invites.filterNot { it.id == inviteId },
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(error = it.message)
                }
        }
    }

    /**
     * 退出会话。
     *
     * 群聊 = 自己退群；私聊 = 解除好友（服务端没有「删 DM」接口，
     * 解除好友后该 DM 变为只读，历史保留）。
     */
    fun leaveGroup(onResult: (Boolean) -> Unit) {
        val chatId = chatId ?: return
        val uid = AppGraph.session.snapshot().me?.uid ?: return
        if (_uiState.value.leaving) return
        val peerUid = _uiState.value.info?.takeIf { it.isDm }?.peer?.uid
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(leaving = true)
            runCatching {
                if (peerUid != null) api.removeFriend(peerUid) else api.leaveGroup(chatId, uid)
            }
                .onSuccess {
                    if (peerUid == null) store.removeChat(chatId)
                    onResult(true)
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        leaving = false,
                        error = it.message,
                    )
                    onResult(false)
                }
        }
    }

    fun dismissError() {
        _uiState.value = _uiState.value.copy(error = null, searchError = null)
    }

    /** 从成员资料发起私聊：查找与 uid 的既有 DM 会话并跳转。 */
    fun openDmWith(
        uid: Int,
        onFound: (chatId: String, title: String) -> Unit,
        onError: (String) -> Unit,
    ) {
        viewModelScope.launch {
            runCatching {
                store.chats.value.firstOrNull { it.kind == "dm" && it.peer?.uid == uid }
                    ?: api.chats(limit = 100).chats
                        .firstOrNull { it.kind == "dm" && it.peer?.uid == uid }
            }
                .onSuccess { dm ->
                    if (dm == null) {
                        onError(getString(R.string.chat_dm_unavailable))
                    } else {
                        onFound(
                            dm.id,
                            dm.peer?.username?.takeIf { it.isNotBlank() } ?: dm.name ?: dm.id,
                        )
                    }
                }
                .onFailure { onError(it.message ?: getString(R.string.chat_dm_unavailable)) }
        }
    }

    fun isMuted(): Boolean {
        val info = _uiState.value.info ?: return false
        // 账号默认静音也会让会话处于静音态；服务端 isMuted 为最终判定，旧服务端回落到时间戳。
        return info.isMuted || isMutedUntil(info.mutedUntil)
    }

    private fun isMutedUntil(mutedUntil: String?): Boolean {
        if (mutedUntil.isNullOrBlank()) return false
        return try {
            Instant.parse(mutedUntil).isAfter(Instant.now())
        } catch (e: Exception) {
            false
        }
    }

    private fun getString(id: Int, vararg args: Any?): String =
        getApplication<Application>().getString(id, *args)

    private fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? = try {
        resolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }
}
