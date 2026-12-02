package net.paigu.chahua.ui.chat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.paigu.chahua.R
import net.paigu.chahua.data.models.ChatDto
import net.paigu.chahua.data.models.LinkPreviewDto
import net.paigu.chahua.data.models.displayName
import net.paigu.chahua.ui.chat.components.hostOf
import net.paigu.chahua.ui.common.UserAvatar

/** 多选模式顶栏：已选条数 + 转发 / 撤回 / 退出。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SelectionTopBar(
    count: Int,
    onExit: () -> Unit,
    onForward: () -> Unit,
    onRecall: () -> Unit,
) {
    TopAppBar(
        title = { Text(stringResource(R.string.chat_selection_count, count)) },
        navigationIcon = {
            IconButton(onClick = onExit) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = stringResource(R.string.chat_selection_cancel),
                )
            }
        },
        actions = {
            IconButton(onClick = onForward, enabled = count > 0) {
                Icon(
                    Icons.AutoMirrored.Filled.Send,
                    contentDescription = stringResource(R.string.chat_forward),
                )
            }
            IconButton(onClick = onRecall, enabled = count > 0) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.chat_selection_recall),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
    )
}

/** 输入区上方的「待转发」预览：条数 + 首条摘要 + 更换目标 / 取消。 */
@Composable
internal fun PendingForwardBanner(
    pending: PendingForward,
    onChangeTarget: () -> Unit,
    onCancel: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.AutoMirrored.Filled.Send,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.chat_forward_pending_count, pending.count),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onChangeTarget) {
                    Text(stringResource(R.string.chat_forward_change_target))
                }
                TextButton(onClick = onCancel) {
                    Text(stringResource(R.string.chat_selection_cancel))
                }
            }
            pending.first?.let { first ->
                Text(
                    text = first.message?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.chat_message),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 12.dp, bottom = 2.dp),
                )
            }
        }
    }
}

/**
 * 输入区上方的草稿链接预览：最多 3 个胶囊，点击切换该链接是否预览。
 * 关闭后胶囊显示划掉的眼睛图标，发送时该链接以 `disabled` 提交。
 */
@Composable
internal fun ComposerLinkPreviews(
    previews: Map<String, LinkPreviewDto>,
    disabled: Set<String>,
    onToggle: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        previews.values.take(3).forEach { preview ->
            val off = preview.url in disabled
            AssistChip(
                onClick = { onToggle(preview.url) },
                label = {
                    Text(
                        text = preview.title?.takeIf { it.isNotBlank() } ?: hostOf(preview.url),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Link,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                },
                trailingIcon = {
                    Icon(
                        imageVector = if (off) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (off) {
                            stringResource(R.string.chat_link_preview_off)
                        } else {
                            null
                        },
                        modifier = Modifier.size(14.dp),
                    )
                },
                colors = AssistChipDefaults.assistChipColors(
                    containerColor = if (off) {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                ),
            )
        }
    }
}

/**
 * 转发目标选择器：列出已加载的会话，支持按名称过滤；选中后由调用方决定跳转或就地转发。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ForwardPickerSheet(
    chats: List<ChatDto>,
    onDismiss: () -> Unit,
    onPick: (ChatDto) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    val filtered = remember(chats, query) {
        val q = query.trim()
        if (q.isEmpty()) {
            chats
        } else {
            chats.filter { chat ->
                chat.displayName.orEmpty().contains(q, ignoreCase = true) ||
                    chat.name.orEmpty().contains(q, ignoreCase = true)
            }
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.chat_forward_select_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
            )
            TextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                placeholder = { Text(stringResource(R.string.chat_forward_search_hint)) },
                leadingIcon = {
                    Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
            )
            if (filtered.isEmpty()) {
                Text(
                    text = stringResource(R.string.chat_forward_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                ) {
                    items(items = filtered, key = { it.id }) { chat ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            UserAvatar(
                                url = chat.avatar ?: chat.peer?.avatarUrl,
                                name = chat.displayName,
                                size = 36.dp,
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = chat.displayName ?: chat.id,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { onPick(chat) }) {
                                Text(stringResource(R.string.chat_forward))
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.size(8.dp))
        }
    }
}
