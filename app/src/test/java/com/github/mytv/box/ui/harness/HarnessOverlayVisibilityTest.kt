package com.github.mytv.box.ui.harness

import com.github.mytv.box.harness.HarnessPrefs
import com.github.mytv.box.harness.ProviderProfile
import com.github.mytv.box.ui.navigation.DetailRoute
import com.github.mytv.box.ui.navigation.HarnessRoute
import com.github.mytv.box.ui.navigation.HomeRoute
import com.github.mytv.box.ui.navigation.LivePlayerRoute
import com.github.mytv.box.ui.navigation.UrlPlayerRoute
import com.github.mytv.box.ui.navigation.VodPlayerRoute
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HarnessOverlayVisibilityTest {
    private val profile = ProviderProfile(
        id = "p1",
        name = "StepFun",
        baseUrl = "https://hub.example/",
        model = "step-5",
    )

    @Test
    fun `未配置模型服务时不显示悬浮入口`() {
        assertFalse(harnessOverlayVisible(HarnessPrefs(), HomeRoute))
        assertFalse(harnessOverlayVisible(HarnessPrefs(profiles = listOf(profile.copy(model = ""))), HomeRoute))
        assertFalse(harnessOverlayVisible(HarnessPrefs(profiles = listOf(profile.copy(baseUrl = ""))), HomeRoute))
    }

    @Test
    fun `配置好模型后在普通页面和详情页显示`() {
        val prefs = HarnessPrefs(profiles = listOf(profile), activeProfileId = profile.id)
        assertTrue(harnessOverlayVisible(prefs, HomeRoute))
        assertTrue(harnessOverlayVisible(prefs, DetailRoute("site", "vod", "片名")))
    }

    @Test
    fun `电视上不显示悬浮入口`() {
        val prefs = HarnessPrefs(profiles = listOf(profile), activeProfileId = profile.id)
        assertFalse(harnessOverlayVisible(prefs, HomeRoute, tv = true))
        assertFalse(harnessOverlayVisible(prefs, DetailRoute("site", "vod", "片名"), tv = true))
    }

    @Test
    fun `视频播放页和 myHarness 页面不显示悬浮入口`() {
        val prefs = HarnessPrefs(profiles = listOf(profile), activeProfileId = profile.id)
        assertFalse(harnessOverlayVisible(prefs, VodPlayerRoute("site", "vod", "片名", flag = "线路", episodeIndex = 0)))
        assertFalse(harnessOverlayVisible(prefs, UrlPlayerRoute("片名", listOf("https://example.com/a.mp4"))))
        assertFalse(harnessOverlayVisible(prefs, LivePlayerRoute(0, "央视", "CCTV-1")))
        assertFalse(harnessOverlayVisible(prefs, HarnessRoute))
        assertFalse(harnessOverlayVisible(prefs.copy(overlayEnabled = false), HomeRoute))
    }
}
