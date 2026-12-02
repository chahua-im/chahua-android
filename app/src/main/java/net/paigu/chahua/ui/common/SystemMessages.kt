package net.paigu.chahua.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import net.paigu.chahua.R

/**
 * 系统消息的本地化文案。
 *
 * 服务端存的是一句英文展示文本，客户端靠稳定的 `systemKind` 决定用哪条译文；
 * 译文里的被操作者名字从英文原文里裁出来（与 Web 端 `system-message.ts` 一致）。
 */
@Composable
fun systemMessageText(
    senderName: String,
    systemKind: String?,
    raw: String?,
): String {
    val text = raw.orEmpty()
    val target = systemTargetName(systemKind, text)
    val messageLabel = stringResource(R.string.chat_system_message_label)
    return when (systemKind) {
        "member_joined" -> "$senderName ${stringResource(R.string.chat_system_joined)}"
        "member_left" -> "$senderName ${stringResource(R.string.chat_system_left)}"
        "member_added" -> "$senderName ${stringResource(R.string.chat_system_added, target ?: "…")}"
        "member_removed" -> "$senderName ${stringResource(R.string.chat_system_removed, target ?: "…")}"
        "message_pinned" -> "$senderName ${stringResource(R.string.chat_system_pinned, messageLabel)}"
        "message_unpinned" -> "$senderName ${stringResource(R.string.chat_system_unpinned, messageLabel)}"
        "thread_message_pinned" ->
            "$senderName ${stringResource(R.string.chat_system_thread_pinned, messageLabel)}"
        "thread_message_unpinned" ->
            "$senderName ${stringResource(R.string.chat_system_thread_unpinned, messageLabel)}"
        "friend_request_accepted" ->
            "$senderName ${stringResource(R.string.chat_system_accepted, target ?: "…")}"
        // 未知类型（服务端新增）直接展示原文，避免丢信息。
        else -> "$senderName $text".trim()
    }
}

/** 从英文原文里切出被操作者的展示名；解析不出来时返回 null。 */
fun systemTargetName(systemKind: String?, raw: String?): String? {
    val text = raw.orEmpty()
    return when (systemKind) {
        "member_added" -> if (text.startsWith("added ")) {
            text.removePrefix("added ").takeIf { it.isNotBlank() }
        } else {
            null
        }

        "member_removed" -> if (text.startsWith("removed ")) {
            text.removePrefix("removed ").takeIf { it.isNotBlank() }
        } else {
            null
        }

        "friend_request_accepted" -> text
            .takeIf { it.startsWith("accepted ") && it.endsWith("'s friend request") }
            ?.removePrefix("accepted ")
            ?.removeSuffix("'s friend request")
            ?.takeIf { it.isNotBlank() }

        else -> null
    }
}
