package net.paigu.chahua.ui.group

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.paigu.chahua.R
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.data.models.MemberDto
import net.paigu.chahua.data.models.SpeakingMode
import net.paigu.chahua.ui.common.UserAvatar

/** 发言权限的四档在 UI 上的固定顺序：不限制 → 仅话题 → 仅回复 → 禁止。 */
internal val speakingModeOptions: List<String> = SpeakingMode.all

/** 发言权限档位对应的文案。 */
internal fun speakingModeLabelRes(mode: String?): Int = when (mode) {
    SpeakingMode.THREADS_ONLY -> R.string.group_speaking_threads_only
    SpeakingMode.REPLIES_ONLY -> R.string.group_speaking_replies_only
    SpeakingMode.READ_ONLY -> R.string.group_speaking_read_only
    else -> R.string.group_speaking_unrestricted
}

/** 成员变动消息可见范围对应的文案。 */
internal fun membershipVisibilityLabelRes(visibility: String?): Int = when (visibility) {
    "admins" -> R.string.group_manage_membership_admins
    "nobody" -> R.string.group_manage_membership_nobody
    else -> R.string.group_manage_membership_members
}

/**
 * 群管理页：成员变动消息可见范围 + 全群发言权限。
 *
 * 顺序与 PWA 群管理页一致（成员变动消息在前，发言权限在后）；
 * 非管理员进入时整页只读。
 */
@Composable
internal fun ManageContent(
    state: GroupInfoUiState,
    viewModel: GroupInfoViewModel,
    modifier: Modifier = Modifier,
) {
    val info = state.info ?: return
    val canManage = info.canManage
    val membershipVisibility = info.membershipMessagePolicy?.visibility ?: "members"

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "membership") {
            ManageSection(
                title = stringResource(R.string.group_manage_membership),
                note = stringResource(R.string.group_manage_membership_note),
            ) {
                listOf("members", "admins", "nobody").forEachIndexed { index, value ->
                    SelectRow(
                        label = stringResource(membershipVisibilityLabelRes(value)),
                        selected = membershipVisibility == value,
                        enabled = canManage && !state.membershipSaving,
                        showDivider = index > 0,
                        onClick = {
                            if (canManage && !state.membershipSaving && membershipVisibility != value) {
                                viewModel.setMembershipVisibility(value) {}
                            }
                        },
                    )
                }
                if (state.membershipSaving) {
                    SavingRow()
                }
            }
        }

        item(key = "speaking") {
            ManageSection(
                title = stringResource(R.string.group_speaking_title),
                note = stringResource(R.string.group_speaking_note),
            ) {
                speakingModeOptions.forEachIndexed { index, mode ->
                    SelectRow(
                        label = stringResource(speakingModeLabelRes(mode)),
                        selected = info.speakingMode == mode,
                        enabled = canManage && !state.speakingSaving,
                        showDivider = index > 0,
                        onClick = {
                            if (canManage && !state.speakingSaving && info.speakingMode != mode) {
                                viewModel.setGroupSpeakingMode(mode) {}
                            }
                        },
                    )
                }
                if (state.speakingSaving) {
                    SavingRow()
                }
            }
        }

        item(key = "my_mode") {
            // 本人受限时给出只读提示，管理员恒为不限制，因此不展示。
            val effective = info.effectiveSpeakingMode
            if (!canManage && effective != null && effective != SpeakingMode.UNRESTRICTED) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = stringResource(R.string.member_speaking_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = stringResource(speakingModeLabelRes(effective)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ManageSection(
    title: String,
    note: String,
    content: @Composable () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Card(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Column { content() }
        }
        Text(
            text = note,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun SelectRow(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    if (showDivider) {
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick, enabled = enabled)
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SavingRow() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.settings_saving),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * 成员操作弹窗：个人发言限制 / 设为或解除管理员 / 移除出群。
 *
 * 只对「管理员操作普通成员」开放；自己与管理员目标不显示角色与移除项。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MemberActionsSheet(
    member: MemberDto,
    canManage: Boolean,
    busy: Boolean,
    onSetSpeakingMode: (String) -> Unit,
    onSetRole: (String) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val myUid = AppGraph.session.snapshot().me?.uid ?: -1
    val isSelf = member.uid == myUid
    val manageable = canManage && !isSelf && !busy
    var speakingExpanded by rememberSaveable(member.uid) { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState()

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UserAvatar(url = member.avatarUrl, name = member.username, size = 44.dp)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = member.username ?: stringResource(R.string.message_sender_unknown),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (member.isAdmin) {
                            stringResource(R.string.group_member_admin)
                        } else {
                            stringResource(speakingModeLabelRes(member.speakingMode))
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))

            if (!manageable) {
                Text(
                    text = stringResource(R.string.group_member_no_actions),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            } else {
                if (!member.isAdmin) {
                    ActionRow(
                        icon = Icons.Filled.RecordVoiceOver,
                        label = stringResource(R.string.member_speaking_title),
                        value = stringResource(speakingModeLabelRes(member.speakingMode)),
                        onClick = { speakingExpanded = !speakingExpanded },
                    )
                    if (speakingExpanded) {
                        Column(modifier = Modifier.padding(start = 56.dp, end = 20.dp, bottom = 4.dp)) {
                            speakingModeOptions.forEach { mode ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            speakingExpanded = false
                                            onSetSpeakingMode(mode)
                                        }
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(
                                        selected = member.speakingMode == mode,
                                        onClick = {
                                            speakingExpanded = false
                                            onSetSpeakingMode(mode)
                                        },
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(speakingModeLabelRes(mode)),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                            Text(
                                text = stringResource(R.string.member_speaking_note),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp))
                }
                ActionRow(
                    icon = Icons.Filled.AdminPanelSettings,
                    label = stringResource(
                        if (member.isAdmin) R.string.member_demote else R.string.member_promote,
                    ),
                    onClick = {
                        onSetRole(if (member.isAdmin) "member" else "admin")
                    },
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp))
                ActionRow(
                    icon = Icons.Filled.PersonRemove,
                    label = stringResource(R.string.member_remove),
                    danger = true,
                    onClick = onRemove,
                )
            }
        }
    }
}

@Composable
private fun ActionRow(
    icon: ImageVector,
    label: String,
    value: String? = null,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (value != null) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 移除成员确认：同时选择如何处理该成员的历史消息。
 *
 * 服务端只对「移除他人」接受 `deleteMessages`，因此这里仅在管理员移除时出现。
 */
@Composable
internal fun RemoveMemberDialog(
    member: MemberDto,
    onConfirm: (deleteMessages: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    // null = 保留历史消息；last24h / all 交给服务端后台清理。
    var choice by rememberSaveable(member.uid) { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    R.string.member_remove_title,
                    member.username ?: stringResource(R.string.message_sender_unknown),
                ),
            )
        },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.member_remove_messages_label),
                    style = MaterialTheme.typography.bodyMedium,
                )
                listOf(
                    null to R.string.member_remove_keep,
                    "last24h" to R.string.member_remove_last24h,
                    "all" to R.string.member_remove_all,
                ).forEach { (value, labelRes) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { choice = value }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = choice == value, onClick = { choice = value })
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(choice) }) {
                Text(
                    text = stringResource(R.string.member_remove),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.settings_cancel))
            }
        },
    )
}

/** 群成员列表里的角色徽标（管理员）。 */
@Composable
internal fun AdminBadge(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.group_member_admin),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** 让弹窗关闭后能感知「操作完成」，避免在弹窗内部持有生命周期。 */
@Composable
internal fun MemberActionLauncherEffect(
    done: Boolean,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(done) {
        if (done) onDismiss()
    }
}
