package net.paigu.chahua.ui.main

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CacheFilePresentationTest {

    private fun entry(
        id: String,
        size: Long,
        category: CacheCategory = CacheCategory.CHAT_IMAGE,
    ) = CacheFileEntry(
        id = id,
        category = category,
        key = "https://example.test/${id}.jpg",
        displayName = "$id.jpg",
        sizeBytes = size,
        lastUsedAt = 0L,
    )

    @Test
    fun `size sort toggles direction and stays deterministic on ties`() {
        val entries = listOf(
            entry("b", 20),
            entry("a", 20),
            entry("c", 50),
            entry("d", 10),
        )

        assertEquals(
            listOf("c", "a", "b", "d"),
            sortCacheEntries(entries, CacheSizeSort.SIZE_DESC).map { it.id },
        )
        assertEquals(
            listOf("d", "a", "b", "c"),
            sortCacheEntries(entries, CacheSizeSort.SIZE_ASC).map { it.id },
        )
    }

    @Test
    fun `only chat images stable images and videos get visual previews`() {
        assertTrue(entry("chat", 1, CacheCategory.CHAT_IMAGE).hasVisualPreview)
        assertTrue(entry("stable", 1, CacheCategory.STABLE_IMAGE).hasVisualPreview)
        assertTrue(entry("video", 1, CacheCategory.VIDEO).hasVisualPreview)
        assertFalse(entry("voice", 1, CacheCategory.VOICE).hasVisualPreview)
        assertFalse(entry("cover", 1, CacheCategory.VIDEO_THUMBNAIL).hasVisualPreview)
        assertFalse(entry("temp", 1, CacheCategory.TEMP).hasVisualPreview)
    }

    @Test
    fun `media kinds map to their preview loader`() {
        assertEquals(CacheMediaKind.IMAGE, entry("chat", 1).mediaKind)
        assertEquals(
            CacheMediaKind.IMAGE,
            entry("stable", 1, CacheCategory.STABLE_IMAGE).mediaKind,
        )
        assertEquals(CacheMediaKind.VIDEO, entry("video", 1, CacheCategory.VIDEO).mediaKind)
        assertEquals(CacheMediaKind.NONE, entry("voice", 1, CacheCategory.VOICE).mediaKind)
    }

    @Test
    fun `duration formatting handles short and long videos`() {
        assertEquals("00:02", formatCacheDuration(2_000))
        assertEquals("01:05", formatCacheDuration(65_000))
        assertEquals("1:01:05", formatCacheDuration(3_665_000))
    }

    @Test
    fun `video completeness defaults to complete but can be marked partial`() {
        assertTrue(entry("video", 1, CacheCategory.VIDEO).isComplete)
        assertFalse(
            entry("partial", 1, CacheCategory.VIDEO).copy(isComplete = false).isComplete,
        )
    }
}
