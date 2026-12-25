package net.paigu.chahua.ui.download

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import net.paigu.chahua.R
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.data.AppLocale
import net.paigu.chahua.data.DownloadKind
import net.paigu.chahua.data.DownloadManager
import net.paigu.chahua.data.DownloadStatus
import net.paigu.chahua.data.DownloadTask
import net.paigu.chahua.ui.media.DownloadedFileActions
import net.paigu.chahua.ui.main.formatBytes
import net.paigu.chahua.ui.theme.ChahuaTheme

class DownloadsActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase, AppGraph.settings.snapshot().language))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ChahuaTheme {
                DownloadsScreen(onBack = { finish() })
            }
        }
    }

    companion object {
        fun createIntent(context: Context): Intent =
            Intent(context, DownloadsActivity::class.java)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DownloadsScreen(onBack: () -> Unit) {
    val tasks by DownloadManager.tasks.collectAsState()
    val active = tasks.filter { it.isActive }
    val history = tasks.filter { !it.isActive }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.downloads_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back),
                        )
                    }
                },
                actions = {
                    if (history.isNotEmpty()) {
                        TextButton(onClick = { DownloadManager.clearHistory() }) {
                            Text(stringResource(R.string.downloads_action_clear_history))
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (active.isEmpty() && history.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.downloads_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            if (active.isNotEmpty()) {
                item(key = "active_header") {
                    DownloadSectionHeader(stringResource(R.string.downloads_section_active))
                }
                items(active, key = { it.id }) { task ->
                    ActiveDownloadRow(task)
                    HorizontalDivider()
                }
            }
            if (history.isNotEmpty()) {
                item(key = "history_header") {
                    DownloadSectionHeader(stringResource(R.string.downloads_section_history))
                }
                items(history, key = { it.id }) { task ->
                    HistoryDownloadRow(task)
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun DownloadSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp),
    )
}

@Composable
private fun ActiveDownloadRow(task: DownloadTask) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = taskKindLabel(task),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            TextButton(onClick = { DownloadManager.cancel(task.id) }) {
                Text(stringResource(R.string.downloads_action_cancel))
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        val progress = task.progress
        if (progress != null) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = downloadProgressText(task),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun HistoryDownloadRow(task: DownloadTask) {
    val context = LocalContext.current
    val canOpen = task.kind == DownloadKind.FILE && task.status == DownloadStatus.COMPLETED
    val openFile = { DownloadedFileActions.openCompletedFile(context, task) }
    val rowModifier = if (canOpen) {
        Modifier
            .fillMaxWidth()
            .clickable(onClick = openFile)
    } else {
        Modifier.fillMaxWidth()
    }
    Column(
        modifier = rowModifier
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = taskKindLabel(task) + " · " + statusLabel(task.status),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (
                        task.status == DownloadStatus.FAILED ||
                        task.status == DownloadStatus.MISSING
                    ) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(top = 2.dp),
                )
                Text(
                    text = historyMeta(task),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
                task.error?.takeIf { it.isNotBlank() }?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (canOpen) {
                TextButton(onClick = openFile) {
                    Text(stringResource(R.string.downloads_action_open))
                }
            } else if (
                task.status == DownloadStatus.FAILED ||
                task.status == DownloadStatus.CANCELED ||
                task.status == DownloadStatus.MISSING
            ) {
                TextButton(onClick = { DownloadManager.retry(task.id) }) {
                    Text(
                        stringResource(
                            if (task.status == DownloadStatus.MISSING) {
                                R.string.downloads_action_redownload
                            } else {
                                R.string.downloads_action_retry
                            },
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun taskKindLabel(task: DownloadTask): String {
    val kind = when (task.kind) {
        DownloadKind.FILE -> stringResource(R.string.downloads_kind_file)
        DownloadKind.VIDEO_CACHE -> stringResource(R.string.downloads_kind_video)
    }
    return if (!task.history) {
        kind + " · " + stringResource(R.string.downloads_auto_cache)
    } else {
        kind
    }
}

@Composable
private fun statusLabel(status: DownloadStatus): String = stringResource(
    when (status) {
        DownloadStatus.RUNNING -> R.string.downloads_status_running
        DownloadStatus.COMPLETED -> R.string.downloads_status_completed
        DownloadStatus.FAILED -> R.string.downloads_status_failed
        DownloadStatus.CANCELED -> R.string.downloads_status_canceled
        DownloadStatus.MISSING -> R.string.downloads_status_missing
    },
)

@Composable
private fun downloadProgressText(task: DownloadTask): String {
    val speed = if (task.speedBytesPerSec > 0L) {
        formatBytes(task.speedBytesPerSec) + "/s"
    } else {
        "--"
    }
    return if (task.totalBytes > 0L) {
        val percent = ((task.downloadedBytes * 100L) / task.totalBytes).coerceIn(0L, 100L).toInt()
        stringResource(
            R.string.downloads_progress_text,
            percent,
            formatBytes(task.downloadedBytes),
            formatBytes(task.totalBytes),
            speed,
        )
    } else {
        stringResource(
            R.string.downloads_progress_unknown,
            formatBytes(task.downloadedBytes),
            speed,
        )
    }
}

private val downloadTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault())

private fun historyMeta(task: DownloadTask): String {
    val size = formatBytes(if (task.totalBytes > 0L) task.totalBytes else task.downloadedBytes)
    val time = downloadTimeFormatter.format(Instant.ofEpochMilli(task.updatedAt))
    return "$size · $time"
}
