package net.paigu.chahua.ui.chat.components

import net.paigu.chahua.ui.common.markdown.ChatMarkdownCodeBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 长消息折叠的纯逻辑用例（chahua-android#99）。
 *
 * 这些用例只覆盖「正文分段 + 行预算」，测量宽度/字号的实测部分在 [MessageBody] 里，
 * 靠 Compose 的 `TextMeasurer`，没法在纯 JVM 单测里稳定复现。
 */
class MessageFoldTest {

    private fun codeBlock(start: Int, end: Int, content: String) =
        ChatMarkdownCodeBlock(start = start, end = end, language = "kotlin", content = content)

    /* ---------------- 正文分段 ---------------- */

    @Test
    fun `plain body is a single prose part`() {
        assertEquals(
            listOf<BodyPart>(BodyPart.Prose(0, 5)),
            bodyParts(textLength = 5, codeBlocks = emptyList()),
        )
    }

    @Test
    fun `empty body has no parts`() {
        assertTrue(bodyParts(textLength = 0, codeBlocks = emptyList()).isEmpty())
    }

    @Test
    fun `code block splits the body into prose code prose`() {
        val parts = bodyParts(
            textLength = 20,
            codeBlocks = listOf(codeBlock(start = 5, end = 12, content = "let x")),
        )
        assertEquals(
            listOf(
                BodyPart.Prose(0, 5),
                BodyPart.Code(codeBlock(start = 5, end = 12, content = "let x")),
                BodyPart.Prose(12, 20),
            ),
            parts,
        )
    }

    @Test
    fun `body starting with a code block has no leading prose part`() {
        val parts = bodyParts(
            textLength = 10,
            codeBlocks = listOf(codeBlock(start = 0, end = 4, content = "x")),
        )
        assertEquals(
            listOf(
                BodyPart.Code(codeBlock(start = 0, end = 4, content = "x")),
                BodyPart.Prose(4, 10),
            ),
            parts,
        )
    }

    @Test
    fun `body ending with a code block has no trailing prose part`() {
        val parts = bodyParts(
            textLength = 10,
            codeBlocks = listOf(codeBlock(start = 6, end = 10, content = "x")),
        )
        assertEquals(
            listOf(
                BodyPart.Prose(0, 6),
                BodyPart.Code(codeBlock(start = 6, end = 10, content = "x")),
            ),
            parts,
        )
    }

    @Test
    fun `out of range code block offsets are clamped instead of crashing`() {
        val parts = bodyParts(
            textLength = 6,
            codeBlocks = listOf(codeBlock(start = 4, end = 99, content = "x")),
        )
        assertEquals(
            listOf(
                BodyPart.Prose(0, 4),
                BodyPart.Code(codeBlock(start = 4, end = 99, content = "x")),
            ),
            parts,
        )
    }

    /* ---------------- 代码块行数 ---------------- */

    @Test
    fun `single line code block costs one row plus card chrome`() {
        assertEquals(1 + MessageFold.CODE_CHROME_ROWS, codeBlockRows(codeBlock(0, 1, "x")))
    }

    @Test
    fun `code block rows follow newlines`() {
        assertEquals(4 + MessageFold.CODE_CHROME_ROWS, codeBlockRows(codeBlock(0, 1, "a\nb\nc\nd")))
    }

    /* ---------------- 行预算 ---------------- */

    @Test
    fun `body within the cap is not folded`() {
        val budget = foldBudget(listOf(5, 5), cap = 30)
        assertEquals(listOf(5, 5), budget.visibleRows)
        assertFalse(budget.folded)
    }

    @Test
    fun `body exactly at the cap is not folded`() {
        val budget = foldBudget(listOf(10, 20), cap = 30)
        assertEquals(listOf(10, 20), budget.visibleRows)
        assertFalse(budget.folded)
    }

    @Test
    fun `body one row over the cap is folded and hides the rest`() {
        val budget = foldBudget(listOf(10, 20, 1), cap = 30)
        assertEquals(listOf(10, 20, 0), budget.visibleRows)
        assertTrue(budget.folded)
    }

    @Test
    fun `fold cutting a part keeps the remaining rows of that part`() {
        val budget = foldBudget(listOf(10, 50, 3), cap = 30)
        assertEquals(listOf(10, 20, 0), budget.visibleRows)
        assertTrue(budget.folded)
    }

    @Test
    fun `empty parts list is never folded`() {
        val budget = foldBudget(emptyList(), cap = 30)
        assertTrue(budget.visibleRows.isEmpty())
        assertFalse(budget.folded)
    }

    @Test
    fun `default cap matches the shared cross-client row count`() {
        assertEquals(30, MessageFold.ROWS)
        assertTrue(foldBudget(listOf(MessageFold.ROWS + 1)).folded)
        assertFalse(foldBudget(listOf(MessageFold.ROWS)).folded)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `non positive cap is rejected`() {
        foldBudget(listOf(1), cap = 0)
    }
}
