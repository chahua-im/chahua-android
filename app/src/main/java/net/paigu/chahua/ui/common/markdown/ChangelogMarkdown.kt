package net.paigu.chahua.ui.common.markdown

/**
 * 更新日志（GitHub Release notes）的块级解析。
 *
 * 只覆盖 release notes 里实际会出现的 Markdown 子集：标题、段落、列表、引用、
 * 围栏代码块、分割线与图片。行内样式（粗体/斜体/行内代码/链接/删除线）交给
 * [ChatMarkdown] 的既有实现，避免再写一套。
 *
 * 与聊天正文的区别：
 * - `![]()` 图片会被解析成独立块（聊天里按字面量展示）；
 * - HTML 注释整行丢弃；
 * - 连续普通行合并成同一段（GitHub 生成的分行不是硬换行）。
 */
internal sealed interface ChangelogBlock {
    data class Heading(val level: Int, val text: String) : ChangelogBlock
    data class Paragraph(val text: String) : ChangelogBlock
    /** [marker] 为 `•` 或有序列表的序号（如 `1.`）。 */
    data class Bullet(val marker: String, val text: String) : ChangelogBlock
    data class Quote(val text: String) : ChangelogBlock
    data class Code(val language: String?, val text: String) : ChangelogBlock
    data class Image(val alt: String, val url: String) : ChangelogBlock
    data object Divider : ChangelogBlock
}

private val IMAGE_REGEX = Regex("""!\[([^\]]*)]\(([^)\s]+)(?:\s+"[^"]*")?\)""")
private val HEADING_REGEX = Regex("""^(#{1,6})\s+(.*)$""")
private val BULLET_REGEX = Regex("""^\s*([-*+]|\d+\.)\s+(.*)$""")
private val DIVIDER_REGEX = Regex("""^\s*([-*_])\1{2,}\s*$""")

internal fun parseChangelogMarkdown(markdown: String): List<ChangelogBlock> {
    val blocks = mutableListOf<ChangelogBlock>()
    val paragraph = StringBuilder()
    var language: String? = null
    var code = StringBuilder()
    var inCode = false

    fun flushParagraph() {
        val text = paragraph.toString().trim()
        paragraph.setLength(0)
        if (text.isNotEmpty()) blocks += ChangelogBlock.Paragraph(text)
    }

    fun flushCode() {
        blocks += ChangelogBlock.Code(language, code.toString().trimEnd('\n'))
        code = StringBuilder()
        language = null
    }

    for (rawLine in markdown.lineSequence()) {
        val line = rawLine.trimEnd()
        if (inCode) {
            if (line.trimStart().startsWith("```")) {
                inCode = false
                flushCode()
            } else {
                code.append(line).append('\n')
            }
            continue
        }
        val trimmed = line.trimStart()
        when {
            trimmed.startsWith("```") -> {
                flushParagraph()
                inCode = true
                language = trimmed.removePrefix("```").trim().takeIf { it.isNotEmpty() }
            }

            line.isBlank() -> flushParagraph()

            line.trimStart().startsWith("<!--") -> Unit

            HEADING_REGEX.matches(line) -> {
                flushParagraph()
                val match = HEADING_REGEX.find(line)!!
                val level = match.groupValues[1].length
                val text = match.groupValues[2].trim().trimEnd('#').trim()
                if (text.isNotEmpty()) blocks += ChangelogBlock.Heading(level, text)
            }

            DIVIDER_REGEX.matches(line) -> {
                flushParagraph()
                blocks += ChangelogBlock.Divider
            }

            line.trimStart().startsWith(">") -> {
                flushParagraph()
                blocks += ChangelogBlock.Quote(line.trimStart().removePrefix(">").trim())
            }

            BULLET_REGEX.matches(line) -> {
                flushParagraph()
                val match = BULLET_REGEX.find(line)!!
                val rawMarker = match.groupValues[1]
                val marker = if (rawMarker.first().isDigit()) rawMarker else "•"
                blocks += ChangelogBlock.Bullet(marker, match.groupValues[2].trim())
            }

            IMAGE_REGEX.containsMatchIn(line) -> {
                flushParagraph()
                val matches = IMAGE_REGEX.findAll(line).toList()
                val before = line.substring(0, matches.first().range.first).trim()
                if (before.isNotEmpty()) blocks += ChangelogBlock.Paragraph(before)
                matches.forEach { match ->
                    blocks += ChangelogBlock.Image(
                        alt = match.groupValues[1],
                        url = match.groupValues[2],
                    )
                }
                val after = line.substring(matches.last().range.last + 1).trim()
                if (after.isNotEmpty()) blocks += ChangelogBlock.Paragraph(after)
            }

            else -> {
                if (paragraph.isNotEmpty()) paragraph.append(' ')
                paragraph.append(line.trim())
            }
        }
    }
    if (inCode) flushCode()
    flushParagraph()
    return blocks
}
