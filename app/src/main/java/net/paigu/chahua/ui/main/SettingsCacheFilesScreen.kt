package net.paigu.chahua.ui.main

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import net.paigu.chahua.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CacheFilesScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.cacheFilesState.collectAsState()
    val context = LocalContext.current
    var filterName by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingEntry by remember { mutableStateOf<CacheFileEntry?>(null) }
    var pendingCategory by remember { mutableStateOf<CacheCategory?>(null) }
    val selectedCategory = filterName?.let {
        runCatching { CacheCategory.valueOf(it) }.getOrNull()
    }

    LaunchedEffect(Unit) { viewModel.loadCacheFiles() }
    LaunchedEffect(state.message) {
        state.message?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            viewModel.dismissCacheFilesMessage()
        }
    }

    val filtered = remember(state.entries, selectedCategory) {
        state.entries
            .filter { selectedCategory == null || it.category == selectedCategory }
            .sortedByDescending { it.sizeBytes }
    }
    val selectedSize = filtered.sumOf { it.sizeBytes }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_cache_files_title)) },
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
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
            ) {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { filterName = null },
                    label = { Text(stringResource(R.string.settings_cache_files_all)) },
                )
                CacheCategory.entries.forEach { category ->
                    val count = state.entries.count { it.category == category }
                    if (count > 0) {
                        FilterChip(
                            selected = selectedCategory == category,
                            onClick = { filterName = category.name },
                            label = {
                                Text(
                                    stringResource(cacheCategoryLabel(category)) + " " + count,
                                )
                            },
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        R.string.settings_cache_files_summary,
                        filtered.size,
                        formatBytes(selectedSize),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                if (selectedCategory != null && filtered.isNotEmpty()) {
                    TextButton(onClick = { pendingCategory = selectedCategory }) {
                        Text(stringResource(R.string.settings_cache_files_clear_category))
                    }
                }
            }
            HorizontalDivider()
            when {
                state.loading && state.entries.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
                filtered.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.settings_cache_files_empty),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                else -> {
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(filtered, key = { it.id }) { entry ->
                            CacheFileRow(
                                entry = entry,
                                onDelete = { pendingEntry = entry },
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }

    pendingEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingEntry = null },
            title = { Text(stringResource(R.string.settings_cache_files_delete_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.settings_cache_files_delete_message,
                        entry.displayName,
                        formatBytes(entry.sizeBytes),
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingEntry = null
                        viewModel.deleteCacheFile(entry)
                    },
                ) {
                    Text(stringResource(R.string.settings_cache_file_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingEntry = null }) {
                    Text(stringResource(R.string.settings_cancel))
                }
            },
        )
    }

    pendingCategory?.let { category ->
        val entries = state.entries.filter { it.category == category }
        AlertDialog(
            onDismissRequest = { pendingCategory = null },
            title = { Text(stringResource(R.string.settings_cache_files_delete_category_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.settings_cache_files_delete_category_message,
                        stringResource(cacheCategoryLabel(category)),
                        entries.size,
                        formatBytes(entries.sumOf { it.sizeBytes }),
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingCategory = null
                        viewModel.deleteCacheCategory(category)
                    },
                ) {
                    Text(stringResource(R.string.settings_cache_files_clear_category))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingCategory = null }) {
                    Text(stringResource(R.string.settings_cancel))
                }
            },
        )
    }
}

@Composable
private fun CacheFileRow(
    entry: CacheFileEntry,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.displayName,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(cacheCategoryLabel(entry.category)) +
                    " · " + formatBytes(entry.sizeBytes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (entry.lastUsedAt > 0L) {
                Text(
                    text = stringResource(
                        R.string.settings_cache_file_time,
                        formatCacheTimestamp(entry.lastUsedAt),
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IconButton(onClick = onDelete) {
            Icon(
                Icons.Filled.Delete,
                contentDescription = stringResource(R.string.settings_cache_file_delete),
            )
        }
    }
}

private fun cacheCategoryLabel(category: CacheCategory): Int = when (category) {
    CacheCategory.CHAT_IMAGE -> R.string.settings_cache_category_chat_image
    CacheCategory.STABLE_IMAGE -> R.string.settings_cache_category_stable_image
    CacheCategory.VIDEO -> R.string.settings_cache_category_video
    CacheCategory.VOICE -> R.string.settings_cache_category_voice
    CacheCategory.VIDEO_THUMBNAIL -> R.string.settings_cache_category_thumbnail
    CacheCategory.TEMP -> R.string.settings_cache_category_temp
}

private val cacheTimestampFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault())

private fun formatCacheTimestamp(ms: Long): String =
    cacheTimestampFormatter.format(Instant.ofEpochMilli(ms))
