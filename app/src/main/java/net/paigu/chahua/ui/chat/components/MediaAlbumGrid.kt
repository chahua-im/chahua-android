package net.paigu.chahua.ui.chat.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import net.paigu.chahua.data.VideoThumbnail
import net.paigu.chahua.data.models.AttachmentDto
import net.paigu.chahua.ui.common.AuthAsyncImage

/**
 * 多图/多视频的相册布局。
 *
 * 规则与 PWA 的 `album-layout.ts` 同量级但更简单：固定方格、按数量选列数，
 * 超过 9 张时第 9 格叠加「+N」角标。
 *
 * - 2 张：两列
 * - 3～4 张：两列两行
 * - 5 张以上：三列，最多展示 9 格
 */
@Composable
internal fun MediaAlbumGrid(
    attachments: List<AttachmentDto>,
    onClick: (AttachmentDto) -> Unit,
    modifier: Modifier = Modifier,
) {
    val visible = attachments.take(MAX_ALBUM_CELLS)
    val columns = if (visible.size <= 4) 2 else 3
    val hidden = (attachments.size - visible.size).coerceAtLeast(0)

    Column(
        modifier = modifier
            .widthIn(max = 260.dp)
            .fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        visible.chunked(columns).forEach { rowItems ->
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                val cell = Modifier.weight(1f).aspectRatio(1f)
                rowItems.forEach { attachment ->
                    val globalIndex = visible.indexOf(attachment)
                    val showMore = hidden > 0 && globalIndex == visible.lastIndex
                    AlbumCell(
                        attachment = attachment,
                        modifier = cell,
                        moreCount = if (showMore) hidden else 0,
                        onClick = { onClick(attachment) },
                    )
                }
                // 最后一行不足列数时补齐，保证方格宽度一致。
                repeat(columns - rowItems.size) {
                    Box(modifier = cell)
                }
            }
        }
    }
}

@Composable
private fun AlbumCell(
    attachment: AttachmentDto,
    modifier: Modifier,
    moreCount: Int,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val isVideo = attachment.kind.startsWith("video")
    var videoCover by remember(attachment.url) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    // 视频格用首帧当封面（走视频缓存，失败则只显示播放图标）。
    LaunchedEffect(attachment.url, isVideo) {
        if (isVideo) {
            videoCover = VideoThumbnail.load(context, attachment.url, attachment.size)
                ?.bitmap
                ?.asImageBitmap()
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick),
    ) {
        val cover = videoCover
        if (cover != null) {
            androidx.compose.foundation.Image(
                bitmap = cover,
                contentDescription = attachment.fileName,
                modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                contentScale = ContentScale.Crop,
            )
        } else {
            AuthAsyncImage(
                url = attachment.url,
                contentDescription = attachment.fileName,
                modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                contentScale = ContentScale.Crop,
            )
        }
        if (isVideo) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(32.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.4f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
        if (moreCount > 0) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "+$moreCount",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.padding(4.dp),
                )
            }
        }
    }
}

/** 相册最多展示的格子数：超出部分用「+N」表示。 */
private const val MAX_ALBUM_CELLS = 9
