package com.github.mytv.box.system

import android.app.Application
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WindowInsetsSanitizerTest {
    @Test
    fun `forced 4k status bar top is treated as anomalous`() {
        // Galaxy Z Flip5 强制 3840x2160 / 480 dpi：状态栏不可见，仍上报挖孔放大后的 top=334
        assertTrue(isAnomalousStatusBarTop(topPx = 334, windowHeightPx = 2160, density = 3f))
    }

    @Test
    fun `normal portrait and landscape status bars are kept`() {
        assertFalse(isAnomalousStatusBarTop(topPx = 94, windowHeightPx = 1920, density = 2.75f))
        assertFalse(isAnomalousStatusBarTop(topPx = 72, windowHeightPx = 1080, density = 2.75f))
        assertFalse(isAnomalousStatusBarTop(topPx = 0, windowHeightPx = 2160, density = 3f))
    }

    @Test
    fun `tall status bar on a short screen is not mistaken for an anomaly`() {
        // 48 dp 状态栏在 560 dp 高的屏幕上占比 8.6%，但没有超过 64 dp 的保护线
        assertFalse(isAnomalousStatusBarTop(topPx = 132, windowHeightPx = 1540, density = 2.75f))
    }

    @Test
    fun `sanitize strips anomalous top and keeps other sides`() {
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 334, 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, 84))
            .build()

        val sanitized = insets.sanitizeStatusBarTop(windowHeightPx = 2160, density = 3f)

        assertEquals(0, sanitized.getInsets(WindowInsetsCompat.Type.statusBars()).top)
        assertEquals(0, sanitized.getInsets(WindowInsetsCompat.Type.displayCutout()).top)
        assertEquals(84, sanitized.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom)
    }

    @Test
    fun `sanitize leaves normal insets untouched`() {
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 94, 0, 0))
            .build()

        val sanitized = insets.sanitizeStatusBarTop(windowHeightPx = 1920, density = 2.75f)

        assertEquals(94, sanitized.getInsets(WindowInsetsCompat.Type.statusBars()).top)
    }
}
