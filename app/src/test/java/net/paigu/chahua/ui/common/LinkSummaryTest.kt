package net.paigu.chahua.ui.common

import net.paigu.chahua.data.models.LinkPreviewDto
import net.paigu.chahua.data.models.MessageDto
import net.paigu.chahua.data.models.MessageMetadataDto
import net.paigu.chahua.data.models.MessagePreviewDto
import net.paigu.chahua.data.models.UserDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 会话列表的「[分享]标题」摘要规则（对齐 Web 端 `link-summary.ts`）。 */
class LinkSummaryTest {

    private fun preview(
        text: String?,
        previews: List<LinkPreviewDto> = emptyList(),
        messageType: String = "text",
        attachments: List<net.paigu.chahua.data.models.MessagePreviewAttachmentDto> = emptyList(),
    ) = MessagePreviewDto(
        id = "1",
        message = text,
        messageType = messageType,
        attachments = attachments,
        metadata = if (previews.isEmpty()) null else MessageMetadataDto(linkPreviews = previews),
    )

    @Test
    fun `lone url with ready preview becomes a title summary`() {
        val summary = linkSummary(
            preview(
                "https://example.com/article",
                listOf(LinkPreviewDto("https://example.com/article", "ready", title = "标题")),
            ),
        )
        assertEquals("https://example.com/article", summary?.url)
        assertEquals("标题", summary?.title)
    }

    @Test
    fun `ready preview without title falls back to the host`() {
        val summary = linkSummary(
            preview(
                "https://example.com/x",
                listOf(LinkPreviewDto("https://example.com/x", "ready")),
            ),
        )
        assertEquals("example.com", summary?.title)
    }

    @Test
    fun `pending or multiple previews stay urls`() {
        assertNull(
            linkSummary(
                preview(
                    "https://example.com/x",
                    listOf(LinkPreviewDto("https://example.com/x", "pending")),
                ),
            )?.title,
        )
        assertNull(
            linkSummary(
                preview(
                    "https://example.com/x",
                    listOf(
                        LinkPreviewDto("https://example.com/x", "ready", title = "a"),
                        LinkPreviewDto("https://example.com/y", "ready", title = "b"),
                    ),
                ),
            )?.title,
        )
    }

    @Test
    fun `mismatched preview url is not used`() {
        val summary = linkSummary(
            preview(
                "https://example.com/x",
                listOf(LinkPreviewDto("https://other.example.com/x", "ready", title = "wrong")),
            ),
        )
        assertNull(summary?.title)
    }

    @Test
    fun `text with extra words or media is not a link summary`() {
        assertNull(
            linkSummary(
                preview(
                    "看 https://example.com/x",
                    listOf(LinkPreviewDto("https://example.com/x", "ready", title = "t")),
                ),
            )?.title,
        )
        assertNull(
            linkSummary(
                preview(
                    "https://example.com/x",
                    listOf(LinkPreviewDto("https://example.com/x", "ready", title = "t")),
                    messageType = "file",
                ),
            )?.title,
        )
        assertNull(
            linkSummary(
                preview(
                    "https://example.com/x",
                    listOf(LinkPreviewDto("https://example.com/x", "ready", title = "t")),
                    attachments = listOf(net.paigu.chahua.data.models.MessagePreviewAttachmentDto("image")),
                ),
            )?.title,
        )
    }

    @Test
    fun `empty label markdown link is summarised too`() {
        val summary = linkSummary(
            preview(
                "[](https://example.com/x)",
                listOf(LinkPreviewDto("https://example.com/x", "ready", title = "标题")),
            ),
        )
        assertEquals("https://example.com/x", summary?.url)
        assertEquals("标题", summary?.title)
    }

    @Test
    fun `full message uses the same rules`() {
        val message = MessageDto(
            id = "1",
            message = "https://example.com/x",
            messageType = "text",
            sender = UserDto(uid = 1),
            chatId = "2",
            metadata = MessageMetadataDto(
                linkPreviews = listOf(LinkPreviewDto("https://example.com/x", "ready", title = "标题")),
            ),
        )
        assertEquals("标题", linkSummary(message)?.title)
    }
}
