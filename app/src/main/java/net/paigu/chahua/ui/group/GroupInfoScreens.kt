package net.paigu.chahua.ui.group

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.paigu.chahua.R
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.data.AppLocale
import net.paigu.chahua.data.VideoThumbnail
import net.paigu.chahua.data.models.ChatAttachmentDto
import net.paigu.chahua.data.models.MemberDto
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.data.models.SavedMessageDto
import net.paigu.chahua.data.models.UserDto
import net.paigu.chahua.ui.chat.ChatActivity
import net.paigu.chahua.ui.common.AuthAsyncImage
import net.paigu.chahua.ui.common.UserAvatar
import net.paigu.chahua.ui.common.UserProfileDialog
import net.paigu.chahua.ui.common.formatListTime
import net.paigu.chahua.ui.common.messagePreviewText
import net.paigu.chahua.ui.media.MediaViewerActivity
import net.paigu.chahua.ui.theme.ChahuaTheme
import net.paigu.chahua.ui.theme.LocalAppSettings

@Composable
internal fun DmInfoContent(
    state: GroupInfoUiState,
    onMessage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val peer = state.info?.peer
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(modifier = Modifier.height(24.dp))
        UserAvatar(
            url = peer?.avatarUrl,
            name = peer?.username,
            size = 96.dp,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = peer?.username?.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.chat_dm_user, peer?.uid ?: 0),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = stringResource(R.string.user_profile_uid, peer?.uid ?: 0),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
        Spacer(modifier = Modifier.height(20.dp))
        Button(
            onClick = onMessage,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.user_profile_message))
        }
    }
}

@Composable
internal fun InfoContent(
    state: GroupInfoUiState,
    viewModel: GroupInfoViewModel,
    attachmentFilter: AttachmentFilter,
    onAttachmentFilterChange: (AttachmentFilter) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSaved: () -> Unit,
    onOpenMembers: () -> Unit,
    onOpenInvites: () -> Unit,
    onOpenThreads: () -> Unit,
    onOpenManage: () -> Unit,
    onToggleMute: () -> Unit,
    onLeaveClick: () -> Unit,
    onOpenMedia: (url: String, kind: String, fileName: String?, sizeBytes: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val attachments = if (attachmentFilter == AttachmentFilter.ALL) {
        state.attachments[AttachmentFilter.IMAGE].orEmpty() +
            state.attachments[AttachmentFilter.VIDEO].orEmpty()
    } else {
        state.attachments[attachmentFilter].orEmpty()
    }
    val shouldLoadMore by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= info.totalItemsCount - 4 && info.totalItemsCount > 0
        }
    }
    // “全部”由图片 + 视频两个分页流合并展示，到底时两个流都要继续加载。
    val loadMoreTargets = when (attachmentFilter) {
        AttachmentFilter.ALL -> listOf(AttachmentFilter.IMAGE, AttachmentFilter.VIDEO)
        else -> listOf(attachmentFilter)
    }

    LaunchedEffect(
        shouldLoadMore,
        attachmentFilter,
        state.attachmentCursors[AttachmentFilter.IMAGE],
        state.attachmentCursors[AttachmentFilter.VIDEO],
    ) {
        if (shouldLoadMore) {
            loadMoreTargets.forEach { target ->
                if (state.attachmentCursors[target] != null) {
                    viewModel.loadMoreAttachments(target)
                }
            }
        }
    }

    Surface(
        modifier = modifier
            .fillMaxSize()
            .padding(8.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.loading && state.info == null) {
                item(key = "group_loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            } else {
                item(key = "group_header") {
                    GroupInfoHeader(
                        info = state.info,
                        state = state,
                        viewModel = viewModel,
                        onOpenSearch = onOpenSearch,
                        onOpenSaved = onOpenSaved,
                        onOpenMembers = onOpenMembers,
                        onOpenInvites = onOpenInvites,
                        onOpenThreads = onOpenThreads,
                        onOpenManage = onOpenManage,
                        onToggleMute = onToggleMute,
                        onLeaveClick = onLeaveClick,
                    )
                }
                item(key = "media_tabs") {
                    MediaTabs(
                        state = state,
                        filter = attachmentFilter,
                        onFilterChange = onAttachmentFilterChange,
                    )
                }
                if (attachments.isEmpty()) {
                    item(key = "media_empty") {
                        if (state.loadingAttachments) {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator()
                            }
                        } else {
                            Text(
                                text = stringResource(
                                    when (attachmentFilter) {
                                        AttachmentFilter.ALL -> R.string.group_attachments_all_empty
                                        AttachmentFilter.IMAGE -> R.string.group_attachments_images_empty
                                        AttachmentFilter.VIDEO -> R.string.group_attachments_videos_empty
                                    },
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 20.dp),
                            )
                        }
                    }
                } else {
                    attachments.chunked(3).forEachIndexed { rowIndex, row ->
                        item(key = "media_${attachmentFilter.name}_$rowIndex") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                row.forEach { attachment ->
                                    AttachmentThumb(
                                        attachment = attachment,
                                        onClick = {
                                            onOpenMedia(
                                                attachment.url,
                                                attachment.kind,
                                                attachment.fileName,
                                                attachment.size,
                                            )
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                repeat(3 - row.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
                if (state.loadingMoreAttachments) {
                    item(key = "media_loading_more") {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupInfoHeader(
    info: net.paigu.chahua.data.models.GroupInfoDto?,
    state: GroupInfoUiState,
    viewModel: GroupInfoViewModel,
    onOpenSearch: () -> Unit,
    onOpenSaved: () -> Unit,
    onOpenMembers: () -> Unit,
    onOpenInvites: () -> Unit,
    onOpenThreads: () -> Unit,
    onOpenManage: () -> Unit,
    onToggleMute: () -> Unit,
    onLeaveClick: () -> Unit,
) {
    if (info == null) return
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        UserAvatar(
            url = info.avatar,
            name = info.name,
            size = 88.dp,
            showBackground = true,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = info.name,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )
        if (!info.description.isNullOrBlank()) {
            Text(
                text = info.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Spacer(modifier = Modifier.height(20.dp))
        // 入口较多时横向滚动，窄屏也能全部点到。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            GroupActionButton(
                icon = Icons.Filled.Search,
                label = stringResource(R.string.group_search),
                onClick = onOpenSearch,
            )
            GroupActionButton(
                icon = Icons.Filled.BookmarkBorder,
                label = stringResource(R.string.group_saved),
                onClick = onOpenSaved,
            )
            GroupActionButton(
                icon = Icons.Filled.People,
                label = stringResource(R.string.group_members),
                onClick = onOpenMembers,
            )
            GroupActionButton(
                icon = Icons.Filled.Forum,
                label = stringResource(R.string.group_threads),
                onClick = onOpenThreads,
            )
            GroupActionButton(
                icon = if (viewModel.isMuted()) {
                    Icons.Filled.NotificationsOff
                } else {
                    Icons.Filled.Notifications
                },
                label = stringResource(
                    if (viewModel.isMuted()) R.string.group_muted else R.string.group_mute,
                ),
                onClick = onToggleMute,
            )
            if (info.myRole == "admin") {
                GroupActionButton(
                    icon = Icons.Filled.Link,
                    label = stringResource(R.string.group_invites),
                    onClick = onOpenInvites,
                )
                GroupActionButton(
                    icon = Icons.Filled.Tune,
                    label = stringResource(R.string.group_manage),
                    onClick = onOpenManage,
                )
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
        Button(
            onClick = onLeaveClick,
            enabled = !state.leaving,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            ),
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Icon(Icons.Filled.ExitToApp, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                if (state.leaving) {
                    stringResource(R.string.group_leaving)
                } else {
                    stringResource(R.string.group_leave)
                },
            )
        }
    }
}

/** 群资料编辑（管理员）：名称 / 简介 / 头像。 */
@Composable
internal fun EditContent(
    state: GroupInfoUiState,
    viewModel: GroupInfoViewModel,
    modifier: Modifier = Modifier,
) {
    val info = state.info
    var name by remember(info?.id) { mutableStateOf(info?.name.orEmpty()) }
    var description by remember(info?.id) { mutableStateOf(info?.description.orEmpty()) }
    val context = LocalContext.current
    val pickAvatar = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            viewModel.uploadAvatar(
                uri = uri,
                onDone = {
                    Toast.makeText(
                        context,
                        R.string.group_saved_changes,
                        Toast.LENGTH_SHORT,
                    ).show()
                },
                onError = {
                    Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
                },
            )
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
    ) {
        item {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                UserAvatar(
                    url = info?.avatar,
                    name = info?.name.orEmpty(),
                    size = 96.dp,
                    showBackground = true,
                )
                TextButton(
                    onClick = { pickAvatar.launch("image/*") },
                    enabled = !state.avatarUploading,
                ) {
                    if (state.avatarUploading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(stringResource(R.string.group_change_avatar))
                }
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.group_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.group_description)) },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = {
                        viewModel.updateInfo(
                            name = name,
                            description = description,
                            onDone = {
                                Toast.makeText(
                                    context,
                                    R.string.group_saved_changes,
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                            onError = {
                                Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
                            },
                        )
                    },
                    enabled = name.isNotBlank() && !state.saving && !state.avatarUploading,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.group_save))
                }
            }
        }
    }
}

/** 邀请管理：生成通用邀请码、复制链接、撤销。 */
@Composable
internal fun InvitesContent(
    state: GroupInfoUiState,
    viewModel: GroupInfoViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        viewModel.loadInvites()
    }

    Column(modifier = modifier.fillMaxSize()) {
        Button(
            onClick = {
                viewModel.createInvite { invite ->
                    val link = buildInviteUrl(invite.code)
                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                        as android.content.ClipboardManager
                    cm.setPrimaryClip(
                        android.content.ClipData.newPlainText("invite", link),
                    )
                    Toast.makeText(
                        context,
                        R.string.group_invite_created,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            },
            enabled = !state.creatingInvite,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            if (state.creatingInvite) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(stringResource(R.string.group_invite_create))
        }

        if (state.loadingInvites && state.invites.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
            return@Column
        }
        if (state.invites.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.group_invites_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@Column
        }

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(state.invites, key = { it.id }) { invite ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = invite.code,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = stringResource(
                                R.string.group_invite_created_at,
                                formatListTime(invite.createdAt),
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = {
                            val cm = context.getSystemService(
                                android.content.Context.CLIPBOARD_SERVICE,
                            ) as android.content.ClipboardManager
                            cm.setPrimaryClip(
                                android.content.ClipData.newPlainText(
                                    "invite",
                                    buildInviteUrl(invite.code),
                                ),
                            )
                            Toast.makeText(
                                context,
                                R.string.settings_copied,
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                    ) {
                        Icon(
                            Icons.Filled.ContentCopy,
                            contentDescription = stringResource(R.string.group_invite_copy),
                        )
                    }
                    IconButton(onClick = { viewModel.revokeInvite(invite.id) }) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.group_invite_revoke),
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            }
        }
    }
}

/**
 * 邀请链接：页面域 + `/chats/join/{code}`。
 *
 * 不能用 `serverUrl`（那是带 `/_api` 的 API 域，分享出去打不开、也不在 App Links 的 host
 * 声明里）。这里用全限定名引用常量，避免为此新增 import 影响其它代码。
 */
private fun buildInviteUrl(code: String): String =
    "${net.paigu.chahua.data.SessionManager.PAGE_ORIGIN}/chats/join/$code"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MediaTabs(
    state: GroupInfoUiState,
    filter: AttachmentFilter,
    onFilterChange: (AttachmentFilter) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.group_media),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.height(8.dp))
        val filters = listOf(AttachmentFilter.ALL, AttachmentFilter.IMAGE, AttachmentFilter.VIDEO)
        SecondaryScrollableTabRow(
            selectedTabIndex = filters.indexOf(filter).coerceAtLeast(0),
            edgePadding = 8.dp,
        ) {
            filters.forEach { item ->
                Tab(
                    selected = filter == item,
                    onClick = { onFilterChange(item) },
                    text = {
                        Text(
                            stringResource(
                                when (item) {
                                    AttachmentFilter.ALL -> R.string.group_attachments_all
                                    AttachmentFilter.IMAGE -> R.string.group_attachments_images
                                    AttachmentFilter.VIDEO -> R.string.group_attachments_videos
                                },
                            ),
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun GroupActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun AttachmentThumb(
    attachment: ChatAttachmentDto,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val isVideo = attachment.kind.startsWith("video")
    var videoCover by remember(attachment.url) { mutableStateOf<ImageBitmap?>(null) }
    // 视频：用 MediaMetadataRetriever 抽首帧当封面（数据走视频缓存，失败则退回图标）。
    LaunchedEffect(attachment.url, isVideo) {
        if (isVideo) {
            videoCover = VideoThumbnail.load(context, attachment.url, attachment.size)
                ?.bitmap
                ?.asImageBitmap()
        }
    }
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        when {
            attachment.kind.startsWith("image") -> {
                AuthAsyncImage(
                    url = attachment.url,
                    contentDescription = attachment.fileName,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
            videoCover != null -> {
                Image(
                    bitmap = videoCover!!,
                    contentDescription = attachment.fileName,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.5f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = stringResource(R.string.chat_play),
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            else -> {
                Icon(
                    Icons.Filled.VideoLibrary,
                    contentDescription = attachment.fileName,
                    modifier = Modifier.size(32.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun SearchContent(
    state: GroupInfoUiState,
    searchText: String,
    onSearchTextChange: (String) -> Unit,
    onSearch: () -> Unit,
    onOpenMessage: (MessageDto) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
        OutlinedTextField(
            value = searchText,
            onValueChange = onSearchTextChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.group_search_placeholder)) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Button(
            onClick = onSearch,
            enabled = !state.searching && searchText.trim().length >= 2,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (state.searching) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Text(stringResource(R.string.group_search))
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        if (state.searchResults.isEmpty() && !state.searching && state.searchError == null) {
            Text(
                text = stringResource(R.string.group_search_empty_prompt),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 16.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                items(state.searchResults, key = { it.id }) { message ->
                    MessageResultRow(message = message, onClick = { onOpenMessage(message) })
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun MessageResultRow(message: MessageDto, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UserAvatar(
            url = message.sender.avatarUrl,
            name = message.sender.name,
            size = 40.dp,
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = message.sender.name ?: stringResource(R.string.message_sender_unknown),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = messagePreviewText(message.message, message.messageType),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = formatListTime(message.createdAt),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun SavedContent(
    state: GroupInfoUiState,
    onOpenSavedMessage: (SavedMessageDto) -> Unit,
    modifier: Modifier = Modifier,
) {
    when {
        state.loadingSaved && state.savedMessages.isEmpty() -> {
            Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        state.savedMessages.isEmpty() -> {
            Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.group_saved_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        else -> {
            LazyColumn(modifier = modifier.fillMaxSize()) {
                items(state.savedMessages, key = { it.id }) { saved ->
                    SavedMessageRow(saved = saved, onClick = { onOpenSavedMessage(saved) })
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun SavedMessageRow(saved: SavedMessageDto, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.Bookmark,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = saved.sender?.name ?: stringResource(R.string.message_sender_unknown),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = messagePreviewText(saved.message, saved.messageType),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = formatListTime(saved.savedAt ?: saved.originalCreatedAt),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun MembersContent(
    state: GroupInfoUiState,
    viewModel: GroupInfoViewModel,
    onOpenMember: (UserDto) -> Unit,
    onMemberActions: (MemberDto) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val shouldLoadMore by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= info.totalItemsCount - 4 && info.totalItemsCount > 0
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) viewModel.loadMoreMembers()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.group_members_search_placeholder)) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Button(
            onClick = { viewModel.loadMembers(query) },
            enabled = !state.membersLoading,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (state.membersLoading) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Text(stringResource(R.string.group_search))
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        when {
            state.membersLoading && state.members.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            state.members.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.group_members_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            else -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    items(state.members, key = { it.uid }) { member ->
                        MemberRow(
                            member = member,
                            onClick = {
                                onOpenMember(
                                    UserDto(
                                        uid = member.uid,
                                        avatarUrl = member.avatarUrl,
                                        name = member.username,
                                    ),
                                )
                            },
                            // 管理员点「⋯」直接开操作弹窗；普通成员不显示该入口。
                            showActions = state.info?.canManage == true &&
                                member.uid != AppGraph.session.snapshot().me?.uid,
                            onActions = { onMemberActions(member) },
                        )
                        HorizontalDivider()
                    }
                    if (state.membersLoadingMore) {
                        item(key = "members_loading_more") {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.dp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MemberRow(
    member: MemberDto,
    onClick: () -> Unit,
    showActions: Boolean,
    onActions: () -> Unit,
) {
    val showUidInChat = LocalAppSettings.current.showUidInChat
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UserAvatar(
            url = member.avatarUrl,
            name = member.username,
            size = 48.dp,
            onClick = onClick,
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = member.username?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.message_sender_unknown),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = if (member.role == "admin") {
                    stringResource(R.string.group_member_admin)
                } else {
                    // 普通成员且被单独限制发言时，副标题直接显示限制档位。
                    stringResource(speakingModeLabelRes(member.speakingMode))
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (showUidInChat) {
            Text(
                text = stringResource(R.string.user_profile_uid, member.uid),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (showActions) {
            IconButton(onClick = onActions, modifier = Modifier.size(40.dp)) {
                Icon(
                    imageVector = Icons.Filled.MoreVert,
                    contentDescription = stringResource(R.string.member_actions),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
