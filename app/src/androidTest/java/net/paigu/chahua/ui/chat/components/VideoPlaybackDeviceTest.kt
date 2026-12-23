package net.paigu.chahua.ui.chat.components

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import net.paigu.chahua.data.VideoCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VideoPlaybackDeviceTest {

    @Test
    fun inlineStreamingThenViewerSharesPlayerAndWritesCache() {
        val testContext = InstrumentationRegistry.getInstrumentation().context
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val bytes = testContext.assets.open("test_video.mp4").use { it.readBytes() }
        val server = VideoServer(bytes)
        server.start()
        val url = "http://127.0.0.1:${server.port}/video.mp4"
        try {
            runBlocking {
                withContext(Dispatchers.Main) {
                    VideoPlayback.setInlineVisible(targetContext, url)
                }
                waitUntil(5_000) { VideoPlayback.state.value.url == url }
                waitUntil(5_000) {
                    val s = VideoPlayback.state.value
                    s.playing || s.ended
                }
                delay(350)
                val inline = VideoPlayback.state.value
                assertEquals(url, inline.url)
                assertTrue("inline should be muted", inline.muted)
                assertTrue(
                    "inline should be playing or finished: $inline",
                    inline.playing || inline.ended,
                )

                withContext(Dispatchers.Main) {
                    VideoPlayback.openViewer(targetContext, url)
                }
                delay(250)
                val viewer = VideoPlayback.state.value
                assertEquals(url, viewer.url)
                assertFalse("viewer should unmute the shared player", viewer.muted)
                assertTrue("viewer should continue the same player", viewer.playing || viewer.ended)
                assertTrue("inline progress should carry into viewer", viewer.positionMs > 0L)

                waitUntil(8_000) { VideoPlayback.state.value.ended }
                assertTrue(
                    "streaming playback should leave a complete video cache",
                    VideoCache.isCached(url, bytes.size.toLong()),
                )

                withContext(Dispatchers.Main) { VideoPlayback.closeViewer(url) }
                assertFalse(VideoPlayback.state.value.playing)

                withContext(Dispatchers.Main) { VideoPlayback.onCacheInvalidated() }
                assertNull(VideoPlayback.state.value.url)
                assertNull(VideoPlayback.state.value.error)
            }
        } finally {
            server.stop()
        }
    }

    private suspend fun waitUntil(timeoutMs: Long, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            delay(50)
        }
        throw AssertionError("condition not met within ${timeoutMs}ms: ${VideoPlayback.state.value}")
    }

    private class VideoServer(private val bytes: ByteArray) {
        private val running = AtomicBoolean(true)
        private val socket = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
        val port: Int = socket.localPort

        fun start() {
            Thread {
                while (running.get()) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: continue
                    Thread { serve(client) }.apply { isDaemon = true }.start()
                }
            }.apply { isDaemon = true }.start()
        }

        fun stop() {
            running.set(false)
            runCatching { socket.close() }
        }

        private fun serve(client: java.net.Socket) {
            client.use { s ->
                val reader = s.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                val requestLine = reader.readLine() ?: return
                val range = mutableListOf<String>()
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    if (line.startsWith("Range:", ignoreCase = true)) range += line.substringAfter(':').trim()
                }
                var start = 0
                var end = bytes.size - 1
                var partial = false
                if (requestLine.isNotEmpty() && range.isNotEmpty()) {
                    val spec = range.first().removePrefix("bytes=")
                    val parts = spec.split('-')
                    start = parts.getOrNull(0)?.toIntOrNull() ?: 0
                    end = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it in start..end } ?: end
                    partial = true
                }
                val length = end - start + 1
                val header = buildString {
                    append(if (partial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
                    append("Content-Type: video/mp4\r\n")
                    append("Accept-Ranges: bytes\r\n")
                    if (partial) append("Content-Range: bytes $start-$end/${bytes.size}\r\n")
                    append("Content-Length: $length\r\n")
                    append("Connection: close\r\n\r\n")
                }
                val out = s.getOutputStream()
                out.write(header.toByteArray(Charsets.ISO_8859_1))
                out.flush()
                var offset = start
                while (offset <= end) {
                    val count = minOf(2048, end - offset + 1)
                    out.write(bytes, offset, count)
                    out.flush()
                    offset += count
                    Thread.sleep(3)
                }
            }
        }
    }
}
