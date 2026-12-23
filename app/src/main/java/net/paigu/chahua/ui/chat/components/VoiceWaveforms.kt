package net.paigu.chahua.ui.chat.components

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.paigu.chahua.core.AppGraph
import okhttp3.Request
import java.io.File
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.sqrt

/**
 * 语音波形峰值。
 *
 * 优先真实解码：下载音频到缓存 → MediaExtractor/MediaCodec 解出 PCM →
 * 按窗口求 RMS → 重采样成固定根数。解码失败（编码不支持、文件损坏）时退回
 * 由 URL 哈希得到的稳定占位波形，保证气泡不会出现「没有波形」的空洞。
 */
object VoiceWaveforms {

    const val DEFAULT_BARS = 40

    private const val DECODE_WINDOW_SAMPLES = 1024

    private val cache = ConcurrentHashMap<String, List<Float>>()
    private val failed = java.util.Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    /** 已算好的波形（界面首帧直接画，避免闪动）。 */
    fun cached(url: String?): List<Float>? = url?.let { cache[it] }

    /** 取（必要时计算）波形；调用方应放在协程里，解码在 IO 线程。 */
    suspend fun peaks(context: Context, url: String, bars: Int = DEFAULT_BARS): List<Float> {
        if (url.isBlank()) return placeholder(bars)
        cache[url]?.let { return it }
        if (url in failed) return placeholderFor(url, bars)
        return withContext(Dispatchers.IO) {
            val computed = runCatching { decode(context, url, bars) }.getOrDefault(emptyList())
            if (computed.size == bars) {
                cache[url] = computed
                computed
            } else {
                failed += url
                placeholderFor(url, bars).also { cache[url] = it }
            }
        }
    }

    private fun decode(context: Context, url: String, bars: Int): List<Float> {
        val file = ensureLocalFile(context, url) ?: return emptyList()
        return decodePeaks(file, bars)
    }

    /** 本地文件直接用；网络地址先按鉴权头下载到缓存目录。 */
    private fun ensureLocalFile(context: Context, url: String): File? {
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            val local = File(url.removePrefix("file://"))
            return local.takeIf { it.exists() }
        }
        val dir = File(context.cacheDir, "voice-peaks").apply { mkdirs() }
        val file = File(dir, sha1(url) + ".audio")
        if (file.exists() && file.length() > 0) return file
        val request = runCatching {
            Request.Builder()
                .url(url)
                .apply {
                    AppGraph.session.authHeadersFor(url).forEach { (name, value) ->
                        header(name, value)
                    }
                }
                .build()
        }.getOrNull() ?: return null
        val response = AppGraph.apiClient.okHttpClient.newCall(request).execute()
        response.use { r ->
            if (!r.isSuccessful) return null
            val body = r.body ?: return null
            file.outputStream().use { out -> body.byteStream().copyTo(out) }
        }
        return file.takeIf { it.length() > 0 }
    }

    private fun decodePeaks(file: File, bars: Int): List<Float> {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            var trackIndex = -1
            var format: MediaFormat? = null
            for (index in 0 until extractor.trackCount) {
                val candidate = extractor.getTrackFormat(index)
                val mime = candidate.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    trackIndex = index
                    format = candidate
                    break
                }
            }
            if (trackIndex < 0 || format == null) return emptyList()
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return emptyList()
            extractor.selectTrack(trackIndex)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val windows = ArrayList<Float>(256)
            var sum = 0.0
            var count = 0
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            val deadline = System.currentTimeMillis() + 20_000

            while (!outputDone && System.currentTimeMillis() < deadline) {
                if (!inputDone) {
                    val inputIndex = codec.dequeueInputBuffer(5_000)
                    if (inputIndex >= 0) {
                        val buffer = codec.getInputBuffer(inputIndex) ?: continue
                        buffer.clear()
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(
                                inputIndex,
                                0,
                                0,
                                0L,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outputIndex = codec.dequeueOutputBuffer(info, 5_000)
                if (outputIndex >= 0) {
                    val buffer = codec.getOutputBuffer(outputIndex)
                    if (buffer != null && info.size > 0) {
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        val samples = buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
                        while (samples.hasRemaining()) {
                            val sample = samples.get().toInt()
                            sum += (sample * sample).toDouble()
                            count++
                            if (count >= DECODE_WINDOW_SAMPLES) {
                                windows += sqrt(sum / count).toFloat()
                                sum = 0.0
                                count = 0
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outputIndex, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                } else if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    // 采样率 / 声道变化不影响 RMS 聚合，继续消费即可。
                }
            }
            if (count > 0) windows += sqrt(sum / count).toFloat()
            return resample(windows, bars)
        } catch (_: Exception) {
            return emptyList()
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    /** 把任意数量的窗口 RMS 重采样成 [bars] 根，并归一化到 0.12..1.0。 */
    internal fun resample(windows: List<Float>, bars: Int): List<Float> {
        if (windows.isEmpty() || bars <= 0) return emptyList()
        val result = ArrayList<Float>(bars)
        for (bar in 0 until bars) {
            val start = (bar.toLong() * windows.size / bars).toInt()
            val end = max(start + 1, ((bar + 1).toLong() * windows.size / bars).toInt())
            var peak = 0f
            for (i in start until minOf(end, windows.size)) peak = max(peak, windows[i])
            result += peak
        }
        val maxValue = result.maxOrNull() ?: 0f
        if (maxValue <= 0f) return List(bars) { 0.12f }
        return result.map { (it / maxValue).coerceIn(0.12f, 1f) }
    }

    private fun placeholder(bars: Int): List<Float> = List(bars) { 0.12f }

    /** 解码不可用时的稳定占位波形（由 URL 派生，刷新不会变形）。 */
    private fun placeholderFor(url: String, bars: Int): List<Float> {
        var seed = url.hashCode().toLong()
        return List(bars) {
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val normalized = ((seed ushr 33) % 1000L).toFloat() / 1000f
            0.2f + normalized * 0.7f
        }
    }

    private fun sha1(value: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(value.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }
}
