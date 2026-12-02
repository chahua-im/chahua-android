package net.paigu.chahua.data

import net.paigu.chahua.data.models.LinkPreviewInputStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 草稿链接抽取规则：必须与后端 `link_previews::validate_url` 对齐，
 * 否则提交的 `linkPreviews` 会让整条消息被 400 拒绝。
 */
class LinkPreviewUrlsTest {

    @Test
    fun `extracts plain https links in order`() {
        val urls = LinkPreviewUrls.extract("看 https://a.example.com/x 和 https://b.example.com/y")
        assertEquals(listOf("https://a.example.com/x", "https://b.example.com/y"), urls)
    }

    @Test
    fun `deduplicates and caps at three`() {
        val text = """
            https://a.example.com/1
            https://a.example.com/1
            https://b.example.com/2
            https://c.example.com/3
            https://d.example.com/4
        """.trimIndent()
        assertEquals(
            listOf(
                "https://a.example.com/1",
                "https://b.example.com/2",
                "https://c.example.com/3",
            ),
            LinkPreviewUrls.extract(text),
        )
    }

    @Test
    fun `trims trailing punctuation and unbalanced brackets`() {
        assertEquals(listOf("https://a.example.com/x"), LinkPreviewUrls.extract("看 https://a.example.com/x，好"))
        assertEquals(listOf("https://a.example.com/x"), LinkPreviewUrls.extract("(https://a.example.com/x)"))
        assertEquals(listOf("https://a.example.com/x?y=1"), LinkPreviewUrls.extract("https://a.example.com/x?y=1."))
        assertEquals(
            listOf("https://a.example.com/x/(a)"),
            LinkPreviewUrls.extract("https://a.example.com/x/(a)"),
        )
    }

    @Test
    fun `rejects urls the backend would reject`() {
        assertFalse(LinkPreviewUrls.isPreviewable("http://a.example.com"))
        assertFalse(LinkPreviewUrls.isPreviewable("https://127.0.0.1/x"))
        assertFalse(LinkPreviewUrls.isPreviewable("https://[::1]/x"))
        assertFalse(LinkPreviewUrls.isPreviewable("https://user:pass@a.example.com/x"))
        assertFalse(LinkPreviewUrls.isPreviewable("https://a.example.com:8443/x"))
        assertFalse(LinkPreviewUrls.isPreviewable("https://localhost/x"))
        assertFalse(LinkPreviewUrls.isPreviewable("https://a.example.com/${"x".repeat(5000)}"))
        assertTrue(LinkPreviewUrls.isPreviewable("https://a.example.com/x"))
        assertTrue(LinkPreviewUrls.isPreviewable("https://例子.中国/x"))
    }

    @Test
    fun `text without previewable links yields null metadata`() {
        assertNull(LinkPreviewUrls.metadataFor("hello"))
        assertNull(LinkPreviewUrls.metadataFor(null))
        assertNull(LinkPreviewUrls.metadataFor("http://a.example.com"))
    }

    @Test
    fun `metadata marks enabled and disabled links`() {
        val text = "https://a.example.com/1 https://b.example.com/2"
        val metadata = LinkPreviewUrls.metadataFor(text, disabled = setOf("https://b.example.com/2"))
        val previews = metadata!!.linkPreviews
        assertEquals(2, previews.size)
        assertEquals(LinkPreviewInputStatus.ENABLED, previews[0].status)
        assertEquals("https://a.example.com/1", previews[0].url)
        assertEquals(LinkPreviewInputStatus.DISABLED, previews[1].status)
        assertEquals("https://b.example.com/2", previews[1].url)
    }
}
