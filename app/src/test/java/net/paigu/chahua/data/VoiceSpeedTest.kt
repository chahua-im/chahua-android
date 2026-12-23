package net.paigu.chahua.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** 语音倍速只接受 1.0 / 1.5 / 2.0。 */
class VoiceSpeedTest {

    @Test
    fun `normalizes persisted speed values`() {
        assertEquals(1f, normalizeVoiceSpeed(null), 0f)
        assertEquals(1f, normalizeVoiceSpeed(""), 0f)
        assertEquals(1f, normalizeVoiceSpeed("0.5"), 0f)
        assertEquals(1f, normalizeVoiceSpeed("1.0"), 0f)
        assertEquals(1.5f, normalizeVoiceSpeed("1.5"), 0f)
        assertEquals(2f, normalizeVoiceSpeed("2.0"), 0f)
        assertEquals(2f, normalizeVoiceSpeed("3.5"), 0f)
        assertEquals(1f, normalizeVoiceSpeed("abc"), 0f)
    }
}
