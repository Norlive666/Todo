package cn.norlive.focus

import cn.norlive.focus.data.*
import org.junit.Assert.*
import org.junit.Test

class PaletteTest {
    @Test fun distinctPresets() {
        assertEquals(16,swatches.map { it.hex }.distinct().size)
        assertEquals("雾紫",themeName(DEFAULT_THEME))
        swatches.forEach { assertEquals(it.hex,normalizeTheme(it.hex)) }
    }
    @Test fun rgbIsAlwaysOpaque() {
        assertEquals("00FF0B",normalizeTheme(" #00ff0b "))
        assertEquals("自定义",themeName("1278CA"))
        listOf("fff","12345678","123 45","#xyzxyz","","-12345").forEach { assertNull(normalizeTheme(it)) }
    }
}
