package net.paigu.chahua.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.core.ImageCacheGroup
import net.paigu.chahua.data.models.MentionDto
import net.paigu.chahua.data.models.MessagePreviewDto
import net.paigu.chahua.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** 带鉴权头的网络图片（私有 S3 资源需要附加认证头）。 */
@Composable
fun AuthAsyncImage(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    cacheGroup: ImageCacheGroup = ImageCacheGroup.GENERAL,
    /** 图片成功解码后的原始像素尺寸；相册缺宽高时用它兜底排版。 */
    onSize: ((IntSize) -> Unit)? = null,
) {
    val generalLoader = AppGraph.chatImageLoader.collectAsState().value
    if (url.isNullOrBlank()) return
    val loader = when (cacheGroup) {
        ImageCacheGroup.GENERAL -> generalLoader ?: return
        ImageCacheGroup.STABLE -> AppGraph.stableImageLoader
    }
    AsyncImage(
        model = url,
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = contentScale,
        imageLoader = loader,
        onSuccess = onSize?.let { callback ->
            { state ->
                val size = state.painter.intrinsicSize
                if (size.isSpecified && size.width > 0f && size.height > 0f) {
                    callback(
                        IntSize(
                            width = size.width.roundToInt(),
                            height = size.height.roundToInt(),
                        ),
                    )
                }
            }
        },
    )
}

/** 圆形头像：有 URL 加载图片，否则显示姓名首字符。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun UserAvatar(
    url: String?,
    name: String?,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    showBackground: Boolean = true,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .then(
                if (showBackground) {
                    Modifier.background(MaterialTheme.colorScheme.secondaryContainer)
                } else {
                    Modifier
                },
            )
            .then(
                if (onClick != null || onLongClick != null) {
                    Modifier.combinedClickable(
                        onClick = { onClick?.invoke() },
                        onLongClick = { onLongClick?.invoke() },
                    )
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (!url.isNullOrBlank()) {
            AuthAsyncImage(
                url = url,
                contentDescription = name ?: stringResource(R.string.common_avatar_desc),
                modifier = Modifier.size(size),
                cacheGroup = ImageCacheGroup.STABLE,
            )
        } else {
            val initial = (name ?: "?").trim().take(1).uppercase(Locale.getDefault())
            Text(
                text = initial.ifBlank { "?" },
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())

@Composable
fun formatTime(iso: String?): String = formatTime(iso, stringResource(R.string.time_format_date))

@Composable
fun formatListTime(iso: String?): String = formatTime(iso, stringResource(R.string.time_format_date))

private fun formatTime(iso: String?, datePattern: String): String {
    if (iso.isNullOrBlank()) return ""
    return try {
        val instant = Instant.parse(iso)
        val zone = ZoneId.systemDefault()
        val ldt = instant.atZone(zone).toLocalDateTime()
        val now = java.time.LocalDateTime.now()
        if (ldt.toLocalDate() == now.toLocalDate()) {
            ldt.format(timeFormatter)
        } else {
            ldt.format(DateTimeFormatter.ofPattern(datePattern, Locale.getDefault()))
        }
    } catch (e: Exception) {
        ""
    }
}

@Composable
fun EmptyState(
    text: String,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
fun messagePreviewText(message: String?, messageType: String?): String {
    if (!message.isNullOrBlank()) return message
    return when (messageType) {
        "image" -> stringResource(R.string.chat_image)
        "video" -> stringResource(R.string.chat_video)
        "audio" -> stringResource(R.string.chat_audio)
        "file" -> stringResource(R.string.chat_file)
        "sticker" -> stringResource(R.string.chat_sticker)
        "invite" -> stringResource(R.string.chat_preview_invite)
        "forwarded" -> stringResource(R.string.chat_preview_forwarded)
        "placeholder" -> stringResource(R.string.chat_placeholder_unknown)
        else -> stringResource(R.string.chat_message)
    }
}

/**
 * 列表预览：带发言人前缀，如 "user：message"。
 *
 * 与 PWA 一致的可见行为：
 * - 系统消息按 `systemKind` 输出本地化整句（不再带「发送者：」前缀）；
 * - 只有链接的消息若预览已就绪，显示 `[分享]标题`；
 * - 邀请 / 聊天记录 / 占位消息显示各自的固定文案。
 */
@Composable
fun messagePreviewWithSender(
    preview: MessagePreviewDto?,
    unknownSender: String,
): String {
    if (preview == null) return stringResource(R.string.chat_message)
    val sender = preview.sender?.name?.takeIf { it.isNotBlank() } ?: unknownSender
    if (preview.isDeleted) return stringResource(R.string.chat_message_deleted)
    if (preview.messageType == "system") {
        return systemMessageText(sender, preview.systemKind, preview.message)
    }
    if (preview.messageType == "invite") return stringResource(R.string.chat_preview_invite)
    if (preview.messageType == "forwarded") return stringResource(R.string.chat_preview_forwarded)
    if (preview.messageType == "placeholder") {
        return when (preview.message) {
            "pendingAudio" -> stringResource(R.string.chat_placeholder_pending_audio)
            "nestedForward" -> stringResource(R.string.chat_placeholder_nested_forward)
            else -> stringResource(R.string.chat_placeholder_unknown)
        }
    }
    val summary = linkSummary(preview)
    if (summary?.title != null) {
        return stringResource(R.string.message_sender_format, sender, stringResource(R.string.chat_link_preview_share) + summary.title)
    }
    // 预览里也要把 @[uid:N] 还原成 @用户名，否则列表上会看到一串协议 token。
    val text = renderMentionsAsText(preview.message, preview.mentions)
    return stringResource(
        R.string.message_sender_format,
        sender,
        messagePreviewText(text, preview.messageType),
    )
}

private val mentionTokenRegex = Regex("@\\[uid:(\\d+)\\]")

/** 把消息文本中的 @[uid:N] 替换为 @用户名。*/
fun renderMentionsAsText(
    text: String?,
    mentions: List<MentionDto>,
): String {
    if (text.isNullOrBlank()) return text.orEmpty()
    val mentionMap = mentions.associate { it.uid to it.username }
    return mentionTokenRegex.replace(text) { match ->
        val uid = match.groupValues.getOrNull(1)?.toIntOrNull()
        val name = uid?.let { mentionMap[it] }?.takeIf { it.isNotBlank() }
            ?: uid?.let { "User $it" }
            ?: match.value
        "@$name"
    }
}
