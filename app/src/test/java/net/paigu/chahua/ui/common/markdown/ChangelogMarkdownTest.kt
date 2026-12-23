package net.paigu.chahua.ui.common.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangelogMarkdownTest {

    @Test
    fun `headings lists and dividers become blocks`() {
        val blocks = parseChangelogMarkdown(
            """
            ## 新功能

            - 转发支持合并多条
            - 多选批量撤回

            ---
            """.trimIndent(),
        )
        assertEquals(ChangelogBlock.Heading(2, "新功能"), blocks[0])
        assertEquals(ChangelogBlock.Bullet("•", "转发支持合并多条"), blocks[1])
        assertEquals(ChangelogBlock.Bullet("•", "多选批量撤回"), blocks[2])
        assertEquals(ChangelogBlock.Divider, blocks[3])
    }

    @Test
    fun `ordered list keeps its marker`() {
        val blocks = parseChangelogMarkdown("1. 第一步\n2. 第二步")
        assertEquals(listOf(ChangelogBlock.Bullet("1.", "第一步"), ChangelogBlock.Bullet("2.", "第二步")), blocks)
    }

    @Test
    fun `code fence keeps language and content`() {
        val blocks = parseChangelogMarkdown(
            """
            用法：

            ```kotlin
            runCatching { api.me() }
            ```
            """.trimIndent(),
        )
        assertEquals(ChangelogBlock.Paragraph("用法："), blocks[0])
        assertEquals(
            ChangelogBlock.Code("kotlin", "runCatching { api.me() }"),
            blocks[1],
        )
    }

    @Test
    fun `images are extracted from paragraphs`() {
        val blocks = parseChangelogMarkdown(
            "预览： ![截图](https://example.com/a.png) 结束",
        )
        assertEquals(ChangelogBlock.Paragraph("预览："), blocks[0])
        assertEquals(
            ChangelogBlock.Image("截图", "https://example.com/a.png"),
            blocks[1],
        )
        assertEquals(ChangelogBlock.Paragraph("结束"), blocks[2])
    }

    @Test
    fun `consecutive lines join into one paragraph`() {
        val blocks = parseChangelogMarkdown("第一行\n第二行\n\n另起一段")
        assertEquals(
            listOf(
                ChangelogBlock.Paragraph("第一行 第二行"),
                ChangelogBlock.Paragraph("另起一段"),
            ),
            blocks,
        )
    }

    @Test
    fun `quotes and html comments are handled`() {
        val blocks = parseChangelogMarkdown(
            """
            <!-- 这是发布说明的注释，不该显示 -->
            > 提醒：升级前请备份
            """.trimIndent(),
        )
        assertEquals(listOf(ChangelogBlock.Quote("提醒：升级前请备份")), blocks)
    }

    @Test
    fun `plain text stays a single paragraph`() {
        val blocks = parseChangelogMarkdown("修复了一些问题")
        assertEquals(1, blocks.size)
        assertTrue(blocks[0] is ChangelogBlock.Paragraph)
    }
}
