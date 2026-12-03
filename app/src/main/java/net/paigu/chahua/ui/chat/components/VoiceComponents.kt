package net.paigu.chahua.ui.chat.components

import android.media.MediaRecorder
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.paigu.chahua.R

internal enum class VoicePhase {
    RECORDING,
    RECORDED,
}

internal class VoiceRecorderRef {
    var recorder: MediaRecorder? = null
}

/** 录音控制条：录制中显示计时与停止，录制完成显示发送/取消。 */
@Composable
internal fun VoiceRecordingPanel(
    phase: VoicePhase,
    durationMs: Long,
    onStop: () -> Unit,
    onCancel: () -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val seconds = (durationMs / 1000).coerceAtLeast(0)
    val timeText = "%d:%02d".format(seconds / 60, seconds % 60)
    Row(
        modifier = modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.Mic,
            contentDescription = null,
            tint = if (phase == VoicePhase.RECORDING) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.primary
            },
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = timeText,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onCancel) {
            Text(stringResource(R.string.chat_cancel))
        }
        if (phase == VoicePhase.RECORDING) {
            IconButton(onClick = onStop) {
                Icon(
                    Icons.Filled.Stop,
                    contentDescription = stringResource(R.string.chat_voice_stop),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        } else {
            IconButton(onClick = onSend) {
                Icon(
                    Icons.AutoMirrored.Filled.Send,
                    contentDescription = stringResource(R.string.chat_send),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

/** 语音消息气泡：圆形播放按钮 + 真实波形 + 时长，播放状态由 [VoicePlayback] 统一管理。 */
@Composable
internal fun VoiceMessageBubble(url: String?) {
    val context = LocalContext.current
    val playback by VoicePlayback.state.collectAsState()
    var peaks by remember(url) { mutableStateOf(VoiceWaveforms.cached(url).orEmpty()) }
    LaunchedEffect(url) {
        if (url != null && peaks.isEmpty()) {
            peaks = VoiceWaveforms.peaks(context, url)
        }
    }
    val active = url != null && playback.url == url
    val progress = if (active && playback.durationMs > 0L) {
        (playback.positionMs.toFloat() / playback.durationMs).coerceIn(0f, 1f)
    } else {
        0f
    }
    val bars = peaks.ifEmpty { List(VoiceWaveforms.DEFAULT_BARS) { 0.12f } }

    Row(
        modifier = Modifier
            .widthIn(min = 220.dp, max = 280.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = { url?.let { VoicePlayback.toggle(context, it) } },
            enabled = url != null,
            modifier = Modifier.size(36.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (active && playback.playing) {
                        Icons.Filled.Pause
                    } else {
                        Icons.Filled.PlayArrow
                    },
                    contentDescription = stringResource(
                        if (active && playback.playing) R.string.media_pause else R.string.media_play,
                    ),
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        VoiceWaveform(
            peaks = bars,
            progress = progress,
            onSeek = { fraction ->
                if (active && playback.durationMs > 0L) {
                    VoicePlayback.seekTo((fraction * playback.durationMs).toLong())
                }
            },
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 2.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = formatVoiceDuration(
                if (active && playback.durationMs > 0L) playback.durationMs else 0L,
            ),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 一根根竖条的波形；已播放部分用主色，未播放部分降透明度。点击可定位。 */
@Composable
private fun VoiceWaveform(
    peaks: List<Float>,
    progress: Float,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier = modifier
            .height(28.dp)
            .pointerInput(peaks) {
                detectTapGestures { offset ->
                    if (size.width > 0) {
                        onSeek((offset.x / size.width).coerceIn(0f, 1f))
                    }
                }
            },
    ) {
        val barMaxHeight = maxHeight
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            peaks.forEachIndexed { index, peak ->
                val played = peaks.isNotEmpty() && (index + 1f) / peaks.size <= progress
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height((barMaxHeight * peak).coerceAtLeast(3.dp))
                        .clip(RoundedCornerShape(2.dp))
                        .background(
                            if (played) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                            },
                        ),
                )
            }
        }
    }
}

/**
 * 吸顶播放条：会话里任意时刻只有一条语音在播，即使气泡滚出屏幕也能继续控制。
 */
@Composable
internal fun VoicePlaybackBar(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val playback by VoicePlayback.state.collectAsState()
    val url = playback.url ?: return
    val progress = if (playback.durationMs > 0L) {
        (playback.positionMs.toFloat() / playback.durationMs).coerceIn(0f, 1f)
    } else {
        0f
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.97f),
        tonalElevation = 4.dp,
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { VoicePlayback.toggle(context, url) },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = if (playback.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = stringResource(
                        if (playback.playing) R.string.media_pause else R.string.media_play,
                    ),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.voice_bar_title),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(2.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                )
            }
            TextButton(onClick = { VoicePlayback.cycleSpeed() }) {
                Text(formatVoiceSpeed(playback.speed))
            }
            IconButton(
                onClick = { VoicePlayback.stop() },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.chat_close),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

private fun formatVoiceSpeed(speed: Float): String =
    String.format(java.util.Locale.US, "%.1fx", speed)

private fun formatVoiceDuration(durationMs: Long): String {
    val totalSeconds = durationMs / 1000
    return String.format(
        java.util.Locale.US,
        "%d:%02d",
        totalSeconds / 60,
        totalSeconds % 60,
    )
}
