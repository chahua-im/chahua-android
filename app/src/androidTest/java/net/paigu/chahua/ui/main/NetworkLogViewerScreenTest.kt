package net.paigu.chahua.ui.main

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.paigu.chahua.data.NetworkLogEntry
import net.paigu.chahua.data.NetworkLogStore
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 网络日志列表的回归测试。
 *
 * 并发请求常在同一毫秒完成；此前列表用 `timeMillis` 作 LazyColumn 的 key，
 * 重复 key 会让列表在测量阶段抛 IllegalArgumentException（滚动即闪退）。
 */
@RunWith(AndroidJUnit4::class)
class NetworkLogViewerScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun recordRequestsInTheSameMillisecond() {
        NetworkLogStore.clear()
        repeat(3) { index ->
            NetworkLogStore.record(
                NetworkLogEntry(
                    timeMillis = 1_764_000_000_000L,
                    method = "GET",
                    url = "https://api.example.com/chats/$index",
                    status = 200,
                    durationMs = index.toLong(),
                    requestBytes = null,
                    responseBytes = null,
                ),
            )
        }
    }

    @Test
    fun listShowsEveryEntryThatSharesOneMillisecond() {
        val viewModel = LogViewerViewModel(ApplicationProvider.getApplicationContext())
        composeRule.setContent {
            NetworkLogViewerScreen(viewModel = viewModel, onBack = {})
        }
        composeRule.waitForIdle()

        val rows = composeRule
            .onAllNodesWithText("GET https://api.example.com/chats/", substring = true)
            .fetchSemanticsNodes()
        assertEquals(3, rows.size)
    }
}
