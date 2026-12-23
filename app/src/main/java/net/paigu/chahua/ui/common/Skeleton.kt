package net.paigu.chahua.ui.common

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 骨架屏基础块：占位用的圆角色块，带很轻的呼吸动画。
 *
 * 与 Web 端一样只在「首屏没有任何内容」时展示；切分类 / 刷新走下拉刷新指示器。
 */
@Composable
fun SkeletonBlock(
    width: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 8.dp,
) {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "skeleton-alpha",
    )
    Box(
        modifier = modifier
            .size(width = width, height = height)
            .clip(RoundedCornerShape(cornerRadius))
            .background(skeletonColor().copy(alpha = alpha)),
    )
}

@Composable
private fun skeletonColor(): Color = MaterialTheme.colorScheme.surfaceVariant

/** 会话列表骨架：头像 + 两行文字 + 右侧时间。 */
@Composable
fun ChatListSkeleton(modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxSize()) {
        repeat(8) { index ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(skeletonColor()),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    SkeletonBlock(width = if (index % 3 == 0) 120.dp else 160.dp, height = 14.dp)
                    Spacer(modifier = Modifier.height(8.dp))
                    SkeletonBlock(width = if (index % 2 == 0) 220.dp else 180.dp, height = 12.dp)
                }
                Spacer(modifier = Modifier.width(8.dp))
                SkeletonBlock(width = 40.dp, height = 12.dp)
            }
        }
    }
}

/** 消息列表骨架：左右交替的聊天气泡占位。 */
@Composable
fun MessageListSkeleton(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        repeat(7) { index ->
            val mine = index % 3 == 2
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
            ) {
                if (!mine) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(skeletonColor()),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Column(
                    horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
                ) {
                    SkeletonBlock(
                        width = when (index % 4) {
                            0 -> 180.dp
                            1 -> 240.dp
                            2 -> 140.dp
                            else -> 200.dp
                        },
                        height = if (index % 3 == 0) 56.dp else 36.dp,
                        cornerRadius = 16.dp,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    SkeletonBlock(width = 36.dp, height = 8.dp, cornerRadius = 4.dp)
                }
            }
        }
    }
}
