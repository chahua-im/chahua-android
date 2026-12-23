package net.paigu.chahua.ui.group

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.paigu.chahua.R
import net.paigu.chahua.data.models.ChatDto
import net.paigu.chahua.data.models.GroupSelectorItem
import net.paigu.chahua.data.models.InviteResponse
import net.paigu.chahua.data.models.MemberDto
import net.paigu.chahua.data.models.displayName
import net.paigu.chahua.ui.common.UserAvatar
import java.time.Duration
import java.time.Instant

/** 邀请有效期档位：天数，`null` 表示永久有效。 */
internal enum class InviteExpiry(val days: Long?) {
    DAY(1),
    WEEK(7),
    MONTH(30),
    NEVER(null),
    CUSTOM(null),
}

private fun expiryLabelRes(expiry: InviteExpiry): Int = when (expiry) {
    InviteExpiry.DAY -> R.string.invite_expiry_day
    InviteExpiry.WEEK -> R.string.invite_expiry_week
    InviteExpiry.MONTH -> R.string.invite_expiry_month
    InviteExpiry.NEVER -> R.string.invite_expiry_never
    InviteExpiry.CUSTOM -> R.string.invite_expiry_custom
}

/** 把档位换算成服务端要的 `expiresAt`（RFC3339 UTC）；永久返回 null。 */
internal fun expiryToTimestamp(expiry: InviteExpiry, customDays: Long): String? {
    val days: Long = when (expiry) {
        InviteExpiry.CUSTOM -> customDays.takeIf { it > 0 } ?: return null
        else -> expiry.days ?: return null
    }
    return Instant.now().plus(Duration.ofDays(days)).toString()
}

/** 邀请类型：通用 / 指定用户 / 需先在该群。 */
private enum class InviteTypeOption(val apiValue: String, val labelRes: Int) {
    GENERIC("generic", R.string.invite_type_generic),
    TARGETED("targeted", R.string.invite_type_targeted),
    MEMBERSHIP("membership", R.string.invite_type_membership),
}

/**
 * 创建邀请码弹窗：类型 + 有效期 + 条件对象。
 *
 * 服务端只认 `expiresAt`，所以「1 天 / 7 天 / 永久 / 自定义」都在客户端换算。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CreateInviteSheet(
    state: GroupInfoUiState,
    onLoadMembers: () -> Unit,
    onLoadGroups: () -> Unit,
    onCreate: (
        inviteType: String,
        targetUid: Int?,
        requiredChatId: String?,
        expiresAt: String?,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var type by rememberSaveable { mutableStateOf(InviteTypeOption.GENERIC) }
    var expiry by rememberSaveable { mutableStateOf(InviteExpiry.WEEK) }
    var customDays by rememberSaveable { mutableStateOf("14") }
    var targetUid by rememberSaveable { mutableStateOf<Int?>(null) }
    var requiredChatId by rememberSaveable { mutableStateOf<String?>(null) }
    var memberQuery by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        onLoadMembers()
        onLoadGroups()
    }

    val customValid = expiry != InviteExpiry.CUSTOM || (customDays.toLongOrNull() ?: 0L) > 0L
    val conditionValid = when (type) {
        InviteTypeOption.GENERIC -> true
        InviteTypeOption.TARGETED -> targetUid != null
        InviteTypeOption.MEMBERSHIP -> requiredChatId != null
    }
    val canCreate = !state.creatingInvite && customValid && conditionValid

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text(
                text = stringResource(R.string.invite_create_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 20.dp),
            )

            SectionLabel(stringResource(R.string.invite_type_label))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                InviteTypeOption.entries.forEach { option ->
                    FilterChip(
                        selected = type == option,
                        onClick = { type = option },
                        label = { Text(stringResource(option.labelRes)) },
                    )
                }
            }

            when (type) {
                InviteTypeOption.TARGETED -> {
                    SectionLabel(stringResource(R.string.invite_target_user))
                    InviteMemberPicker(
                        members = state.members,
                        query = memberQuery,
                        onQueryChange = { memberQuery = it },
                        selectedUid = targetUid,
                        onSelect = { targetUid = it },
                    )
                }

                InviteTypeOption.MEMBERSHIP -> {
                    SectionLabel(stringResource(R.string.invite_required_group))
                    InviteGroupPicker(
                        groups = state.groups,
                        loading = state.groupsLoading,
                        selectedChatId = requiredChatId,
                        onSelect = { requiredChatId = it },
                    )
                }

                InviteTypeOption.GENERIC -> Unit
            }

            SectionLabel(stringResource(R.string.invite_expiry_label))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                InviteExpiry.entries.forEach { option ->
                    FilterChip(
                        selected = expiry == option,
                        onClick = { expiry = option },
                        label = { Text(stringResource(expiryLabelRes(option))) },
                    )
                }
            }
            if (expiry == InviteExpiry.CUSTOM) {
                OutlinedTextField(
                    value = customDays,
                    onValueChange = { input -> customDays = input.filter { it.isDigit() }.take(3) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    label = { Text(stringResource(R.string.invite_expiry_custom_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    isError = !customValid,
                )
            }

            Button(
                onClick = {
                    onCreate(
                        type.apiValue,
                        targetUid.takeIf { type == InviteTypeOption.TARGETED },
                        requiredChatId.takeIf { type == InviteTypeOption.MEMBERSHIP },
                        expiryToTimestamp(expiry, customDays.toLongOrNull() ?: 0L),
                    )
                },
                enabled = canCreate,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                if (state.creatingInvite) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.invite_create_action))
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 6.dp),
    )
}

@Composable
private fun InviteMemberPicker(
    members: List<MemberDto>,
    query: String,
    onQueryChange: (String) -> Unit,
    selectedUid: Int?,
    onSelect: (Int) -> Unit,
) {
    val filtered = remember(members, query) {
        val q = query.trim()
        if (q.isEmpty()) {
            members
        } else {
            members.filter { member ->
                member.username.orEmpty().contains(q, ignoreCase = true) ||
                    member.uid.toString().contains(q)
            }
        }
    }
    TextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        placeholder = { Text(stringResource(R.string.invite_select_user)) },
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
    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp)) {
        items(filtered, key = { it.uid }) { member ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(member.uid) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = selectedUid == member.uid, onClick = { onSelect(member.uid) })
                Spacer(modifier = Modifier.width(4.dp))
                UserAvatar(url = member.avatarUrl, name = member.username, size = 30.dp)
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = member.username ?: stringResource(R.string.message_sender_unknown),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(R.string.settings_uid, member.uid),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun InviteGroupPicker(
    groups: List<GroupSelectorItem>,
    loading: Boolean,
    selectedChatId: String?,
    onSelect: (String) -> Unit,
) {
    when {
        loading && groups.isEmpty() -> {
            Box(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        }

        groups.isEmpty() -> {
            Text(
                text = stringResource(R.string.invite_select_group_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }

        else -> {
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp)) {
                items(groups, key = { it.id }) { group ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(group.id) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selectedChatId == group.id,
                            onClick = { onSelect(group.id) },
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        UserAvatar(url = group.avatar, name = group.name, size = 30.dp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = group.name.ifBlank { group.id },
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 把已有邀请发到某个会话的会话选择弹窗。
 *
 * 复用转发用的会话列表，只做「发到哪个会话」这一步。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InviteSendSheet(
    chats: List<ChatDto>,
    sending: Boolean,
    onPick: (ChatDto) -> Unit,
    onDismiss: () -> Unit,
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
                text = stringResource(R.string.invite_send_to_chat),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
            )
            TextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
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
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    items(filtered, key = { it.id }) { chat ->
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
                            TextButton(onClick = { onPick(chat) }, enabled = !sending) {
                                Text(stringResource(R.string.invite_send_action))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 邀请的有效期文案：永久，或「有效期至 …」。 */
@Composable
internal fun inviteExpiryText(invite: InviteResponse): String {
    val expiresAt = invite.expiresAt
    if (expiresAt.isNullOrBlank()) return stringResource(R.string.invite_never_expires)
    return stringResource(R.string.invite_expires_at, formatInviteTimestamp(expiresAt))
}

/** 服务端时间是 RFC3339（可能带小数秒），这里只取到分钟展示。 */
internal fun formatInviteTimestamp(value: String): String = runCatching {
    val instant = Instant.parse(value)
    val local = instant.atZone(java.time.ZoneId.systemDefault())
    String.format(
        java.util.Locale.getDefault(),
        "%04d-%02d-%02d %02d:%02d",
        local.year,
        local.monthValue,
        local.dayOfMonth,
        local.hour,
        local.minute,
    )
}.getOrDefault(value)

/** 邀请当前是否仍然可用（未被撤销、未过期）。 */
internal fun inviteIsActive(invite: InviteResponse): Boolean {
    if (!invite.revokedAt.isNullOrBlank()) return false
    val expiresAt = invite.expiresAt
    if (expiresAt.isNullOrBlank()) return true
    return runCatching { Instant.parse(expiresAt).isAfter(Instant.now()) }.getOrDefault(true)
}
