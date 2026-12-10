package com.github.mytv.box.system

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.github.mytv.box.data.AppSettings
import com.github.mytv.box.ui.theme.BrandSeed
import com.github.mytv.box.ui.theme.seedColorScheme
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Android 11 及以下的小组件与快捷方式图标颜色必须是品牌种子色（默认配色风格）算出来的，改了种子色或配色逻辑要同步。 */
class WidgetColorsTest {
    private fun xmlColors(dir: String): Map<String, String> {
        val xml = File("src/main/res/$dir/widget_colors.xml").readText()
        return Regex("""<color name="(\w+)">#([0-9A-Fa-f]{8})</color>""").findAll(xml)
            .associate { it.groupValues[1] to it.groupValues[2].uppercase() }
    }

    private fun hex(c: Color) = "%08X".format(c.toArgb())

    private fun expected(dark: Boolean): Map<String, String> {
        val s = seedColorScheme(BrandSeed, dark, AppSettings().palette)
        val widget = mapOf(
            "widget_background" to hex(s.surfaceContainer),
            "widget_placeholder" to hex(s.surfaceContainerHighest),
            "widget_on_surface" to hex(s.onSurface),
            "widget_on_surface_variant" to hex(s.onSurfaceVariant),
            "widget_primary" to hex(s.primary),
            "widget_on_primary" to hex(s.onPrimary),
        )
        return if (dark) widget else widget + mapOf(
            "shortcut_icon_background" to hex(s.primaryContainer),
            "shortcut_icon_foreground" to hex(s.onPrimaryContainer),
        )
    }

    @Test
    fun `brand widget colors match the default seed scheme`() {
        // 两份一起比，失败时一次看到全部应有的值
        assertEquals(
            mapOf("values" to expected(dark = false), "values-night" to expected(dark = true)),
            mapOf("values" to xmlColors("values"), "values-night" to xmlColors("values-night")),
        )
    }

    @Test
    fun `android 12 widget colors come from the system palette`() {
        listOf("values-v31", "values-night-v31").forEach { dir ->
            val xml = File("src/main/res/$dir/widget_colors.xml").readText()
            val names = Regex("""<color name="(\w+)">@android:color/system_\w+</color>""").findAll(xml).map { it.groupValues[1] }.toSet()
            assertEquals(dir, expected(dark = true).keys, names)
        }
    }
}
