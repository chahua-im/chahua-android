package net.paigu.chahua.ui.media

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Popup
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import net.paigu.chahua.R
import net.paigu.chahua.ui.chat.components.VideoPlayback as PlaybackController

/**
 * 全屏视频播放页（流式优先）：
 * - 打开即可播放，未缓存部分通过 VideoCache 边播边写；
 * - 与聊天气泡共用全局唯一的 ExoPlayer，进入时沿用内嵌进度、打开声音；
 * - 单击切换控件，控件播放中 3 秒自动隐藏；双击左右 ±10s；
 * - 进度条显示已播放 + 已缓冲两段。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideoViewerPlayer(
    url: String,
    onBack: () -> Unit,
    onSave: () -> Unit,
    saving: Boolean,
    hideControlsInitially: Boolean = false,
    isCurrent: Boolean = true,
) {
    val context = LocalContext.current
    val lifecycleOwner = context as? LifecycleOwner
    val playback by PlaybackController.state.collectAsState()
    var controlsVisible by remember { mutableStateOf(!hideControlsInitially) }
    var speedMenuExpanded by remember { mutableStateOf(false) }
    var surfaceSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(url, isCurrent) {
        if (isCurrent) PlaybackController.openViewer(context, url) else PlaybackController.closeViewer(url)
    }
    DisposableEffect(url, lifecycleOwner) {
        val observer = object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                PlaybackController.pause()
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose {
            lifecycleOwner?.lifecycle?.removeObserver(observer)
            PlaybackController.closeViewer(url)
        }
    }
    LaunchedEffect(playback.playing, controlsVisible, speedMenuExpanded) {
        if (playback.playing && controlsVisible && !speedMenuExpanded) {
            delay(3000)
            controlsVisible = false
        }
    }

    val isThisVideo = playback.url == url
    val durationMs = playback.durationMs.coerceAtLeast(0L)
    val positionMs = playback.positionMs.coerceAtLeast(0L)
    val bufferedFraction = if (durationMs > 0L) {
        (playback.bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f)
    } else {
        0f
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { surfaceSize = it }
            .pointerInput(url) {
                detectTapGestures(
                    onTap = { controlsVisible = !controlsVisible },
                    onDoubleTap = { offset ->
                        PlaybackController.seekBy(
                            if (offset.x < surfaceSize.width / 2f) -10_000L else 10_000L,
                        )
                        controlsVisible = true
                    },
                )
            },
    ) {
        AndroidView(
            factory = { viewContext ->
                PlayerView(viewContext).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    player = PlaybackController.getPlayer(context)
                }
            },
            update = { view -> view.player = PlaybackController.getPlayer(context) },
            modifier = Modifier.fillMaxSize(),
        )

        if (!isThisVideo || playback.buffering) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = Color.White,
                strokeWidth = 3.dp,
            )
        }

        if (isThisVideo && playback.error != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = playback.error.orEmpty(),
                    color = Color.White,
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = { PlaybackController.retry() }) {
                    Text(stringResource(R.string.retry), color = Color.White)
                }
            }
        }

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.35f)),
            ) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ViewerOverlayButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.chat_back),
                        onClick = onBack,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    ViewerOverlayButton(
                        icon = Icons.Filled.Download,
                        contentDescription = stringResource(R.string.media_save),
                        onClick = onSave,
                        showProgress = saving,
                    )
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = formatViewerDuration(positionMs),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                        )
                        val sliderColors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color.White,
                            inactiveTrackColor = Color.White.copy(alpha = 0.3f),
                        )
                        Slider(
                            value = positionMs.coerceIn(0L, durationMs.coerceAtLeast(0L)).toFloat(),
                            onValueChange = { value -> PlaybackController.seekTo(value.toLong()) },
                            valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 12.dp),
                            colors = sliderColors,
                            track = { sliderState ->
                                ViewerProgressTrack(sliderState, bufferedFraction)
                            },
                        )
                        Text(
                            text = formatViewerDuration(durationMs),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    ) {
                        Row(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ViewerTransportButton(
                                icon = Icons.Filled.FastRewind,
                                label = "5s",
                                contentDescription = stringResource(R.string.media_rewind_5),
                                onClick = { PlaybackController.seekBy(-5_000L) },
                            )

                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
                                    .clickable { PlaybackController.togglePlayPause() },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (playback.playing) {
                                        Icons.Filled.Pause
                                    } else {
                                        Icons.Filled.PlayArrow
                                    },
                                    contentDescription = stringResource(
                                        if (playback.playing) R.string.media_pause else R.string.media_play,
                                    ),
                                    tint = Color.Black,
                                    modifier = Modifier.size(32.dp),
                                )
                            }

                            ViewerTransportButton(
                                icon = Icons.Filled.FastForward,
                                label = "10s",
                                contentDescription = stringResource(R.string.media_forward_10),
                                onClick = { PlaybackController.seekBy(10_000L) },
                            )
                        }

                        Box(modifier = Modifier.align(Alignment.CenterEnd)) {
                            val density = LocalDensity.current
                            ViewerSpeedButton(
                                speed = playback.speed,
                                onClick = { speedMenuExpanded = true },
                            )
                            if (speedMenuExpanded) {
                                Popup(
                                    alignment = Alignment.BottomCenter,
                                    offset = with(density) {
                                        IntOffset(0, (-8).dp.roundToPx())
                                    },
                                    onDismissRequest = { speedMenuExpanded = false },
                                ) {
                                    ViewerSpeedMenu(
                                        currentSpeed = playback.speed,
                                        onSelect = { selected ->
                                            PlaybackController.setSpeed(selected)
                                            speedMenuExpanded = false
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ViewerProgressTrack(sliderState: SliderState, bufferedFraction: Float) {
    val range = sliderState.valueRange
    val playedFraction = if (range.endInclusive > range.start) {
        ((sliderState.value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
    } else {
        0f
    }
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(2.dp),
    ) {
        val strokeWidth = 2.dp.toPx()
        val y = size.height / 2f
        drawLine(
            color = Color.White.copy(alpha = 0.3f),
            start = Offset(0f, y),
            end = Offset(size.width, y),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = Color.White.copy(alpha = 0.6f),
            start = Offset(0f, y),
            end = Offset(size.width * bufferedFraction.coerceIn(0f, 1f), y),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = Color.White,
            start = Offset(0f, y),
            end = Offset(size.width * playedFraction, y),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun ViewerTransportButton(
    icon: ImageVector,
    label: String,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier.size(28.dp),
        )
        Text(
            text = label,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun ViewerSpeedButton(speed: Float, onClick: () -> Unit) {
    val label = if (speed == speed.toInt().toFloat()) {
        "${speed.toInt()}x"
    } else {
        "${speed}x"
    }
    Text(
        text = label,
        color = Color.White,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

private val viewerSpeedOptions = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

@Composable
private fun ViewerSpeedMenu(currentSpeed: Float, onSelect: (Float) -> Unit) {
    androidx.compose.material3.Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color(0xF21C1C1C),
        shadowElevation = 8.dp,
    ) {
        Column(modifier = Modifier.padding(vertical = 6.dp)) {
            viewerSpeedOptions.forEach { option ->
                val selected = option == currentSpeed
                val label = if (option == option.toInt().toFloat()) {
                    "${option.toInt()}x"
                } else {
                    "${option}x"
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) Color(0xFF64B5F6) else Color.White,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(option) }
                        .padding(horizontal = 24.dp, vertical = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun ViewerOverlayButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    showProgress: Boolean = false,
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.5f)),
    ) {
        IconButton(onClick = onClick) {
            if (showProgress) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = Color.White,
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = Color.White,
                )
            }
        }
    }
}

private fun formatViewerDuration(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}
