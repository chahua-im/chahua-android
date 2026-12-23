package net.paigu.chahua.ui.share

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import net.paigu.chahua.R
import net.paigu.chahua.data.models.MessageDto

/**
 * 其它应用分享给本应用的内容。
 *
 * @param text 纯文本正文（`ACTION_SEND` 的 `EXTRA_TEXT`，或 ClipData 里的文本）
 * @param subject 分享主题（部分应用用它携带标题）
 * @param uris 图片 / 视频 / 文件的 `content://` 地址（`EXTRA_STREAM`，可多个）
 */
data class SharedPayload(
    val text: String? = null,
    val subject: String? = null,
    val uris: List<Uri> = emptyList(),
) {
    /** 是否带附件。 */
    val hasAttachments: Boolean get() = uris.isNotEmpty()

    /** 完全空内容：既没有文字也没有附件。 */
    val isEmpty: Boolean get() = text.isNullOrBlank() && uris.isEmpty()

    /** 供界面展示的一行摘要。 */
    fun summary(context: Context): String = when {
        !text.isNullOrBlank() -> text
        uris.isNotEmpty() -> context.getString(R.string.share_attachment_count, uris.size)
        else -> context.getString(R.string.share_no_content)
    }
}

/**
 * 系统级分享的两个方向：
 * - 收：解析 `ACTION_SEND` / `ACTION_SEND_MULTIPLE` 的 intent（[readPayload]）；
 * - 发：把文本 / 消息分享给其它应用（[shareText] / [shareMessage]）。
 *
 * 分享出去的文本一律附带页面域永久链接（`https://chahua.app/m/{encoded}`），
 * 与 [DeepLinks] 的解析逻辑对称：解码后能直接还原会话与消息。
 */
object ShareIntents {

    /** 一次性读入内存上传的体积上限；更大的文件（通常是视频）走流式上传。 */
    const val MAX_BUFFER_BYTES = 25L * 1024L * 1024L

    /** 解析分享进来的内容；不是分享 intent 时返回空 payload。 */
    fun readPayload(context: Context, intent: Intent?): SharedPayload {
        if (intent == null) return SharedPayload()
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim()?.takeIf { it.isNotEmpty() }

        var text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.takeIf { it.isNotEmpty() }
        if (text == null) {
            // 部分应用（旧版浏览器、笔记类）把正文塞在 ClipData 里。
            text = intent.clipData?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)
                ?.coerceToText(context)
                ?.toString()
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        }

        val uris = mutableListOf<Uri>()
        @Suppress("DEPRECATION")
        when (intent.action) {
            Intent.ACTION_SEND -> {
                intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris.add(it) }
            }

            Intent.ACTION_SEND_MULTIPLE -> {
                intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                    ?.filterNotNull()
                    ?.let { uris.addAll(it) }
            }
        }
        // 兜底：只在 ClipData 里带图片 Uri 的来源（部分图库）。
        if (uris.isEmpty()) {
            val clip = intent.clipData
            if (clip != null) {
                for (index in 0 until clip.itemCount) {
                    clip.getItemAt(index).uri?.let { uris.add(it) }
                }
            }
        }
        // 还有少数发送方把文件 URI 放在 intent.data 上（既没有 EXTRA_STREAM 也没有 ClipData）。
        // 只在这条 intent 明确不是纯文本时采纳，免得把文本分享里的链接当成附件。
        if (uris.isEmpty() && intent.type?.startsWith("text/") != true) {
            intent.data
                ?.takeIf { it.scheme == "content" || it.scheme == "file" }
                ?.let { uris.add(it) }
        }

        return SharedPayload(
            text = text,
            subject = subject,
            uris = uris.distinct(),
        )
    }

    /**
     * 把一段文本分享到其它应用（系统选择器）。
     *
     * @param subject 选择器里显示的标题，同时作为 `EXTRA_SUBJECT` 传给目标应用
     */
    fun shareText(context: Context, text: String, subject: String? = null) {
        if (text.isBlank()) return
        launch(context, buildShareIntent(text, subject))
    }

    /**
     * 把一条消息分享到其它应用：正文 + 站内永久链接。
     *
     * 永久链接由 `message.chatId` + `message.id` 编码；id 不是数字（例如本地占位消息）时
     * 退化为会话深链（`/chats/chat/{id}#msg={id}`），仍然能定位到消息。
     */
    fun shareMessage(context: Context, message: MessageDto, chatName: String? = null) {
        val body = messageBody(context, message)
        val link = DeepLinks.permalinkUrl(message.chatId, message.id)
            ?: DeepLinks.chatUrl(message.chatId, messageId = message.id)
        val subject = chatName?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.share_chooser_title)
        shareText(context, "$body\n\n$link", subject)
    }

    /** 只构建 intent 不启动（便于预览 / 测试）。 */
    fun buildShareIntent(text: String, subject: String? = null): Intent =
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            subject?.takeIf { it.isNotBlank() }?.let { putExtra(Intent.EXTRA_SUBJECT, it) }
        }

    private fun launch(context: Context, send: Intent) {
        val chooser = Intent.createChooser(send, context.getString(R.string.share_chooser_title))
        // 从非 Activity 上下文（Service / Receiver）调用时必须开新任务。
        if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }

    /** 分享文案里的正文：没有文字时按消息类型给一个占位描述。 */
    private fun messageBody(context: Context, message: MessageDto): String {
        val text = message.message?.trim()
        if (!text.isNullOrEmpty()) return text
        return when {
            message.sticker != null -> context.getString(R.string.share_placeholder_sticker)
            message.messageType == "file" -> context.getString(R.string.share_placeholder_file)
            message.attachments.isNotEmpty() -> context.getString(R.string.share_placeholder_media)
            else -> context.getString(R.string.share_placeholder_empty)
        }
    }
}
