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
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.PersonAdd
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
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
 * 与 PWA 的 privacy-settings 页一致：每行独立加载，加载中显示 spinner，
 * 失败时显示「加载失败，点击重试」并且点击只重试这一行、不跳转。
 * 摘要全部消费服务端的绝对设置（例外计数来自 `exceptionCount`），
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
                PrivacySummaryRow(
                    icon = Icons.Filled.Block,
                    title = stringResource(R.string.privacy_blocked_users),
                    summary = blocksSummary(state),
                    onNavigate = onOpenBlocks,
                    onRetry = viewModel::loadBlocks,
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                PrivacySummaryRow(
                    icon = Icons.Filled.PersonAdd,
                    title = stringResource(R.string.settings_friend_verification),
                    summary = friendSummary(state.friend),
                    onNavigate = onOpenFriendVerification,
                    onRetry = viewModel::loadFriendSettings,
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                PrivacySummaryRow(
                    icon = Icons.Filled.Visibility,
                    title = stringResource(R.string.privacy_presence),
                    summary = presenceSummary(state),
                    onNavigate = onOpenPresence,
                    onRetry = viewModel::loadPresence,
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                PrivacySummaryRow(
                    icon = Icons.Filled.VisibilityOff,
                    title = stringResource(R.string.privacy_receipts_title),
                    summary = receiptSummary(state),
                    onNavigate = onOpenReceipts,
                    onRetry = viewModel::loadReceipt,
                )
            }
        }
    }
}

/** 摘要行的三种状态：加载中 / 加载失败 / 具体取值。 */
private sealed interface SummaryState {
    data object Loading : SummaryState
    data object Failed : SummaryState
    data class Value(val text: String) : SummaryState
}

/**
 * 一行摘要：加载中给 spinner，失败给「加载失败，点击重试」并改成重试当前行，
 * 成功后才允许跳到子页面（与 PWA 的 `[routerLink]="error() ? null : …"` 一致）。
 */
@Composable
private fun PrivacySummaryRow(
    icon: ImageVector,
    title: String,
    summary: SummaryState,
    onNavigate: () -> Unit,
    onRetry: () -> Unit,
) {
    SettingsEntryRow(
        icon = icon,
        title = title,
        subtitle = when (summary) {
            SummaryState.Loading -> null
            SummaryState.Failed -> stringResource(R.string.privacy_row_load_failed)
            is SummaryState.Value -> summary.text
        },
        onClick = if (summary is SummaryState.Failed) onRetry else onNavigate,
        trailing = if (summary is SummaryState.Loading) {
            {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                )
            }
        } else {
            null
        },
    )
}

@Composable
private fun blocksSummary(state: PrivacyUiState): SummaryState = when {
    state.blocksFailed -> SummaryState.Failed
    !state.blocksLoaded -> SummaryState.Loading
    state.blocks.isEmpty() -> SummaryState.Value(stringResource(R.string.privacy_none))
    else -> SummaryState.Value(
        stringResource(R.string.privacy_blocked_count, state.blocks.size),
    )
}

@Composable
private fun friendSummary(friend: FriendVerificationUiState): SummaryState = when {
    friend.failed -> SummaryState.Failed
    !friend.loaded -> SummaryState.Loading
    else -> SummaryState.Value(friendModeLabel(friend.applied.mode))
}

@Composable
private fun friendModeLabel(mode: String): String = stringResource(
    when (mode) {
        FriendVerificationMode.NEED_MESSAGE -> R.string.friend_verification_mode_need_message
        FriendVerificationMode.QUESTION -> R.string.friend_verification_mode_question
        FriendVerificationMode.FORBID -> R.string.friend_verification_mode_forbid
        else -> R.string.friend_verification_mode_direct
    },
)

@Composable
private fun presenceSummary(state: PrivacyUiState): SummaryState {
    val settings = state.presence
    return when {
        state.presenceFailed -> SummaryState.Failed
        settings == null -> SummaryState.Loading
        else -> {
            val label = stringResource(
                when (settings.visibility) {
                    "friends" -> R.string.privacy_presence_friends
                    "nobody" -> R.string.privacy_presence_nobody
                    else -> R.string.privacy_presence_everyone
                },
            )
            SummaryState.Value(withExceptionCount(label, settings.exceptionCount))
        }
    }
}

@Composable
private fun receiptSummary(state: PrivacyUiState): SummaryState {
    val settings = state.receipt
    return when {
        state.receiptFailed -> SummaryState.Failed
        settings == null -> SummaryState.Loading
        else -> {
            val label = stringResource(
                if (settings.visibility == "nobody") {
                    R.string.privacy_receipts_off
                } else {
                    R.string.privacy_receipts_on
                },
            )
            SummaryState.Value(withExceptionCount(label, settings.exceptionCount))
        }
    }
}

/** 「所有人 （2 个例外）」：例外计数由服务端给出，0 时不追加。 */
@Composable
private fun withExceptionCount(label: String, exceptionCount: Long): String =
    if (exceptionCount > 0) {
        "$label ${stringResource(R.string.privacy_exception_count, exceptionCount)}"
    } else {
        label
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
    val context = LocalContext.current

    LaunchedEffect(Unit) { viewModel.loadBlocks() }
    // 解除拉黑是页内唯一会失败的操作：结果用 Toast 提示，列表按成功/失败各自更新。
    LaunchedEffect(state.message) {
        state.message?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.dismissMessage()
        }
    }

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

/**
 * 在线状态可见性设置 + 例外。
 *
 * 与 PWA 的 presence-settings 页一致：选项带图标，保存中 / 保存失败可重试 /
 * 「已保存」统一落在卡片底部的状态行，说明文案用双方互惠的措辞。
 */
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
        when {
            state.presenceLoading && state.presence == null -> {
                Box(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }
            state.presenceFailed -> {
                Column(
                    modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = stringResource(R.string.privacy_load_failed),
                        color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(onClick = { viewModel.loadPresence() }) {
                        Text(stringResource(R.string.retry))
                    }
                }
            }
            else -> {
                val selected = state.presence?.visibility
                val enabled = !state.presenceSaving
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Card(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                        PresenceOptionRow(
                            label = stringResource(R.string.privacy_presence_everyone),
                            icon = Icons.Filled.Visibility,
                            selected = selected == "everyone",
                            enabled = enabled,
                            onSelect = { viewModel.choosePresenceVisibility("everyone") },
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        PresenceOptionRow(
                            label = stringResource(R.string.privacy_presence_friends),
                            icon = Icons.Filled.Group,
                            selected = selected == "friends",
                            enabled = enabled,
                            onSelect = { viewModel.choosePresenceVisibility("friends") },
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        PresenceOptionRow(
                            label = stringResource(R.string.privacy_presence_nobody),
                            icon = Icons.Filled.VisibilityOff,
                            selected = selected == "nobody",
                            enabled = enabled,
                            onSelect = { viewModel.choosePresenceVisibility("nobody") },
                        )
                        Text(
                            text = stringResource(R.string.privacy_presence_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                        PrivacySaveStatus(
                            saving = state.presenceSaving,
                            failed = state.presenceSaveFailed,
                            saved = state.presenceSaved,
                            onRetry = viewModel::retryPresenceSave,
                        )
                    }
                    PrivacyExceptionsSection(
                        kind = PrivacyExceptionKind.PRESENCE,
                        state = state,
                        viewModel = viewModel,
                    )
                }
            }
        }
    }
}

@Composable
private fun PresenceOptionRow(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onSelect)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.width(12.dp))
        RadioButton(selected = selected, onClick = onSelect, enabled = enabled)
        Spacer(modifier = Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

/** 保存状态行：保存中 / 保存失败（可重试）/ 已保存，与 PWA 的 save-status 行一致。 */
@Composable
private fun PrivacySaveStatus(
    saving: Boolean,
    failed: Boolean,
    saved: Boolean,
    onRetry: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            saving -> CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            failed -> {
                Text(
                    text = stringResource(R.string.privacy_save_failed_retry),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onRetry) {
                    Text(stringResource(R.string.retry))
                }
            }
            saved -> Text(
                text = stringResource(R.string.privacy_saved),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 已读回执设置 + 例外。
 *
 * 与 PWA 的 read-receipt-settings 页一致：用单个开关表达「私聊可见」
 * （开启 = friends，关闭 = nobody），保存失败保留状态行重试。
 */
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
        when {
            state.receiptLoading && state.receipt == null -> {
                Box(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }
            state.receiptFailed -> {
                Column(
                    modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = stringResource(R.string.privacy_load_failed),
                        color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(onClick = { viewModel.loadReceipt() }) {
                        Text(stringResource(R.string.retry))
                    }
                }
            }
            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Card(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.privacy_receipts_title),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = state.receipt?.visibility == "friends",
                                onCheckedChange = viewModel::setReceiptEnabled,
                                enabled = !state.receiptSaving,
                            )
                        }
                        Text(
                            text = stringResource(R.string.privacy_receipts_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                        PrivacySaveStatus(
                            saving = state.receiptSaving,
                            failed = state.receiptSaveFailed,
                            saved = false,
                            onRetry = viewModel::retryReceiptSave,
                        )
                    }
                    PrivacyExceptionsSection(
                        kind = PrivacyExceptionKind.READ_RECEIPTS,
                        state = state,
                        viewModel = viewModel,
                    )
                }
            }
        }
    }
}

/**
 * 隐私例外区：按好友覆盖全局策略。
 *
 * 与 PWA 的 privacy-exceptions 一致：
 * - 行内「移除」把覆盖值写回 `inherit`；
 * - 点行或从选择器里挑好友后弹出「始终分享 / 始终隐藏」单选，未选不能保存；
 * - 保存失败只在底部提示「保存失败，请重试」，选择器保持打开方便重试。
 */
@Composable
private fun PrivacyExceptionsSection(
    kind: String,
    state: PrivacyUiState,
    viewModel: PrivacyViewModel,
) {
    val rows = state.exceptions[kind]
    val failed = state.exceptionsFailed[kind] == true
    val saveFailed = state.exceptionsSaveFailed[kind] == true
    val busy = state.exceptionBusy.isNotEmpty()
    var pickerOpen by rememberSaveable(kind) { mutableStateOf(false) }
    var editingUser by remember { mutableStateOf<MemberSummaryDto?>(null) }
    var editingShare by remember { mutableStateOf<Boolean?>(null) }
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
                    .clickable(enabled = !busy && rows != null) {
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
                    onEdit = {
                        editingUser = row.user
                        editingShare = row.share
                    },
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
                        .clickable(enabled = !busy) { confirmClear = true }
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
        if (saveFailed) {
            Text(
                text = stringResource(R.string.privacy_save_failed_retry),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
            )
        }
    }

    // 先声明选择器、再声明编辑弹窗：Compose 的 Dialog 按组合顺序叠放，
    // 后组合的在最上层，保证「挑好友 → 选分享/隐藏」时编辑弹窗压在选择器上面。
    if (pickerOpen) {
        FriendPickerDialog(
            state = state,
            existing = rows.orEmpty().mapTo(HashSet()) { it.user.uid },
            busy = busy,
            saveFailed = saveFailed,
            onRefresh = { viewModel.loadFriends() },
            onPick = { user ->
                editingUser = user
                editingShare = null
            },
            onDismiss = { pickerOpen = false },
        )
    }

    // 编辑弹窗：单选「始终分享 / 始终隐藏」，未选时不能保存（PWA 的 confirm handler）。
    editingUser?.let { user ->
        AlertDialog(
            onDismissRequest = {
                editingUser = null
                editingShare = null
            },
            title = {
                Text(
                    text = user.username?.takeIf { it.isNotBlank() } ?: user.uid.toString(),
                )
            },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    ExceptionChoiceRow(
                        label = stringResource(R.string.privacy_exceptions_share),
                        selected = editingShare == true,
                        onClick = { editingShare = true },
                    )
                    ExceptionChoiceRow(
                        label = stringResource(R.string.privacy_exceptions_hide),
                        selected = editingShare == false,
                        onClick = { editingShare = false },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = editingShare != null && !busy,
                    onClick = {
                        val share = editingShare ?: return@TextButton
                        viewModel.setException(kind, user, share) {
                            // 只有写入成功才收起选择器；失败时留在原地重试。
                            pickerOpen = false
                        }
                        editingUser = null
                        editingShare = null
                    },
                ) {
                    Text(stringResource(R.string.friend_verification_save))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        editingUser = null
                        editingShare = null
                    },
                ) {
                    Text(stringResource(R.string.settings_cancel))
                }
            },
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.privacy_exceptions_clear_title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        viewModel.clearExceptions(kind)
                    },
                ) {
                    Text(
                        text = stringResource(R.string.settings_delete),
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
private fun ExceptionChoiceRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(modifier = Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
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
            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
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
            TextButton(onClick = onRemove) {
                Text(stringResource(R.string.privacy_exceptions_remove))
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
    saveFailed: Boolean,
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
                OutlinedTextField(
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
                if (saveFailed) {
                    Text(
                        text = stringResource(R.string.privacy_save_failed_retry),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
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

/**
 * 好友验证设置：与 PWA 的 friend-verification 页一致。
 *
 * - 非「回答问题」模式选中即保存；
 * - 问题模式由顶栏「保存」提交，保存成功后回到上一页；
 * - 保存失败只留「保存失败，请重试」，离开前对未保存修改二次确认。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FriendVerificationScreen(
    viewModel: PrivacyViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsState()
    val friend = state.friend
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.loadFriendSettings() }

    // 问题模式保存成功后离开本页：与 PWA 保存后 `panels.back()` 一致。
    LaunchedEffect(friend.saved, friend.draft.mode) {
        if (friend.saved && friend.draft.mode == FriendVerificationMode.QUESTION) onBack()
    }

    val requestLeave: () -> Unit = {
        when {
            friend.saving -> Unit
            friend.dirty -> confirmDiscard = true
            else -> onBack()
        }
    }
    BackHandler(onBack = requestLeave)

    val questionMode = friend.draft.mode == FriendVerificationMode.QUESTION
    val canSave = !friend.loading && !friend.failed && !friend.saving &&
        friend.dirty && (!questionMode || friend.questionValid)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_friend_verification)) },
                navigationIcon = {
                    IconButton(onClick = requestLeave) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back),
                        )
                    }
                },
                actions = {
                    if (questionMode && !friend.loading && !friend.failed) {
                        TextButton(onClick = viewModel::saveFriendSettings, enabled = canSave) {
                            if (friend.saving) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Text(stringResource(R.string.friend_verification_save))
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        when {
            friend.loading -> {
                Box(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }
            friend.failed -> {
                Column(
                    modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = stringResource(R.string.friend_verification_load_failed),
                        color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(onClick = viewModel::loadFriendSettings) {
                        Text(stringResource(R.string.retry))
                    }
                }
            }
            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                ) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        FriendVerificationMode.ALL.forEachIndexed { index, option ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !friend.saving) {
                                        viewModel.chooseFriendMode(option)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = friendModeIcon(option),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                RadioButton(
                                    selected = friend.draft.mode == option,
                                    onClick = { viewModel.chooseFriendMode(option) },
                                    enabled = !friend.saving,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = friendModeLabel(option),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            }
                            if (index < FriendVerificationMode.ALL.lastIndex) {
                                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(friendModeDescription(friend.draft.mode)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (questionMode) {
                        Spacer(modifier = Modifier.height(20.dp))
                        Text(
                            text = stringResource(R.string.friend_verification_question_label),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = friend.draft.question,
                            onValueChange = viewModel::editFriendQuestion,
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = {
                                Text(stringResource(R.string.friend_verification_question_hint))
                            },
                            enabled = !friend.saving,
                            supportingText = {
                                if (!friend.questionValid) {
                                    Text(
                                        text = stringResource(R.string.friend_verification_question_required),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            },
                            minLines = 2,
                        )
                    }

                    FriendVerificationStatus(
                        friend = friend,
                        questionMode = questionMode,
                        onRetry = viewModel::saveFriendSettings,
                    )
                }
            }
        }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.friend_verification_discard_title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDiscard = false
                        viewModel.discardFriendDraft()
                        onBack()
                    },
                ) {
                    Text(
                        text = stringResource(R.string.friend_verification_discard),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) {
                    Text(stringResource(R.string.settings_cancel))
                }
            },
        )
    }
}

/** 保存状态条：保存中 / 保存失败（非问题模式可重试）/ 已保存。 */
@Composable
private fun FriendVerificationStatus(
    friend: FriendVerificationUiState,
    questionMode: Boolean,
    onRetry: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            friend.saving -> {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            }
            friend.saveFailed -> {
                Text(
                    text = stringResource(R.string.privacy_save_failed_retry),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                if (!questionMode) {
                    TextButton(onClick = onRetry) {
                        Text(stringResource(R.string.retry))
                    }
                }
            }
            friend.saved -> {
                Text(
                    text = stringResource(R.string.privacy_saved),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun friendModeIcon(mode: String): ImageVector = when (mode) {
    FriendVerificationMode.NEED_MESSAGE -> Icons.Filled.Chat
    FriendVerificationMode.QUESTION -> Icons.Filled.HelpOutline
    FriendVerificationMode.FORBID -> Icons.Filled.Block
    else -> Icons.Filled.PersonAdd
}

private fun friendModeDescription(mode: String): Int = when (mode) {
    FriendVerificationMode.NEED_MESSAGE -> R.string.friend_verification_desc_need_message
    FriendVerificationMode.QUESTION -> R.string.friend_verification_desc_question
    FriendVerificationMode.FORBID -> R.string.friend_verification_desc_forbid
    else -> R.string.friend_verification_desc_direct
}
