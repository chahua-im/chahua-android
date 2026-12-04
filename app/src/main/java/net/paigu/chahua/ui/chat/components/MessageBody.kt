package net.paigu.chahua.ui.chat.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.paigu.chahua.R
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.ui.common.LinkOpener
import net.paigu.chahua.ui.common.markdown.ChatMarkdownCodeBlock
import net.paigu.chahua.ui.common.markdown.ChatMarkdownText
import net.paigu.chahua.ui.common.markdown.rememberChatMarkdownText

/**
 * 消息正文渲染：Markdown + 剧透 + 代码块卡片 + 长消息折叠。
 *
 * 与 Web 端一致的可见行为：
 * - `||文字||` 默认被遮住，点一下揭示 / 再点一下重新遮住；
 * - 围栏代码块有独立卡片：顶部左侧语言标签、右侧复制按钮（只复制块内代码）。
 *
 * 折叠（chahua-android#99）：正文按当前宽度实测渲染行数，超过 [MessageFold.ROWS] 行就只画
 * 前 N 行，并在气泡底部给一个「展开 / 收起」控件。折叠只影响绘制，[MessageDto.message]
 * 始终是全文，复制、转发、编辑等操作都用全文。
 *
 * 展开状态不放在这里：它按消息 id 存在会话层（[MessageBubble] 的 `textExpanded`），
 * 否则 LazyColumn 复用行时会互相串状态。
 */
@Composable
internal fun MessageBody(
    message: MessageDto,
    baseStyle: TextStyle,
    mine: Boolean,
    modifier: Modifier = Modifier,
    /** 这条消息当前是否已展开（状态由会话层按 message id 维护）。 */
    expanded: Boolean = false,
    /** 点「展开 / 收起」的回调；为 null 时不做折叠（例如只在预览里渲染正文）。 */
    onToggleExpanded: (() -> Unit)? = null,
) {
    var revealed by remember(message.id) { mutableStateOf(emptySet<Int>()) }
    val body = rememberChatMarkdownText(
        message = message,
        baseStyle = baseStyle,
        mine = mine,
        revealedSpoilers = revealed,
    )
    val context = LocalContext.current
    val textColor = if (mine) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val onTapOffset: (Int) -> Unit = { offset ->
        val link = body.links.firstOrNull { offset >= it.start && offset < it.end }
        if (link != null) {
            LinkOpener.open(context, link.url)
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
    val parts = remember(body) { bodyParts(body) }
    val measurer = rememberTextMeasurer()
    val codeFontSizeSp = if (baseStyle.fontSize.isSp) baseStyle.fontSize.value else 14f

    BoxWithConstraints(modifier = modifier) {
        // 宽度无界（例如放在可横向滚动的容器里）时无法实测行数，就不折叠。
        val widthPx = constraints.maxWidth
        val measurable = constraints.hasBoundedWidth && widthPx > 0
        // 每个渲染段的实测行数；字符数都不够一行一段时不可能超阈值，直接跳过测量。
        val rows: List<Int>? = if (!measurable || body.text.length < MessageFold.ROWS) {
            null
        } else {
            remember(parts, body.text, widthPx, baseStyle, codeFontSizeSp) {
                measureBodyRows(
                    measurer = measurer,
                    body = body,
                    parts = parts,
                    baseStyle = baseStyle,
                    widthPx = widthPx,
                )
            }
        }
        val budget = remember(rows) { rows?.let { foldBudget(it) } }
        val foldable = budget?.folded == true && onToggleExpanded != null
        Column {
            parts.forEachIndexed { index, part ->
                val allRows = rows?.getOrNull(index) ?: 0
                val visibleRows = when {
                    !foldable || expanded -> allRows
                    else -> budget?.visibleRows?.getOrNull(index) ?: 0
                }
                if (foldable && !expanded && visibleRows <= 0) return@forEachIndexed
                when (part) {
                    is BodyPart.Prose -> BodyTextSegment(
                        body = body,
                        start = part.start,
                        end = part.end,
                        style = baseStyle,
                        color = textColor,
                        // 折叠时这一行可能是最后可见的一行：按行数截断，不画省略号。
                        maxLines = if (foldable && !expanded && visibleRows < allRows) {
                            visibleRows
                        } else {
                            Int.MAX_VALUE
                        },
                        onTapOffset = onTapOffset,
                    )

                    is BodyPart.Code -> {
                        val codeLines = if (foldable && !expanded && visibleRows < allRows) {
                            visibleRows - MessageFold.CODE_CHROME_ROWS
                        } else {
                            Int.MAX_VALUE
                        }
                        // 只剩标题栏露不出来时，整块隐藏，避免画出半截空卡片。
                        if (codeLines > 0) {
                            CodeBlockCard(
                                block = part.block,
                                baseFontSizeSp = codeFontSizeSp,
                                mine = mine,
                                maxLines = codeLines,
                            )
                        }
                    }
                }
            }
            if (foldable) {
                FoldToggle(
                    expanded = expanded,
                    mine = mine,
                    onClick = { onToggleExpanded?.invoke() },
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

/**
 * 用 [TextMeasurer] 预先把每段正文的行数算出来（与 `Text` 内部测量同一套参数）。
 *
 * 测量宽度取气泡内容的可用宽度；代码块内部是横向滚动、不换行，行数按换行符算（见
 * [codeBlockRows]）。结果按 `remember` 缓存，正文 / 宽度 / 字号不变时不会重复测量。
 */
private fun measureBodyRows(
    measurer: TextMeasurer,
    body: ChatMarkdownText,
    parts: List<BodyPart>,
    baseStyle: TextStyle,
    widthPx: Int,
): List<Int> = parts.map { part ->
    when (part) {
        is BodyPart.Prose -> measurer.measure(
            text = body.text.subSequence(part.start, part.end),
            style = baseStyle,
            constraints = Constraints(maxWidth = widthPx),
        ).lineCount

        is BodyPart.Code -> codeBlockRows(part.block)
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
    maxLines: Int = Int.MAX_VALUE,
) {
    if (end <= start) return
    val segment = remember(body.text, start, end) { body.text.subSequence(start, end) }
    var layout by remember(segment) { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text = segment,
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = TextOverflow.Clip,
        onTextLayout = { layout = it },
        modifier = Modifier.pointerInput(segment, maxLines) {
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

/**
 * 气泡底部「展开 / 收起」控件。
 *
 * 它是气泡 chrome，不是正文的最后一行：独立可点区域，不参与正文的链接 / 剧透命中，
 * 点击也不会冒泡到气泡的 `combinedClickable`（长按菜单 / 多选）。
 */
@Composable
private fun FoldToggle(
    expanded: Boolean,
    mine: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val color = if (mine) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.primary
    }
    Row(
        modifier = modifier
            .heightIn(min = 32.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(
                if (expanded) R.string.chat_message_fold_less else R.string.chat_message_fold_more,
            ),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = color,
        )
        Icon(
            imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
            contentDescription = null,
            tint = color,
            modifier = Modifier
                .padding(start = 2.dp)
                .size(16.dp),
        )
    }
}

/** 围栏代码块卡片：语言标签 + 复制按钮 + 可横向滚动的等宽正文。 */
@Composable
private fun CodeBlockCard(
    block: ChatMarkdownCodeBlock,
    baseFontSizeSp: Float,
    mine: Boolean,
    maxLines: Int = Int.MAX_VALUE,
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
            maxLines = maxLines,
            overflow = TextOverflow.Clip,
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
