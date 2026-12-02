package net.paigu.chahua.ui.chat.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.paigu.chahua.R
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.ui.common.markdown.ChatMarkdownCodeBlock
import net.paigu.chahua.ui.common.markdown.ChatMarkdownText
import net.paigu.chahua.ui.common.markdown.rememberChatMarkdownText

/**
 * 消息正文渲染：Markdown + 剧透 + 代码块卡片。
 *
 * 与 Web 端一致的可见行为：
 * - `||文字||` 默认被遮住，点一下揭示 / 再点一下重新遮住；
 * - 围栏代码块有独立卡片：顶部左侧语言标签、右侧复制按钮（只复制块内代码）。
 *
 * 正文被代码块切成若干段文本，每段单独布局；链接点击与剧透点击都在本组件里命中，
 * 长按仍然交给外层消息气泡的菜单（本组件只消费「短按且命中链接/剧透」的手势）。
 */
@Composable
internal fun MessageBody(
    message: MessageDto,
    baseStyle: TextStyle,
    mine: Boolean,
    modifier: Modifier = Modifier,
) {
    var revealed by remember(message.id) { mutableStateOf(emptySet<Int>()) }
    val body = rememberChatMarkdownText(
        message = message,
        baseStyle = baseStyle,
        mine = mine,
        revealedSpoilers = revealed,
    )
    val uriHandler = LocalUriHandler.current
    val textColor = if (mine) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val onTapOffset: (Int) -> Unit = { offset ->
        val link = body.links.firstOrNull { offset >= it.start && offset < it.end }
        if (link != null) {
            runCatching { uriHandler.openUri(link.url) }
        } else {
            body.spoilerAt(offset)?.let { spoiler ->
                revealed = if (spoiler.index in revealed) {
                    revealed - spoiler.index
                } else {
                    revealed + spoiler.index
                }
            }
        }
    }

    Column(modifier = modifier) {
        var cursor = 0
        body.codeBlocks.forEach { block ->
            if (block.start > cursor) {
                BodyTextSegment(
                    body = body,
                    start = cursor,
                    end = block.start,
                    style = baseStyle,
                    color = textColor,
                    onTapOffset = onTapOffset,
                )
            }
            CodeBlockCard(
                block = block,
                baseFontSizeSp = if (baseStyle.fontSize.isSp) baseStyle.fontSize.value else 14f,
                mine = mine,
            )
            cursor = block.end
        }
        if (cursor < body.text.length) {
            BodyTextSegment(
                body = body,
                start = cursor,
                end = body.text.length,
                style = baseStyle,
                color = textColor,
                onTapOffset = onTapOffset,
            )
        }
    }
}

/** 正文的一段纯文本（不含代码块），命中测试的偏移会换算回整条消息的偏移。 */
@Composable
private fun BodyTextSegment(
    body: ChatMarkdownText,
    start: Int,
    end: Int,
    style: TextStyle,
    color: Color,
    onTapOffset: (Int) -> Unit,
) {
    if (end <= start) return
    val segment = remember(body.text, start, end) { body.text.subSequence(start, end) }
    var layout by remember(segment) { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text = segment,
        style = style,
        color = color,
        onTextLayout = { layout = it },
        modifier = Modifier.pointerInput(segment) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                // 长按交给气泡菜单：不消费，也不触发链接 / 剧透。
                if (up.uptimeMillis - down.uptimeMillis > viewConfiguration.longPressTimeoutMillis) {
                    return@awaitEachGesture
                }
                val result = layout ?: return@awaitEachGesture
                if (down.position.x < 0f || down.position.y < 0f ||
                    down.position.x > result.size.width || down.position.y > result.size.height
                ) {
                    return@awaitEachGesture
                }
                onTapOffset(start + result.getOffsetForPosition(down.position))
            }
        },
    )
}

/** 围栏代码块卡片：语言标签 + 复制按钮 + 可横向滚动的等宽正文。 */
@Composable
private fun CodeBlockCard(
    block: ChatMarkdownCodeBlock,
    baseFontSizeSp: Float,
    mine: Boolean,
) {
    val context = LocalContext.current
    val containerColor = if (mine) {
        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.12f)
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)
    }
    val headerColor = if (mine) {
        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.16f)
    } else {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
    }
    val labelColor = if (mine) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.primary
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 2.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(containerColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(headerColor)
                .padding(start = 8.dp, end = 2.dp),
        ) {
            Text(
                text = block.language ?: stringResource(R.string.chat_code_block),
                style = MaterialTheme.typography.labelSmall,
                color = labelColor,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(vertical = 3.dp),
            )
            Spacer(modifier = Modifier.weight(1f))
            IconButton(
                onClick = { copyCode(context, block.content) },
                modifier = Modifier.size(24.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.ContentCopy,
                    contentDescription = stringResource(R.string.chat_code_copy),
                    tint = labelColor,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        Text(
            text = block.content,
            style = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = (baseFontSizeSp * 0.92f).sp,
            ),
            color = if (mine) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 6.dp),
        )
    }
}

private fun copyCode(context: Context, content: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    manager.setPrimaryClip(ClipData.newPlainText("code", content))
    Toast.makeText(context, R.string.chat_code_copied, Toast.LENGTH_SHORT).show()
}
