package net.paigu.chahua.ui.common

import net.paigu.chahua.data.models.LinkPreviewStatus
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.data.models.MessagePreviewDto

/**
 * 「分享标题」摘要：整条消息只有一个裸链接 / 空文字链接，且该链接的预览已就绪时，
 * 会话列表用 `[分享]标题` 代替裸 URL（与 Web 端 `link-summary.ts` 一致）。
 */
data class MessageLinkSummary(
    val url: String,
    val title: String?,
)

private val BARE_URL = Regex("^https?://\\S+$", RegexOption.IGNORE_CASE)
private val EMPTY_LABEL_LINK = Regex("^\\[\\]\\((https?://\\S+)\\)$", RegexOption.IGNORE_CASE)

/** 从会话列表预览里取分享摘要。 */
fun linkSummary(preview: MessagePreviewDto?): MessageLinkSummary? {
    if (preview == null) return null
    if (preview.isDeleted || preview.messageType != "text") return null
    if (preview.attachments.isNotEmpty() || preview.sticker != null) return null
    return summarize(
        text = preview.message,
        previews = preview.metadata?.linkPreviews.orEmpty().map { Triple(it.url, it.status, it.title) },
    )
}

/** 从完整消息里取分享摘要。 */
fun linkSummary(message: MessageDto): MessageLinkSummary? {
    if (message.isDeleted || message.messageType != "text") return null
    if (message.attachments.isNotEmpty() || message.sticker != null) return null
    return summarize(
        text = message.message,
        previews = message.metadata?.linkPreviews.orEmpty().map { Triple(it.url, it.status, it.title) },
    )
}

private fun summarize(
    text: String?,
    previews: List<Triple<String, String, String?>>,
): MessageLinkSummary? {
    val trimmed = text?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    val url = when {
        BARE_URL.matches(trimmed) -> trimmed
        else -> EMPTY_LABEL_LINK.find(trimmed)?.groupValues?.getOrNull(1) ?: return null
    }
    if (previews.size != 1) return MessageLinkSummary(url, null)
    val (previewUrl, status, title) = previews.first()
    if (status != LinkPreviewStatus.READY) return MessageLinkSummary(url, null)
    val sameUrl = runCatching {
        java.net.URI(url).normalize().toString() == java.net.URI(previewUrl).normalize().toString()
    }.getOrDefault(url == previewUrl)
    if (!sameUrl) return MessageLinkSummary(url, null)
    return MessageLinkSummary(url, title?.takeIf { it.isNotBlank() } ?: hostOfUrl(url))
}

private fun hostOfUrl(url: String): String? = runCatching { java.net.URI(url).host }.getOrNull()
