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
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.paigu.chahua.R
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.data.models.NotificationExceptionEntry
import net.paigu.chahua.data.models.displayName
import net.paigu.chahua.ui.common.UserAvatar

/**
 * 通知分类页：账号默认开关 + 该分类下的会话例外。
 *
 * 例外列表来自服务端分页（`users/me/notification-exceptions`），
 * 会话行点击可改通知模式，右侧删除按钮把该会话恢复为「跟随默认」。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NotificationCategoryScreen(
    kind: String,
    viewModel: NotificationSettingsViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsState()
    val category = state.category(kind)
    val defaults = state.defaults
    var editing by remember { mutableStateOf<NotificationExceptionEntry?>(null) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var pickerOpen by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(kind) {
        viewModel.loadDefaults()
        viewModel.loadCategory(kind)
    }

    val title = if (kind == NotificationCategory.GROUP) {
        stringResource(R.string.notification_category_group)
    } else {
        stringResource(R.string.notification_category_direct)
    }
    val enabled = if (kind == NotificationCategory.GROUP) {
        defaults?.muteGroupChatsByDefault == false
    } else {
        defaults?.muteDirectChatsByDefault == false
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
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
        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
            item(key = "default") {
                Card(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = defaults != null && !state.defaultsSaving) {
                                viewModel.setDefault(kind, !enabled)
                            }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (kind == NotificationCategory.GROUP) {
                                Icons.Filled.Group
                            } else {
                                Icons.Filled.Person
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.notification_category_default),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = stringResource(
                                    if (enabled) {
                                        R.string.notification_always_on
                                    } else {
                                        R.string.notification_always_off
                                    },
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (state.defaultsSaving) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Switch(
                                checked = enabled,
                                onCheckedChange = { viewModel.setDefault(kind, it) },
                                enabled = defaults != null,
                            )
                        }
                    }
                }
            }
            item(key = "exceptions_title") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.notification_exceptions_title, category.totalCount),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (category.loading && category.rows.isNotEmpty()) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    }
                }
            }
            item(key = "add") {
                Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { pickerOpen = true }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(
                            text = stringResource(R.string.notification_exceptions_add),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
            when {
                category.loading && category.rows.isEmpty() -> {
                    item(key = "loading") {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                }
                category.failed && category.rows.isEmpty() -> {
                    item(key = "failed") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.notification_exceptions_load_failed),
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { viewModel.loadCategory(kind, force = true) }) {
                                Text(stringResource(R.string.retry))
                            }
                        }
                    }
                }
                category.rows.isEmpty() -> {
                    item(key = "empty") {
                        Text(
                            text = stringResource(R.string.notification_exceptions_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(20.dp),
                        )
                    }
                }
                else -> {
                    items(category.rows, key = { it.chatId }) { row ->
                        NotificationExceptionRow(
                            row = row,
                            busy = state.busyChatId == row.chatId,
                            onClick = { editing = row },
                            onRemove = {
                                viewModel.setChatMode(
                                    chatId = row.chatId,
                                    kind = kind,
                                    mode = net.paigu.chahua.data.models.NotificationSettingMode.INHERIT,
                                )
                            },
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    }
                }
            }
            if (category.nextCursor != null) {
                item(key = "more") {
                    TextButton(
                        onClick = { viewModel.loadMore(kind) },
                        enabled = !category.loadingMore,
                        modifier = Modifier.fillMaxWidth().padding(8.dp),
                    ) {
                        if (category.loadingMore) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Text(stringResource(R.string.notification_load_more))
                        }
                    }
                }
            }
            if (category.totalCount > 0) {
                item(key = "clear") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = state.clearingKind == null) { confirmClear = true }
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Filled.DeleteSweep,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(
                            text = stringResource(R.string.notification_exceptions_clear),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        if (state.clearingKind == kind) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        }
                    }
                }
            }
            item(key = "bottom_space") { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }

    editing?.let { row ->
        val current = state.category(kind).rows.firstOrNull { it.chatId == row.chatId } ?: row
        ChatMuteDialog(
            mutedUntil = current.mutedUntil,
            muteOverride = current.muteOverride,
            busy = state.busyChatId == current.chatId,
            onSelect = { mode, duration ->
                editing = null
                viewModel.setChatMode(current.chatId, kind, mode, duration)
            },
            onDismiss = { editing = null },
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.notification_exceptions_clear_title)) },
            text = { Text(stringResource(R.string.notification_exceptions_clear_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        viewModel.clearCategory(kind)
                    },
                ) {
                    Text(
                        text = stringResource(R.string.notification_exceptions_clear),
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

    if (pickerOpen) {
        ChatPickerForNotificationDialog(
            kind = kind,
            existing = category.rows.mapTo(HashSet()) { it.chatId },
            onPick = { chatId ->
                pickerOpen = false
                viewModel.setChatMode(
                    chatId = chatId,
                    kind = kind,
                    mode = net.paigu.chahua.data.models.NotificationSettingMode.ALWAYS_MUTED,
                )
            },
            onDismiss = { pickerOpen = false },
        )
    }
}

@Composable
private fun NotificationExceptionRow(
    row: NotificationExceptionEntry,
    busy: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !busy, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UserAvatar(
            url = row.avatar ?: row.peer?.avatarUrl,
            name = row.displayName,
            size = 44.dp,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.displayName.ifBlank { row.chatId },
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildString {
                    append(
                        stringResource(
                            if (row.isMuted) {
                                R.string.notification_muted
                            } else {
                                R.string.notification_unmuted
                            },
                        ),
                    )
                    if (row.archived) {
                        append(" · ")
                        append(stringResource(R.string.notification_archived))
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            TextButton(onClick = onRemove) {
                Text(stringResource(R.string.notification_remove_exception))
            }
        }
    }
}

/** 从未进入例外列表的会话里挑一个（只列当前已加载的会话，够用且不额外打接口）。 */
@Composable
private fun ChatPickerForNotificationDialog(
    kind: String,
    existing: Set<String>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val chats by AppGraph.store.chats.collectAsState()
    val candidates = chats.filter { it.kind == kind && it.id !in existing }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.notification_exceptions_add)) },
        text = {
            Column(modifier = Modifier.fillMaxWidth().height(320.dp)) {
                if (candidates.isEmpty()) {
                    Text(
                        text = stringResource(R.string.notification_exceptions_picker_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    )
                } else {
                    LazyColumn {
                        items(candidates, key = { it.id }) { chat ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onPick(chat.id) }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                UserAvatar(
                                    url = chat.peer?.avatarUrl ?: chat.avatar,
                                    name = chat.displayName,
                                    size = 36.dp,
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = chat.displayName.orEmpty().ifBlank { chat.id },
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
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
