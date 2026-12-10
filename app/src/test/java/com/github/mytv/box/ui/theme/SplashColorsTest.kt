package com.github.mytv.box.ui.theme

import androidx.compose.ui.graphics.toArgb
import com.github.mytv.box.data.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** 启动屏颜色资源必须是默认外观（品牌种子色 + 默认配色风格）算出来的 surface，否则冷启动会跳色。 */
class SplashColorsTest {
    private fun xmlColor(dir: String): String {
        val xml = File("src/main/res/$dir/colors.xml").readText()
        return Regex("""<color name="splash_surface">#([0-9A-Fa-f]{8})</color>""").find(xml)!!.groupValues[1].uppercase()
    }

    private fun surface(dark: Boolean): String =
        "%08X".format(seedColorScheme(BrandSeed, dark, AppSettings().palette).surface.toArgb())

    @Test
    fun `splash_surface resources match the default seed scheme`() {
        assertEquals("values/colors.xml", surface(dark = false), xmlColor("values"))
        assertEquals("values-night/colors.xml", surface(dark = true), xmlColor("values-night"))
        assertEquals("values-television/colors.xml", surface(dark = true), xmlColor("values-television"))
    }

    @Test
    fun `tv is always dark and system mode follows the system`() {
        val system = AppSettings()
        assertEquals(true, useDarkTheme(system, tv = true, systemDark = false))
        assertEquals(false, useDarkTheme(system, tv = false, systemDark = false))
        assertEquals(true, useDarkTheme(system, tv = false, systemDark = true))
        assertEquals(false, useDarkTheme(system.copy(themeMode = com.github.mytv.box.data.ThemeMode.Light), tv = false, systemDark = true))
    }
}
