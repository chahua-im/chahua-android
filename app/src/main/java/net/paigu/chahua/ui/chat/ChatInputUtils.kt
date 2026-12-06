package net.paigu.chahua.ui.chat

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.core.content.FileProvider
import java.io.File

/**
 * 输入框里「@名字」对应的 uid 表：发送时据此编码回协议里的 `@[uid:N]`，
 * 退格时据此判断删除点是否落在整段提及上。
 */
internal typealias MentionDirectory = Map<String, Int>

/** 光标前正在输入的 @关键词；没有则以 null 返回。 */
internal fun extractActiveMentionQuery(input: String): String? {
    val atIndex = input.indexOfLast { it == '@' }
    if (atIndex < 0) return null
    if (atIndex > 0 && !input[atIndex - 1].isWhitespace()) return null
    val tail = input.substring(atIndex + 1)
    if (tail.any { it.isWhitespace() }) return null
    return tail
}

/**
 * 候选点击：把光标处的 `@关键词` 换成 `@名字`。
 *
 * 前后都保证有一个空格，避免「你好@张三」或「@张三你好」粘连；
 * 已有空格时不重复添加。
 */
internal fun replaceMentionToken(input: TextFieldValue, name: String): TextFieldValue {
    if (name.isBlank()) return input
    val text = input.text
    // 只看光标左边的 @：光标后面的文字不能当成关键词一起吃掉。
    val cursor = input.selection.start.coerceIn(0, text.length)
    val atIndex = text.lastIndexOf('@', startIndex = (cursor - 1).coerceAtLeast(0))
    if (atIndex < 0 || atIndex >= cursor) return input
    val queryLength = text.substring(atIndex + 1, cursor).takeWhile { !it.isWhitespace() }.length
    val end = atIndex + 1 + queryLength
    val beforeSpace = if (atIndex > 0 && !text[atIndex - 1].isWhitespace()) " " else ""
    val rest = text.substring(end)
    val afterSpace = if (rest.isNotEmpty() && rest.first().isWhitespace()) "" else " "
    val token = "@$name"
    val newText = text.substring(0, atIndex) + beforeSpace + token + afterSpace + rest
    val newCursor = atIndex + beforeSpace.length + token.length + afterSpace.length
    return TextFieldValue(newText, TextRange(newCursor))
}

/**
 * 退格时保护整段提及：删除点落在某个 `@名字` 上时，一次性删掉「@名字 + 尾随空格」，
 * 不会留下「@张」这种半截 token。
 *
 * [names] 只包含本次输入里通过候选插入的名字；手打的 @ 文本仍按普通字符删除。
 */
internal fun applyMentionAwareEdit(
    old: TextFieldValue,
    new: TextFieldValue,
    names: Set<String>,
): TextFieldValue {
    if (names.isEmpty()) return new
    if (new.text.length >= old.text.length) return new
    val oldText = old.text
    val newText = new.text
    val prefix = oldText.commonPrefixWith(newText).length
    val suffix = oldText.commonSuffixWith(newText).length.coerceAtMost(oldText.length - prefix)
    val delStart = prefix
    val delEnd = oldText.length - suffix
    if (delStart >= delEnd) return new
    for (name in names) {
        val token = "@$name"
        var index = oldText.indexOf(token)
        while (index >= 0) {
            val tokenEnd = index + token.length
            // 提及连同后面我们补的那个空格算作一段：删空格也等于删整段提及。
            var end = tokenEnd
            if (end < oldText.length && oldText[end] == ' ') end++
            if (delStart < end && delEnd > index) {
                val result = oldText.removeRange(index, end)
                return TextFieldValue(result, TextRange(index.coerceAtMost(result.length)))
            }
            index = oldText.indexOf(token, index + 1)
        }
    }
    return new
}

/**
 * 发送前把输入框里的 `@名字` 编码成协议里的 `@[uid:N]`。
 *
 * 名字按长度倒序替换，避免「小明」把「小明明」拆坏；只匹配独立出现的 `@`，
 * 不会误伤邮箱之类的字符串。
 */
internal fun encodeMentionsForSend(text: String, directory: MentionDirectory): String {
    if (directory.isEmpty() || '@' !in text) return text
    var result = text
    directory.entries
        .sortedByDescending { it.key.length }
        .forEach { (name, uid) ->
            if (name.isBlank()) return@forEach
            val pattern = Regex("(?<![\\w@])@${Regex.escape(name)}")
            result = pattern.replace(result) { "@[uid:$uid]" }
        }
    return result
}

internal fun createTempUri(context: Context, extension: String): Uri {
    val dir = File(context.cacheDir, "camera").apply { mkdirs() }
    val file = File.createTempFile("capture_", ".$extension", dir)
    return FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file,
    )
}

internal fun queryDisplayName(context: Context, uri: Uri): String? = try {
    context.contentResolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME),
        null,
        null,
        null,
    )?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
} catch (e: Exception) {
    null
}
