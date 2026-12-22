package com.github.mytv.box.ui.home

import com.github.mytv.box.tvbox.Site
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 配置刷新（尤其是 Node 源换了本机端口）后首页何时自动重新加载。 */
class HomeReloadRulesTest {

    private fun site(api: String) = Site(key = "douban", name = "豆瓣|首页", type = 3, api = api)

    @Test
    fun `switching site always loads home`() {
        val before = HomeUiState(homeLoaded = true, site = site("http://a"))
        assertTrue(shouldReloadHome(Site(key = "other", name = "别的", type = 3, api = "http://b"), before, "douban", refreshed = false))
    }

    @Test
    fun `node source port change after failed home reloads automatically`() {
        val before = HomeUiState(
            site = site("http://127.0.0.1:40355"),
            homeLoaded = true,
            homeError = "「豆瓣|首页」Node 源没有响应：Failed to connect to /127.0.0.1:40355",
        )
        assertTrue(shouldReloadHome(site("http://127.0.0.1:51234"), before, "douban", refreshed = true))
        assertTrue(shouldReloadHome(site("http://127.0.0.1:51234"), before, "douban", refreshed = false))
    }

    @Test
    fun `site address change before first home finishes reloads`() {
        val before = HomeUiState(site = site("http://127.0.0.1:40355"), homeLoaded = false)
        assertTrue(shouldReloadHome(site("http://127.0.0.1:51234"), before, "douban", refreshed = false))
    }

    @Test
    fun `site address change after successful home does not interrupt`() {
        val before = HomeUiState(site = site("http://127.0.0.1:40355"), homeLoaded = true)
        assertFalse(shouldReloadHome(site("http://127.0.0.1:51234"), before, "douban", refreshed = true))
    }

    @Test
    fun `background refresh retries failed home even when site address is unchanged`() {
        val before = HomeUiState(
            site = site("http://127.0.0.1:40355"),
            homeLoaded = true,
            homeError = "Node 源没有响应",
        )
        assertTrue(shouldReloadHome(site("http://127.0.0.1:40355"), before, "douban", refreshed = true))
        assertFalse(shouldReloadHome(site("http://127.0.0.1:40355"), before, "douban", refreshed = false))
    }

    @Test
    fun `no site means no home reload`() {
        assertFalse(shouldReloadHome(null, HomeUiState(homeError = "x"), "douban", refreshed = true))
    }
}
