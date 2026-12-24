package net.paigu.chahua.ui.chat.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.paigu.chahua.data.VideoThumbnail
import net.paigu.chahua.data.models.AttachmentDto
import net.paigu.chahua.ui.common.AuthAsyncImage

private val AlbumGutter = 2.dp
private val AlbumCornerRadius = 12.dp
private const val FeaturedLeftWidthFraction = 0.55f

/**
 * 多图 / 多视频相册：把一组媒体当做一个整体块来排版。
 *
 * 外轮廓统一圆角，内部只留 2dp 细缝；普通行按 [MediaAlbumPlan] 的固定规则排满，
 * 最后一行不补空盒子。三张图使用「左边一大格 + 右边上下两小格」布局。
 *
 * @param onClick 参数是媒体在传入列表中的原始下标（与查看器列表一致）和附件本身。
 * @param onLongClick 由气泡层接入长按菜单 / 多选扩展，避免格子自己的点击手势吞掉事件。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MediaAlbumGrid(
    attachments: List<AttachmentDto>,
    onClick: (index: Int, attachment: AttachmentDto) -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val visible = remember(attachments) { attachments.take(MAX_ALBUM_CELLS) }
    val measuredAspectByUrl = remember(attachments) { mutableStateMapOf<String, Float>() }
    val ratios = visible.map { attachment ->
        attachment.albumAspectRatio() ?: measuredAspectByUrl[attachment.url]
    }
    val plan = remember(visible, ratios) { planMediaAlbum(ratios) }
    val hidden = (attachments.size - visible.size).coerceAtLeast(0)
    val recordMeasuredSize: (AttachmentDto, Int, Int) -> Unit = { attachment, width, height ->
        if (attachment.albumAspectRatio() == null && measuredAspectByUrl[attachment.url] == null) {
            albumAspectRatio(width, height)?.let { measuredAspectByUrl[attachment.url] = it }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AlbumCornerRadius)),
        verticalArrangement = Arrangement.spacedBy(AlbumGutter),
    ) {
        if (plan.isFeatured) {
            FeaturedAlbumRow(
                attachments = visible,
                plan = plan,
                hidden = hidden,
                onClick = onClick,
                onLongClick = onLongClick,
                onMeasuredSize = recordMeasuredSize,
            )
        } else {
            plan.rows.forEach { rowIndexes ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AlbumGutter),
                ) {
                    rowIndexes.forEach { index ->
                        val attachment = visible[index]
                        AlbumCell(
                            attachment = attachment,
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(plan.cellAspectRatio),
                            moreCount = if (hidden > 0 && index == visible.lastIndex) hidden else 0,
                            onClick = { onClick(index, attachment) },
                            onLongClick = onLongClick,
                            onMeasuredSize = { width, height ->
                                recordMeasuredSize(attachment, width, height)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FeaturedAlbumRow(
    attachments: List<AttachmentDto>,
    plan: MediaAlbumPlan,
    hidden: Int,
    onClick: (index: Int, attachment: AttachmentDto) -> Unit,
    onLongClick: () -> Unit,
    onMeasuredSize: (AttachmentDto, Int, Int) -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val leftWidth = (maxWidth - AlbumGutter) * FeaturedLeftWidthFraction
        val rightWidth = maxWidth - AlbumGutter - leftWidth
        val leftHeight = leftWidth / plan.cellAspectRatio

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(leftHeight),
            horizontalArrangement = Arrangement.spacedBy(AlbumGutter),
        ) {
            val first = attachments[0]
            AlbumCell(
                attachment = first,
                modifier = Modifier
                    .width(leftWidth)
                    .fillMaxHeight(),
                moreCount = if (hidden > 0 && 0 == attachments.lastIndex) hidden else 0,
                onClick = { onClick(0, first) },
                onLongClick = onLongClick,
                onMeasuredSize = { width, height -> onMeasuredSize(first, width, height) },
            )
            Column(
                modifier = Modifier
                    .width(rightWidth)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(AlbumGutter),
            ) {
                for (index in 1..2) {
                    val attachment = attachments[index]
                    AlbumCell(
                        attachment = attachment,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        moreCount = if (hidden > 0 && index == attachments.lastIndex) hidden else 0,
                        onClick = { onClick(index, attachment) },
                        onLongClick = onLongClick,
                        onMeasuredSize = { width, height ->
                            onMeasuredSize(attachment, width, height)
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumCell(
    attachment: AttachmentDto,
    modifier: Modifier,
    moreCount: Int,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMeasuredSize: (width: Int, height: Int) -> Unit,
) {
    val context = LocalContext.current
    val isVideo = attachment.kind.startsWith("video")
    var videoCover by remember(attachment.url) {
        mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null)
    }
    val currentOnMeasuredSize by rememberUpdatedState(onMeasuredSize)
    val declaredAspectRatio = attachment.albumAspectRatio()

    // 视频格用首帧当封面（走视频缓存，失败则只显示播放图标）。
    LaunchedEffect(attachment.url, isVideo) {
        if (isVideo) {
            val bitmap = VideoThumbnail.load(context, attachment.url, attachment.size)?.bitmap
            videoCover = bitmap?.asImageBitmap()
            if (declaredAspectRatio == null && bitmap != null) {
                currentOnMeasuredSize(bitmap.width, bitmap.height)
            }
        }
    }

    Box(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics {
                contentDescription = attachment.fileName.ifBlank { attachment.kind }
            },
    ) {
        val cover = videoCover
        if (cover != null) {
            Image(
                bitmap = cover,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            AuthAsyncImage(
                url = attachment.url,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onSize = if (declaredAspectRatio == null) {
                    { size -> currentOnMeasuredSize(size.width, size.height) }
                } else {
                    null
                },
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
