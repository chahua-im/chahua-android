package net.paigu.chahua.ui.chat.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 波形重采样：把任意数量的解码窗口收敛成固定根数并归一化。 */
class VoiceWaveformsTest {

    @Test
    fun `empty windows stay empty`() {
        assertTrue(VoiceWaveforms.resample(emptyList(), 40).isEmpty())
        assertTrue(VoiceWaveforms.resample(listOf(0.5f), 0).isEmpty())
    }

    @Test
    fun `resamples any window count to the requested bars`() {
        val windows = List(500) { (it % 20).toFloat() / 20f }
        val bars = VoiceWaveforms.resample(windows, 40)
        assertEquals(40, bars.size)
        assertTrue(bars.all { it in 0.12f..1f })
        assertEquals(1f, bars.max(), 0.0001f)
    }

    @Test
    fun `silent windows fall back to the minimum bar height`() {
        val bars = VoiceWaveforms.resample(List(100) { 0f }, 10)
        assertEquals(List(10) { 0.12f }, bars)
    }

    @Test
    fun `picking one max value per bucket keeps peaks visible`() {
        val windows = listOf(0.1f, 0.1f, 0.9f, 0.1f)
        val bars = VoiceWaveforms.resample(windows, 2)
        assertEquals(2, bars.size)
        // 第二个桶包含峰值 0.9 -> 归一化后为 1.0；第一个桶保持最小高度。
        assertEquals(0.12f, bars[0], 0.0001f)
        assertEquals(1f, bars[1], 0.0001f)
    }
}
