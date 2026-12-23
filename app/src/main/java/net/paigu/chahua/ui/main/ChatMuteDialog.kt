package net.paigu.chahua.ui.main

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.time.Instant
import net.paigu.chahua.R
import net.paigu.chahua.data.models.NotificationSettingMode

/**
 * 会话通知模式选择器（与 PWA 的 chat-mute action sheet 对齐）。
 *
 * 选项按当前状态裁剪：
 * - 已永久静音时不再提供临时静音；
 * - 永久选项只在它与当前模式不同、或正处于临时静音时才出现；
 * - 「跟随账号默认值」在存在覆盖值或临时静音时总是可用（用于清除）。
 */
@Composable
internal fun ChatMuteDialog(
    mutedUntil: String?,
    muteOverride: Boolean?,
    busy: Boolean,
    onSelect: (mode: String, durationSeconds: Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    val temporarilyMuted = isTemporarilyMuted(mutedUntil)
    val currentMode = when {
        muteOverride == true -> NotificationSettingMode.ALWAYS_MUTED
        muteOverride == false -> NotificationSettingMode.ALWAYS_UNMUTED
        else -> NotificationSettingMode.INHERIT
    }
    val permanentlyMuted = muteOverride == true

    val options = buildList {
        if (currentMode != NotificationSettingMode.INHERIT || temporarilyMuted) {
            add(
                Triple(
                    NotificationSettingMode.INHERIT,
                    stringResource(R.string.notification_mode_inherit),
                    null as Long?,
                ),
            )
        }
        if (currentMode != NotificationSettingMode.ALWAYS_UNMUTED || temporarilyMuted) {
            add(
                Triple(
                    NotificationSettingMode.ALWAYS_UNMUTED,
                    stringResource(R.string.notification_mode_always_unmuted),
                    null,
                ),
            )
        }
        if (currentMode != NotificationSettingMode.ALWAYS_MUTED) {
            add(
                Triple(
                    NotificationSettingMode.ALWAYS_MUTED,
                    stringResource(R.string.notification_mode_always_muted),
                    null,
                ),
            )
        }
        if (!permanentlyMuted) {
            add(
                Triple(
                    NotificationSettingMode.TEMPORARILY_MUTED,
                    stringResource(R.string.notification_mute_1h),
                    3_600L,
                ),
            )
            add(
                Triple(
                    NotificationSettingMode.TEMPORARILY_MUTED,
                    stringResource(R.string.notification_mute_8h),
                    28_800L,
                ),
            )
            add(
                Triple(
                    NotificationSettingMode.TEMPORARILY_MUTED,
                    stringResource(R.string.notification_mute_1d),
                    86_400L,
                ),
            )
            add(
                Triple(
                    NotificationSettingMode.TEMPORARILY_MUTED,
                    stringResource(R.string.notification_mute_7d),
                    604_800L,
                ),
            )
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.notification_chat_settings)) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                options.forEach { (mode, label, duration) ->
                    val selected = when (mode) {
                        NotificationSettingMode.TEMPORARILY_MUTED ->
                            temporarilyMuted && duration == currentTemporaryDuration(mutedUntil)
                        else -> mode == currentMode && !temporarilyMuted
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !busy) { onSelect(mode, duration) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        if (selected && !busy) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                if (busy) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.settings_loading),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text(stringResource(R.string.settings_cancel))
            }
        },
    )
}

/** 时间戳是否仍在未来；解析失败按「未静音」处理。 */
internal fun isTemporarilyMuted(mutedUntil: String?): Boolean {
    if (mutedUntil.isNullOrBlank()) return false
    return runCatching { Instant.parse(mutedUntil).isAfter(Instant.now()) }.getOrDefault(false)
}

/** 剩余时长最接近哪一档快捷选项（用于回显勾选）；无法判定时返回 null。 */
private fun currentTemporaryDuration(mutedUntil: String?): Long? {
    if (!isTemporarilyMuted(mutedUntil)) return null
    val remaining = runCatching {
        Instant.parse(mutedUntil).epochSecond - Instant.now().epochSecond
    }.getOrDefault(0L)
    return NotificationSettingMode.TEMPORARY_DURATIONS
        .minByOrNull { (duration, _) -> kotlin.math.abs(duration - remaining) }
        ?.first
}
