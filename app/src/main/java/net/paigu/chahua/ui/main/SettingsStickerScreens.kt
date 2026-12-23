package net.paigu.chahua.ui.main

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.window.embedding.SplitController
import kotlin.math.roundToInt
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import net.paigu.chahua.BuildConfig
import net.paigu.chahua.R
import net.paigu.chahua.data.AppLanguage
import net.paigu.chahua.data.FontSizeOption
import net.paigu.chahua.data.LogLevelOption
import net.paigu.chahua.data.SessionManager
import net.paigu.chahua.data.StickerPrecacheState
import net.paigu.chahua.data.ThemeColorOption
import net.paigu.chahua.data.ThemeModeOption
import net.paigu.chahua.data.models.StickerPackSummaryDto
import net.paigu.chahua.data.models.SavedMessageDto
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.core.ImageCacheGroup
import net.paigu.chahua.ui.auth.AuthActivity
import net.paigu.chahua.ui.chat.ChatActivity
import net.paigu.chahua.ui.common.AuthAsyncImage
import net.paigu.chahua.ui.common.EmptyState
import net.paigu.chahua.ui.common.UserAvatar
import net.paigu.chahua.ui.common.formatListTime
import net.paigu.chahua.ui.common.messagePreviewText
import net.paigu.chahua.ui.theme.ChahuaTheme
import java.text.BreakIterator
import java.util.Locale
import kotlinx.coroutines.flow.distinctUntilChanged

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StickerPacksScreen(
    stickersViewModel: StickersViewModel,
    pinnedReactions: List<String>,
    onPinnedReactionsChange: (List<String>) -> Unit,
    stickerPrecacheEnabled: Boolean,
    stickerPrecacheOnMetered: Boolean,
    onStickerPrecacheEnabledChange: (Boolean) -> Unit,
    onStickerPrecacheOnMeteredChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onOpenPack: (String) -> Unit,
    onOpenDiscovery: () -> Unit,
) {
    val packsState by stickersViewModel.packsState.collectAsState()
    val precacheState by stickersViewModel.precacheState.collectAsState()
    val context = LocalContext.current
    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }

    // 拖拽结束后按「被拖行中心点最近的行」决定目标位置；只对可见范围内生效。
    fun finishDrag(packId: String) {
        val info = listState.layoutInfo
        val dragged = info.visibleItemsInfo.firstOrNull { it.key == packId }
        val packIds = packsState.packs.mapTo(HashSet()) { it.id }
        draggingId = null
        dragOffset = 0f
        if (dragged == null) return
        val center = dragged.offset + dragged.size / 2f + dragOffset
        val target = info.visibleItemsInfo
            .filter { it.key is String && it.key in packIds }
            .minByOrNull { kotlin.math.abs(it.offset + it.size / 2f - center) }
            ?: return
        val from = packsState.packs.indexOfFirst { it.id == packId }
        val to = packsState.packs.indexOfFirst { it.id == target.key }
        if (from >= 0 && to >= 0 && from != to) {
            stickersViewModel.reorderPack(from, to) { err ->
                Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(Unit) { stickersViewModel.loadPacks() }
    LaunchedEffect(packsState.error) {
        packsState.error?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            stickersViewModel.dismissPacksError()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_emoji_stickers)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back),
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showCreateDialog = true }) {
                        Icon(
                            Icons.Filled.Add,
                            contentDescription = stringResource(R.string.settings_create_pack),
                        )
                    }
                },
            )
        },
    ) { padding ->
        // 上方的设置卡片与下方表情包列表放在同一个 LazyColumn 中，一起滚动。
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            item(key = "pinned_reactions") {
                PinnedReactionsCard(
                    pinnedReactions = pinnedReactions,
                    onPinnedReactionsChange = onPinnedReactionsChange,
                )
            }
            item(key = "sticker_precache") {
                StickerPrecacheCard(
                    state = precacheState,
                    enabled = stickerPrecacheEnabled,
                    meteredEnabled = stickerPrecacheOnMetered,
                    onEnabledChange = onStickerPrecacheEnabledChange,
                    onMeteredChange = onStickerPrecacheOnMeteredChange,
                    onPrecache = { stickersViewModel.precacheStickers() },
                )
            }
            item(key = "sticker_discovery") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 12.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenDiscovery)
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Filled.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.sticker_discovery_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            when {
                packsState.loading && packsState.packs.isEmpty() -> {
                    item(key = "loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                }
                packsState.error != null && packsState.packs.isEmpty() -> {
                    item(key = "error") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = packsState.error.orEmpty(),
                                color = MaterialTheme.colorScheme.error,
                            )
                            TextButton(onClick = { stickersViewModel.loadPacks() }) {
                                Text(stringResource(R.string.retry))
                            }
                        }
                    }
                }
                packsState.packs.isEmpty() -> {
                    item(key = "empty") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = stringResource(R.string.settings_packs_empty),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
                else -> {
                    items(packsState.packs, key = { it.id }) { pack ->
                        val dragging = draggingId == pack.id
                        StickerPackRow(
                            pack = pack,
                            owned = pack.id in packsState.ownedIds,
                            onClick = { onOpenPack(pack.id) },
                            dragging = dragging,
                            modifier = Modifier
                                .zIndex(if (dragging) 1f else 0f)
                                .graphicsLayer {
                                    translationY = if (dragging) dragOffset else 0f
                                },
                            dragHandleModifier = Modifier.pointerInput(pack.id) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        draggingId = pack.id
                                        dragOffset = 0f
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        dragOffset += amount.y
                                    },
                                    onDragEnd = { finishDrag(pack.id) },
                                    onDragCancel = {
                                        draggingId = null
                                        dragOffset = 0f
                                    },
                                )
                            },
                        )
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        CreatePackDialog(
            creating = packsState.creating,
            onDismiss = { showCreateDialog = false },
            onCreate = { name ->
                stickersViewModel.createPack(name) { pack ->
                    showCreateDialog = false
                    onOpenPack(pack.id)
                }
            },
        )
    }
}

@Composable
private fun PinnedReactionsCard(
    pinnedReactions: List<String>,
    onPinnedReactionsChange: (List<String>) -> Unit,
) {
    var text by remember { mutableStateOf(pinnedReactions.joinToString("")) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.settings_pinned_reactions),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "(${pinnedReactions.size}/5)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedTextField(
                value = text,
                onValueChange = { input ->
                    text = input
                    val normalized = extractEmojis(input)
                    if (normalized != pinnedReactions) {
                        onPinnedReactionsChange(normalized)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                placeholder = { Text(stringResource(R.string.settings_pinned_reactions_hint)) },
                singleLine = true,
            )
        }
    }
}

/**
 * 表情包预缓存卡片：进入 App 后会自动在后台缓存订阅的表情包，
 * 这里展示进度，并提供一次手动补齐（已缓存的图片会被跳过）。
 */
@Composable
private fun StickerPrecacheCard(
    state: StickerPrecacheState,
    enabled: Boolean,
    meteredEnabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onMeteredChange: (Boolean) -> Unit,
    onPrecache: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_sticker_precache_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = precacheSummary(state),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.lastError != null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                if (state.running) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    TextButton(onClick = onPrecache) {
                        Text(stringResource(R.string.settings_sticker_precache_action))
                    }
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            StickerPrecacheSwitchRow(
                title = stringResource(R.string.settings_sticker_precache_enable_title),
                description = stringResource(R.string.settings_sticker_precache_enable_desc),
                checked = enabled,
                onCheckedChange = onEnabledChange,
            )
            StickerPrecacheSwitchRow(
                title = stringResource(R.string.settings_sticker_precache_metered_title),
                description = stringResource(R.string.settings_sticker_precache_metered_desc),
                checked = meteredEnabled,
                enabled = enabled,
                onCheckedChange = onMeteredChange,
            )
        }
    }
}

@Composable
private fun StickerPrecacheSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}

/** 按预缓存状态拼出卡片副标题。 */
@Composable
private fun precacheSummary(state: StickerPrecacheState): String = when {
    state.lastError != null ->
        stringResource(R.string.settings_sticker_precache_failed, state.lastError)
    state.running && state.total <= 0 ->
        stringResource(R.string.settings_sticker_precache_starting)
    state.running ->
        stringResource(
            R.string.settings_sticker_precache_running,
            state.handled,
            state.total,
        )
    state.finishedAt == 0L ->
        stringResource(R.string.settings_sticker_precache_idle)
    state.failed > 0 ->
        stringResource(
            R.string.settings_sticker_precache_partial,
            state.downloaded + state.cached,
            state.total,
            state.failed,
        )
    else ->
        stringResource(R.string.settings_sticker_precache_done, state.total)
}

/** 按 Unicode 字符簇拆分文本并去重、限量，用于从输入框中提取表情。 */
private fun extractEmojis(text: String): List<String> {
    val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
    iterator.setText(text)
    val result = mutableListOf<String>()
    var start = iterator.first()
    var end = iterator.next()
    while (end != BreakIterator.DONE) {
        val cluster = text.substring(start, end)
        val looksLikeEmoji = cluster.any { it.code > 0x2FFF }
        if (looksLikeEmoji && cluster !in result) {
            result.add(cluster)
            if (result.size >= 5) break
        }
        start = end
        end = iterator.next()
    }
    return result
}

@Composable
private fun StickerPackRow(
    pack: StickerPackSummaryDto,
    owned: Boolean,
    onClick: () -> Unit,
    dragging: Boolean,
    modifier: Modifier = Modifier,
    dragHandleModifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (pack.previewSticker != null) {
                AuthAsyncImage(
                    url = pack.previewSticker.media.url,
                    contentDescription = pack.name,
                    modifier = Modifier.size(48.dp),
                    contentScale = ContentScale.Fit,
                    cacheGroup = ImageCacheGroup.STABLE,
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.EmojiEmotions,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (owned) {
                    Badge(modifier = Modifier.padding(end = 6.dp)) {
                        Text(stringResource(R.string.settings_pack_owned))
                    }
                }
                Text(
                    text = pack.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = stringResource(R.string.settings_pack_sticker_count, pack.stickerCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = Icons.Filled.DragHandle,
            contentDescription = stringResource(R.string.settings_pack_reorder),
            tint = if (dragging) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = dragHandleModifier.padding(horizontal = 8.dp),
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CreatePackDialog(
    creating: Boolean,
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { if (!creating) onDismiss() },
        title = { Text(stringResource(R.string.settings_create_pack)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.settings_pack_name)) },
                placeholder = { Text(stringResource(R.string.settings_pack_name_hint)) },
                singleLine = true,
                enabled = !creating,
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onCreate(name) },
                enabled = name.isNotBlank() && !creating,
            ) {
                Text(stringResource(R.string.settings_create))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !creating) {
                Text(stringResource(R.string.settings_cancel))
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StickerPackDetailScreen(
    packId: String,
    stickersViewModel: StickersViewModel,
    myUid: Int,
    onBack: () -> Unit,
) {
    val detailState by stickersViewModel.detailState.collectAsState()
    val context = LocalContext.current
    var showUnfavoriteConfirm by rememberSaveable { mutableStateOf(false) }
    var showAddSticker by rememberSaveable { mutableStateOf(false) }
    var showEdit by rememberSaveable { mutableStateOf(false) }
    var confirmVisibility by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(packId) { stickersViewModel.loadDetail(packId) }
    LaunchedEffect(detailState.error) {
        detailState.error?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            stickersViewModel.dismissDetailError()
        }
    }

    val detail = detailState.detail
    val owned = detail != null && detail.ownerUid == myUid

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = detail?.name ?: stringResource(R.string.settings_loading),
                        maxLines = 1,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back),
                        )
                    }
                },
                actions = {
                    if (detail != null && owned) {
                        var menuOpen by remember { mutableStateOf(false) }
                        IconButton(onClick = { menuOpen = true }, enabled = !detailState.working) {
                            Icon(
                                Icons.Filled.MoreVert,
                                contentDescription = stringResource(R.string.settings_pack_manage),
                            )
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.settings_pack_edit_info)) },
                                onClick = {
                                    menuOpen = false
                                    showEdit = true
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            if (detail.visibility == "private") {
                                                R.string.settings_pack_make_public
                                            } else {
                                                R.string.settings_pack_make_private
                                            },
                                        ),
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    confirmVisibility = if (detail.visibility == "private") "public" else "private"
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(R.string.settings_pack_delete),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    confirmDelete = true
                                },
                            )
                        }
                        IconButton(
                            onClick = { showAddSticker = true },
                            enabled = !detailState.uploading,
                        ) {
                            Icon(
                                Icons.Filled.Add,
                                contentDescription = stringResource(R.string.settings_add_sticker),
                            )
                        }
                    }
                    if (detail != null && !owned) {
                        TextButton(
                            onClick = { showUnfavoriteConfirm = true },
                            enabled = !detailState.working,
                        ) {
                            Text(
                                text = stringResource(R.string.settings_unfavorite),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                detailState.loading && detail == null -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }
                detailState.error != null && detail == null -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = detailState.error.orEmpty(),
                            color = MaterialTheme.colorScheme.error,
                        )
                        TextButton(onClick = { stickersViewModel.loadDetail(packId) }) {
                            Text(stringResource(R.string.retry))
                        }
                    }
                }
                detail != null && detail.stickers.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.settings_pack_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                detail != null -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(detail.stickers, key = { it.id }) { sticker ->
                            AuthAsyncImage(
                                url = sticker.media.url,
                                contentDescription = sticker.emoji,
                                modifier = Modifier
                                    .size(72.dp),
                                contentScale = ContentScale.Fit,
                                cacheGroup = ImageCacheGroup.STABLE,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showUnfavoriteConfirm) {
        AlertDialog(
            onDismissRequest = { showUnfavoriteConfirm = false },
            title = { Text(stringResource(R.string.settings_unfavorite_confirm_title)) },
            text = { Text(stringResource(R.string.settings_unfavorite_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showUnfavoriteConfirm = false
                        stickersViewModel.unsubscribePack(packId) { onBack() }
                    },
                ) {
                    Text(
                        text = stringResource(R.string.settings_unfavorite),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showUnfavoriteConfirm = false }) {
                    Text(stringResource(R.string.settings_cancel))
                }
            },
        )
    }

    if (showEdit && detail != null) {
        EditStickerPackDialog(
            initialName = detail.name,
            initialDescription = detail.description.orEmpty(),
            saving = detailState.working,
            onDismiss = { showEdit = false },
            onSave = { name, description ->
                stickersViewModel.updatePack(
                    packId = packId,
                    name = name,
                    description = description,
                    visibility = null,
                    onDone = { showEdit = false },
                    onError = { err -> Toast.makeText(context, err, Toast.LENGTH_SHORT).show() },
                )
            },
        )
    }

    confirmVisibility?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmVisibility = null },
            title = {
                Text(
                    stringResource(
                        if (target == "private") {
                            R.string.settings_pack_make_private_title
                        } else {
                            R.string.settings_pack_make_public_title
                        },
                    ),
                )
            },
            text = {
                Text(
                    text = stringResource(
                        if (target == "private") {
                            R.string.settings_pack_private_warning
                        } else {
                            R.string.settings_pack_public_warning
                        },
                    ),
                    color = if (target == "private") {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmVisibility = null
                        stickersViewModel.updatePack(
                            packId = packId,
                            name = null,
                            description = null,
                            visibility = target,
                            onError = { err -> Toast.makeText(context, err, Toast.LENGTH_SHORT).show() },
                        )
                    },
                ) {
                    Text(stringResource(R.string.settings_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmVisibility = null }) {
                    Text(stringResource(R.string.settings_cancel))
                }
            },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.settings_pack_delete_title)) },
            text = {
                Text(
                    text = stringResource(R.string.settings_pack_delete_warning),
                    color = MaterialTheme.colorScheme.error,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        stickersViewModel.deletePack(
                            packId = packId,
                            onDone = onBack,
                            onError = { err -> Toast.makeText(context, err, Toast.LENGTH_SHORT).show() },
                        )
                    },
                ) {
                    Text(
                        text = stringResource(R.string.settings_pack_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.settings_cancel))
                }
            },
        )
    }

    if (showAddSticker) {
        AddStickerDialog(
            uploading = detailState.uploading,
            onDismiss = { showAddSticker = false },
            onUpload = { uri, emoji, name ->
                stickersViewModel.uploadSticker(packId, uri, emoji, name) {
                    showAddSticker = false
                    Toast.makeText(context, R.string.settings_sticker_uploaded, Toast.LENGTH_SHORT).show()
                }
            },
        )
    }
}

/** 编辑贴纸包名称与简介（可见性单独走二次确认）。 */
@Composable
private fun EditStickerPackDialog(
    initialName: String,
    initialDescription: String,
    saving: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String?) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var description by remember { mutableStateOf(initialDescription) }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(stringResource(R.string.settings_pack_edit_info)) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(64) },
                    label = { Text(stringResource(R.string.settings_pack_name)) },
                    singleLine = true,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it.take(255) },
                    label = { Text(stringResource(R.string.sticker_pack_description)) },
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(name.trim(), description.trim().takeIf { it.isNotBlank() }) },
                enabled = name.isNotBlank() && !saving,
            ) {
                if (saving) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.settings_save_short))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) {
                Text(stringResource(R.string.settings_cancel))
            }
        },
    )
}

@Composable
private fun AddStickerDialog(
    uploading: Boolean,
    onDismiss: () -> Unit,
    onUpload: (Uri, String, String?) -> Unit,
) {
    var emoji by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var pickedUri by remember { mutableStateOf<Uri?>(null) }
    val pickImage = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri -> pickedUri = uri }

    AlertDialog(
        onDismissRequest = { if (!uploading) onDismiss() },
        title = { Text(stringResource(R.string.settings_add_sticker)) },
        text = {
            Column {
                OutlinedTextField(
                    value = emoji,
                    onValueChange = { emoji = it },
                    label = { Text(stringResource(R.string.settings_sticker_emoji)) },
                    placeholder = { Text(stringResource(R.string.settings_sticker_emoji_hint)) },
                    singleLine = true,
                    enabled = !uploading,
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.settings_sticker_name)) },
                    singleLine = true,
                    enabled = !uploading,
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { pickImage.launch("image/*") },
                    enabled = !uploading,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.settings_sticker_pick_image))
                }
                pickedUri?.let { uri ->
                    AuthAsyncImage(
                        url = uri.toString(),
                        contentDescription = null,
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .size(120.dp)
                            .clip(RoundedCornerShape(8.dp)),
                        contentScale = ContentScale.Fit,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    pickedUri?.let { onUpload(it, emoji, name) }
                },
                enabled = emoji.isNotBlank() && pickedUri != null && !uploading,
            ) {
                Text(
                    text = stringResource(
                        if (uploading) R.string.settings_sticker_uploading else R.string.settings_sticker_upload,
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !uploading) {
                Text(stringResource(R.string.settings_cancel))
            }
        },
    )
}
