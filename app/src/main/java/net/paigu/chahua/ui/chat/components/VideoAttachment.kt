package net.paigu.chahua.ui.chat.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import java.util.Locale
import net.paigu.chahua.R
import net.paigu.chahua.data.VideoCache
import net.paigu.chahua.data.VideoCacheState
import net.paigu.chahua.data.VideoThumbnail
import net.paigu.chahua.data.models.AttachmentDto
import net.paigu.chahua.ui.main.formatBytes

/**
 * 视频附件气泡（流式优先）：
 * - 任何视频都先显示首帧封面 + 时长；被聊天页选为当前主视频时立即静音自动播放，
 *   未完整缓存也能边下边播；
 * - 右上角角标只负责「后台完整下载 / 缓存」的进度，不影响点击气泡直接进全屏；
 * - 点击画面立即进全屏，续播当前位置并开启声音；长按仍弹消息菜单。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun VideoAttachmentBubble(
    attachment: AttachmentDto,
    onOpenViewer: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val url = attachment.url
    val context = LocalContext.current
    val cacheState by remember(url) { VideoCache.stateFlow(url, attachment.size) }
        .collectAsState(initial = VideoCache.stateOf(url, attachment.size))
    val playback by VideoPlayback.state.collectAsState()
    var thumbnail by remember(url) { mutableStateOf<ImageBitmap?>(null) }

    // 封面：占位用（取帧数据走视频缓存，只读解码需要的片段），结果落盘复用。
    LaunchedEffect(url) {
        val poster = VideoThumbnail.load(context, url, attachment.size) ?: return@LaunchedEffect
        poster.bitmap?.let { thumbnail = it.asImageBitmap() }
    }
    val ratio = remember(attachment.width, attachment.height, thumbnail) {
        val w = attachment.width ?: 0
        val h = attachment.height ?: 0
        when {
            w > 0 && h > 0 -> (w.toFloat() / h).coerceIn(0.6f, 1.9f)
            thumbnail != null -> {
                val bitmap = thumbnail!!
                (bitmap.width.toFloat() / bitmap.height).coerceIn(0.6f, 1.9f)
            }
            else -> 16f / 9f
        }
    }
    val active = playback.url == url && playback.error == null
    val cached = cacheState is VideoCacheState.Cached
    // 共享播放器播放 / 结束时把缓存状态重新核对一遍，避免播完仍显示“可下载”角标。
    LaunchedEffect(active, playback.ended, url) {
        if (!active || playback.ended) VideoCache.refreshState(url, attachment.size)
    }

    Box(
        modifier = modifier
            .width(220.dp)
            .aspectRatio(ratio)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black),
    ) {
        if (active) {
            AndroidView(
                factory = { viewContext ->
                    PlayerView(viewContext).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        player = VideoPlayback.getPlayer(context)
                    }
                },
                update = { view -> view.player = VideoPlayback.getPlayer(context) },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            thumbnail?.let { bitmap ->
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.25f)),
                )
            }
        }

        // 盖一层透明手势层，避免 PlayerView 吃掉点击 / 长按。
        Box(
            modifier = Modifier
                .matchParentSize()
                .combinedClickable(
                    onClick = onOpenViewer,
                    onLongClick = onLongClick,
                ),
        )

        if (active) {
            if (playback.buffering) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center).size(28.dp),
                    color = Color.White,
                    strokeWidth = 2.5.dp,
                )
            }
            if (playback.ended) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.5f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = stringResource(R.string.chat_play),
                        tint = Color.White,
                    )
                }
            }
            Text(
                text = formatDuration(playback.positionMs),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        } else {
            if (attachment.fileName.isNotBlank()) {
                Text(
                    text = attachment.fileName,
                    color = Color.White,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp),
                )
            }
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.5f))
                    .align(Alignment.Center),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = stringResource(R.string.chat_play),
                    tint = Color.White,
                )
            }
            if (!cached) {
                VideoCacheBadge(
                    state = cacheState,
                    sizeBytes = attachment.size,
                    onDownload = {
                        VideoCache.preCache(url, attachment.size, attachment.fileName)
                    },
                    onLongClick = onLongClick,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp),
                )
            }
        }
    }
}

/**
 * 右上角角标：未缓存=下载按钮+体积，缓存中=进度。
 * 长按和气泡其它区域一致，弹出消息菜单（不是再触发一次下载）。
 */
@Composable
private fun VideoCacheBadge(
    state: VideoCacheState,
    sizeBytes: Long,
    onDownload: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.55f))
            .combinedClickable(onClick = onDownload, onLongClick = onLongClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        if (state is VideoCacheState.Downloading) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    strokeWidth = 1.5.dp,
                    color = Color.White,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = downloadProgressText(state, sizeBytes),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.FileDownload,
                    contentDescription = stringResource(R.string.chat_video_download),
                    tint = Color.White,
                    modifier = Modifier.size(14.dp),
                )
                if (sizeBytes > 0) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = formatBytes(sizeBytes),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}

/** 视频时长：mm:ss（超过一小时显示 h:mm:ss）。 */
internal fun formatDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

private fun downloadProgressText(state: VideoCacheState.Downloading, sizeBytes: Long): String {
    val total = if (state.total > 0) state.total else sizeBytes
    return if (total > 0) {
        val percent = (state.bytes * 100 / total).coerceIn(0, 100)
        "$percent%"
    } else {
        formatBytes(state.bytes)
    }
}
