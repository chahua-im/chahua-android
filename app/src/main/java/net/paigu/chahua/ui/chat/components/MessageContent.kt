package net.paigu.chahua.ui.chat.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.paigu.chahua.R
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.data.models.ForwardedMessagesPreviewDto
import net.paigu.chahua.data.models.InvitePreviewResponse
import net.paigu.chahua.data.models.InviteResponse
import net.paigu.chahua.data.models.LinkPreviewDto
import net.paigu.chahua.data.models.LinkPreviewStatus
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.data.models.MessagePlaceholder
import net.paigu.chahua.data.models.UserDto
import net.paigu.chahua.data.models.placeholderKind
import net.paigu.chahua.ui.common.AuthAsyncImage
import net.paigu.chahua.ui.common.UserAvatar
import net.paigu.chahua.ui.common.inviteCode
import net.paigu.chahua.ui.common.systemMessageClickTarget
import net.paigu.chahua.ui.common.systemMessageText

/** 多选模式下每行开头的勾选标记。 */
@Composable
internal fun SelectionMark(
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/** 占位消息：转发时被服务端替换的不可变内容（未转码语音 / 过深嵌套）。 */
@Composable
internal fun PlaceholderText(message: MessageDto) {
    val label = when (message.placeholderKind) {
        MessagePlaceholder.PENDING_AUDIO -> stringResource(R.string.chat_placeholder_pending_audio)
        MessagePlaceholder.NESTED_FORWARD -> stringResource(R.string.chat_placeholder_nested_forward)
        else -> stringResource(R.string.chat_placeholder_unknown)
    }
    Text(
        text = label,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
    )
}

/**
 * 系统消息一行：`发送者 + 本地化事件文案`。
 *
 * 文案由 [systemKind] 决定（服务端文本只用来取被操作者的展示名），
 * 点击整行时优先跳转被指向的消息，其次打开被指向用户的资料页。
 */
@Composable
internal fun SystemMessageLine(
    message: MessageDto,
    onOpenMessage: (String) -> Unit,
    onOpenUser: (UserDto) -> Unit,
    modifier: Modifier = Modifier,
) {
    val senderName = message.sender.name?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.chat_system_someone)
    val text = systemMessageText(senderName, message.systemKind, message.message)
    val target = systemMessageClickTarget(
        systemKind = message.systemKind,
        links = message.systemLinks,
        senderUid = message.sender.uid,
    )
    val targetMessageId = target.messageId
    val targetUid = target.userUid
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = targetMessageId != null || targetUid != null) {
                    when {
                        targetMessageId != null -> onOpenMessage(targetMessageId)
                        targetUid != null -> onOpenUser(
                            if (targetUid == message.sender.uid) {
                                message.sender
                            } else {
                                UserDto(uid = targetUid)
                            },
                        )
                    }
                }
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

/**
 * 群聊邀请卡片：按邀请码 / 邀请链接取群资料，展示群名、简介与加入入口。
 *
 * 预览结果按邀请码缓存（列表滚动时同一条邀请不会反复请求）；失败不缓存，
 * 重新进入页面仍会重试。
 */
@Composable
internal fun InviteCard(
    code: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val invite = inviteCode(code)
    var preview by remember(invite) { mutableStateOf(invitePreviewCache[invite]) }
    var failed by remember(invite) { mutableStateOf(false) }
    var loading by remember(invite) { mutableStateOf(preview == null && invite.isNotBlank()) }

    LaunchedEffect(invite) {
        if (invite.isBlank()) {
            loading = false
            failed = true
            return@LaunchedEffect
        }
        invitePreviewCache[invite]?.let {
            preview = it
            loading = false
            return@LaunchedEffect
        }
        loading = true
        failed = false
        runCatching { AppGraph.api.invitePreview(invite) }
            .onSuccess {
                invitePreviewCache[invite] = it
                preview = it
            }
            .onFailure { failed = true }
        loading = false
    }

    val status = preview?.invite?.let { inviteStatus(it) }
    val title = when {
        status == InviteState.EXPIRED -> stringResource(R.string.chat_invite_expired)
        status == InviteState.REVOKED -> stringResource(R.string.chat_invite_revoked)
        status == InviteState.USED -> stringResource(R.string.chat_invite_used)
        failed -> stringResource(R.string.chat_invite_failed)
        else -> preview?.chat?.name ?: stringResource(R.string.chat_invite_card_title)
    }
    val subtitle = when {
        loading -> stringResource(R.string.chat_invite_loading)
        failed || status != null -> stringResource(R.string.chat_invite_view)
        else -> preview?.chat?.description?.takeIf { it.isNotBlank() }
            ?: stringResource(R.string.chat_invite_view)
    }

    Surface(
        modifier = modifier
            .widthIn(min = 200.dp, max = 280.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Mail,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.chat_invite_card_title),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.size(40.dp), strokeWidth = 2.dp)
                } else {
                    UserAvatar(
                        url = preview?.chat?.avatar,
                        name = preview?.chat?.name ?: title,
                        size = 40.dp,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private enum class InviteState { ACTIVE, EXPIRED, REVOKED, USED }

/** 邀请码 -> 群资料预览（进程内缓存，账号切换时随 Store 一起失效即可）。 */
private val invitePreviewCache = java.util.concurrent.ConcurrentHashMap<String, InvitePreviewResponse>()

private fun inviteStatus(invite: InviteResponse): InviteState {
    if (!invite.revokedAt.isNullOrBlank()) return InviteState.REVOKED
    if (!invite.usedAt.isNullOrBlank()) return InviteState.USED
    val expiresAt = invite.expiresAt
    if (!expiresAt.isNullOrBlank()) {
        val expired = runCatching { java.time.Instant.parse(expiresAt) }
            .getOrNull()
            ?.isBefore(java.time.Instant.now()) == true
        if (expired) return InviteState.EXPIRED
    }
    return InviteState.ACTIVE
}

/**
 * 合并转发（聊天记录）卡片：标题 + 条数 + 前几条摘要，点击进入只读转发记录页。
 */
@Composable
internal fun ForwardedCard(
    preview: ForwardedMessagesPreviewDto?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .widthIn(min = 200.dp, max = 280.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Forum,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.chat_forwarded_records),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = stringResource(R.string.chat_forwarded_count, preview?.total ?: 0),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            preview?.messages?.take(3)?.forEach { item ->
                Spacer(modifier = Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = item.sender.name ?: stringResource(R.string.chat_forward_unknown_user),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.widthIn(max = 96.dp),
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = forwardedSnippet(item.message, item.messageType),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun forwardedSnippet(text: String?, messageType: String): String {
    if (!text.isNullOrBlank()) return text
    return when (messageType) {
        "sticker" -> stringResource(R.string.chat_sticker)
        "audio" -> stringResource(R.string.chat_audio)
        "file" -> stringResource(R.string.chat_file)
        "placeholder" -> stringResource(R.string.chat_placeholder_unknown)
        else -> stringResource(R.string.chat_message)
    }
}

/**
 * 链接预览卡片：最多 3 条，`ready` 显示图 + 标题 + 描述，`pending` 显示加载态，
 * `disabled` / `unavailable` 只显示域名提示。
 */
@Composable
internal fun LinkPreviewCards(
    previews: List<LinkPreviewDto>,
    mine: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.widthIn(max = 280.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        previews.take(3).forEach { preview ->
            val cardColor = if (mine) {
                MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
            } else {
                MaterialTheme.colorScheme.surface
            }
            when (preview.status) {
                LinkPreviewStatus.READY -> Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = cardColor,
                ) {
                    Column {
                        val image = preview.image
                        if (image != null) {
                            AuthAsyncImage(
                                url = image.url,
                                contentDescription = preview.title,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(120.dp),
                                contentScale = ContentScale.Crop,
                            )
                        }
                        Column(modifier = Modifier.padding(8.dp)) {
                            Text(
                                text = preview.title ?: hostOf(preview.url),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            preview.description?.takeIf { it.isNotBlank() }?.let { description ->
                                Text(
                                    text = description,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = hostOf(preview.url),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 10.sp,
                            )
                        }
                    }
                }

                LinkPreviewStatus.PENDING -> LinkSummaryRow(
                    text = stringResource(R.string.chat_link_preview_loading),
                    loading = true,
                )

                LinkPreviewStatus.DISABLED -> LinkSummaryRow(
                    text = stringResource(R.string.chat_link_preview_off),
                    loading = false,
                )

                else -> LinkSummaryRow(text = hostOf(preview.url), loading = false)
            }
        }
    }
}

@Composable
private fun LinkSummaryRow(text: String, loading: Boolean) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (loading) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
            } else {
                Icon(
                    imageVector = Icons.Filled.Link,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 链接的域名（用于卡片标题 / 摘要行）。 */
internal fun hostOf(url: String): String = runCatching {
    java.net.URI(url).host ?: url
}.getOrDefault(url)
