package net.paigu.chahua.data

import org.junit.Assert.assertEquals
import org.junit.Test

class LinkOpenModeOptionTest {

    @Test
    fun `unknown or empty keys fall back to the system browser`() {
        assertEquals(LinkOpenModeOption.BROWSER, LinkOpenModeOption.from(""))
        assertEquals(LinkOpenModeOption.BROWSER, LinkOpenModeOption.from("chrome"))
    }

    @Test
    fun `every option round trips through its key`() {
        LinkOpenModeOption.entries.forEach { option ->
            assertEquals(option, LinkOpenModeOption.from(option.key))
        }
    }
}
