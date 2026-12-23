package net.paigu.chahua.data

import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkLogTest {

    @Test
    fun `sensitive query values are redacted`() {
        assertEquals(
            "https://api.example.com/chats?limit=20&token=***",
            redactUrl("https://api.example.com/chats?limit=20&token=abc123"),
        )
        assertEquals(
            "https://api.example.com/ws?Ticket=***&code=***",
            redactUrl("https://api.example.com/ws?Ticket=xyz&code=999"),
        )
    }

    @Test
    fun `urls without query or without sensitive keys stay unchanged`() {
        assertEquals(
            "https://api.example.com/chats/1/messages",
            redactUrl("https://api.example.com/chats/1/messages"),
        )
        assertEquals(
            "https://api.example.com/chats?limit=20",
            redactUrl("https://api.example.com/chats?limit=20"),
        )
    }

    @Test
    fun `query parts without equals survive`() {
        assertEquals(
            "https://api.example.com/x?flag&token=***",
            redactUrl("https://api.example.com/x?flag&token=secret"),
        )
    }

    @Test
    fun `log export keeps level tag and message`() {
        val entry = LogEntry(
            timeMillis = 0,
            level = LogLevelOption.WARN,
            tag = "ChatEngine",
            message = "ping failed",
        )
        assertEquals(true, formatLogEntry(entry).contains("W/ChatEngine ping failed"))
        assertEquals(formatLogEntry(entry), buildAppLogExport(listOf(entry)))
    }

    @Test
    fun `network export includes status latency and error`() {
        val entry = NetworkLogEntry(
            timeMillis = 0,
            method = "GET",
            url = "https://api.example.com/chats",
            status = 500,
            durationMs = 42,
            requestBytes = 0,
            responseBytes = 10,
            error = "HTTP 500 Internal Server Error",
        )
        val text = formatNetworkEntry(entry)
        assertEquals(true, text.contains("GET https://api.example.com/chats → 500 (42ms"))
        assertEquals(true, text.contains("HTTP 500"))
    }

    /**
     * 并发请求常在同一毫秒完成：时间戳会重复，序号必须唯一，
     * 否则日志列表（LazyColumn）会因重复 key 抛 IllegalArgumentException 闪退。
     */
    @Test
    fun `entries recorded in the same millisecond still get distinct sequence numbers`() {
        NetworkLogStore.clear()
        val sameMoment = 1_764_000_000_000L
        repeat(3) {
            NetworkLogStore.record(
                NetworkLogEntry(
                    timeMillis = sameMoment,
                    method = "GET",
                    url = "https://api.example.com/chats",
                    status = 200,
                    durationMs = 1,
                    requestBytes = null,
                    responseBytes = null,
                ),
            )
        }

        val recorded = NetworkLogStore.entries.value
        assertEquals(3, recorded.size)
        assertEquals(1, recorded.map { it.timeMillis }.toSet().size)
        assertEquals(3, recorded.map { it.seq }.toSet().size)
        assertEquals(recorded.map { it.seq }.sorted(), recorded.map { it.seq })
    }
}
