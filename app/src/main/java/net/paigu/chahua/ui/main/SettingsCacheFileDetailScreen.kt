package net.paigu.chahua.ui.main

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import java.util.Locale
import net.paigu.chahua.R
import net.paigu.chahua.data.VideoCache
import net.paigu.chahua.ui.media.extensionOf
import net.paigu.chahua.ui.media.fileNameFromUrl
import net.paigu.chahua.ui.media.mimeTypeForFileName

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CacheFileDetailScreen(
    entry: CacheFileEntry,
    pausePlayback: Boolean,
    onBack: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val targetPx = with(density) { screenWidthDp.dp.roundToPx() }.coerceAtLeast(256)
    val facts by produceState<CacheMediaFacts?>(
        initialValue = null,
        entry.id,
        entry.sizeBytes,
        entry.lastUsedAt,
    ) {
        value = CachePreviewLoader.loadFacts(context.applicationContext, entry)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_cache_file_detail_title)) },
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
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            val previewHeight = maxHeight * 0.56f
            Column(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(previewHeight)
                        .background(Color.Black),
                    contentAlignment = Alignment.Center,
                ) {
                    when (entry.mediaKind) {
                        CacheMediaKind.IMAGE -> CacheImageDetailPreview(entry, targetPx)
                        CacheMediaKind.VIDEO -> CacheVideoDetailPreview(
                            entry = entry,
                            targetPx = targetPx,
                            pausePlayback = pausePlayback,
                        )
                        CacheMediaKind.NONE -> Unit
                    }
                }
                CacheFileInfoPanel(
                    entry = entry,
                    facts = facts,
                    onDelete = onDelete,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
            }
        }
    }
}

@Composable
private fun CacheImageDetailPreview(entry: CacheFileEntry, targetPx: Int) {
    val context = LocalContext.current
    var finished by remember(entry.id, targetPx) { mutableStateOf(false) }
    val thumb by produceState<CacheThumbnail?>(
        initialValue = CachePreviewLoader.peek(entry, targetPx),
        entry.id,
        entry.sizeBytes,
        entry.lastUsedAt,
        targetPx,
    ) {
        value = CachePreviewLoader.loadThumbnail(context.applicationContext, entry, targetPx)
        finished = true
    }
    when {
        thumb != null -> ZoomableCachedImage(
            bitmap = thumb!!.bitmap,
            resetKey = entry.id,
            contentDescription = stringResource(R.string.settings_cache_detail_image_desc),
        )
        finished -> Text(
            text = stringResource(R.string.settings_cache_detail_no_preview),
            color = Color.White.copy(alpha = 0.75f),
            style = MaterialTheme.typography.bodyMedium,
        )
        else -> CircularProgressIndicator(color = Color.White)
    }
}

@Composable
private fun ZoomableCachedImage(
    bitmap: Bitmap,
    resetKey: String,
    contentDescription: String,
) {
    var scale by remember(resetKey) { mutableFloatStateOf(1f) }
    var offset by remember(resetKey) { mutableStateOf(Offset.Zero) }
    val transformableState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextScale = (scale * zoomChange).coerceIn(1f, 4f)
        scale = nextScale
        offset = if (nextScale <= 1f) Offset.Zero else offset + panChange
    }
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    Image(
        bitmap = imageBitmap,
        contentDescription = contentDescription,
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxSize()
            .transformable(transformableState)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
    )
}

@Composable
private fun CacheVideoDetailPreview(
    entry: CacheFileEntry,
    targetPx: Int,
    pausePlayback: Boolean,
) {
    val context = LocalContext.current
    var playing by remember(entry.id) { mutableStateOf(false) }
    var playFailed by remember(entry.id) { mutableStateOf(false) }
    LaunchedEffect(pausePlayback) {
        if (pausePlayback) playing = false
    }
    if (playing && entry.isComplete && !playFailed) {
        LocalCacheVideoPlayer(
            url = entry.key,
            modifier = Modifier.fillMaxSize(),
            onError = {
                playFailed = true
                playing = false
            },
        )
        return
    }

    val thumb by produceState<CacheThumbnail?>(
        initialValue = CachePreviewLoader.peek(entry, targetPx),
        entry.id,
        entry.sizeBytes,
        entry.lastUsedAt,
        targetPx,
    ) {
        value = CachePreviewLoader.loadThumbnail(context.applicationContext, entry, targetPx)
    }
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        if (thumb != null) {
            Image(
                bitmap = remember(thumb) { thumb!!.bitmap.asImageBitmap() },
                contentDescription = stringResource(R.string.settings_cache_category_video),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = Icons.Filled.VideoLibrary,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.45f),
                modifier = Modifier.size(64.dp),
            )
        }
        if (entry.isComplete && !playFailed) {
            IconButton(
                onClick = { playing = true },
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = stringResource(R.string.settings_cache_detail_play),
                    tint = Color.White,
                    modifier = Modifier.size(40.dp),
                )
            }
        }
        if (!entry.isComplete) {
            Surface(
                color = Color.Black.copy(alpha = 0.68f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_cache_detail_incomplete_video),
                    color = Color.White,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
        if (playFailed) {
            Surface(
                color = Color.Black.copy(alpha = 0.68f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_cache_detail_play_failed),
                    color = Color.White,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
@androidx.media3.common.util.UnstableApi
private fun LocalCacheVideoPlayer(
    url: String,
    modifier: Modifier,
    onError: () -> Unit,
) {
    val context = LocalContext.current
    val factory = remember(url) { VideoCache.localOnlyMediaSourceFactory(url) }
    if (factory == null) {
        LaunchedEffect(url) { onError() }
        return
    }
    val currentOnError = rememberUpdatedState(onError)
    val player = remember(url, factory) {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(factory)
            .build()
            .apply {
                addListener(
                    object : Player.Listener {
                        override fun onPlayerError(error: PlaybackException) {
                            currentOnError.value()
                        }
                    },
                )
                setMediaItem(MediaItem.fromUri(url))
                prepare()
                playWhenReady = true
            }
    }
    DisposableEffect(player) {
        onDispose { player.release() }
    }
    AndroidView(
        factory = { viewContext ->
            PlayerView(viewContext).apply {
                useController = true
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                this.player = player
            }
        },
        update = { it.player = player },
        modifier = modifier,
    )
}

@Composable
private fun CacheFileInfoPanel(
    entry: CacheFileEntry,
    facts: CacheMediaFacts?,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val unknown = stringResource(R.string.settings_cache_detail_unknown)
    val pending = "…"
    val resolution = when {
        facts == null -> pending
        facts.widthPx > 0 && facts.heightPx > 0 -> "${facts.widthPx} × ${facts.heightPx}"
        else -> unknown
    }
    val mime = mimeTypeForFileName(entry.displayName)
        ?: mimeTypeForFileName(fileNameFromUrl(entry.key))
    val extension = (extensionOf(entry.displayName) ?: extensionOf(fileNameFromUrl(entry.key)))
        ?.uppercase(Locale.ROOT)
    val format = listOfNotNull(extension, mime).joinToString(" · ").ifBlank { unknown }
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(
            text = entry.displayName,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(8.dp))
        CacheInfoRow(
            label = stringResource(R.string.settings_cache_detail_category),
            value = stringResource(cacheCategoryLabel(entry.category)),
        )
        CacheInfoRow(
            label = stringResource(R.string.settings_cache_detail_size),
            value = formatBytes(entry.sizeBytes),
        )
        CacheInfoRow(
            label = stringResource(R.string.settings_cache_detail_format),
            value = format,
        )
        CacheInfoRow(
            label = stringResource(R.string.settings_cache_detail_resolution),
            value = resolution,
        )
        if (entry.mediaKind == CacheMediaKind.VIDEO) {
            val duration = when {
                facts == null -> pending
                facts!!.durationMs > 0L -> formatCacheDuration(facts!!.durationMs)
                else -> unknown
            }
            CacheInfoRow(
                label = stringResource(R.string.settings_cache_detail_duration),
                value = duration,
            )
        }
        CacheInfoRow(
            label = stringResource(R.string.settings_cache_detail_last_used),
            value = entry.lastUsedAt.takeIf { it > 0L }
                ?.let(::formatCacheTimestamp)
                ?: unknown,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.settings_cache_detail_source),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(4.dp))
        SelectionContainer {
            Text(
                text = entry.key,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        OutlinedButton(
            onClick = onDelete,
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = MaterialTheme.colorScheme.error,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                imageVector = Icons.Filled.Delete,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(stringResource(R.string.settings_cache_detail_delete))
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun CacheInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(84.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
    }
}
