package net.paigu.chahua.ui.main

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 隐私设置页的纯状态规则（对齐 PWA 的 friend-verification 表单）：
 * 脏检查只在模式变化或问题模式下问题文本变化时为真，问题模式必填 1–100 字。
 */
class PrivacySettingsStateTest {

    private fun state(
        appliedMode: String = FriendVerificationMode.DIRECT,
        appliedQuestion: String = "",
        draftMode: String = appliedMode,
        draftQuestion: String = appliedQuestion,
    ) = FriendVerificationUiState(
        applied = FriendVerificationSettings(mode = appliedMode, question = appliedQuestion),
        draft = FriendVerificationSettings(mode = draftMode, question = draftQuestion),
    )

    @Test
    fun `not dirty when draft equals applied`() {
        assertFalse(state().dirty)
    }

    @Test
    fun `dirty when mode changes`() {
        assertTrue(state(draftMode = FriendVerificationMode.NEED_MESSAGE).dirty)
    }

    @Test
    fun `question text only counts while the question mode is drafted`() {
        assertFalse(
            state(
                appliedMode = FriendVerificationMode.DIRECT,
                draftQuestion = "typed but irrelevant",
            ).dirty,
        )
        assertTrue(
            state(
                appliedMode = FriendVerificationMode.QUESTION,
                appliedQuestion = "old",
                draftQuestion = "new",
            ).dirty,
        )
    }

    @Test
    fun `question is invalid when blank`() {
        val blank = state(draftMode = FriendVerificationMode.QUESTION, draftQuestion = "   ")
        assertFalse(blank.questionValid)
    }

    @Test
    fun `question length limit matches the hundred character cap`() {
        val atLimit = state(
            draftMode = FriendVerificationMode.QUESTION,
            draftQuestion = "q".repeat(FriendVerificationMode.QUESTION_MAX_LENGTH),
        )
        assertTrue(atLimit.questionValid)

        val tooLong = state(
            draftMode = FriendVerificationMode.QUESTION,
            draftQuestion = "q".repeat(FriendVerificationMode.QUESTION_MAX_LENGTH + 1),
        )
        assertFalse(tooLong.questionValid)
    }

    @Test
    fun `question text is compared after trimming`() {
        val padded = state(
            appliedMode = FriendVerificationMode.QUESTION,
            appliedQuestion = "answer",
            draftQuestion = "  answer  ",
        )
        assertFalse(padded.dirty)
    }
}
