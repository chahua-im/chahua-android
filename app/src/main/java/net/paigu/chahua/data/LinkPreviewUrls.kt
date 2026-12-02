package net.paigu.chahua.data

import net.paigu.chahua.data.models.LinkPreviewInputDto
import net.paigu.chahua.data.models.LinkPreviewInputStatus
import net.paigu.chahua.data.models.MessageMetadataInputDto

/**
 * 草稿里可用于链接预览的 URL 抽取（客户端本地、不联网）。
 *
 * 规则与后端 `link_previews::validate_url` 对齐：只接受规范 `https://域名/…`，
 * 排除 IP、方括号 IPv6、带账号密码、显式端口的地址；长度上限 4096 字节。
 * 因为后端会用同一套规则校验客户端提交的 `linkPreviews`，这里多放一条不合法
 * URL 会让整条消息发送失败，所以宁可少给。
 */
object LinkPreviewUrls {

    /** 单条消息最多预览的链接数（与 PWA 一致）。 */
    const val MAX_PREVIEWS = 3

    private const val MAX_URL_BYTES = 4096

    /** 链接尾部可能跟着的标点，需要剪掉才是服务器识别出的那个 token。 */
    private const val TRAILING = ".,!?;:'\"、。，！？；：”’"

    private val HTTPS_PREFIX = Regex("^(?i)https://")

    /** 按出现顺序返回去重后的候选 URL。 */
    fun extract(text: String?): List<String> {
        if (text.isNullOrBlank()) return emptyList()
        val found = LinkedHashSet<String>()
        var index = text.indexOf("https://", ignoreCase = true)
        while (index >= 0 && found.size < MAX_PREVIEWS) {
            val token = readToken(text, index)
            if (token == null) {
                index = text.indexOf("https://", index + 1, ignoreCase = true)
                continue
            }
            if (isPreviewable(token)) found += token
            val next = index + token.length
            if (next >= text.length) break
            index = text.indexOf("https://", next, ignoreCase = true)
        }
        return found.toList()
    }

    /** 是否可以让服务端为这个地址抓取预览。 */
    fun isPreviewable(raw: String): Boolean {
        if (raw.length > MAX_URL_BYTES) return false
        if (!HTTPS_PREFIX.containsMatchIn(raw)) return false
        if (raw.contains('\\')) return false
        val authorityAndPath = HTTPS_PREFIX.replace(raw, "")
        val authority = authorityAndPath
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
        if (authority.isEmpty()) return false
        if (authority.contains('@') || authority.contains('[') || authority.contains(']')) return false
        if (authority.contains(':')) return false
        val host = authority.lowercase()
        if (host.isEmpty() || !host.contains('.')) return false
        // 纯数字点分地址（含省略写法的 127.1）一律不预览。
        if (host.all { it.isDigit() || it == '.' }) return false
        return true
    }

    /** 从 [start] 开始吃一段 ASCII 可见字符，去掉尾部标点与不配对的右括号。 */
    private fun readToken(text: String, start: Int): String? {
        var end = start
        while (end < text.length) {
            val c = text[end]
            if (c.code <= 0x20 || c.code >= 0x7F || c == '<' || c == '>' || c == '"') break
            end++
        }
        while (end > start && TRAILING.indexOf(text[end - 1]) >= 0) end--
        while (end > start) {
            val last = text[end - 1]
            val open = when (last) {
                ')' -> '('
                ']' -> '['
                '}' -> '{'
                else -> return text.substring(start, end).takeIf { it.length > "https://".length }
            }
            val body = text.substring(start, end)
            if (body.count { it == open } >= body.count { it == last }) {
                return text.substring(start, end).takeIf { it.length > "https://".length }
            }
            end--
        }
        return null
    }

    /**
     * 构造发送时提交的元数据：只提交「已被用户确认开启」或「用户主动关闭」的链接，
     * 其余链接交给服务端按默认策略处理。
     *
     * @param text 最终要发送的正文
     * @param disabled 用户明确关闭预览的 URL 集合
     */
    fun metadataFor(text: String?, disabled: Set<String> = emptySet()): MessageMetadataInputDto? {
        val urls = extract(text)
        if (urls.isEmpty()) return null
        val previews = urls.map { url ->
            if (url in disabled) {
                LinkPreviewInputDto(url = url, status = LinkPreviewInputStatus.DISABLED)
            } else {
                LinkPreviewInputDto(url = url, status = LinkPreviewInputStatus.ENABLED)
            }
        }
        return MessageMetadataInputDto(linkPreviews = previews)
    }
}
