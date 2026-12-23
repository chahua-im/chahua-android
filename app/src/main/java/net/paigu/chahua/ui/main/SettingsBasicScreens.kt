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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.input.pointer.pointerInput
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
import net.paigu.chahua.data.CacheLimits
import net.paigu.chahua.data.FontSizeOption
import net.paigu.chahua.data.LinkOpenModeOption
import net.paigu.chahua.data.LogLevelOption
import net.paigu.chahua.data.SessionManager
import net.paigu.chahua.data.ThemeColorOption
import net.paigu.chahua.data.ThemeModeOption
import net.paigu.chahua.data.models.StickerPackSummaryDto
import net.paigu.chahua.data.models.SavedMessageDto
import net.paigu.chahua.core.AppGraph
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
internal fun GeneralScreen(
    currentLanguage: AppLanguage,
    enterToSend: Boolean,
    showAvatarsInMessages: Boolean,
    compressImages: Boolean,
    replyWithMention: Boolean,
    tapTitleToScrollTop: Boolean,
    plusOneEnabled: Boolean,
    videoPrecacheEnabled: Boolean,
    videoPrecacheOnMetered: Boolean,
    linkOpenMode: LinkOpenModeOption,
    appLinksEnabled: Boolean,
    updateState: UpdateUiState,
    onCheckForUpdates: () -> Unit,
    onDismissUpdateDialog: () -> Unit,
    onDismissUpdateMessage: () -> Unit,
    onBack: () -> Unit,
    onOpenLanguage: () -> Unit,
    onOpenCache: () -> Unit,
    onEnterToSendChange: (Boolean) -> Unit,
    onShowAvatarsInMessagesChange: (Boolean) -> Unit,
    onCompressImagesChange: (Boolean) -> Unit,
    onReplyWithMentionChange: (Boolean) -> Unit,
    onTapTitleToScrollTopChange: (Boolean) -> Unit,
    onPlusOneEnabledChange: (Boolean) -> Unit,
    onVideoPrecacheEnabledChange: (Boolean) -> Unit,
    onVideoPrecacheOnMeteredChange: (Boolean) -> Unit,
    onLinkOpenModeChange: (LinkOpenModeOption) -> Unit,
    onAppLinksEnabledChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    var showLinkModeDialog by remember { mutableStateOf(false) }

    LaunchedEffect(updateState.message) {
        updateState.message?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            onDismissUpdateMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_general)) },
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
                    icon = Icons.Filled.Language,
                    title = stringResource(R.string.settings_language),
                    subtitle = stringResource(currentLanguage.displayNameRes),
                    onClick = onOpenLanguage,
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                SettingsEntryRow(
                    icon = Icons.Filled.DeleteSweep,
                    title = stringResource(R.string.settings_cache),
                    onClick = onOpenCache,
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                SettingsEntryRow(
                    icon = Icons.Filled.SystemUpdate,
                    title = stringResource(R.string.settings_check_update),
                    subtitle = stringResource(R.string.settings_check_update_desc),
                    onClick = onCheckForUpdates,
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEnterToSendChange(!enterToSend) }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.settings_enter_to_send),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = enterToSend,
                        onCheckedChange = onEnterToSendChange,
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onShowAvatarsInMessagesChange(!showAvatarsInMessages) }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_show_avatars_in_messages),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = stringResource(R.string.settings_show_avatars_in_messages_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = showAvatarsInMessages,
                        onCheckedChange = onShowAvatarsInMessagesChange,
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onCompressImagesChange(!compressImages) }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.chat_compress_images),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = stringResource(R.string.chat_compress_images_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = compressImages,
                        onCheckedChange = onCompressImagesChange,
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onReplyWithMentionChange(!replyWithMention) }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_reply_with_mention),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = stringResource(R.string.settings_reply_with_mention_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = replyWithMention,
                        onCheckedChange = onReplyWithMentionChange,
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onTapTitleToScrollTopChange(!tapTitleToScrollTop) }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_tap_title_scroll_top),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = stringResource(R.string.settings_tap_title_scroll_top_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = tapTitleToScrollTop,
                        onCheckedChange = onTapTitleToScrollTopChange,
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPlusOneEnabledChange(!plusOneEnabled) }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_plus_one),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = stringResource(R.string.settings_plus_one_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = plusOneEnabled,
                        onCheckedChange = onPlusOneEnabledChange,
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onVideoPrecacheEnabledChange(!videoPrecacheEnabled) }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_video_precache),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = stringResource(R.string.settings_video_precache_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = videoPrecacheEnabled,
                        onCheckedChange = onVideoPrecacheEnabledChange,
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = videoPrecacheEnabled) {
                            onVideoPrecacheOnMeteredChange(!videoPrecacheOnMetered)
                        }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_video_precache_metered),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = stringResource(R.string.settings_video_precache_metered_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = videoPrecacheOnMetered,
                        onCheckedChange = onVideoPrecacheOnMeteredChange,
                        enabled = videoPrecacheEnabled,
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                SettingsEntryRow(
                    icon = Icons.AutoMirrored.Filled.OpenInNew,
                    title = stringResource(R.string.settings_link_open),
                    subtitle = stringResource(linkOpenMode.displayNameRes),
                    onClick = { showLinkModeDialog = true },
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onAppLinksEnabledChange(!appLinksEnabled) }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_app_links),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = stringResource(R.string.settings_app_links_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = appLinksEnabled,
                        onCheckedChange = onAppLinksEnabledChange,
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                // 搴旂敤鍐呭紑鍏冲彧鑳芥敼銆屾湰 App 鐨勮繃婊ゅ櫒銆嶏紝绯荤粺閲屽彲鑳借繕鐣欑潃銆屽缁堟墦寮€銆嶅亸濂斤紝
                // 杩欓噷缁欎竴涓洿杈惧叆鍙ｏ紝鐢ㄦ埛鎯冲交搴曟敼琛屼负鍙互鍘荤郴缁熼潰鏉裤€?
                SettingsEntryRow(
                    icon = Icons.Filled.Link,
                    title = stringResource(R.string.settings_app_links_system),
                    subtitle = stringResource(R.string.settings_app_links_system_desc),
                    onClick = {
                        val packageUri = Uri.parse("package:${context.packageName}")
                        val opened = runCatching {
                            context.startActivity(
                                Intent(AndroidSettings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, packageUri)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }.isSuccess
                        if (!opened) {
                            runCatching {
                                context.startActivity(
                                    Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        }
                    },
                )
            }

            if (showLinkModeDialog) {
                AlertDialog(
                    onDismissRequest = { showLinkModeDialog = false },
                    title = { Text(stringResource(R.string.settings_link_open)) },
                    text = {
                        Column {
                            LinkOpenModeOption.entries.forEach { option ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            onLinkOpenModeChange(option)
                                            showLinkModeDialog = false
                                        }
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(
                                        selected = option == linkOpenMode,
                                        onClick = {
                                            onLinkOpenModeChange(option)
                                            showLinkModeDialog = false
                                        },
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(stringResource(option.displayNameRes))
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showLinkModeDialog = false }) {
                            Text(stringResource(R.string.settings_cancel))
                        }
                    },
                )
            }

            if (updateState.checking) {
                AlertDialog(
                    onDismissRequest = { },
                    title = { Text(stringResource(R.string.update_checking)) },
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(stringResource(R.string.update_checking_hint))
                        }
                    },
                    confirmButton = {},
                )
            }

            if (updateState.updateAvailable) {
                UpdateChangelogDialog(
                    title = stringResource(
                        R.string.update_available_title,
                        updateState.latestVersion,
                    ),
                    releaseNotes = updateState.releaseNotes,
                    downloadLabel = stringResource(R.string.update_download),
                    onDownload = {
                        if (updateState.downloadUrl.isNotBlank()) {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(updateState.downloadUrl))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        }
                        onDismissUpdateDialog()
                    },
                    onDismiss = onDismissUpdateDialog,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LanguageScreen(
    currentCode: String,
    onSelect: (String) -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_language)) },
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
                AppLanguage.entries.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(option.code) }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = currentCode == option.code,
                            onClick = { onSelect(option.code) },
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(option.displayNameRes),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CacheScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onOpenFiles: () -> Unit,
) {
    val cacheState by viewModel.cacheState.collectAsState()
    val settings by viewModel.settingsState.collectAsState(initial = AppGraph.settings.snapshot())
    val context = LocalContext.current
    var showConfirm by rememberSaveable { mutableStateOf(false) }
    var limitTarget by remember { mutableStateOf<CacheLimitTarget?>(null) }

    LaunchedEffect(Unit) { viewModel.loadCacheSize() }
    LaunchedEffect(cacheState.message) {
        cacheState.message?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.dismissCacheMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_cache)) },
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
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.settings_cache_total),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (cacheState.computing) {
                        CircularProgressIndicator(
                            modifier = Modifier.padding(top = 12.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Text(
                            text = formatBytes(cacheState.totalBytes),
                            style = MaterialTheme.typography.displaySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
                HorizontalDivider()
                CacheDetailRow(
                    label = stringResource(R.string.settings_cache_images),
                    bytes = cacheState.chatImageBytes,
                )
                HorizontalDivider()
                CacheDetailRow(
                    label = stringResource(R.string.settings_cache_stable_images),
                    bytes = cacheState.stableImageBytes,
                )
                HorizontalDivider()
                CacheDetailRow(
                    label = stringResource(R.string.settings_cache_video),
                    bytes = cacheState.videoBytes,
                )
                HorizontalDivider()
                CacheDetailRow(
                    label = stringResource(R.string.settings_cache_voice),
                    bytes = cacheState.voiceBytes,
                )
                HorizontalDivider()
                CacheDetailRow(
                    label = stringResource(R.string.settings_cache_other),
                    bytes = (
                        cacheState.totalBytes -
                            cacheState.chatImageBytes -
                            cacheState.stableImageBytes -
                            cacheState.videoBytes -
                            cacheState.voiceBytes
                        ).coerceAtLeast(0L),
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.settings_cache_limits_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.settings_cache_unlimited_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    CacheLimitRow(
                        label = stringResource(R.string.settings_cache_limit_chat_images),
                        currentBytes = cacheState.chatImageBytes,
                        limitMb = settings.chatImageCacheLimitMb,
                        onClick = { limitTarget = CacheLimitTarget.CHAT_IMAGES },
                    )
                    HorizontalDivider()
                    CacheLimitRow(
                        label = stringResource(R.string.settings_cache_limit_video),
                        currentBytes = cacheState.videoBytes,
                        limitMb = settings.videoCacheLimitMb,
                        onClick = { limitTarget = CacheLimitTarget.VIDEO },
                    )
                    HorizontalDivider()
                    CacheLimitRow(
                        label = stringResource(R.string.settings_cache_limit_voice),
                        currentBytes = cacheState.voiceBytes,
                        limitMb = settings.voiceCacheLimitMb,
                        onClick = { limitTarget = CacheLimitTarget.VOICE },
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(
                onClick = onOpenFiles,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.settings_cache_files_open))
            }
            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = { showConfirm = true },
                enabled = !cacheState.computing && !cacheState.clearing && cacheState.totalBytes > 0,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (cacheState.clearing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Text(stringResource(R.string.settings_cache_clear))
                }
            }
        }
    }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text(stringResource(R.string.settings_cache_clear_confirm_title)) },
            text = { Text(stringResource(R.string.settings_cache_clear_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showConfirm = false
                        viewModel.clearCache()
                    },
                ) {
                    Text(stringResource(R.string.settings_cache_clear))
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) {
                    Text(stringResource(R.string.settings_cancel))
                }
            },
        )
    }

    limitTarget?.let { target ->
        CacheLimitDialog(
            target = target,
            currentLimitMb = when (target) {
                CacheLimitTarget.CHAT_IMAGES -> settings.chatImageCacheLimitMb
                CacheLimitTarget.VIDEO -> settings.videoCacheLimitMb
                CacheLimitTarget.VOICE -> settings.voiceCacheLimitMb
            },
            onDismiss = { limitTarget = null },
            onConfirm = { limitMb ->
                when (target) {
                    CacheLimitTarget.CHAT_IMAGES -> viewModel.setChatImageCacheLimitMb(limitMb)
                    CacheLimitTarget.VIDEO -> viewModel.setVideoCacheLimitMb(limitMb)
                    CacheLimitTarget.VOICE -> viewModel.setVoiceCacheLimitMb(limitMb)
                }
                limitTarget = null
            },
        )
    }
}

private enum class CacheLimitTarget { CHAT_IMAGES, VIDEO, VOICE }

@Composable
private fun CacheLimitRow(
    label: String,
    currentBytes: Long,
    limitMb: Int,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = stringResource(
                    R.string.settings_cache_limit_usage,
                    formatBytes(currentBytes),
                    limitMb,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Text(
            text = "$limitMb MB",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun CacheLimitDialog(
    target: CacheLimitTarget,
    currentLimitMb: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var input by remember(target, currentLimitMb) { mutableStateOf(currentLimitMb.toString()) }
    val parsed = CacheLimits.parseMb(input)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    when (target) {
                        CacheLimitTarget.CHAT_IMAGES -> R.string.settings_cache_limit_chat_images
                        CacheLimitTarget.VIDEO -> R.string.settings_cache_limit_video
                        CacheLimitTarget.VOICE -> R.string.settings_cache_limit_voice
                    },
                ),
            )
        },
        text = {
            Column {
                Text(
                    stringResource(
                        R.string.settings_cache_limit_dialog_desc,
                        CacheLimits.MIN_MB,
                        CacheLimits.MAX_MB,
                    ),
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { value ->
                        if (value.length <= 5 && value.all { it.isDigit() }) input = value
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    label = { Text(stringResource(R.string.settings_cache_limit_unit)) },
                    isError = input.isNotEmpty() && parsed == null,
                    supportingText = {
                        if (input.isNotEmpty() && parsed == null) {
                            Text(
                                stringResource(
                                    R.string.settings_cache_limit_invalid,
                                    CacheLimits.MIN_MB,
                                    CacheLimits.MAX_MB,
                                ),
                            )
                        }
                    },
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { parsed?.let(onConfirm) },
                enabled = parsed != null,
            ) {
                Text(stringResource(R.string.settings_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.settings_cancel))
            }
        },
    )
}

@Composable
private fun CacheDetailRow(label: String, bytes: Long) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = formatBytes(bytes),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
