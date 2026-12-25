package net.paigu.chahua.data

import android.content.Context
import android.media.MediaDataSource
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 单个视频的缓存状态（UI 展示用）。 */
sealed interface VideoCacheState {
    /** 未缓存，也没在缓存中。 */
    data object Idle : VideoCacheState

    /** 正在缓存：[total] 为 0 时表示总大小未知。 */
    data class Downloading(val bytes: Long, val total: Long) : VideoCacheState

    /** 已完整缓存，可直接播放。 */
    data object Cached : VideoCacheState
}

/** 一个视频缓存条目（按 URL 聚合分片），用于按文件清理。 */
data class VideoCacheItem(
    val url: String,
    val bytes: Long,
    val lastUsedAt: Long,
)

/**
 * 视频磁盘缓存：预缓存与播放共用同一个 Media3 [SimpleCache]，
 * 已缓存的部分不会重复下载；超过上限按最近最少使用淘汰。
 *
 * - 播放（聊天内预览、全屏查看器）都通过 [mediaSourceFactory] 走缓存，边播边写；
 * - [preCache] 在后台把整个视频写进缓存，并对外暴露进度；
 * - 缓存键就是视频 URL（同一 URL 复用同一份缓存）。
 */
object VideoCache {

    /** 默认缓存上限：512MB；用户可在设置中调整。 */
    private const val DEFAULT_MAX_CACHE_BYTES = 512L * 1024 * 1024

    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000

    /** 预缓存进度的最小上报间隔。CacheWriter 每读满一个缓冲块（约 64KB）就回调一次，
     * 一条 200MB 的视频会有数千次回调；每次都更新 [states] 会让聊天里所有视频气泡反复重组。
     */
    private const val PROGRESS_EMIT_INTERVAL_MS = 250L

    private const val TAG = "VideoCache"

    @Volatile
    private var cache: SimpleCache? = null

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var maxCacheBytes: Long = DEFAULT_MAX_CACHE_BYTES

    private var userAgent: String = "chahua-android"

    /** 按 URL 取需要附加的请求头（仅需鉴权的同源地址才加，避免把凭证发给第三方 CDN）。 */
    private var headersFor: (String) -> Map<String, String> = { emptyMap() }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()

    private val _states = MutableStateFlow<Map<String, VideoCacheState>>(emptyMap())

    /** 缓存任务状态（正在下载/已下载完成的条目）。 */
    val states: StateFlow<Map<String, VideoCacheState>> = _states.asStateFlow()

    fun init(
        context: Context,
        userAgent: String,
        headersFor: (String) -> Map<String, String>,
        maxCacheBytes: Long = DEFAULT_MAX_CACHE_BYTES,
    ) {
        appContext = context.applicationContext
        this.maxCacheBytes = maxCacheBytes.coerceAtLeast(1L)
        this.userAgent = userAgent
        this.headersFor = headersFor
        open(context)
    }

    private fun open(context: Context) {
        if (cache != null) return
        val dir = File(context.cacheDir, "video_cache")
        cache = SimpleCache(
            dir,
            LeastRecentlyUsedCacheEvictor(maxCacheBytes),
            StandaloneDatabaseProvider(context),
        )
    }

    /** 当前视频缓存占用的字节数。 */
    fun cacheSpace(): Long = runCatching { cache?.cacheSpace ?: 0L }.getOrDefault(0L)

    /**
     * 修改视频缓存上限：保留已缓存的数据，释放旧 [SimpleCache] 后按新上限重新打开。
     * 调小时由新的 LRU 淘汰器在初始化时收缩；正在预缓存的任务会被取消，稍后可重新触发。
     */
    @Synchronized
    fun setMaxCacheBytes(newMaxBytes: Long) {
        val normalized = newMaxBytes.coerceAtLeast(1L)
        if (normalized == maxCacheBytes) return
        maxCacheBytes = normalized
        val context = appContext ?: return
        val closing = cache ?: return
        jobs.keys.forEach { DownloadManager.onVideoCacheCanceled(it) }
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        _states.value = emptyMap()
        cache = null
        runCatching { closing.release() }
        open(context)
    }

    /**
     * 清空视频缓存：先逐个删除资源（同时把索引记录一并删掉），再释放缓存实例。
     *
     * 注意索引 DB 在 `databases/exoplayer_internal.db`（**不在** `cacheDir` 下），
     * 所以只把缓存目录删掉会留下"索引说已缓存、文件却没了"的脏条目 —— 必须走
     * [Cache.removeResource] 才能两边一起清。清完目录后再调用 [reopen]。
     */
    fun clearAll() {
        jobs.keys.forEach { DownloadManager.onVideoCacheCanceled(it) }
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        _states.value = emptyMap()
        val closing = cache
        cache = null
        runCatching {
            closing?.keys?.forEach { key ->
                runCatching { closing.removeResource(key) }
            }
        }
        runCatching { closing?.release() }
    }

    /** [clearAll] 之后重新打开缓存（沿用已记录的 User-Agent 与鉴权头）。 */
    fun reopen(context: Context) = open(context)

    fun cachedItems(): List<VideoCacheItem> {
        val activeCache = cache ?: return emptyList()
        return runCatching {
            activeCache.keys.mapNotNull { key ->
                val spans = activeCache.getCachedSpans(key)
                    .filter { it.isCached && it.file != null }
                val bytes = spans.sumOf { span ->
                    span.file?.length()?.takeIf { it > 0L } ?: span.length.coerceAtLeast(0L)
                }
                if (bytes <= 0L) {
                    null
                } else {
                    VideoCacheItem(
                        url = key,
                        bytes = bytes,
                        lastUsedAt = spans.maxOfOrNull { it.lastTouchTimestamp } ?: 0L,
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun remove(url: String): Boolean {
        val running = jobs.remove(url)
        if (running != null) {
            running.cancel()
            DownloadManager.onVideoCacheCanceled(url)
        }
        _states.update { it - url }
        val activeCache = cache ?: return false
        return runCatching {
            activeCache.removeResource(url)
            true
        }.getOrDefault(false)
    }

    /** 取消某个视频的后台预缓存；任务清理时会通知下载页。 */
    fun cancelPreCache(url: String) {
        jobs[url]?.cancel()
    }

    /**
     * 某个视频的缓存状态流：只在这条视频自身状态变化时通知，避免所有气泡一起重组。
     * 没有任务记录时要回落到磁盘检查——上次启动前就缓存完的视频不会留下任务记录。
     */
    fun stateFlow(url: String, sizeHint: Long = 0L): Flow<VideoCacheState> =
        _states.map { it[url] }
            .distinctUntilChanged()
            .map { state ->
                state ?: if (isCached(url, sizeHint)) {
                    VideoCacheState.Cached
                } else {
                    VideoCacheState.Idle
                }
            }

    /** 播放把缓存写满后刷新状态，让聊天气泡的角标从"未缓存"变成"已缓存"。 */
    fun refreshState(url: String, sizeHint: Long = 0L) {
        if (url.isBlank() || cache == null) return
        if (isCached(url, sizeHint)) markCached(url)
    }

    /**
     * 是否已完整缓存。[sizeHint] 是视频总大小（未知传 0），只当最后兜底。
     *
     * 判定顺序：
     * 1. 分片必须从 0 开始、彼此连续、没有空洞；
     * 2. 末尾要么是"开放结尾"的分片（下载时长度未知，一直读到 EOF），
     *    要么已覆盖到"内容长度"；
     * 3. 内容长度优先用缓存里记录的 HTTP `Content-Length`（和真实下载字节数一致），
     *    其次才用附件上报的体积 —— 附件体积和实际字节数可能有偏差，
     *    只靠它判断会出现"明明下完了却一直不算已缓存"。
     *
     * 另外**不能**写成 `cache.isCached(url, 0, C.LENGTH_UNSET)`：Media3 的
     * `CachedContent.getCachedBytesLength` 里 `checkArgument(length >= 0)`，
     * 传 -1 会抛 IllegalArgumentException，被 runCatching 吞掉后永远返回 false。
     */
    fun isCached(url: String, sizeHint: Long = 0L): Boolean {
        if (url.isBlank()) return false
        val cache = cache ?: return false
        return runCatching {
            val spans = cache.getCachedSpans(url)
            if (spans.isEmpty()) return@runCatching false
            var covered = 0L
            for (span in spans) {
                // 空洞 = 这段没下；和前面不连续 = 中间断了。
                if (span.isHoleSpan || !span.isCached) return@runCatching false
                if (span.position > covered) return@runCatching false
                if (span.isOpenEnded()) return@runCatching true
                covered = maxOf(covered, span.position + span.length)
            }
            val total = contentLength(url).takeIf { it > 0L } ?: sizeHint
            total > 0L && covered >= total
        }.getOrDefault(false)
    }

    /** 缓存里记录的 HTTP Content-Length（没有则返回 0）。 */
    private fun contentLength(url: String): Long {
        val cache = cache ?: return 0L
        return runCatching {
            ContentMetadata.getContentLength(cache.getContentMetadata(url))
        }.getOrDefault(0L)
    }

    /** 已缓存的字节数（未下载完时用于显示进度）。 */
    fun cachedBytes(url: String): Long {
        val cache = cache ?: return 0L
        return runCatching {
            cache.getCachedBytes(url, 0, C.LENGTH_UNSET.toLong())
        }.getOrDefault(0L)
    }

    /** 当前状态：已缓存 > 正在下载 > 未缓存。 */
    fun stateOf(url: String, sizeHint: Long = 0L): VideoCacheState {
        if (isCached(url, sizeHint)) return VideoCacheState.Cached
        return _states.value[url] ?: VideoCacheState.Idle
    }

    /**
     * 保存视频用：整段已缓存时返回一个能顺序读出缓存字节的流，内容就是原始视频文件；
     * 调用方负责 close（用 `use` 包住即可）。没有完整缓存（没缓存过 / 有空洞 / 缓存被清理）
     * 或无法确定总长度时返回 null，调用方应回退到网络下载。
     *
     * 这里用只读的 [CacheDataSource]：不接上游数据源、也不写回缓存，
     * 所以缓存读不满时宁可抛 [IOException] 让调用方回退，也不会把截断的视频存进相册。
     *
     * @param sizeHint 附件上报的体积（未知传 0），仅在缓存里没有记录 `Content-Length` 时兜底。
     */
    fun openCachedStream(url: String, sizeHint: Long = 0L): InputStream? {
        if (url.isBlank() || cache == null) return null
        if (!isCached(url, sizeHint)) return null
        // 必须知道确切长度：优先用缓存里记录的真实 Content-Length（下载时由 CacheDataSource 落盘），
        // 它和已缓存字节数一致；附件上报的体积可能与实际字节数有偏差，只作兜底。
        val length = contentLength(url).takeIf { it > 0L } ?: sizeHint
        if (length <= 0L) return null
        val source = runCatching {
            CacheDataSource.Factory()
                .setCache(requireNotNull(cache))
                // 只读缓存：缺失的部分没有上游可退，直接抛错交给调用方回退网络。
                .setUpstreamDataSourceFactory(null)
                .setCacheWriteDataSinkFactory(null)
                .createDataSource()
        }.getOrNull() ?: return null
        return runCatching {
            source.open(DataSpec.Builder().setUri(url).setLength(length).build())
            CacheSourceInputStream(source, length)
        }.onFailure {
            runCatching { source.close() }
            AppLog.w(TAG, "打开视频缓存失败: ${it.message}")
        }.getOrNull()
    }

    /**
     * 只读本地缓存的播放数据源：缺少的分片不会回退到网络，也不会写入新分片。
     *
     * 供缓存管理详情页播放使用；缓存不完整时由播放器报错，调用方只提供“完整缓存”入口。
     */
    @androidx.media3.common.util.UnstableApi
    fun localOnlyMediaSourceFactory(url: String): MediaSource.Factory? {
        val activeCache = cache ?: return null
        val sourceFactory = runCatching {
            CacheDataSource.Factory()
                .setCache(activeCache)
                .setUpstreamDataSourceFactory(null)
                .setCacheWriteDataSinkFactory(null)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        }.getOrNull() ?: return null
        return runCatching { DefaultMediaSourceFactory(sourceFactory) }.getOrNull()
    }

    /**
     * 给缓存预览抽帧用的随机读数据源：只看本地分片，不做任何网络请求。
     *
     * 与 [mediaDataSource] 不同，读不到的分片直接返回 -1；用于判断某个视频能否在
     * 清理页里直接预览，而不是把视频重新下载一遍来生成封面。
     */
    @androidx.media3.common.util.UnstableApi
    fun localOnlyMediaDataSource(url: String): MediaDataSource? {
        val activeCache = cache ?: return null
        if (url.isBlank()) return null
        val length = contentLength(url).takeIf { it > 0L }
            ?: runCatching { activeCache.getCachedSpans(url) }.getOrNull()
                ?.maxOfOrNull { span -> span.position + span.length }
                ?.takeIf { it > 0L }
            ?: -1L
        return object : MediaDataSource() {
            private val source: DataSource? by lazy {
                runCatching {
                    CacheDataSource.Factory()
                        .setCache(activeCache)
                        .setUpstreamDataSourceFactory(null)
                        .setCacheWriteDataSinkFactory(null)
                        .createDataSource()
                }.getOrNull()
            }

            override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                if (size <= 0) return 0
                val source = source ?: return -1
                return try {
                    source.open(
                        DataSpec.Builder()
                            .setUri(url)
                            .setPosition(position)
                            .setLength(size.toLong())
                            .build(),
                    )
                    var read = 0
                    while (read < size) {
                        val count = source.read(buffer, offset + read, size - read)
                        if (count == C.RESULT_END_OF_INPUT) break
                        read += count
                    }
                    if (read == 0) -1 else read
                } catch (_: Exception) {
                    -1
                } finally {
                    runCatching { source.close() }
                }
            }

            override fun getSize(): Long = length

            override fun close() = Unit
        }
    }

    /**
     * 后台把整个视频写进缓存。[totalHint] 为附件里的大小（未知传 0），
     * 仅用于展示进度，不影响下载。
     */
    fun preCache(
        url: String,
        totalHint: Long = 0L,
        fileName: String? = null,
        recordHistory: Boolean = true,
    ) {
        if (url.isBlank() || cache == null) return
        if (isCached(url, totalHint)) {
            markCached(url)
            DownloadManager.onVideoCacheCompleted(url)
            return
        }
        if (jobs[url]?.isActive == true) {
            DownloadManager.onVideoCacheStarted(
                url = url,
                totalHint = totalHint,
                fileName = fileName,
                recordHistory = recordHistory,
                startBytes = cachedBytes(url),
            )
            return
        }
        val startBytes = cachedBytes(url)
        _states.update { it + (url to VideoCacheState.Downloading(startBytes, totalHint)) }
        DownloadManager.onVideoCacheStarted(
            url = url,
            totalHint = totalHint,
            fileName = fileName,
            recordHistory = recordHistory,
            startBytes = startBytes,
        )
        jobs[url] = scope.launch {
            val dataSource = cacheDataSource(url)
            // 节流：进度只用于展示，没必要每个缓冲块都推一次。
            var lastEmitAt = 0L
            val progress = CacheWriter.ProgressListener { requestLength, bytesCached, _ ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastEmitAt < PROGRESS_EMIT_INTERVAL_MS) return@ProgressListener
                lastEmitAt = now
                val total = if (requestLength > 0) requestLength else totalHint
                _states.update { it + (url to VideoCacheState.Downloading(bytesCached, total)) }
                DownloadManager.onVideoCacheProgress(url, bytesCached, total)
            }
            // DataSpec 不带长度：writer 会一直读到 EOF，正常返回就代表整段都写进缓存了。
            // 这条"写完了"的信号不依赖附件体积，所以优先采信；万一 writer 抛异常，
            // 再退回 isCached 按分片 + 内容长度判断。
            val result = runCatching {
                CacheWriter(dataSource, DataSpec.Builder().setUri(url).build(), null, progress)
                    .cache()
            }
            runCatching { dataSource.close() }
            val currentJob = coroutineContext[Job]
            if (currentJob != null && jobs[url] === currentJob) jobs.remove(url)
            val completed = result.isSuccess
            if (completed || isCached(url, totalHint)) {
                markCached(url)
                DownloadManager.onVideoCacheCompleted(url)
            } else if (!isActive) {
                _states.update { it - url }
                DownloadManager.onVideoCacheCanceled(url)
            } else {
                // 失败：回到未缓存状态，下次可以重试。
                AppLog.d(TAG, "preCache 未完成 url=$url 已缓存字节=${cachedBytes(url)}")
                _states.update { it - url }
                DownloadManager.onVideoCacheFailed(
                    url,
                    result.exceptionOrNull()?.message ?: "视频缓存失败",
                )
            }
        }
    }

    /** 播放（聊天内预览 / 全屏查看器）用：读缓存、边播边写。 */
    fun mediaSourceFactory(url: String): MediaSource.Factory {
        val upstream = httpFactory(url)
        val cache = cache ?: return DefaultMediaSourceFactory(upstream)
        return DefaultMediaSourceFactory(
            CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(upstream)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR),
        )
    }

    /**
     * 给 [android.media.MediaMetadataRetriever] 用的随机读数据源：
     * 优先读已缓存的部分，缺失的按需下载并写回缓存，不会重复下载整段视频。
     *
     * @param sizeHint 视频总大小（未知传 0）。
     */
    fun mediaDataSource(url: String, sizeHint: Long = 0L): MediaDataSource = object : MediaDataSource() {
        // 复用同一个 DataSource：抽帧时 MediaMetadataRetriever 会做大量随机读，
        // 每次 readAt 都新建 CacheDataSource 既浪费分配，也要反复获取缓存锁。
        // DataSource 的 open/close 仍需成对调用（Media3 要求 open 前必须 close）。
        private val source: DataSource? by lazy { dataSourceFor(url) }

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (size <= 0) return 0
            val source = source ?: return -1
            return try {
                source.open(
                    DataSpec.Builder()
                        .setUri(url)
                        .setPosition(position)
                        .setLength(size.toLong())
                        .build(),
                )
                var read = 0
                while (read < size) {
                    val n = source.read(buffer, offset + read, size - read)
                    if (n == C.RESULT_END_OF_INPUT) break
                    read += n
                }
                if (read == 0) -1 else read
            } catch (e: Exception) {
                -1
            } finally {
                runCatching { source.close() }
            }
        }

        override fun getSize(): Long = if (sizeHint > 0) sizeHint else -1L

        override fun close() = Unit
    }

    private fun dataSourceFor(url: String): DataSource? {
        val cache = cache ?: return httpFactory(url).createDataSource()
        return runCatching { cacheDataSource(url) }.getOrNull()
    }

    private fun cacheDataSource(url: String): CacheDataSource =
        CacheDataSource.Factory()
            .setCache(requireNotNull(cache))
            .setUpstreamDataSourceFactory(httpFactory(url))
            // 缓存分片损坏 / 索引与磁盘不一致时回退到网络，而不是让播放直接失败。
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            .createDataSource()

    private fun httpFactory(url: String): DataSource.Factory {
        val factory = DefaultHttpDataSource.Factory()
            .setUserAgent(userAgent)
            .setConnectTimeoutMs(CONNECT_TIMEOUT_MS)
            .setReadTimeoutMs(READ_TIMEOUT_MS)
        val headers = headersFor(url)
        if (headers.isNotEmpty()) factory.setDefaultRequestProperties(headers)
        return factory
    }

    private fun markCached(url: String) {
        _states.update { it + (url to VideoCacheState.Cached) }
    }
}

/**
 * 把 Media3 [DataSource] 适配成顺序读取的 [InputStream]，
 * 供 [net.paigu.chahua.ui.media.MediaSaver] 把缓存里的视频原样拷进 MediaStore。
 *
 * 读满 [expectedLength] 之前就拿到 EOF（缓存被并发清理、分片还在写入等）时抛 [IOException]：
 * 保存流程会删掉写了一半的半成品并回退到网络下载，绝不把截断的视频存进相册。
 */
internal class CacheSourceInputStream(
    private val source: DataSource,
    private val expectedLength: Long,
) : InputStream() {

    private var bytesRead = 0L
    private var closed = false

    override fun read(): Int {
        val single = ByteArray(1)
        return if (read(single, 0, 1) == -1) -1 else single[0].toInt() and 0xFF
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val count = source.read(buffer, offset, length)
        if (count == C.RESULT_END_OF_INPUT) {
            if (bytesRead < expectedLength) {
                throw IOException("视频缓存不完整：已读 $bytesRead / $expectedLength")
            }
            return -1
        }
        bytesRead += count
        return count
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { source.close() }
    }
}
