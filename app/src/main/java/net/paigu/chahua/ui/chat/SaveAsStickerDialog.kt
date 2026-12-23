package net.paigu.chahua.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.paigu.chahua.R
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.data.models.StickerPackSummaryDto
import net.paigu.chahua.ui.main.StickersViewModel

/**
 * 「从消息存为贴纸」：选择目标贴纸包（或新建一个），填写表情与名称。
 *
 * 服务端 `stickers.createFromMessage` 直接复用图片消息的附件原图，
 * 客户端只提交 `(packId, chatId, messageId, emoji, name)`。
 */
@Composable
internal fun SaveAsStickerDialog(
    message: MessageDto,
    stickersViewModel: StickersViewModel,
    onDismiss: () -> Unit,
) {
    val packsState by stickersViewModel.packsState.collectAsState()
    var emoji by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var selectedPackId by rememberSaveable { mutableStateOf<String?>(null) }
    var createNew by rememberSaveable { mutableStateOf(false) }
    var newPackName by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(Unit) {
        stickersViewModel.loadPacks()
    }
    LaunchedEffect(packsState.packs, packsState.ownedIds) {
        // 默认选第一个自己拥有的贴纸包；一个都没有时直接进入「新建」。
        if (selectedPackId == null && !createNew) {
            val firstOwned = packsState.packs.firstOrNull { it.id in packsState.ownedIds }
            if (firstOwned != null) {
                selectedPackId = firstOwned.id
            } else if (packsState.packs.isNotEmpty() || packsState.ownedIds.isEmpty()) {
                createNew = true
            }
        }
    }

    val ownedPacks = packsState.packs.filter { it.id in packsState.ownedIds }
    val busy = packsState.creating || packsState.loading
    val canConfirm = emoji.isNotBlank() && !busy &&
        if (createNew) newPackName.isNotBlank() else selectedPackId != null

    fun submit() {
        val packId = selectedPackId
        if (createNew || packId == null) {
            stickersViewModel.createPack(newPackName.trim()) { created ->
                stickersViewModel.createStickerFromMessage(
                    chatId = message.chatId,
                    messageId = message.id,
                    packId = created.id,
                    emoji = emoji,
                    name = name.trim().takeIf { it.isNotBlank() },
                    description = null,
                    onDone = onDismiss,
                )
            }
        } else {
            stickersViewModel.createStickerFromMessage(
                chatId = message.chatId,
                messageId = message.id,
                packId = packId,
                emoji = emoji,
                name = name.trim().takeIf { it.isNotBlank() },
                description = null,
                onDone = onDismiss,
            )
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.chat_save_as_sticker)) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = emoji,
                    onValueChange = { emoji = it.take(8) },
                    label = { Text(stringResource(R.string.settings_sticker_emoji)) },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(64) },
                    label = { Text(stringResource(R.string.settings_sticker_name)) },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.sticker_pick_pack),
                    style = MaterialTheme.typography.labelLarge,
                )
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp)) {
                    items(ownedPacks, key = { it.id }) { pack ->
                        PackChoiceRow(
                            pack = pack,
                            selected = !createNew && selectedPackId == pack.id,
                            enabled = !busy,
                            onClick = {
                                createNew = false
                                selectedPackId = pack.id
                            },
                        )
                    }
                    item(key = "new") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !busy) { createNew = true }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = createNew,
                                onClick = { createNew = true },
                                enabled = !busy,
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.sticker_new_pack))
                        }
                    }
                }
                if (createNew) {
                    OutlinedTextField(
                        value = newPackName,
                        onValueChange = { newPackName = it.take(64) },
                        label = { Text(stringResource(R.string.settings_pack_name)) },
                        singleLine = true,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = ::submit, enabled = canConfirm) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.padding(end = 6.dp).width(18.dp),
                        strokeWidth = 2.dp,
                    )
                }
                Text(stringResource(R.string.settings_save_short))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text(stringResource(R.string.settings_cancel))
            }
        },
    )
}

@Composable
private fun PackChoiceRow(
    pack: StickerPackSummaryDto,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick, enabled = enabled)
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = pack.name,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
        )
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = stringResource(R.string.sticker_count, pack.stickerCount),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
