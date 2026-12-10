package com.github.mytv.box.tvbox.danmaku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DanmakuSettingsTest {

    @Test
    fun keysMatchSpec_5_12_2_5() {
        assertEquals(
            listOf("danmu_open", "danmu_max_line", "danmu_speed", "danmu_alpha", "danmu_size_scale", "danmu_random_color", "danmu_api"),
            listOf(
                DanmakuSettings.KEY_OPEN, DanmakuSettings.KEY_MAX_LINE, DanmakuSettings.KEY_SPEED, DanmakuSettings.KEY_ALPHA,
                DanmakuSettings.KEY_SIZE_SCALE, DanmakuSettings.KEY_RANDOM_COLOR, DanmakuSettings.KEY_API,
            ),
        )
        assertEquals("https://logvardanmu.konfan.cn/87654321", DanmakuSettings.DEFAULT_API)
    }

    @Test
    fun defaultsAndClamping() {
        assertTrue(DanmakuSettings.DEFAULT_OPEN)
        assertEquals(3, DanmakuSettings.DEFAULT_MAX_LINE)
        assertEquals(1, DanmakuSettings.clampMaxLine(0))
        assertEquals(15, DanmakuSettings.clampMaxLine(99))
        assertEquals(0.1f, DanmakuSettings.clampAlpha(0f), 0f)
        assertEquals(1.0f, DanmakuSettings.clampAlpha(3f), 0f)
        assertEquals(DanmakuSettings.DEFAULT_ALPHA, DanmakuSettings.clampAlpha(Float.NaN), 0f)
        assertEquals(0.6f, DanmakuSettings.clampSizeScale(0.1f), 0f)
        assertEquals(2.0f, DanmakuSettings.clampSizeScale(5f), 0f)
        assertEquals(0.8f, DanmakuSettings.clampSizeScale(0.8f), 0f)
        assertEquals(16, DanmakuSettings.RANDOM_PALETTE.size)
        assertTrue(DanmakuSettings.RANDOM_PALETTE.all { it in 0..0xFFFFFF })
    }

    @Test
    fun effectiveApi_userThenConfigThenBuiltin() {
        assertEquals("https://u/danmaku", DanmakuSettings.effectiveApi(" https://u/danmaku ", "https://c"))
        assertEquals("https://c", DanmakuSettings.effectiveApi("  ", "https://c"))
        assertEquals(DanmakuSettings.DEFAULT_API, DanmakuSettings.effectiveApi(null, ""))
    }
}
