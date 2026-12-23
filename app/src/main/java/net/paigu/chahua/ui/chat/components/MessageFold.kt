package net.paigu.chahua.ui.chat.components

import net.paigu.chahua.ui.common.markdown.ChatMarkdownCodeBlock
import net.paigu.chahua.ui.common.markdown.ChatMarkdownText

/**
 * 长消息折叠策略（chahua-android#99，与 chahua#683 / chahua-apple#67 共用同一套规则）。
 *
 * 折叠判定按**渲染后的行数**，不按字符数：正文先经 Markdown 渲染，再按当前气泡宽度与字号
 * 实测行数，超过 [ROWS] 行才折叠。于是「短文本 + 一堆换行」「大代码块」也会折叠，
 * 而刚好排得下的长文本不会被折叠。字号缩放（[net.paigu.chahua.data.FontSizeOption]）
 * 改变的是 baseStyle 字号，实测行数自然跟着变。
 *
 * 这里只放纯逻辑（分段 + 行预算），方便单元测试；测量与渲染在 [MessageBody] 里。
 */
internal object MessageFold {
    /** 折叠阈值：渲染超过该行数就只展示前 N 行，并给出「展开」。 */
    const val ROWS = 30

    /** 代码块卡片的标题栏 + 上下边距大约占一行，计入行预算。 */
    const val CODE_CHROME_ROWS = 1
}

/** 正文被围栏代码块切成若干段：纯文本段与代码块卡片交替出现。 */
internal sealed interface BodyPart {
    /** 纯文本段，`[start, end)` 是整条消息正文里的字符区间。 */
    data class Prose(val start: Int, val end: Int) : BodyPart

    /** 围栏代码块卡片。 */
    data class Code(val block: ChatMarkdownCodeBlock) : BodyPart
}

/** 按代码块区间把正文拆成有序渲染段（顺序与 [MessageBody] 的绘制顺序一致）。 */
internal fun bodyParts(body: ChatMarkdownText): List<BodyPart> =
    bodyParts(textLength = body.text.length, codeBlocks = body.codeBlocks)

/**
 * 同上，但不触碰 [ChatMarkdownText]（它带 Compose 的 `AnnotatedString`），
 * 便于在纯 JVM 单元测试里直接验证分段规则。
 */
internal fun bodyParts(textLength: Int, codeBlocks: List<ChatMarkdownCodeBlock>): List<BodyPart> {
    if (textLength <= 0) return emptyList()
    val parts = mutableListOf<BodyPart>()
    var cursor = 0
    codeBlocks.forEach { block ->
        val start = block.start.coerceIn(0, textLength)
        val end = block.end.coerceIn(start, textLength)
        if (start > cursor) parts += BodyPart.Prose(cursor, start)
        if (end > start) {
            parts += BodyPart.Code(block)
            cursor = end
        }
    }
    if (cursor < textLength) parts += BodyPart.Prose(cursor, textLength)
    return parts
}

/**
 * 一个代码块占用的渲染行数：卡片内部不换行（`horizontalScroll`），
 * 所以正文行数按换行符数算，再加上标题栏那一行。
 */
internal fun codeBlockRows(block: ChatMarkdownCodeBlock): Int =
    block.content.count { it == '\n' } + 1 + MessageFold.CODE_CHROME_ROWS

/**
 * 折叠预算：给每个渲染段分配可见行数（0 表示整段隐藏），[folded] 表示有内容被藏起来。
 *
 * 预算按渲染顺序从前向后花；行数正好用满 [cap] 时不折叠，一旦有段只能露出一部分
 * （或露不出来）就折叠，后面的段全部隐藏。
 */
internal data class FoldBudget(
    val visibleRows: List<Int>,
    val folded: Boolean,
)

/**
 * 按 [cap] 行预算切分 [rows]（每段的渲染行数）。
 *
 * @param rows 每段实测渲染行数，顺序与 [BodyPart] 一致。
 * @param cap 折叠阈值，默认取三端一致的 [MessageFold.ROWS]。
 */
internal fun foldBudget(rows: List<Int>, cap: Int = MessageFold.ROWS): FoldBudget {
    require(cap > 0) { "fold cap must be positive: $cap" }
    var remaining = cap
    var folded = false
    val visible = rows.map { rowCount ->
        val rowsInPart = rowCount.coerceAtLeast(0)
        when {
            folded -> 0
            rowsInPart <= remaining -> {
                remaining -= rowsInPart
                rowsInPart
            }
            else -> {
                folded = true
                val take = remaining
                remaining = 0
                take
            }
        }
    }
    return FoldBudget(visibleRows = visible, folded = folded)
}
