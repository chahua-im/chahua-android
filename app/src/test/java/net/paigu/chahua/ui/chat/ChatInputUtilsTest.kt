package net.paigu.chahua.ui.chat

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatInputUtilsTest {

    // ---- 发送前编码 ----

    @Test
    fun `发送时把 @名字 编码成 uid token`() {
        val encoded = encodeMentionsForSend("@张三 你好", mapOf("张三" to 42))
        assertEquals("@[uid:42] 你好", encoded)
    }

    @Test
    fun `长名字优先替换，不会被短名字拆坏`() {
        val encoded = encodeMentionsForSend(
            "@小明明 你好",
            mapOf("小明" to 1, "小明明" to 2),
        )
        assertEquals("@[uid:2] 你好", encoded)
    }

    @Test
    fun `邮箱里的 @ 不会被当成提及`() {
        val encoded = encodeMentionsForSend("foo@张三", mapOf("张三" to 7))
        assertEquals("foo@张三", encoded)
    }

    @Test
    fun `没有映射时原样返回`() {
        assertEquals("@张三 你好", encodeMentionsForSend("@张三 你好", emptyMap()))
    }

    // ---- 退格整段删除 ----

    @Test
    fun `删除提及中间一个字符会整段删掉`() {
        val old = TextFieldValue("@张三 你好", TextRange(2))
        val new = TextFieldValue("@张 你好", TextRange(2))
        val result = applyMentionAwareEdit(old, new, setOf("张三"))
        assertEquals("你好", result.text)
    }

    @Test
    fun `删除提及开头字符也会整段删掉`() {
        val old = TextFieldValue("@张三 你好", TextRange(1))
        val new = TextFieldValue("张三 你好", TextRange(1))
        val result = applyMentionAwareEdit(old, new, setOf("张三"))
        assertEquals("你好", result.text)
    }

    @Test
    fun `删除提及尾随空格也会整段删掉`() {
        val old = TextFieldValue("@paigu_ya ", TextRange(10))
        val new = TextFieldValue("@paigu_ya", TextRange(9))
        val result = applyMentionAwareEdit(old, new, setOf("paigu_ya"))
        assertEquals("", result.text)
    }

    @Test
    fun `删除普通文本不受影响`() {
        val old = TextFieldValue("你好世界", TextRange(3))
        val new = TextFieldValue("你好界", TextRange(3))
        val result = applyMentionAwareEdit(old, new, setOf("张三"))
        assertEquals("你好界", result.text)
    }

    @Test
    fun `输入增字不做处理`() {
        val old = TextFieldValue("@张三", TextRange(3))
        val new = TextFieldValue("@张三a", TextRange(4))
        val result = applyMentionAwareEdit(old, new, setOf("张三"))
        assertEquals("@张三a", result.text)
    }

    // ---- 候选替换 ----

    @Test
    fun `候选替换后前后都有空格`() {
        val input = TextFieldValue("@张", TextRange(2))
        val result = replaceMentionToken(input, "张三")
        assertEquals("@张三 ", result.text)
        assertEquals(4, result.selection.start)
    }

    @Test
    fun `候选替换不与后面的文字粘连`() {
        val input = TextFieldValue("@张你好", TextRange(2))
        val result = replaceMentionToken(input, "张三")
        assertEquals("@张三 你好", result.text)
    }

    @Test
    fun `候选替换与前文粘连时自动补空格`() {
        val input = TextFieldValue("你好@张", TextRange(4))
        val result = replaceMentionToken(input, "张三")
        assertEquals("你好 @张三 ", result.text)
    }
}
