package net.paigu.chahua.ui.chat.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.paigu.chahua.R
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.data.models.UserDto
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 长消息折叠的设备侧用例（chahua-android#99）：`MessageFold` 的行预算在单测里钉住了，
 * 这里验证真实布局下「超阈值才出现控件」「展开 / 收起真的切换」。
 *
 * 正文放在可滚动容器里，模拟 `LazyColumn` 里的一条消息：展开后正文会比测试窗口高，
 * 控件要靠滚动才看得到，这正是 App 里的情况。
 */
@RunWith(AndroidJUnit4::class)
class MessageBodyFoldTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun moreLabel() = context.getString(R.string.chat_message_fold_more)
    private fun lessLabel() = context.getString(R.string.chat_message_fold_less)

    private fun message(text: String) = MessageDto(
        id = "message-1",
        message = text,
        sender = UserDto(uid = 1, name = "tester"),
        chatId = "chat-1",
    )

    private fun longBody() = (1..60).joinToString("\n") { "line $it" }

    @Test
    fun longBodyFoldsUntilExpanded() {
        composeRule.setContent {
            var expanded by remember { mutableStateOf(false) }
            Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                MessageBody(
                    message = message(longBody()),
                    baseStyle = TextStyle(fontSize = 10.sp),
                    mine = false,
                    expanded = expanded,
                    onToggleExpanded = { expanded = !expanded },
                )
            }
        }

        composeRule.onNodeWithText(moreLabel()).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(moreLabel()).performClick()
        composeRule.onNodeWithText(lessLabel()).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(lessLabel()).performClick()
        composeRule.onNodeWithText(moreLabel()).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun shortBodyHasNoFoldControl() {
        composeRule.setContent {
            Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                MessageBody(
                    message = message("hello"),
                    baseStyle = TextStyle(fontSize = 10.sp),
                    mine = false,
                    expanded = false,
                    onToggleExpanded = {},
                )
            }
        }

        composeRule.onNodeWithText(moreLabel()).assertDoesNotExist()
        composeRule.onNodeWithText(lessLabel()).assertDoesNotExist()
    }

    @Test
    fun externallyExpandedBodyStartsExpanded() {
        composeRule.setContent {
            Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                MessageBody(
                    message = message(longBody()),
                    baseStyle = TextStyle(fontSize = 10.sp),
                    mine = false,
                    expanded = true,
                    onToggleExpanded = {},
                )
            }
        }

        composeRule.onNodeWithText(lessLabel()).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(moreLabel()).assertDoesNotExist()
    }

    @Test
    fun bodyWithoutToggleCallbackIsNotFolded() {
        composeRule.setContent {
            Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                MessageBody(
                    message = message(longBody()),
                    baseStyle = TextStyle(fontSize = 10.sp),
                    mine = false,
                )
            }
        }

        composeRule.onNodeWithText(moreLabel()).assertDoesNotExist()
        composeRule.onNodeWithText(lessLabel()).assertDoesNotExist()
    }
}
