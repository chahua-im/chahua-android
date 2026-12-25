package net.paigu.chahua.ui.chat.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.launch
import net.paigu.chahua.R
import net.paigu.chahua.core.ImageCacheGroup
import net.paigu.chahua.data.FontSizeOption
import net.paigu.chahua.data.DownloadKind
import net.paigu.chahua.data.DownloadManager
import net.paigu.chahua.data.DownloadStatus
import net.paigu.chahua.data.DownloadTask
import net.paigu.chahua.data.SessionManager
import net.paigu.chahua.data.models.AttachmentDto
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.data.models.UserDto
import net.paigu.chahua.data.models.canForward
import net.paigu.chahua.data.models.canSelect
import net.paigu.chahua.ui.chat.ChatItem
import net.paigu.chahua.ui.chat.MessageActionItem
import net.paigu.chahua.ui.chat.MessageActionMenu
import net.paigu.chahua.ui.chat.PendingMessage
import net.paigu.chahua.ui.chat.ReactionPill
import net.paigu.chahua.ui.common.AuthAsyncImage
import net.paigu.chahua.ui.common.UserAvatar
import net.paigu.chahua.ui.common.formatTime
import net.paigu.chahua.ui.common.markdown.rememberChatMarkdownText
import net.paigu.chahua.ui.common.renderMentionsAsText
import net.paigu.chahua.ui.media.MediaViewerItem
import net.paigu.chahua.ui.main.formatBytes
import net.paigu.chahua.ui.share.DeepLinks
import net.paigu.chahua.ui.theme.LocalAppSettings
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MessageBubble(
    message: MessageDto,
    mine: Boolean,
    myAvatarUrl: String?,
    myName: String?,
    myUid: Int,
    isAdmin: Boolean,
    isPinned: Boolean,
    modifier: Modifier = Modifier,
    showAvatar: Boolean,
    showSenderName: Boolean,
    threadMode: Boolean,
    onOpenMedia: (items: List<MediaViewerItem>, index: Int) -> Unit,
    onDownloadFile: (url: String, fileName: String?, kind: String) -> Unit,
    onOpenSticker: (stickerId: String) -> Unit,
    onReply: () -> Unit,
    onRepeat: () -> Unit,
    onOpenReply: () -> Unit,
    onOpenThread: () -> Unit,
    onAvatarClick: (UserDto) -> Unit,
    onAvatarLongClick: ((UserDto) -> Unit)? = null,
    onEdit: () -> Unit,
    quickReactionEmojis: List<String>,
    onQuickReact: (String) -> Unit,
    onReactionToggle: (String) -> Unit,
    onOpenReactionDetails: () -> Unit,
    onOpenEmojiPicker: () -> Unit,
    onDelete: () -> Unit,
    onSaveMessage: () -> Unit,
    onPinMessage: () -> Unit,
    onFavoriteSticker: (Boolean) -> Unit,
    /** 把图片消息存为贴纸（服务端复用附件原图）。 */
    onSaveAsSticker: () -> Unit,
    /** 私聊双方都能置顶；群聊只有管理员能置顶。 */
    canPin: Boolean = isAdmin,
    /** 私聊里对方是否已经读到这里（群聊恒为 false）。 */
    readByPeer: Boolean = false,
    /** 当前是否为私聊会话（决定是否显示已读回执与「链接」菜单项）。 */
    isDm: Boolean = false,
    /** 多选模式：点击整行切换选中，长按菜单仍然可用。 */
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onToggleSelect: () -> Unit = {},
    onExtendSelection: () -> Unit = {},
    onEnterSelection: () -> Unit = {},
    onForward: () -> Unit = {},
    onOpenForwardedRecords: () -> Unit = {},
    onOpenInvite: (String) -> Unit = {},
    /** 深链 / 跳转定位到的消息：短暂高亮一下，帮助用户找到位置。 */
    highlighted: Boolean = false,
    /**
     * 长消息折叠：这条消息的正文当前是否已展开。
     *
     * 状态不放在气泡里：`LazyColumn` 复用行，按行记会串到别的消息上（见 chahua-android#99）。
     */
    textExpanded: Boolean = false,
    /** 点正文底部「展开 / 收起」的回调；为 null 时正文不折叠。 */
    onToggleTextExpanded: (() -> Unit)? = null,
    /**
     * 「分享到其它应用」入口（**预留钩子，默认不传即可**）。
     *
     * 本轮只提供工具函数（[net.paigu.chahua.ui.share.ShareIntents.shareMessage]）与这个回调位，
     * 不在本文件里加菜单项：长按菜单正被并行改动，避免合并冲突。接入方在菜单里加一项后
     * 回调这里即可，其余逻辑（正文 + 永久链接 + 系统选择器）已经就绪。
     */
    onShareMessage: ((MessageDto) -> Unit)? = null,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var anchorBounds by remember { mutableStateOf(IntRect.Zero) }
    val context = LocalContext.current
    val fontScale = FontSizeOption.from(LocalAppSettings.current.fontSizeKey).scale
    val showUidInChat = LocalAppSettings.current.showUidInChat
    val plusOneEnabled = LocalAppSettings.current.plusOneEnabled
    val messageStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = (16 * fontScale).sp)
    val readReceiptLabel = stringResource(R.string.chat_read_receipt_read)
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val maxStickerHeight = (configuration.screenHeightDp * 0.2f).dp
    val replyThreshold = with(density) { 72.dp.toPx() }
    val maxSlide = with(density) { 160.dp.toPx() }
    var dragDistance by remember { mutableFloatStateOf(0f) }
    var replyTriggered by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val slideOffset = remember { Animatable(0f) }
    val highlightAlpha = remember { Animatable(0f) }
    LaunchedEffect(highlighted) {
        if (highlighted) {
            highlightAlpha.snapTo(1f)
            highlightAlpha.animateTo(0f, tween(durationMillis = 1400))
        }
    }
    val canCopyLink = !isDm && message.messageType != "invite"
    // 打开查看器时把这条消息的全部图片/视频一起带上：
    // 一是可以在图片/视频之间左右滑动，二是保存时能「全部保存」。
    val mediaAttachments = message.attachments.filter {
        it.kind.startsWith("image") || it.kind.startsWith("video")
    }
    // 两张以上图片/视频走相册；单张仍按原尺寸展示。
    val visualAttachments = mediaAttachments
    val hasMediaAlbum = visualAttachments.size >= 2
    val hasLinkPreviews = message.messageType != "invite" &&
        message.messageType != "forwarded" &&
        message.messageType != "placeholder" &&
        !message.metadata?.linkPreviews.isNullOrEmpty()
    // 相册以外、需要在气泡内保留普通 10dp 文字内边距的内容。
    val hasBubbleIntro = message.forwardedFrom != null ||
        message.replyToMessage != null ||
        message.messageType == "placeholder" ||
        message.messageType == "invite" ||
        message.messageType == "forwarded" ||
        !message.message.isNullOrBlank() ||
        hasLinkPreviews ||
        message.sticker?.media?.url != null ||
        message.messageType == "audio"
    val hasBubbleFiles = hasMediaAlbum && message.attachments.any {
        !it.kind.startsWith("image") &&
            !it.kind.startsWith("video") &&
            !it.kind.startsWith("audio")
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom,
    ) {
        if (selectionMode) {
            SelectionMark(selected = selected, onClick = onToggleSelect)
            Spacer(modifier = Modifier.width(4.dp))
        }
        if (!mine) {
            if (showAvatar) {
                UserAvatar(
                    url = message.sender.avatarUrl,
                    name = message.sender.name,
                    modifier = Modifier.padding(top = 20.dp),
                    size = 32.dp,
                    onClick = { onAvatarClick(message.sender) },
                    onLongClick = { onAvatarLongClick?.invoke(message.sender) },
                )
                Spacer(modifier = Modifier.width(8.dp))
            } else {
                Spacer(modifier = Modifier.width(40.dp))
            }
        }
        Column(
            horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
            modifier = Modifier.widthIn(max = if (hasMediaAlbum) 380.dp else 300.dp),
        ) {
            if (!mine && showSenderName && message.sender.name != null) {
                Text(
                    text = if (showUidInChat) {
                        stringResource(
                            R.string.chat_sender_name_with_uid,
                            message.sender.name,
                            message.sender.uid,
                        )
                    } else {
                        message.sender.name
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, bottom = 2.dp),
                )
            }
            val stickerOnly = message.sticker != null &&
                message.replyToMessage == null &&
                message.message.isNullOrBlank()
            Box(
                modifier = Modifier.onGloballyPositioned { coordinates ->
                    val rect = coordinates.boundsInWindow()
                    anchorBounds = IntRect(
                        rect.left.roundToInt(),
                        rect.top.roundToInt(),
                        rect.right.roundToInt(),
                        rect.bottom.roundToInt(),
                    )
                },
            ) {
                Column(
                    modifier = Modifier
                        .graphicsLayer { translationX = slideOffset.value }
                        .clip(
                            RoundedCornerShape(
                                topStart = 16.dp,
                                topEnd = 16.dp,
                                bottomStart = if (mine) 16.dp else 4.dp,
                                bottomEnd = if (mine) 4.dp else 16.dp,
                            ),
                        )
                        .pointerInput(onReply) {
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    if (dragDistance <= -replyThreshold && !replyTriggered) {
                                        onReply()
                                    }
                                    dragDistance = 0f
                                    replyTriggered = false
                                    scope.launch { slideOffset.animateTo(0f) }
                                },
                                onDragCancel = {
                                    dragDistance = 0f
                                    replyTriggered = false
                                    scope.launch { slideOffset.animateTo(0f) }
                                },
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    dragDistance = (dragDistance + dragAmount)
                                        .coerceIn(-maxSlide, 0f)
                                    scope.launch { slideOffset.snapTo(dragDistance) }
                                    if (dragDistance <= -replyThreshold && !replyTriggered) {
                                        replyTriggered = true
                                        onReply()
                                        scope.launch { slideOffset.animateTo(0f) }
                                    }
                                },
                            )
                        }
                        .background(
                            if (stickerOnly) {
                                Color.Transparent
                            } else if (mine) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                        )
                        // 跳转高亮：压在气泡底色之上、内容之下，1.4s 内淡出。
                        .background(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.16f * highlightAlpha.value),
                        )
                        .combinedClickable(
                            onClick = { if (selectionMode) onToggleSelect() },
                            onLongClick = {
                                if (selectionMode) onExtendSelection() else menuExpanded = true
                            },
                        )
                        .padding(
                            when {
                                hasMediaAlbum -> 3.dp
                                stickerOnly -> 0.dp
                                else -> 10.dp
                            },
                        ),
                ) {
                    if (hasBubbleIntro) {
                        Column(
                            modifier = if (hasMediaAlbum) {
                                Modifier.padding(7.dp)
                            } else {
                                Modifier
                            },
                        ) {
                            // 转发来源：单条转发会保留「转发自 X」。
                            message.forwardedFrom?.let { origin ->
                                Text(
                                    text = stringResource(
                                        R.string.chat_forwarded_from,
                                        origin.sender.name ?: stringResource(R.string.chat_forward_unknown_user),
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(bottom = 2.dp),
                                )
                            }
                            message.replyToMessage?.let { reply ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
                                    modifier = Modifier
                                        .padding(bottom = 6.dp)
                                        .clickable(onClick = onOpenReply),
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                                        Text(
                                            text = reply.sender?.name ?: stringResource(R.string.chat_reply_message),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = renderMentionsAsText(reply.message, reply.mentions).ifBlank { "…" },
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            when {
                                message.messageType == "placeholder" -> PlaceholderText(message)
                                message.messageType == "invite" -> InviteCard(
                                    code = message.message.orEmpty(),
                                    onClick = { onOpenInvite(message.message.orEmpty()) },
                                )

                                message.messageType == "forwarded" -> ForwardedCard(
                                    preview = message.forwardedPreview,
                                    onClick = onOpenForwardedRecords,
                                )

                                !message.message.isNullOrBlank() -> MessageBody(
                                    message = message,
                                    baseStyle = messageStyle,
                                    mine = mine,
                                    expanded = textExpanded,
                                    onToggleExpanded = onToggleTextExpanded,
                                )
                            }
                            // 链接预览：邀请 / 聊天记录 / 占位消息不展示。
                            if (message.messageType != "invite" &&
                                message.messageType != "forwarded" &&
                                message.messageType != "placeholder"
                            ) {
                                val previews = message.metadata?.linkPreviews.orEmpty()
                                if (previews.isNotEmpty()) {
                                    LinkPreviewCards(
                                        previews = previews,
                                        mine = mine,
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                }
                            }
                            message.sticker?.media?.url?.let { stickerUrl ->
                                AuthAsyncImage(
                                    url = stickerUrl,
                                    contentDescription = message.sticker?.emoji,
                                    modifier = Modifier
                                        .widthIn(max = 200.dp)
                                        .heightIn(max = maxStickerHeight)
                                        .combinedClickable(
                                            onClick = { onOpenSticker(message.sticker?.id.orEmpty()) },
                                            onLongClick = { menuExpanded = true },
                                        ),
                                    contentScale = ContentScale.Fit,
                                    cacheGroup = ImageCacheGroup.STABLE,
                                )
                            }
                            if (message.messageType == "audio") {
                                val audioUrl = message.attachments
                                    .firstOrNull { it.kind.startsWith("audio") }
                                    ?.url
                                VoiceMessageBubble(url = audioUrl)
                            }
                        }
                    }
                    fun mediaViewerItems() = mediaAttachments.map {
                        MediaViewerItem(it.url, it.kind, it.fileName, it.size)
                    }
                    if (hasMediaAlbum) {
                        MediaAlbumGrid(
                            attachments = visualAttachments,
                            onClick = { index, _ ->
                                if (selectionMode) {
                                    onToggleSelect()
                                } else {
                                    onOpenMedia(mediaViewerItems(), index)
                                }
                            },
                            onLongClick = {
                                if (selectionMode) onExtendSelection() else menuExpanded = true
                            },
                        )
                    }
                    if (!hasMediaAlbum || hasBubbleFiles) {
                        Column(
                            modifier = if (hasMediaAlbum) Modifier.padding(7.dp) else Modifier,
                        ) {
                            message.attachments.forEach { attachment ->
                                when {
                                    hasMediaAlbum &&
                                        (attachment.kind.startsWith("image") ||
                                            attachment.kind.startsWith("video")) -> Unit
                                    attachment.kind.startsWith("audio") -> Unit
                                    attachment.kind.startsWith("image") -> {
                                        AuthAsyncImage(
                                            url = attachment.url,
                                            contentDescription = attachment.fileName,
                                            modifier = Modifier
                                                .widthIn(max = 220.dp)
                                                .height(160.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .combinedClickable(
                                                    onClick = {
                                                        val index = mediaAttachments
                                                            .indexOfFirst { it.id == attachment.id }
                                                            .coerceAtLeast(0)
                                                        onOpenMedia(mediaViewerItems(), index)
                                                    },
                                                    onLongClick = { menuExpanded = true },
                                                ),
                                            contentScale = ContentScale.Crop,
                                        )
                                    }
                                    attachment.kind.startsWith("video") -> {
                                        VideoAttachmentBubble(
                                            attachment = attachment,
                                            onOpenViewer = {
                                                val index = mediaAttachments
                                                    .indexOfFirst { it.id == attachment.id }
                                                    .coerceAtLeast(0)
                                                onOpenMedia(mediaViewerItems(), index)
                                            },
                                            onLongClick = { menuExpanded = true },
                                        )
                                    }
                                    else -> {
                                        FileAttachmentBubble(
                                            attachment = attachment,
                                            onDownloadFile = onDownloadFile,
                                            onLongClick = { menuExpanded = true },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (menuExpanded) {
                    Box(modifier = Modifier.matchParentSize()) {
                        MessageActionMenu(
                            expanded = true,
                            mine = mine,
                            anchorBounds = anchorBounds,
                            quickReactionEmojis = quickReactionEmojis,
                            onQuickReact = { emoji ->
                                menuExpanded = false
                                onQuickReact(emoji)
                            },
                            onOpenEmojiPicker = {
                                menuExpanded = false
                                onOpenEmojiPicker()
                            },
                            actions = buildList {
                                // 操作项与顺序对齐 PWA 消息菜单：回复 / 话题 / 复制 / 转发 / 编辑 /
                                // 收藏 / 多选 / 表态 / 链接 / 置顶 / 撤回，按权限裁剪。
                                // 「＋1」是 Android 自有设置项（默认关闭），保持最前。
                                if (plusOneEnabled && !message.message.isNullOrBlank()) {
                                    add(
                                        MessageActionItem(
                                            label = stringResource(R.string.chat_plus_one),
                                            icon = Icons.Filled.Add,
                                            onClick = {
                                                menuExpanded = false
                                                onRepeat()
                                            },
                                        ),
                                    )
                                }
                                add(
                                    MessageActionItem(
                                        label = stringResource(R.string.chat_reply_to),
                                        icon = Icons.AutoMirrored.Filled.Reply,
                                        onClick = {
                                            menuExpanded = false
                                            onReply()
                                        },
                                    ),
                                )
                                if (!threadMode) {
                                    add(
                                        MessageActionItem(
                                            label = stringResource(R.string.chat_thread),
                                            icon = Icons.Filled.Forum,
                                            onClick = {
                                                menuExpanded = false
                                                onOpenThread()
                                            },
                                        ),
                                    )
                                }
                                if (!message.message.isNullOrBlank()) {
                                    add(
                                        MessageActionItem(
                                            label = stringResource(R.string.chat_copy),
                                            icon = Icons.Filled.ContentCopy,
                                            onClick = {
                                                menuExpanded = false
                                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE)
                                                    as ClipboardManager
                                                cm.setPrimaryClip(
                                                    ClipData.newPlainText("message", message.message),
                                                )
                                            },
                                        ),
                                    )
                                }
                                if (message.canForward) {
                                    add(
                                        MessageActionItem(
                                            label = stringResource(R.string.chat_forward),
                                            icon = Icons.Filled.Send,
                                            onClick = {
                                                menuExpanded = false
                                                onForward()
                                            },
                                        ),
                                    )
                                }
                                if (mine && (!message.message.isNullOrBlank() || message.attachments.isNotEmpty())) {
                                    add(
                                        MessageActionItem(
                                            label = stringResource(R.string.chat_edit),
                                            icon = Icons.Filled.Edit,
                                            onClick = {
                                                menuExpanded = false
                                                onEdit()
                                            },
                                        ),
                                    )
                                }
                                add(
                                    MessageActionItem(
                                        label = stringResource(R.string.chat_save),
                                        icon = Icons.Filled.Bookmark,
                                        onClick = {
                                            menuExpanded = false
                                            onSaveMessage()
                                        },
                                    ),
                                )
                                message.sticker?.let { sticker ->
                                    add(
                                        MessageActionItem(
                                            label = stringResource(
                                                if (sticker.isFavorited) {
                                                    R.string.chat_sticker_unfavorite
                                                } else {
                                                    R.string.chat_sticker_favorite
                                                },
                                            ),
                                            icon = if (sticker.isFavorited) {
                                                Icons.Filled.FavoriteBorder
                                            } else {
                                                Icons.Filled.Favorite
                                            },
                                            onClick = {
                                                menuExpanded = false
                                                onFavoriteSticker(!sticker.isFavorited)
                                            },
                                        ),
                                    )
                                }
                                if (message.attachments.any { it.kind.startsWith("image") } && !message.isDeleted) {
                                    add(
                                        MessageActionItem(
                                            label = stringResource(R.string.chat_save_as_sticker),
                                            icon = Icons.Filled.EmojiEmotions,
                                            onClick = {
                                                menuExpanded = false
                                                onSaveAsSticker()
                                            },
                                        ),
                                    )
                                }
                                if (message.canSelect) {
                                    add(
                                        MessageActionItem(
                                            label = stringResource(R.string.chat_select),
                                            icon = Icons.Filled.Checklist,
                                            onClick = {
                                                menuExpanded = false
                                                onEnterSelection()
                                            },
                                        ),
                                    )
                                }
                                if (message.reactions.isNotEmpty()) {
                                    add(
                                        MessageActionItem(
                                            label = stringResource(R.string.chat_reactions),
                                            icon = Icons.Filled.EmojiEmotions,
                                            onClick = {
                                                menuExpanded = false
                                                onOpenReactionDetails()
                                            },
                                        ),
                                    )
                                }
                                if (canCopyLink) {
                                    add(
                                        MessageActionItem(
                                            label = stringResource(R.string.chat_copy_link),
                                            icon = Icons.Filled.Link,
                                            onClick = {
                                                menuExpanded = false
                                                val link = buildPermalinkUrl(
                                                    chatId = message.chatId,
                                                    messageId = message.id,
                                                )
                                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE)
                                                    as ClipboardManager
                                                cm.setPrimaryClip(ClipData.newPlainText("message link", link))
                                                Toast.makeText(
                                                    context,
                                                    R.string.chat_link_copied,
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            },
                                        ),
                                    )
                                }
                                // 分享到其它应用：正文 + 站内永久链接（调用方负责具体实现）。
                                onShareMessage?.let { share ->
                                    add(
                                        MessageActionItem(
                                            label = stringResource(R.string.chat_share_to_app),
                                            icon = Icons.Filled.Share,
                                            onClick = {
                                                menuExpanded = false
                                                share(message)
                                            },
                                        ),
                                    )
                                }
                                if (canPin) {
                                    add(
                                        MessageActionItem(
                                            label = stringResource(
                                                if (isPinned) {
                                                    R.string.chat_unpin
                                                } else {
                                                    R.string.chat_pin
                                                },
                                            ),
                                            icon = Icons.Filled.PushPin,
                                            onClick = {
                                                menuExpanded = false
                                                onPinMessage()
                                            },
                                        ),
                                    )
                                }
                                if (mine) {
                                    add(
                                        MessageActionItem(
                                            label = stringResource(R.string.chat_recall),
                                            icon = Icons.Filled.Delete,
                                            destructive = true,
                                            onClick = {
                                                menuExpanded = false
                                                onDelete()
                                            },
                                        ),
                                    )
                                }
                            },
                            onDismiss = { menuExpanded = false },
                        )
                    }
                }
            }
            val sortedReactions = message.reactions.sortedWith(
                compareByDescending<net.paigu.chahua.data.models.ReactionDto> { it.count }
                    .thenBy { it.emoji },
            )
            if (sortedReactions.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
                ) {
                    sortedReactions.forEach { reaction ->
                        ReactionPill(
                            reaction = reaction,
                            mine = mine,
                            onToggle = { emoji ->
                                menuExpanded = false
                                onReactionToggle(emoji)
                            },
                        )
                    }
                }
            }
            message.threadInfo?.let { info ->
                if (!threadMode && info.replyCount > 0) {
                    Text(
                        text = stringResource(R.string.thread_reply_count, info.replyCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onOpenThread() }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
            }
            Row(
                modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 编辑过的消息在时间前标注「已编辑」（服务端只给 isEdited，没有编辑时间）。
                if (message.isEdited && !message.isDeleted) {
                    Text(
                        text = stringResource(R.string.chat_message_edited),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 10.sp,
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Text(
                    text = formatTime(message.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 10.sp,
                )
                // 已读回执：私聊里自己发出的消息显示单勾 / 双勾，群聊不显示。
                if (mine && isDm) {
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = if (readByPeer) "✓✓" else "✓",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (readByPeer) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        fontSize = 10.sp,
                        modifier = if (readByPeer) {
                            Modifier.semantics {
                                contentDescription = readReceiptLabel
                            }
                        } else {
                            Modifier
                        },
                    )
                }
            }
        }
        if (mine) {
            if (showAvatar) {
                Spacer(modifier = Modifier.width(8.dp))
                UserAvatar(
                    url = myAvatarUrl,
                    name = myName,
                    modifier = Modifier.padding(top = 20.dp),
                    size = 32.dp,
                    onClick = {
                        onAvatarClick(
                            UserDto(
                                uid = myUid,
                                avatarUrl = myAvatarUrl,
                                name = myName,
                            ),
                        )
                    },
                )
            } else {
                Spacer(modifier = Modifier.width(40.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileAttachmentBubble(
    attachment: AttachmentDto,
    onDownloadFile: (url: String, fileName: String?, kind: String) -> Unit,
    onLongClick: () -> Unit,
) {
    val tasks by DownloadManager.tasks.collectAsState()
    val localFiles by DownloadManager.completedFiles.collectAsState()
    val task = tasks.firstOrNull {
        it.kind == DownloadKind.FILE && it.url == attachment.url
    }
    val running = task?.isActive == true
    val completed = task?.status == DownloadStatus.COMPLETED ||
        localFiles.containsKey(attachment.url)

    Column(
        modifier = Modifier
            .widthIn(max = 280.dp)
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(
                onClick = {
                    if (!running) {
                        onDownloadFile(
                            attachment.url,
                            attachment.fileName,
                            attachment.kind,
                        )
                    }
                },
                onLongClick = onLongClick,
            )
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.AttachFile,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = attachment.fileName,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 200.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            if (running) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    if (completed) Icons.AutoMirrored.Filled.OpenInNew else Icons.Filled.FileDownload,
                    contentDescription = stringResource(
                        if (completed) R.string.chat_file_open else R.string.chat_file_download,
                    ),
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
        if (task != null) {
            when (task.status) {
                DownloadStatus.RUNNING -> {
                    Spacer(modifier = Modifier.height(4.dp))
                    val progress = task.progress
                    if (progress != null) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = fileDownloadProgressText(task),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                DownloadStatus.FAILED -> {
                    Text(
                        text = task.error ?: stringResource(R.string.downloads_status_failed),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                DownloadStatus.CANCELED -> {
                    Text(
                        text = stringResource(R.string.downloads_status_canceled),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                DownloadStatus.MISSING -> {
                    Text(
                        text = task.error ?: stringResource(R.string.file_open_missing),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                DownloadStatus.COMPLETED -> Unit
            }
        }
    }
}

@Composable
private fun fileDownloadProgressText(task: DownloadTask): String {
    val speed = if (task.speedBytesPerSec > 0L) {
        formatBytes(task.speedBytesPerSec) + "/s"
    } else {
        "--"
    }
    return if (task.totalBytes > 0L) {
        val percent = ((task.downloadedBytes * 100L) / task.totalBytes)
            .coerceIn(0L, 100L)
            .toInt()
        stringResource(
            R.string.downloads_progress_text,
            percent,
            formatBytes(task.downloadedBytes),
            formatBytes(task.totalBytes),
            speed,
        )
    } else {
        stringResource(
            R.string.downloads_progress_unknown,
            formatBytes(task.downloadedBytes),
            speed,
        )
    }
}

internal fun chatItemKey(item: ChatItem): String = when (item) {
    is ChatItem.Server -> "s:${item.message.id}"
    is ChatItem.Pending -> "p:${item.pending.clientGeneratedId}"
}

/**
 * 消息永久链接：页面域 + `/m/{base64url(chatId|messageId)}`。
 *
 * 不能用 API 域（`https://chahui.app/_api`）拼：那个地址在浏览器里打不开，也不属于
 * App Links 声明的 host。id 不是数字（本地占位消息）时退化成会话深链 + `#msg=` 定位。
 */
private fun buildPermalinkUrl(chatId: String, messageId: String): String {
    val encoded = DeepLinks.encodePermalink(chatId, messageId)
    return if (encoded != null) {
        "${SessionManager.PAGE_ORIGIN}/m/$encoded"
    } else {
        "${SessionManager.PAGE_ORIGIN}/chats/chat/$chatId#msg=$messageId"
    }
}

@Composable
internal fun PendingBubble(
    pending: PendingMessage,
    myAvatarUrl: String?,
    myName: String?,
    myUid: Int,
    showAvatar: Boolean,
    onAvatarClick: (UserDto) -> Unit,
    onRetry: (String) -> Unit,
    onCancel: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
    ) {
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.widthIn(max = 280.dp)) {
            Row(
                modifier = Modifier
                    .clip(
                        RoundedCornerShape(
                            topStart = 16.dp,
                            topEnd = 16.dp,
                            bottomStart = 16.dp,
                            bottomEnd = 4.dp,
                        ),
                    )
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f))
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                pending.sticker?.let { sticker ->
                    AuthAsyncImage(
                        url = sticker.media.url,
                        contentDescription = sticker.emoji,
                        modifier = Modifier
                            .size(80.dp),
                        contentScale = ContentScale.Fit,
                        cacheGroup = ImageCacheGroup.STABLE,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                pending.attachmentLocalUri?.let { uri ->
                    when (pending.attachmentKind) {
                        "image" -> AuthAsyncImage(
                            url = uri,
                            contentDescription = stringResource(R.string.chat_send_image),
                            modifier = Modifier
                                .size(80.dp)
                                .clip(RoundedCornerShape(8.dp)),
                        )
                        "video" -> Box(
                            modifier = Modifier
                                .size(80.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surface),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.VideoLibrary,
                                contentDescription = stringResource(R.string.chat_video),
                                modifier = Modifier.size(32.dp),
                            )
                        }
                        else -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.Folder,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = pending.text ?: stringResource(R.string.chat_file),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                }
                if (
                    pending.attachmentKind == "image" &&
                    pending.attachmentCount > 1
                ) {
                    Text(
                        text = stringResource(
                            R.string.chat_pending_attachment_count,
                            pending.attachmentCount,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                pending.text?.let {
                    Text(
                        text = renderMentionsAsText(it, emptyList()),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                if (pending.failed) {
                    Icon(
                        Icons.Filled.ErrorOutline,
                        contentDescription = stringResource(R.string.chat_send_failed_short),
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.error,
                    )
                } else if (pending.uploading && pending.uploadProgress != null) {
                    // 有进度就画确定进度环，否则保持转圈。
                    CircularProgressIndicator(
                        progress = { pending.uploadProgress.coerceIn(0f, 1f) },
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                } else {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = when {
                        pending.failed -> pending.error
                            ?: stringResource(R.string.chat_send_failed_short)
                        pending.uploading -> stringResource(
                            R.string.chat_uploading_percent,
                            ((pending.uploadProgress ?: 0f) * 100).toInt(),
                        )
                        else -> stringResource(R.string.chat_sending)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (pending.failed) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    fontSize = 10.sp,
                    maxLines = 2,
                )
                if (pending.failed) {
                    Text(
                        text = stringResource(R.string.retry),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 10.sp,
                        modifier = Modifier
                            .clickable { onRetry(pending.clientGeneratedId) }
                            .padding(start = 8.dp),
                    )
                    Text(
                        text = stringResource(R.string.chat_recall),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 10.sp,
                        modifier = Modifier
                            .clickable { onCancel(pending.clientGeneratedId) }
                            .padding(start = 8.dp),
                    )
                }
            }
        }
        if (showAvatar) {
            Spacer(modifier = Modifier.width(8.dp))
            UserAvatar(
                url = myAvatarUrl,
                name = myName,
                modifier = Modifier.padding(top = 20.dp),
                size = 32.dp,
                onClick = {
                    onAvatarClick(
                        UserDto(
                            uid = myUid,
                            avatarUrl = myAvatarUrl,
                            name = myName,
                        ),
                    )
                },
            )
        } else {
            Spacer(modifier = Modifier.width(40.dp))
        }
    }
}
