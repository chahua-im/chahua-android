package net.paigu.chahua.ui.main

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.paigu.chahua.R
import net.paigu.chahua.data.models.MemberSummaryDto
import net.paigu.chahua.data.models.PrivacyException
import net.paigu.chahua.ui.common.EmptyState
import net.paigu.chahua.ui.common.UserAvatar
import net.paigu.chahua.ui.common.UserProfileDialog

/**
 * 隐私首页：拉黑、好友验证、在线状态、已读回执四行摘要。
 *
 * 摘要全部消费服务端的绝对设置（异常计数来自 `exceptionCount`），
 * 不在客户端按已加载的好友列表推算。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PrivacyScreen(
    viewModel: PrivacyViewModel,
    onOpenBlocks: () -> Unit,
    onOpenFriendVerification: () -> Unit,
    onOpenPresence: () -> Unit,
    onOpenReceipts: () -> Unit,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsState()
    LaunchedEffect(Unit) { viewModel.loadHome() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_privacy)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            Card(modifier = Modifier.fillMaxWidth()) {
                SettingsEntryRow(
                    icon = Icons.Filled.Block,
                    title = stringResource(R.string.privacy_blocked_users),
                    subtitle = when {
                        state.blocksLoading && state.blocks.isEmpty() ->
                            stringResource(R.string.settings_loading)
                        state.blocksFailed -> stringResource(R.string.privacy_load_failed)
                        state.blocks.isEmpty() -> stringResource(R.string.privacy_none)
                        else -> stringResource(R.string.privacy_blocked_count, state.blocks.size)
                    },
                    onClick = onOpenBlocks,
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                SettingsEntryRow(
                    icon = Icons.Filled.PersonAdd,
                    title = stringResource(R.string.settings_friend_verification),
                    subtitle = friendModeSummary(state.friendMode),
                    onClick = onOpenFriendVerification,
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                SettingsEntryRow(
                    icon = Icons.Filled.Visibility,
                    title = stringResource(R.string.privacy_presence),
                    subtitle = presenceSummary(state),
                    onClick = onOpenPresence,
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                SettingsEntryRow(
                    icon = Icons.Filled.VisibilityOff,
                    title = stringResource(R.string.privacy_receipts_title),
                    subtitle = receiptSummary(state),
                    onClick = onOpenReceipts,
                )
            }
        }
    }
}

@Composable
private fun friendModeSummary(mode: String?): String = when (mode) {
    null -> stringResource(R.string.settings_loading)
    "direct" -> stringResource(R.string.friend_verification_mode_direct)
    "need_message" -> stringResource(R.string.friend_verification_mode_need_message)
    "question" -> stringResource(R.string.friend_verification_mode_question)
    "forbid" -> stringResource(R.string.friend_verification_mode_forbid)
    else -> stringResource(R.string.settings_loading)
}

@Composable
private fun presenceSummary(state: PrivacyUiState): String {
    if (state.presenceFailed) return stringResource(R.string.privacy_load_failed)
    val settings = state.presence ?: return stringResource(R.string.settings_loading)
    val label = stringResource(
        when (settings.visibility) {
            "friends" -> R.string.privacy_presence_friends
            "nobody" -> R.string.privacy_presence_nobody
            else -> R.string.privacy_presence_everyone
        },
    )
    return if (settings.exceptionCount > 0) {
        "$label · ${stringResource(R.string.privacy_exception_count, settings.exceptionCount)}"
    } else {
        label
    }
}

@Composable
private fun receiptSummary(state: PrivacyUiState): String {
    if (state.receiptFailed) return stringResource(R.string.privacy_load_failed)
    val settings = state.receipt ?: return stringResource(R.string.settings_loading)
    val label = stringResource(
        if (settings.visibility == "nobody") {
            R.string.privacy_receipts_off
        } else {
            R.string.privacy_receipts_on
        },
    )
    return if (settings.exceptionCount > 0) {
        "$label · ${stringResource(R.string.privacy_exception_count, settings.exceptionCount)}"
    } else {
        label
    }
}

/** 拉黑列表：每行显示昵称与解除入口，点击头像/行打开资料页。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BlockedUsersScreen(
    viewModel: PrivacyViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsState()
    var profileUser by remember { mutableStateOf<MemberSummaryDto?>(null) }

    LaunchedEffect(Unit) { viewModel.loadBlocks() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.privacy_blocked_users)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        when {
            state.blocksLoading && state.blocks.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            state.blocksFailed && state.blocks.isEmpty() -> {
                Column(
                    modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = stringResource(R.string.privacy_blocks_load_failed),
                        color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(onClick = { viewModel.loadBlocks() }) {
                        Text(stringResource(R.string.retry))
                    }
                }
            }
            state.blocks.isEmpty() -> {
                EmptyState(
                    text = stringResource(R.string.privacy_none),
                    modifier = Modifier.fillMaxSize().padding(padding),
                )
            }
            else -> {
                LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
                    items(state.blocks, key = { it.user.uid }) { entry ->
                        val busy = "block:${entry.user.uid}" in state.exceptionBusy
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { profileUser = entry.user }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            UserAvatar(
                                url = entry.user.avatarUrl,
                                name = entry.user.username,
                                size = 40.dp,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = entry.user.username?.takeIf { it.isNotBlank() }
                                    ?: entry.user.uid.toString(),
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = { viewModel.unblock(entry.user.uid) },
                                enabled = !busy,
                            ) {
                                if (busy) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                } else {
                                    Text(stringResource(R.string.privacy_unblock))
                                }
                            }
                        }
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    }
                }
            }
        }
    }

    profileUser?.let { user ->
        UserProfileDialog(
            user = user.toUserDto(),
            onDismiss = { profileUser = null },
        )
    }
}

/** 在线状态可见性设置 + 例外。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PresenceSettingsScreen(
    viewModel: PrivacyViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsState()
    LaunchedEffect(Unit) { viewModel.loadPresence() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.privacy_presence)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        PrivacySettingsBody(
            modifier = Modifier.fillMaxSize().padding(padding),
            loading = state.presenceLoading && state.presence == null,
            failed = state.presenceFailed,
            retry = { viewModel.loadPresence() },
            options = listOf(
                "everyone" to stringResource(R.string.privacy_presence_everyone),
                "friends" to stringResource(R.string.privacy_presence_friends),
                "nobody" to stringResource(R.string.privacy_presence_nobody),
            ),
            selected = state.presence?.visibility ?: "everyone",
            saving = state.presenceSaving,
            note = stringResource(R.string.privacy_presence_note),
            onSelect = viewModel::setPresenceVisibility,
        ) {
            PrivacyExceptionsSection(
                kind = PrivacyExceptionKind.PRESENCE,
                state = state,
                viewModel = viewModel,
            )
        }
    }
}

/** 已读回执可见性设置 + 例外。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReadReceiptSettingsScreen(
    viewModel: PrivacyViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsState()
    LaunchedEffect(Unit) { viewModel.loadReceipt() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.privacy_receipts_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        PrivacySettingsBody(
            modifier = Modifier.fillMaxSize().padding(padding),
            loading = state.receiptLoading && state.receipt == null,
            failed = state.receiptFailed,
            retry = { viewModel.loadReceipt() },
            options = listOf(
                "friends" to stringResource(R.string.privacy_receipts_on),
                "nobody" to stringResource(R.string.privacy_receipts_off),
            ),
            selected = state.receipt?.visibility ?: "friends",
            saving = state.receiptSaving,
            note = stringResource(R.string.privacy_receipts_note),
            onSelect = viewModel::setReceiptVisibility,
        ) {
            PrivacyExceptionsSection(
                kind = PrivacyExceptionKind.READ_RECEIPTS,
                state = state,
                viewModel = viewModel,
            )
        }
    }
}

@Composable
private fun PrivacySettingsBody(
    modifier: Modifier,
    loading: Boolean,
    failed: Boolean,
    retry: () -> Unit,
    options: List<Pair<String, String>>,
    selected: String,
    saving: Boolean,
    note: String,
    onSelect: (String) -> Unit,
    exceptions: @Composable () -> Unit,
) {
    if (loading) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    if (failed) {
        Column(
            modifier = modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = stringResource(R.string.privacy_load_failed),
                color = MaterialTheme.colorScheme.error,
            )
            TextButton(onClick = retry) { Text(stringResource(R.string.retry)) }
        }
        return
    }

    Column(modifier = modifier.verticalScroll(rememberScrollState())) {
        Card(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            options.forEach { (value, label) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !saving) { onSelect(value) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = value == selected,
                        onClick = { onSelect(value) },
                        enabled = !saving,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(label, style = MaterialTheme.typography.bodyLarge)
                    Spacer(modifier = Modifier.weight(1f))
                    if (saving && value == selected) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                }
            }
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        exceptions()
    }
}

/**
 * 隐私例外区：按好友覆盖全局策略。
 *
 * 保存语义与 PWA 一致：选「分享/隐藏」写入覆盖值，点删除写回 `inherit`。
 */
@Composable
private fun PrivacyExceptionsSection(
    kind: String,
    state: PrivacyUiState,
    viewModel: PrivacyViewModel,
) {
    val rows = state.exceptions[kind]
    val failed = state.exceptionsFailed[kind] == true
    var pickerOpen by rememberSaveable(kind) { mutableStateOf(false) }
    var editingUser by remember { mutableStateOf<MemberSummaryDto?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
        Text(
            text = stringResource(R.string.privacy_exceptions_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        )
        Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        pickerOpen = true
                        viewModel.loadFriends()
                    }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(16.dp))
                Text(
                    text = stringResource(R.string.privacy_exceptions_add),
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }

            rows?.forEach { row ->
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                PrivacyExceptionRow(
                    row = row,
                    busy = viewModel.exceptionBusyKey(kind, row.user.uid) in state.exceptionBusy,
                    onEdit = { editingUser = row.user },
                    onRemove = { viewModel.setException(kind, row.user, null) },
                )
            }

            when {
                rows == null && failed -> {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.privacy_exceptions_load_failed),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { viewModel.loadExceptions(kind) }) {
                            Text(stringResource(R.string.retry))
                        }
                    }
                }
                rows == null -> {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                }
                rows.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.privacy_exceptions_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }

            if (!rows.isNullOrEmpty()) {
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { confirmClear = true }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Filled.DeleteSweep,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Text(
                        text = stringResource(R.string.privacy_exceptions_clear),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    if ("clear:$kind" in state.exceptionBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                }
            }
        }
    }

    editingUser?.let { user ->
        AlertDialog(
            onDismissRequest = { editingUser = null },
            title = {
                Text(
                    text = user.username?.takeIf { it.isNotBlank() } ?: user.uid.toString(),
                )
            },
            text = { Text(stringResource(R.string.privacy_exceptions_edit_hint)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.setException(kind, user, true)
                        editingUser = null
                    },
                ) {
                    Text(stringResource(R.string.privacy_exceptions_share))
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            viewModel.setException(kind, user, false)
                            editingUser = null
                        },
                    ) {
                        Text(stringResource(R.string.privacy_exceptions_hide))
                    }
                    TextButton(onClick = { editingUser = null }) {
                        Text(stringResource(R.string.settings_cancel))
                    }
                }
            },
        )
    }

    if (pickerOpen) {
        FriendPickerDialog(
            state = state,
            existing = rows.orEmpty().mapTo(HashSet()) { it.user.uid },
            busy = state.exceptionBusy.isNotEmpty(),
            onRefresh = { viewModel.loadFriends() },
            onPick = { user ->
                pickerOpen = false
                editingUser = user
            },
            onDismiss = { pickerOpen = false },
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.privacy_exceptions_clear_title)) },
            text = { Text(stringResource(R.string.privacy_exceptions_clear_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        viewModel.clearExceptions(kind)
                    },
                ) {
                    Text(
                        text = stringResource(R.string.privacy_exceptions_clear),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text(stringResource(R.string.settings_cancel))
                }
            },
        )
    }
}

@Composable
private fun PrivacyExceptionRow(
    row: PrivacyException,
    busy: Boolean,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !busy, onClick = onEdit)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UserAvatar(
            url = row.user.avatarUrl,
            name = row.user.username,
            size = 40.dp,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.user.username?.takeIf { it.isNotBlank() } ?: row.user.uid.toString(),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(
                    if (row.share) R.string.privacy_exceptions_share else R.string.privacy_exceptions_hide,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            IconButton(onClick = onRemove) {
                Icon(
                    Icons.Filled.RemoveCircleOutline,
                    contentDescription = stringResource(R.string.privacy_exceptions_remove),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 好友选择器：按昵称/UID 过滤，已添加的好友不可再选。 */
@Composable
private fun FriendPickerDialog(
    state: PrivacyUiState,
    existing: Set<Int>,
    busy: Boolean,
    onRefresh: () -> Unit,
    onPick: (MemberSummaryDto) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val normalized = query.trim().lowercase()
    val candidates = state.friends.filter { user ->
        normalized.isEmpty() || "${user.username.orEmpty()} ${user.uid}".lowercase().contains(normalized)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.privacy_exceptions_add)) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                androidx.compose.material3.OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(R.string.privacy_exceptions_search)) },
                    singleLine = true,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Box(modifier = Modifier.fillMaxWidth().height(280.dp)) {
                    when {
                        state.friendsLoading && state.friends.isEmpty() -> {
                            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                        }
                        state.friendsFailed && state.friends.isEmpty() -> {
                            Column(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = stringResource(R.string.privacy_exceptions_friends_load_failed),
                                    color = MaterialTheme.colorScheme.error,
                                )
                                TextButton(onClick = onRefresh) {
                                    Text(stringResource(R.string.retry))
                                }
                            }
                        }
                        candidates.isEmpty() -> {
                            Text(
                                text = stringResource(R.string.privacy_exceptions_no_friends),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.align(Alignment.Center),
                            )
                        }
                        else -> {
                            LazyColumn {
                                items(candidates, key = { it.uid }) { user ->
                                    val added = user.uid in existing
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(enabled = !busy && !added) { onPick(user) }
                                            .padding(vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        UserAvatar(
                                            url = user.avatarUrl,
                                            name = user.username,
                                            size = 36.dp,
                                        )
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Text(
                                            text = user.username?.takeIf { it.isNotBlank() }
                                                ?: user.uid.toString(),
                                            style = MaterialTheme.typography.bodyLarge,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (added) {
                                            Text(
                                                text = stringResource(R.string.privacy_exceptions_added),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.settings_cancel))
            }
        },
    )
}
