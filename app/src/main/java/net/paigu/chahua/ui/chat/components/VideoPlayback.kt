package net.paigu.chahua.ui.chat.components

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.paigu.chahua.data.VideoCache

/**
 * 视频播放的进程级单例：聊天内嵌和全屏查看器共享同一个 ExoPlayer。
 *
 * 这样从气泡点进全屏时不需要重新 prepare、不会从头开始；同一时刻也只会有一个
 * 活动视频。播放完全走 [VideoCache.mediaSourceFactory]，已缓存部分读本地、
 * 缺失部分边播边写，不再要求整段缓存完才能播放。
 */
object VideoPlayback {

    data class State(
        val url: String? = null,
        val playing: Boolean = false,
        val buffering: Boolean = false,
        val muted: Boolean = true,
        val positionMs: Long = 0L,
        val durationMs: Long = 0L,
        val bufferedMs: Long = 0L,
        val ended: Boolean = false,
        val error: String? = null,
        val speed: Float = 1f,
        val userPaused: Boolean = false,
    )

    private const val TICK_MS = 200L

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: ExoPlayer? = null
    private var ticker: Job? = null
    private var appContext: Context? = null
    private var viewerUrl: String? = null
    private val savedPositions = HashMap<String, Long>()

    /** 让界面设置 PlayerView.player；首次调用会创建全局唯一的 ExoPlayer。 */
    fun getPlayer(context: Context): ExoPlayer = ensurePlayer(context)

    /** 当前主视频（聊天页可见区域中心最近的那个）变化时调用。 */
    fun setInlineVisible(context: Context, url: String?) {
        if (viewerUrl != null) return
        if (url == null) {
            pause()
            return
        }
        val current = _state.value
        if (current.url == url) {
            val p = ensurePlayer(context)
            if (current.ended) {
                p.seekTo(0L)
                _state.update { it.copy(ended = false, positionMs = 0L) }
            }
            if (!current.userPaused) {
                p.volume = 0f
                p.playWhenReady = true
                if (p.playbackState == Player.STATE_IDLE) p.prepare()
                p.play()
                _state.update { it.copy(muted = true, error = null) }
            }
            return
        }
        val start = savedPositions[url] ?: 0L
        prepare(context, url, startPositionMs = start, muted = true, playWhenReady = true)
        _state.update { it.copy(userPaused = false, error = null) }
    }

    /** 全屏查看器开始展示该视频：复用内嵌进度并开启声音。 */
    fun openViewer(context: Context, url: String) {
        viewerUrl = url
        val current = _state.value
        if (current.url == url) {
            val p = ensurePlayer(context)
            if (current.ended) {
                p.seekTo(0L)
                _state.update { it.copy(ended = false, positionMs = 0L) }
            }
            p.volume = 1f
            p.playWhenReady = true
            if (p.playbackState == Player.STATE_IDLE) p.prepare()
            p.play()
            _state.update { it.copy(muted = false, userPaused = false, error = null) }
        } else {
            val start = savedPositions[url] ?: 0L
            prepare(context, url, startPositionMs = start, muted = false, playWhenReady = true)
            _state.update { it.copy(userPaused = false, error = null) }
        }
    }

    /** 全屏查看器销毁 / 滑到另一条视频时调用；不会影响已被新查看器接管的视频。 */
    fun closeViewer(url: String) {
        if (viewerUrl != url) return
        viewerUrl = null
        val current = _state.value
        if (current.url == url) {
            savedPositions[url] = current.positionMs
            player?.pause()
            _state.update { it.copy(playing = false, muted = true) }
        }
    }

    fun togglePlayPause() {
        val p = player ?: return
        val current = _state.value
        if (p.isPlaying) {
            p.pause()
            _state.update { it.copy(playing = false, userPaused = true) }
        } else {
            if (current.ended || p.playbackState == Player.STATE_ENDED) {
                p.seekTo(0L)
                _state.update { it.copy(ended = false, positionMs = 0L) }
            }
            p.playWhenReady = true
            if (p.playbackState == Player.STATE_IDLE) p.prepare()
            p.play()
            _state.update { it.copy(userPaused = false, error = null) }
        }
    }

    fun seekTo(positionMs: Long) {
        val p = player ?: return
        val clamped = positionMs.coerceAtLeast(0L)
        p.seekTo(clamped)
        _state.update { it.copy(positionMs = clamped, ended = false) }
    }

    fun seekBy(deltaMs: Long) {
        val p = player ?: return
        val duration = p.duration.takeIf { it > 0L } ?: _state.value.durationMs
        val target = (p.currentPosition + deltaMs).coerceAtLeast(0L)
        val clamped = if (duration > 0L) target.coerceAtMost(duration) else target
        seekTo(clamped)
    }

    fun setSpeed(speed: Float) {
        val safe = speed.coerceIn(0.25f, 4f)
        player?.setPlaybackSpeed(safe)
        _state.update { it.copy(speed = safe) }
    }

    /** 后台 / 离开页面：暂停但保留当前 url 和进度，回来可继续。 */
    fun pause() {
        player?.pause()
        _state.update { it.copy(playing = false) }
    }

    /** 缓存被清空或上限改动前调用：旧 MediaSource 持有旧 cache，直接释放并重置。 */
    fun onCacheInvalidated() {
        ticker?.cancel()
        ticker = null
        player?.release()
        player = null
        viewerUrl = null
        savedPositions.clear()
        _state.value = State()
    }

    fun retry() {
        val context = appContext ?: return
        val current = _state.value
        val url = current.url ?: return
        prepare(context, url, current.positionMs, current.muted, playWhenReady = true)
        _state.update { it.copy(error = null, userPaused = false) }
    }

    private fun prepare(
        context: Context,
        url: String,
        startPositionMs: Long,
        muted: Boolean,
        playWhenReady: Boolean,
    ) {
        val previous = _state.value
        previous.url?.takeIf { it != url }?.let { old ->
            savedPositions[old] = previous.positionMs
        }
        val p = ensurePlayer(context)
        p.stop()
        val factory = VideoCache.mediaSourceFactory(url)
        val mediaSource = factory.createMediaSource(MediaItem.fromUri(url))
        p.setMediaSource(mediaSource, startPositionMs.coerceAtLeast(0L))
        p.volume = if (muted) 0f else 1f
        p.setPlaybackSpeed(previous.speed)
        p.playWhenReady = playWhenReady
        p.prepare()
        _state.value = State(
            url = url,
            playing = false,
            buffering = true,
            muted = muted,
            positionMs = startPositionMs.coerceAtLeast(0L),
            speed = previous.speed,
        )
    }

    private fun ensurePlayer(context: Context): ExoPlayer {
        appContext = context.applicationContext
        player?.let { return it }
        val p = ExoPlayer.Builder(context.applicationContext).build()
        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.update { it.copy(playing = isPlaying) }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> _state.update { it.copy(buffering = true) }
                    Player.STATE_READY -> _state.update {
                        it.copy(
                            buffering = false,
                            durationMs = p.duration.takeIf { d -> d > 0L } ?: it.durationMs,
                        )
                    }
                    Player.STATE_ENDED -> _state.update {
                        it.copy(
                            playing = false,
                            buffering = false,
                            ended = true,
                            positionMs = it.durationMs.takeIf { d -> d > 0L } ?: it.positionMs,
                        )
                    }
                    Player.STATE_IDLE -> _state.update { it.copy(buffering = false) }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                _state.update {
                    it.copy(
                        playing = false,
                        buffering = false,
                        error = error.message ?: "video playback error",
                    )
                }
            }
        })
        player = p
        startTicker()
        return p
    }

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                val p = player ?: break
                val current = _state.value
                val buffered = p.bufferedPosition.coerceAtLeast(0L)
                val duration = p.duration.takeIf { it > 0L } ?: current.durationMs
                val next = current.copy(
                    playing = p.isPlaying,
                    buffering = p.playbackState == Player.STATE_BUFFERING,
                    positionMs = p.currentPosition.coerceAtLeast(0L),
                    durationMs = duration,
                    bufferedMs = if (duration > 0L) buffered.coerceAtMost(duration) else buffered,
                    ended = p.playbackState == Player.STATE_ENDED,
                )
                if (next != current) _state.value = next
                delay(TICK_MS)
            }
            ticker = null
        }
    }
}
