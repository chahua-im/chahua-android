package net.paigu.chahua.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CacheLimitsTest {

    @Test
    fun `defaults match the existing video limit and a reasonable image limit`() {
        assertEquals(512, CacheLimits.DEFAULT_VIDEO_MB)
        assertEquals(256, CacheLimits.DEFAULT_CHAT_IMAGE_MB)
        assertEquals(100, CacheLimits.DEFAULT_VOICE_MB)
        assertEquals(
            512L * 1024 * 1024,
            CacheLimits.bytesFromMb(CacheLimits.DEFAULT_VIDEO_MB),
        )
    }

    @Test
    fun `numeric input accepts only whole MB values in range`() {
        assertEquals(256, CacheLimits.parseMb("256"))
        assertEquals(10, CacheLimits.parseMb(" 10 "))
        assertEquals(10240, CacheLimits.parseMb("10240"))
        assertNull(CacheLimits.parseMb("9"))
        assertNull(CacheLimits.parseMb("10241"))
        assertNull(CacheLimits.parseMb(""))
        assertNull(CacheLimits.parseMb("12.5"))
        assertNull(CacheLimits.parseMb("abc"))
    }

    @Test
    fun `normalize clamps stored values into the supported range`() {
        assertEquals(CacheLimits.MIN_MB, CacheLimits.normalizeMb(1))
        assertEquals(CacheLimits.MAX_MB, CacheLimits.normalizeMb(Int.MAX_VALUE))
        assertEquals(512, CacheLimits.normalizeMb(512))
    }
}
