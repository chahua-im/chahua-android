package net.paigu.chahua.ui.main

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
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
    var sortName by rememberSaveable { mutableStateOf(CacheSizeSort.SIZE_DESC.name) }
    var selecting by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    var detailId by remember { mutableStateOf<String?>(null) }
    var pendingEntry by remember { mutableStateOf<CacheFileEntry?>(null) }
    var pendingBulkDelete by remember { mutableStateOf(false) }
    var pendingCategory by remember { mutableStateOf<CacheCategory?>(null) }

    val selectedCategory = filterName?.let {
        runCatching { CacheCategory.valueOf(it) }.getOrNull()
    }
    val sortOrder = runCatching { CacheSizeSort.valueOf(sortName) }
        .getOrDefault(CacheSizeSort.SIZE_DESC)
    val filtered = remember(state.entries, selectedCategory, sortOrder) {
        sortCacheEntries(
            state.entries.filter { selectedCategory == null || it.category == selectedCategory },
            sortOrder,
        )
    }
    val selectedEntries = remember(state.entries, selectedIds) {
        state.entries.filter { it.id in selectedIds }
    }
    val allSelected = filtered.isNotEmpty() && filtered.all { it.id in selectedIds }
    val detailEntry = detailId?.let { id -> state.entries.firstOrNull { it.id == id } }

    LaunchedEffect(Unit) { viewModel.loadCacheFiles() }
    LaunchedEffect(state.message) {
        state.message?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            viewModel.dismissCacheFilesMessage()
        }
    }
    LaunchedEffect(state.entries) {
        val existingIds = state.entries.mapTo(HashSet()) { it.id }
        if (selectedIds.any { it !in existingIds }) {
            selectedIds = selectedIds.filterTo(HashSet()) { it in existingIds }
        }
        if (detailId != null && detailId !in existingIds) {
            detailId = null
        }
    }

    BackHandler(enabled = detailEntry != null || selecting) {
        if (detailEntry != null) {
            detailId = null
        } else {
            selecting = false
            selectedIds = emptySet()
        }
    }

    if (detailEntry != null) {
        CacheFileDetailScreen(
            entry = detailEntry,
            pausePlayback = pendingEntry?.id == detailEntry.id,
            onBack = { detailId = null },
            onDelete = { pendingEntry = detailEntry },
        )
    } else {
        CacheFilesOverview(
            state = state,
            selectedCategory = selectedCategory,
            filtered = filtered,
            sortOrder = sortOrder,
            selecting = selecting,
            selectedEntries = selectedEntries,
            allSelected = allSelected,
            onBack = onBack,
            onSelectFilter = { name ->
                if (selecting) {
                    selecting = false
                    selectedIds = emptySet()
                }
                filterName = name
            },
            onToggleSort = {
                sortName = if (sortOrder == CacheSizeSort.SIZE_DESC) {
                    CacheSizeSort.SIZE_ASC.name
                } else {
                    CacheSizeSort.SIZE_DESC.name
                }
            },
            onEnterSelection = { entry ->
                selecting = true
                selectedIds = if (entry == null) emptySet() else setOf(entry.id)
            },
            onExitSelection = {
                selecting = false
                selectedIds = emptySet()
            },
            onToggleSelected = { entry ->
                selectedIds = if (entry.id in selectedIds) {
                    selectedIds - entry.id
                } else {
                    selectedIds + entry.id
                }
            },
            onSelectAll = {
                selectedIds = if (allSelected) {
                    emptySet()
                } else {
                    filtered.mapTo(HashSet()) { it.id }
                }
            },
            onOpenDetail = { detailId = it.id },
            onDeleteEntry = { pendingEntry = it },
            onClearCategory = { pendingCategory = it },
            onRequestBulkDelete = { pendingBulkDelete = true },
        )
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

    if (pendingBulkDelete) {
        val count = selectedEntries.size
        val totalBytes = selectedEntries.sumOf { it.sizeBytes }
        AlertDialog(
            onDismissRequest = { pendingBulkDelete = false },
            title = { Text(stringResource(R.string.settings_cache_files_bulk_delete_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.settings_cache_files_bulk_delete_message,
                        count,
                        formatBytes(totalBytes),
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingBulkDelete = false
                        val entriesToDelete = selectedEntries
                        selecting = false
                        selectedIds = emptySet()
                        viewModel.deleteCacheFiles(entriesToDelete)
                    },
                    enabled = count > 0,
                ) {
                    Text(stringResource(R.string.settings_cache_file_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingBulkDelete = false }) {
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CacheFilesOverview(
    state: CacheFilesUiState,
    selectedCategory: CacheCategory?,
    filtered: List<CacheFileEntry>,
    sortOrder: CacheSizeSort,
    selecting: Boolean,
    selectedEntries: List<CacheFileEntry>,
    allSelected: Boolean,
    onBack: () -> Unit,
    onSelectFilter: (String?) -> Unit,
    onToggleSort: () -> Unit,
    onEnterSelection: (CacheFileEntry?) -> Unit,
    onExitSelection: () -> Unit,
    onToggleSelected: (CacheFileEntry) -> Unit,
    onSelectAll: () -> Unit,
    onOpenDetail: (CacheFileEntry) -> Unit,
    onDeleteEntry: (CacheFileEntry) -> Unit,
    onClearCategory: (CacheCategory) -> Unit,
    onRequestBulkDelete: () -> Unit,
) {
    val totalBytes = filtered.sumOf { it.sizeBytes }
    val selectedBytes = selectedEntries.sumOf { it.sizeBytes }
    val selectedIdSet = remember(selectedEntries) {
        selectedEntries.mapTo(HashSet()) { it.id }
    }
    val sortLabel = stringResource(
        if (sortOrder == CacheSizeSort.SIZE_DESC) {
            R.string.settings_cache_sort_desc
        } else {
            R.string.settings_cache_sort_asc
        },
    )
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (selecting) {
                            stringResource(
                                R.string.settings_cache_selected_count,
                                selectedEntries.size,
                                formatBytes(selectedBytes),
                            )
                        } else {
                            stringResource(R.string.settings_cache_files_title)
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    if (selecting) {
                        IconButton(onClick = onExitSelection) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(R.string.settings_cancel),
                            )
                        }
                    } else {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.settings_back),
                            )
                        }
                    }
                },
                actions = {
                    if (!selecting && filtered.isNotEmpty()) {
                        TextButton(
                            onClick = { onEnterSelection(null) },
                            enabled = !state.deleting,
                        ) {
                            Text(stringResource(R.string.settings_cache_select))
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (selecting) {
                Surface(tonalElevation = 3.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = onSelectAll,
                            enabled = !state.deleting,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                stringResource(
                                    if (allSelected) {
                                        R.string.settings_cache_unselect_all
                                    } else {
                                        R.string.settings_cache_select_all
                                    },
                                ),
                            )
                        }
                        TextButton(
                            onClick = onToggleSort,
                            enabled = !state.deleting,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(sortLabel)
                        }
                        TextButton(
                            onClick = onRequestBulkDelete,
                            enabled = selectedEntries.isNotEmpty() && !state.deleting,
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.settings_cache_file_delete))
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
            ) {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { onSelectFilter(null) },
                    enabled = !state.deleting,
                    label = { Text(stringResource(R.string.settings_cache_files_all)) },
                )
                CacheCategory.entries.forEach { category ->
                    val count = state.entries.count { it.category == category }
                    if (count > 0) {
                        FilterChip(
                            selected = selectedCategory == category,
                            onClick = { onSelectFilter(category.name) },
                            enabled = !state.deleting,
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
                    .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        R.string.settings_cache_files_summary,
                        filtered.size,
                        formatBytes(totalBytes),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                if (!selecting) {
                    TextButton(onClick = onToggleSort, enabled = !state.deleting) {
                        Text(sortLabel)
                    }
                }
                if (!selecting && selectedCategory != null && filtered.isNotEmpty()) {
                    TextButton(
                        onClick = { onClearCategory(selectedCategory) },
                        enabled = !state.deleting,
                    ) {
                        Text(stringResource(R.string.settings_cache_files_clear_category))
                    }
                }
            }
            if (state.deleting) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    val progress = if (state.deleteTotal > 0) {
                        state.deleteCompleted.toFloat() / state.deleteTotal
                    } else {
                        0f
                    }
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = stringResource(
                            R.string.settings_cache_delete_progress,
                            state.deleteCompleted,
                            state.deleteTotal,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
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
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.settings_cache_files_empty),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                selectedCategory != null && !selectedCategory.hasVisualPreview -> {
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(filtered, key = { it.id }) { entry ->
                            CacheFileListRow(
                                entry = entry,
                                selectionMode = selecting,
                                selected = entry.id in selectedIdSet,
                                enabled = !state.deleting,
                                onToggle = { onToggleSelected(entry) },
                                onEnterSelection = { onEnterSelection(entry) },
                                onDelete = { onDeleteEntry(entry) },
                            )
                            HorizontalDivider()
                        }
                    }
                }
                else -> {
                    val mediaEntries = filtered.filter { it.hasVisualPreview }
                    val otherEntries = filtered.filterNot { it.hasVisualPreview }
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 88.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (selectedCategory == null && mediaEntries.isNotEmpty()) {
                            item(key = "media_header", span = { GridItemSpan(maxLineSpan) }) {
                                CacheSectionHeader(stringResource(R.string.settings_cache_media_section))
                            }
                        }
                        gridItems(mediaEntries, key = { it.id }) { entry ->
                            CacheMediaGridCell(
                                entry = entry,
                                selectionMode = selecting,
                                selected = entry.id in selectedIdSet,
                                enabled = !state.deleting,
                                onOpen = { onOpenDetail(entry) },
                                onToggle = { onToggleSelected(entry) },
                                onEnterSelection = { onEnterSelection(entry) },
                            )
                        }
                        if (otherEntries.isNotEmpty()) {
                            item(key = "other_header", span = { GridItemSpan(maxLineSpan) }) {
                                CacheSectionHeader(stringResource(R.string.settings_cache_other_section))
                            }
                            gridItems(
                                items = otherEntries,
                                key = { it.id },
                                span = { GridItemSpan(maxLineSpan) },
                            ) { entry ->
                                Column {
                                    CacheFileListRow(
                                        entry = entry,
                                        selectionMode = selecting,
                                        selected = entry.id in selectedIdSet,
                                        enabled = !state.deleting,
                                        onToggle = { onToggleSelected(entry) },
                                        onEnterSelection = { onEnterSelection(entry) },
                                        onDelete = { onDeleteEntry(entry) },
                                    )
                                    HorizontalDivider()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CacheSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CacheMediaGridCell(
    entry: CacheFileEntry,
    selectionMode: Boolean,
    selected: Boolean,
    enabled: Boolean,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onEnterSelection: () -> Unit,
) {
    val context = LocalContext.current
    val targetPx = with(LocalDensity.current) { 96.dp.roundToPx() }
    val thumb by produceState<CacheThumbnail?>(
        initialValue = CachePreviewLoader.peek(entry, targetPx),
        entry.id,
        entry.sizeBytes,
        entry.lastUsedAt,
        targetPx,
    ) {
        value = CachePreviewLoader.loadThumbnail(context.applicationContext, entry, targetPx)
    }
    val longClick = if (selectionMode) null else onEnterSelection
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .semantics { contentDescription = entry.displayName }
            .combinedClickable(
                enabled = enabled,
                onClick = { if (selectionMode) onToggle() else onOpen() },
                onLongClick = longClick,
            ),
    ) {
        val thumbnail = thumb
        if (thumbnail != null) {
            Image(
                bitmap = remember(thumbnail) { thumbnail.bitmap.asImageBitmap() },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = if (entry.mediaKind == CacheMediaKind.VIDEO) {
                    Icons.Filled.VideoLibrary
                } else {
                    Icons.Filled.PhotoLibrary
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(32.dp),
            )
        }
        if (entry.mediaKind == CacheMediaKind.VIDEO) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
            }
            if (thumbnail != null && thumbnail.durationMs > 0L) {
                CacheOverlayBadge(
                    text = formatCacheDuration(thumbnail.durationMs),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp),
                )
            }
        }
        CacheOverlayBadge(
            text = formatBytes(entry.sizeBytes),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(4.dp),
        )
        if (selectionMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (selected) 0.30f else 0.08f)),
            )
            Icon(
                imageVector = if (selected) {
                    Icons.Filled.CheckCircle
                } else {
                    Icons.Filled.RadioButtonUnchecked
                },
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(25.dp)
                    .background(Color.Black.copy(alpha = 0.28f), CircleShape),
            )
        }
    }
}

@Composable
private fun CacheOverlayBadge(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = Color.White,
        fontSize = 10.sp,
        lineHeight = 12.sp,
        maxLines = 1,
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(3.dp))
            .padding(horizontal = 4.dp, vertical = 2.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CacheFileListRow(
    entry: CacheFileEntry,
    selectionMode: Boolean,
    selected: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
    onEnterSelection: () -> Unit,
    onDelete: () -> Unit,
) {
    val longClick = if (selectionMode) null else onEnterSelection
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                enabled = enabled,
                onClick = { if (selectionMode) onToggle() },
                onLongClick = longClick,
            )
            .padding(start = if (selectionMode) 4.dp else 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selectionMode) {
            Checkbox(
                checked = selected,
                onCheckedChange = { onToggle() },
                enabled = enabled,
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.displayName,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(cacheCategoryLabel(entry.category)) +
                        " · " + formatBytes(entry.sizeBytes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (entry.category == CacheCategory.VIDEO && !entry.isComplete) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.settings_cache_detail_incomplete_video),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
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
        if (!selectionMode) {
            IconButton(onClick = onDelete, enabled = enabled) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.settings_cache_file_delete),
                )
            }
        }
    }
}

private val CacheCategory.hasVisualPreview: Boolean
    get() = when (this) {
        CacheCategory.CHAT_IMAGE, CacheCategory.STABLE_IMAGE, CacheCategory.VIDEO -> true
        CacheCategory.VOICE, CacheCategory.VIDEO_THUMBNAIL, CacheCategory.TEMP -> false
    }

internal fun cacheCategoryLabel(category: CacheCategory): Int = when (category) {
    CacheCategory.CHAT_IMAGE -> R.string.settings_cache_category_chat_image
    CacheCategory.STABLE_IMAGE -> R.string.settings_cache_category_stable_image
    CacheCategory.VIDEO -> R.string.settings_cache_category_video
    CacheCategory.VOICE -> R.string.settings_cache_category_voice
    CacheCategory.VIDEO_THUMBNAIL -> R.string.settings_cache_category_thumbnail
    CacheCategory.TEMP -> R.string.settings_cache_category_temp
}

private val cacheTimestampFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault())

internal fun formatCacheTimestamp(ms: Long): String =
    cacheTimestampFormatter.format(Instant.ofEpochMilli(ms))
