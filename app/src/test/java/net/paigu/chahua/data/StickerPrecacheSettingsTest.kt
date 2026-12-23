package net.paigu.chahua.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerPrecacheSettingsTest {

    @Test
    fun `defaults enable automatic caching on non metered networks only`() {
        val defaults = AppSettings()

        assertTrue(defaults.stickerPrecacheEnabled)
        assertFalse(defaults.stickerPrecacheOnMetered)
        assertTrue(defaults.shouldAutoPrecacheStickers(meteredNetwork = false))
        assertFalse(defaults.shouldAutoPrecacheStickers(meteredNetwork = true))
    }

    @Test
    fun `metered opt in allows automatic caching on metered networks`() {
        val settings = AppSettings(stickerPrecacheOnMetered = true)

        assertTrue(settings.shouldAutoPrecacheStickers(meteredNetwork = true))
    }

    @Test
    fun `master switch off blocks automatic caching on every network`() {
        val settings = AppSettings(
            stickerPrecacheEnabled = false,
            stickerPrecacheOnMetered = true,
        )

        assertFalse(settings.shouldAutoPrecacheStickers(meteredNetwork = false))
        assertFalse(settings.shouldAutoPrecacheStickers(meteredNetwork = true))
    }
}
