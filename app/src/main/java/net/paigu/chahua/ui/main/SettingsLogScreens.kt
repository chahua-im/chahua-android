package net.paigu.chahua.ui.main

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import net.paigu.chahua.R
import net.paigu.chahua.data.LogLevelOption
import net.paigu.chahua.data.buildAppLogExport
import net.paigu.chahua.data.buildNetworkLogExport
import net.paigu.chahua.data.formatLogEntry
import net.paigu.chahua.data.formatNetworkEntry

/** 开发者菜单：应用日志查看器（按等级与关键字过滤、复制、清空）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppLogViewerScreen(
    viewModel: LogViewerViewModel,
    onBack: () -> Unit,
) {
    val logs by viewModel.appLogs.collectAsState()
    val levelFilter by viewModel.levelFilter.collectAsState()
    val query by viewModel.query.collectAsState()
    val context = LocalContext.current
    var confirmClear by rememberSaveable { mutableStateOf(false) }

    val filtered = remember(logs, levelFilter, query) {
        val needle = query.trim()
        logs.filter { entry ->
            (levelFilter == LogViewerViewModel.LEVEL_ALL || entry.level.key == levelFilter) &&
                (needle.isEmpty() ||
                    entry.tag.contains(needle, ignoreCase = true) ||
                    entry.message.contains(needle, ignoreCase = true))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.dev_app_logs)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back),
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            copyToClipboard(context, buildAppLogExport(filtered))
                            Toast.makeText(context, R.string.log_copied, Toast.LENGTH_SHORT).show()
                        },
                        enabled = filtered.isNotEmpty(),
                    ) {
                        Icon(
                            Icons.Filled.ContentCopy,
                            contentDescription = stringResource(R.string.log_copy),
                        )
                    }
                    IconButton(
                        onClick = { confirmClear = true },
                        enabled = logs.isNotEmpty(),
                    ) {
                        Icon(
                            Icons.Filled.DeleteSweep,
                            contentDescription = stringResource(R.string.log_clear),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = query,
                onValueChange = viewModel::setQuery,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text(stringResource(R.string.log_search)) },
                singleLine = true,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val levels = listOf(
                    LogViewerViewModel.LEVEL_ALL to stringResource(R.string.log_level_all),
                    LogLevelOption.DEBUG.key to stringResource(R.string.settings_log_level_debug),
                    LogLevelOption.INFO.key to stringResource(R.string.settings_log_level_info),
                    LogLevelOption.WARN.key to stringResource(R.string.settings_log_level_warn),
                    LogLevelOption.ERROR.key to stringResource(R.string.settings_log_level_error),
                )
                levels.forEach { (key, label) ->
                    FilterChip(
                        selected = levelFilter == key,
                        onClick = { viewModel.setLevelFilter(key) },
                        label = { Text(label) },
                    )
                }
            }
            Text(
                text = stringResource(R.string.log_entries_count, filtered.size, logs.size),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            HorizontalDivider()
            if (filtered.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = stringResource(R.string.log_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(filtered.asReversed(), key = { "${it.timeMillis}-${it.tag}-${it.message.hashCode()}" }) { entry ->
                        Text(
                            text = formatLogEntry(entry),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = levelColor(entry.level),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.log_clear_title)) },
            text = { Text(stringResource(R.string.log_clear_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        viewModel.clearAppLogs()
                    },
                ) {
                    Text(
                        text = stringResource(R.string.log_clear),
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

/** 开发者菜单：网络日志查看器（方法/脱敏 URL/状态/耗时/失败片段）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NetworkLogViewerScreen(
    viewModel: LogViewerViewModel,
    onBack: () -> Unit,
) {
    val logs by viewModel.networkLogs.collectAsState()
    val query by viewModel.query.collectAsState()
    val context = LocalContext.current
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf<Long?>(null) }

    val filtered = remember(logs, query) {
        val needle = query.trim()
        logs.filter {
            needle.isEmpty() ||
                it.url.contains(needle, ignoreCase = true) ||
                it.method.contains(needle, ignoreCase = true) ||
                it.error?.contains(needle, ignoreCase = true) == true
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.dev_network_logs)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back),
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            copyToClipboard(context, buildNetworkLogExport(filtered))
                            Toast.makeText(context, R.string.log_copied, Toast.LENGTH_SHORT).show()
                        },
                        enabled = filtered.isNotEmpty(),
                    ) {
                        Icon(
                            Icons.Filled.ContentCopy,
                            contentDescription = stringResource(R.string.log_copy),
                        )
                    }
                    IconButton(
                        onClick = { confirmClear = true },
                        enabled = logs.isNotEmpty(),
                    ) {
                        Icon(
                            Icons.Filled.DeleteSweep,
                            contentDescription = stringResource(R.string.log_clear),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = query,
                onValueChange = viewModel::setQuery,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text(stringResource(R.string.network_log_search)) },
                singleLine = true,
            )
            Text(
                text = stringResource(R.string.log_entries_count, filtered.size, logs.size),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            HorizontalDivider()
            if (filtered.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = stringResource(R.string.network_log_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(filtered.asReversed(), key = { it.timeMillis }) { entry ->
                        val isExpanded = expanded == entry.timeMillis
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { expanded = if (isExpanded) null else entry.timeMillis }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = formatNetworkEntry(entry),
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = if (entry.error != null) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = if (isExpanded) Int.MAX_VALUE else 3,
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.log_clear_title)) },
            text = { Text(stringResource(R.string.log_clear_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        viewModel.clearNetworkLogs()
                    },
                ) {
                    Text(
                        text = stringResource(R.string.log_clear),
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

private fun levelColor(level: LogLevelOption): Color = when (level) {
    LogLevelOption.DEBUG -> Color(0xFF9E9E9E)
    LogLevelOption.INFO -> Color(0xFF1E88E5)
    LogLevelOption.WARN -> Color(0xFFF9A825)
    LogLevelOption.ERROR -> Color(0xFFE53935)
    LogLevelOption.OFF -> Color(0xFF9E9E9E)
}

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("Chahua log", text))
}
