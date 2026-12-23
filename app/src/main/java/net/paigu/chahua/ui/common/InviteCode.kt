package net.paigu.chahua.ui.common

/**
 * 从邀请消息正文里取出邀请码。
 *
 * 正文可能是裸邀请码（`ABCD1234`），也可能是邀请链接（`https://host/chats/join/ABCD1234`）。
 * 与 Web 端 `inviteCode` 一致：解析失败时返回空串。
 */
fun inviteCode(value: String?): String {
    val input = value?.trim().orEmpty()
    if (input.isEmpty()) return ""
    if (input.none { it == '/' || it == '?' || it == '#' || it == ':' || it.isWhitespace() }) {
        return input
    }
    return runCatching {
        val uri = java.net.URI(input)
        val path = uri.path.orEmpty()
        val match = Regex("^/chats/join/([^/]+)/?$").find(path)
        match?.groupValues?.getOrNull(1).orEmpty()
    }.getOrDefault("")
}
