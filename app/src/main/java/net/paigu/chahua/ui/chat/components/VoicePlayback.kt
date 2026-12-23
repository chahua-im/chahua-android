package net.paigu.chahua.ui.chat.components

import android.content.Context
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.paigu.chahua.core.AppGraph
import net.paigu.chahua.data.VoiceCache

/**
 * 语音播放的进程级单例：同一时刻只有一条语音在播。
 *
 * 语音气泡与吸顶播放条都读同一份 [state]，因此「点另一条语音」会自然抢占上一条。
 * 倍速由设置持久化（1.0 / 1.5 / 2.0），跨会话记忆。
 */
object VoicePlayback {

    data class State(
        val url: String? = null,
        val playing: Boolean = false,
        val positionMs: Long = 0L,
        val durationMs: Long = 0L,
        val speed: Float = 1f,
    )

    private const val TICK_MS = 200L

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: ExoPlayer? = null
    private var ticker: Job? = null

    /** 把持久化的倍速同步到状态里（界面首次组合时调用，避免先显示 1.0x 再跳）。 */
    fun syncSpeedWithSettings() {
        val speed = AppGraph.settings.snapshot().voicePlaybackSpeed
        if (_state.value.speed != speed) {
            _state.value = _state.value.copy(speed = speed)
            player?.setPlaybackSpeed(speed)
        }
    }

    /** 播放 / 暂停指定语音；切换语音时会停掉上一条。 */
    fun toggle(context: Context, url: String) {
        val p = ensurePlayer(context)
        val current = _state.value
        if (current.url == url) {
            if (p.isPlaying) {
                p.pause()
            } else {
                if (p.playbackState == Player.STATE_ENDED) p.seekTo(0)
                p.play()
            }
            return
        }
        p.pause()
        p.clearMediaItems()
        val cached = VoiceCache.localFile(url)
        val mediaUri = cached?.let { Uri.fromFile(it) } ?: Uri.parse(url)
        if (cached != null) VoiceCache.touch(url)
        p.setMediaItem(MediaItem.fromUri(mediaUri))
        p.setPlaybackSpeed(current.speed)
        p.prepare()
        p.play()
        _state.value = State(
            url = url,
            playing = true,
            positionMs = 0L,
            durationMs = 0L,
            speed = current.speed,
        )
        startTicker()
    }

    /** 拖到指定位置（波形点击 / 进度条点击）。 */
    fun seekTo(positionMs: Long) {
        val p = player ?: return
        p.seekTo(positionMs.coerceAtLeast(0L))
        _state.value = _state.value.copy(positionMs = positionMs.coerceAtLeast(0L))
    }

    /** 循环切换倍速：1.0 → 1.5 → 2.0 → 1.0，并写回设置。 */
    fun cycleSpeed() {
        val next = when (_state.value.speed) {
            2f -> 1f
            1.5f -> 2f
            else -> 1.5f
        }
        _state.value = _state.value.copy(speed = next)
        player?.setPlaybackSpeed(next)
        AppGraph.scope.launch {
            runCatching { AppGraph.settings.setVoicePlaybackSpeed(next) }
        }
    }

    /** 停止并清空当前语音（播放条上的关闭按钮）。 */
    fun stop() {
        ticker?.cancel()
        ticker = null
        player?.pause()
        player?.clearMediaItems()
        val speed = _state.value.speed
        _state.value = State(speed = speed)
    }

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                val p = player
                if (p == null) break
                val duration = p.duration.takeIf { it > 0 } ?: 0L
                _state.value = _state.value.copy(
                    playing = p.isPlaying,
                    positionMs = p.currentPosition.coerceAtLeast(0L),
                    durationMs = duration,
                )
                if (!p.isPlaying && p.playbackState == Player.STATE_ENDED) break
                delay(TICK_MS)
            }
            ticker = null
        }
    }

    private fun ensurePlayer(context: Context): ExoPlayer {
        player?.let { return it }
        val speed = AppGraph.settings.snapshot().voicePlaybackSpeed
        _state.value = _state.value.copy(speed = speed)
        val p = ExoPlayer.Builder(context.applicationContext)
            .build()
            .apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                    true,
                )
                setPlaybackSpeed(speed)
            }
        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.value = _state.value.copy(playing = isPlaying)
                if (isPlaying) startTicker()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_READY -> {
                        val duration = p.duration.takeIf { it > 0 } ?: 0L
                        _state.value = _state.value.copy(durationMs = duration)
                    }

                    Player.STATE_ENDED -> {
                        // 播完回到「没有正在播放」：气泡进度归零，吸顶条隐藏。
                        val speed = _state.value.speed
                        _state.value = State(speed = speed)
                    }
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                val speed = _state.value.speed
                _state.value = State(speed = speed)
            }
        })
        player = p
        return p
    }
}
