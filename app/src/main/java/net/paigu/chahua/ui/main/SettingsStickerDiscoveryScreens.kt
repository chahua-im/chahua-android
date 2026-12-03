package net.paigu.chahua.ui.main

import android.widget.Toast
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.paigu.chahua.R
import net.paigu.chahua.data.models.StickerPackDiscoveryItem
import net.paigu.chahua.ui.common.AuthAsyncImage

/**
 * 贴纸包发现页：搜索 / 排序 / 分页 / 订阅 / 新建。
 *
 * 发现接口只返回公开且非空的贴纸包，因此空列表不代表「没有贴纸包」，
 * 文案按「是否在搜索」区分。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StickerDiscoveryScreen(
    viewModel: StickerDiscoveryViewModel,
    onOpenPack: (String) -> Unit,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    var showCreate by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!state.loaded) viewModel.load(reset = true)
    }
    LaunchedEffect(state.message) {
        state.message?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.dismissMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.sticker_discovery_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back),
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showCreate = true }) {
                        Icon(
                            Icons.Filled.Add,
                            contentDescription = stringResource(R.string.sticker_create_pack),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = state.query,
                onValueChange = viewModel::setQuery,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text(stringResource(R.string.sticker_discovery_search)) },
                singleLine = true,
                trailingIcon = {
                    if (state.loading && state.loaded) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                },
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.sort == StickerPackSort.TRENDING,
                    onClick = { viewModel.setSort(StickerPackSort.TRENDING) },
                    label = { Text(stringResource(R.string.sticker_discovery_trending)) },
                )
                FilterChip(
                    selected = state.sort == StickerPackSort.SUBSCRIBERS,
                    onClick = { viewModel.setSort(StickerPackSort.SUBSCRIBERS) },
                    label = { Text(stringResource(R.string.sticker_discovery_popular)) },
                )
            }

            when {
                state.loading && state.packs.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                state.failed && state.packs.isEmpty() -> {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.sticker_discovery_load_failed),
                            color = MaterialTheme.colorScheme.error,
                        )
                        TextButton(onClick = { viewModel.load(reset = true) }) {
                            Text(stringResource(R.string.retry))
                        }
                    }
                }
                state.packs.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(
                                if (state.query.isBlank()) {
                                    R.string.sticker_discovery_no_packs
                                } else {
                                    R.string.sticker_discovery_empty
                                },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                else -> {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(state.packs, key = { it.id }) { pack ->
                            StickerDiscoveryCard(
                                pack = pack,
                                busy = pack.id in state.subscribing,
                                onOpen = { onOpenPack(pack.id) },
                                onSubscribe = { viewModel.subscribe(pack) },
                            )
                        }
                        if (state.hasMore) {
                            item(key = "more") {
                                TextButton(
                                    onClick = { viewModel.loadMore() },
                                    enabled = !state.loadingMore,
                                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                                ) {
                                    if (state.loadingMore) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                        )
                                    } else {
                                        Text(stringResource(R.string.sticker_load_more))
                                    }
                                }
                            }
                        }
                        item(key = "bottom") { Spacer(modifier = Modifier.height(16.dp)) }
                    }
                }
            }
        }
    }

    if (showCreate) {
        CreateStickerPackDialog(
            creating = state.creating,
            onDismiss = { showCreate = false },
            onCreate = { name, description, visibility ->
                viewModel.createPack(name, description, visibility) { packId ->
                    showCreate = false
                    onOpenPack(packId)
                }
            },
        )
    }
}

@Composable
private fun StickerDiscoveryCard(
    pack: StickerPackDiscoveryItem,
    busy: Boolean,
    onOpen: () -> Unit,
    onSubscribe: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clickable(onClick = onOpen),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = pack.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = onSubscribe,
                    enabled = !pack.isSubscribed && !busy,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        horizontal = 12.dp,
                        vertical = 4.dp,
                    ),
                ) {
                    if (busy) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Text(
                            text = stringResource(
                                if (pack.isSubscribed) {
                                    R.string.sticker_discovery_subscribed
                                } else {
                                    R.string.sticker_discovery_subscribe
                                },
                            ),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
            Text(
                text = stringResource(R.string.sticker_count, pack.stickerCount) + " · " +
                    if (pack.recentSubscriberCount > 0) {
                        stringResource(R.string.sticker_recent_subscribers, pack.recentSubscriberCount)
                    } else {
                        stringResource(R.string.sticker_subscribers, pack.subscriberCount)
                    },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val previews = pack.previewStickers.take(4)
                if (previews.isEmpty()) {
                    pack.previewSticker?.let { single ->
                        AuthAsyncImage(
                            url = single.media.url,
                            contentDescription = null,
                            modifier = Modifier.size(56.dp),
                            contentScale = ContentScale.Fit,
                        )
                    } ?: Icon(
                        Icons.Filled.EmojiEmotions,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(32.dp),
                    )
                } else {
                    previews.forEach { sticker ->
                        AuthAsyncImage(
                            url = sticker.media.url,
                            contentDescription = null,
                            modifier = Modifier.size(56.dp),
                            contentScale = ContentScale.Fit,
                        )
                    }
                }
            }
            pack.description?.takeIf { it.isNotBlank() }?.let { description ->
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

/** 新建贴纸包：名称必填，简介可选，可见性默认公开。 */
@Composable
internal fun CreateStickerPackDialog(
    creating: Boolean,
    onDismiss: () -> Unit,
    onCreate: (name: String, description: String?, visibility: String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var visibility by remember { mutableStateOf("public") }

    AlertDialog(
        onDismissRequest = { if (!creating) onDismiss() },
        title = { Text(stringResource(R.string.sticker_create_pack)) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(64) },
                    label = { Text(stringResource(R.string.settings_pack_name)) },
                    singleLine = true,
                    enabled = !creating,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it.take(255) },
                    label = { Text(stringResource(R.string.sticker_pack_description)) },
                    enabled = !creating,
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.sticker_pack_visibility),
                    style = MaterialTheme.typography.labelLarge,
                )
                listOf("public", "private").forEach { value ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !creating) { visibility = value }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = visibility == value,
                            onClick = { visibility = value },
                            enabled = !creating,
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(
                                if (value == "public") {
                                    R.string.sticker_pack_public
                                } else {
                                    R.string.sticker_pack_private
                                },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onCreate(name, description.takeIf { it.isNotBlank() }, visibility) },
                enabled = name.isNotBlank() && !creating,
            ) {
                if (creating) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.settings_create))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !creating) {
                Text(stringResource(R.string.settings_cancel))
            }
        },
    )
}
