package net.paigu.chahua.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import net.paigu.chahua.R
import net.paigu.chahua.ui.common.AuthAsyncImage
import net.paigu.chahua.ui.common.markdown.ChangelogBlock
import net.paigu.chahua.ui.common.markdown.buildChatMarkdownText
import net.paigu.chahua.ui.common.markdown.parseChangelogMarkdown

/**
 * 更新日志弹窗：按 Markdown 渲染 GitHub Release notes，并显示图片。
 *
 * 内容区限高滚动，避免长日志把按钮顶出屏幕；解析失败（纯文本）时会自然退化为单段文本。
 */
@Composable
internal fun UpdateChangelogDialog(
    title: String,
    releaseNotes: String,
    downloadLabel: String,
    onDownload: () -> Unit,
    onDismiss: () -> Unit,
) {
    val blocks = remember(releaseNotes) { parseChangelogMarkdown(releaseNotes) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            if (blocks.isEmpty()) {
                Text(stringResource(R.string.update_release_notes_empty))
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    blocks.forEach { block ->
                        ChangelogBlockView(block)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDownload) {
                Text(downloadLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.update_later))
            }
        },
    )
}

@Composable
private fun ChangelogBlockView(block: ChangelogBlock) {
    when (block) {
        is ChangelogBlock.Heading -> {
            val style = when (block.level) {
                1 -> MaterialTheme.typography.titleLarge
                2 -> MaterialTheme.typography.titleMedium
                else -> MaterialTheme.typography.titleSmall
            }
            Spacer(modifier = Modifier.height(if (block.level <= 2) 10.dp else 6.dp))
            InlineMarkdown(
                text = block.text,
                style = style.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        is ChangelogBlock.Paragraph -> {
            Spacer(modifier = Modifier.height(6.dp))
            InlineMarkdown(
                text = block.text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        is ChangelogBlock.Bullet -> {
            Row(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text(
                    text = block.marker,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.width(8.dp))
                InlineMarkdown(
                    text = block.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        is ChangelogBlock.Quote -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    text = block.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        is ChangelogBlock.Code -> {
            Spacer(modifier = Modifier.height(6.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                    .padding(10.dp),
            ) {
                block.language?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                }
                Text(
                    text = block.text,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                )
            }
        }

        is ChangelogBlock.Image -> {
            Spacer(modifier = Modifier.height(8.dp))
            AuthAsyncImage(
                url = block.url,
                contentDescription = block.alt.takeIf { it.isNotBlank() },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 240.dp)
                    .clip(RoundedCornerShape(8.dp)),
                contentScale = ContentScale.Fit,
            )
            if (block.alt.isNotBlank()) {
                Text(
                    text = block.alt,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }

        ChangelogBlock.Divider -> {
            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
        }
    }
}

/**
 * 行内 Markdown：复用聊天正文的解析器（粗体/斜体/删除线/行内代码/链接样式），
 * 但不挂链接点击层，避免弹窗内滚动与点击手势互相抢事件。
 */
@Composable
private fun InlineMarkdown(text: String, style: TextStyle, color: Color) {
    val linkColor = MaterialTheme.colorScheme.primary
    val codeBackground = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    val quoteColor = MaterialTheme.colorScheme.onSurfaceVariant
    val rendered = remember(text, style.fontSize, color, linkColor, codeBackground, quoteColor) {
        buildChatMarkdownText(
            source = text,
            mentions = emptyList(),
            baseFontSize = style.fontSize,
            linkColor = linkColor,
            codeBackground = codeBackground,
            quoteColor = quoteColor,
            bodyColor = color,
        )
    }
    Text(
        text = rendered.text,
        style = style,
        color = color,
    )
}
