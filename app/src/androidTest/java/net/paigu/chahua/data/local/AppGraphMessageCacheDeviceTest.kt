package net.paigu.chahua.data.local

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.data.models.UserDto
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppGraphMessageCacheDeviceTest {

    @Test
    fun storeChangesAreWrittenThroughToSqliteWithoutChatViewModel() = runBlocking {
        // 用 targetContext 保证 Instrumentation 已创建 Application，AppGraph 已完成 init。
        InstrumentationRegistry.getInstrumentation().targetContext
        val account = AppGraph.messageCacheAccount()
        val chatId = "writer-test-${System.currentTimeMillis()}"
        val message = MessageDto(
            id = "900001",
            chatId = chatId,
            message = "first",
            sender = UserDto(uid = 1, name = "alice"),
            createdAt = "2026-01-01T00:00:01Z",
        )
        try {
            AppGraph.store.setMessages(chatId, null, listOf(message))
            val saved = waitForMessages(account, chatId) { it.isNotEmpty() }
            assertEquals("first", saved.single().message)

            AppGraph.store.appendMessages(
                chatId,
                null,
                listOf(message.copy(message = "edited", isEdited = true)),
            )
            val updated = waitForMessages(account, chatId) { list ->
                list.any { it.id == "900001" && it.message == "edited" }
            }
            assertEquals(1, updated.size)
            assertEquals("edited", updated.single().message)
        } finally {
            AppGraph.store.clear()
            AppGraph.localCache.deleteMessages(account, chatId, null)
        }
    }

    private suspend fun waitForMessages(
        account: String,
        chatId: String,
        condition: (List<MessageDto>) -> Boolean,
    ): List<MessageDto> {
        repeat(60) {
            val loaded = AppGraph.localCache.loadRecentMessages(account, chatId, null, 50)
            if (condition(loaded)) return loaded
            delay(100)
        }
        throw AssertionError("message cache was not written through within 6 seconds")
    }
}
