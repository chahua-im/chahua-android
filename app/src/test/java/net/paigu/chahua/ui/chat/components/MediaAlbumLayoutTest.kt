package net.paigu.chahua.ui.chat.components

import net.paigu.chahua.data.models.AttachmentDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaAlbumLayoutTest {

    private fun ratios(count: Int, ratio: Float?): List<Float?> = List(count) { ratio }

    @Test
    fun `six portrait photos use two columns and three rows`() {
        val plan = planMediaAlbum(ratios(6, 4f / 5f))

        assertEquals(listOf(listOf(0, 1), listOf(2, 3), listOf(4, 5)), plan.rows)
        assertTrue(plan.portraitHeavy)
        assertEquals(4f / 5f, plan.cellAspectRatio, 0.0001f)
    }

    @Test
    fun `six landscape photos use three columns and two rows`() {
        val plan = planMediaAlbum(ratios(6, 16f / 9f))

        assertEquals(listOf(listOf(0, 1, 2), listOf(3, 4, 5)), plan.rows)
        assertFalse(plan.portraitHeavy)
        assertEquals(1f, plan.cellAspectRatio, 0.0001f)
    }

    @Test
    fun `portrait heavy row sizes fill every row without padding cells`() {
        val expected = mapOf(
            5 to listOf(2, 3),
            6 to listOf(2, 2, 2),
            7 to listOf(2, 2, 3),
            8 to listOf(2, 3, 3),
            9 to listOf(3, 3, 3),
        )
        expected.forEach { (count, rowSizes) ->
            val plan = planMediaAlbum(ratios(count, 0.8f))
            assertEquals("count=$count", rowSizes, plan.rows.map { it.size })
            assertEquals(count, plan.visibleCount)
        }
    }

    @Test
    fun `non portrait rows use three columns first`() {
        assertEquals(listOf(3, 2), planMediaAlbum(ratios(5, 1.5f)).rows.map { it.size })
        assertEquals(listOf(3, 3), planMediaAlbum(ratios(6, 1.5f)).rows.map { it.size })
        assertEquals(listOf(3, 2, 2), planMediaAlbum(ratios(7, 1.5f)).rows.map { it.size })
        assertEquals(listOf(3, 3, 2), planMediaAlbum(ratios(8, 1.5f)).rows.map { it.size })
        assertEquals(listOf(3, 3, 3), planMediaAlbum(ratios(9, 1.5f)).rows.map { it.size })
    }

    @Test
    fun `two and four photos always use an even two column grid`() {
        listOf(0.7f, 1f, 1.6f, null).forEach { ratio ->
            assertEquals(listOf(listOf(0, 1)), planMediaAlbum(ratios(2, ratio)).rows)
            assertEquals(
                listOf(listOf(0, 1), listOf(2, 3)),
                planMediaAlbum(ratios(4, ratio)).rows,
            )
        }
    }

    @Test
    fun `three photos use the featured one large two small marker`() {
        val plan = planMediaAlbum(ratios(3, 0.8f))

        assertTrue(plan.isFeatured)
        assertEquals(listOf(listOf(0), listOf(1, 2)), plan.rows)
        assertEquals(listOf(0, 1, 2), plan.rows.flatten())
    }

    @Test
    fun `empty and single photo plans are harmless`() {
        val empty = planMediaAlbum(emptyList())
        assertTrue(empty.rows.isEmpty())
        assertFalse(empty.isFeatured)

        val single = planMediaAlbum(listOf(0.8f))
        assertEquals(listOf(listOf(0)), single.rows)
        assertFalse(single.isFeatured)
    }

    @Test
    fun `median decides portrait orientation and a tie is not portrait`() {
        assertTrue(planMediaAlbum(listOf(0.8f, 0.8f, 1.5f)).portraitHeavy)
        assertFalse(planMediaAlbum(listOf(0.8f, 1.2f)).portraitHeavy)
        assertFalse(planMediaAlbum(listOf(1f, 1f)).portraitHeavy)
    }

    @Test
    fun `missing and invalid ratios do not vote or crash`() {
        val plan = planMediaAlbum(listOf(0.8f, null, 0f, -1f, Float.NaN, 0.8f))

        assertTrue(plan.portraitHeavy)
        assertEquals(listOf(2, 2, 2), plan.rows.map { it.size })
        assertFalse(planMediaAlbum(listOf(null, null)).portraitHeavy)
    }

    @Test
    fun `attachment aspect ratio is nullable and clamped`() {
        assertNull(AttachmentDto(id = "zero", url = "u", width = 0, height = 100).albumAspectRatio())
        assertNull(AttachmentDto(id = "missing", url = "u", width = null, height = 100).albumAspectRatio())
        assertEquals(
            0.6f,
            AttachmentDto(id = "tall", url = "u", width = 100, height = 1000).albumAspectRatio()!!,
            0.0001f,
        )
        assertEquals(
            1.8f,
            AttachmentDto(id = "wide", url = "u", width = 1000, height = 100).albumAspectRatio()!!,
            0.0001f,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `planner rejects more than nine visible cells`() {
        planMediaAlbum(ratios(MAX_ALBUM_CELLS + 1, 1f))
    }
}
