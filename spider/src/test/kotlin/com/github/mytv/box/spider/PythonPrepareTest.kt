package com.github.mytv.box.spider

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.catvod.crawler.Spider
import com.github.mytv.box.spider.py.PreparableEngine
import com.github.mytv.box.spider.py.PythonEngine
import com.github.mytv.box.tvbox.Site
import com.github.mytv.box.tvbox.SourceEnv
import com.github.mytv.box.tvbox.TvBoxConfig
import com.github.mytv.box.tvbox.TvBoxException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Python 运行时第一次要下载、启动，时间不能算进站点超时：界面先调 `prepare()` 再套站点超时。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PythonPrepareTest {
    private val calls = mutableListOf<String>()

    private inner class Engine(private val failure: Exception? = null) : PythonEngine, PreparableEngine {
        override fun prepare() {
            Thread.sleep(400)
            calls += "prepare"
            failure?.let { throw it }
        }

        override fun create(context: Context, siteKey: String, api: String, ext: String): Spider {
            calls += "create"
            return object : Spider() {
                override fun homeContent(filter: Boolean): String = """{"class":[{"type_id":"1","type_name":"听书"}]}"""
            }
        }
    }

    @Test
    fun `准备好以后首页在很短的站点超时内也能出来，且只准备一次`() = runBlocking {
        val source = source(Engine())
        source.prepare()
        val home = withTimeout(300) { source.home() }
        assertEquals("听书", home.classes.single().typeName)
        source.prepare()
        assertEquals(listOf("prepare", "create"), calls)
    }

    @Test
    fun `准备失败时给出可以直接显示的原因`() = runBlocking {
        val caught = runCatching { source(Engine(TvBoxException("下载失败：HTTP 503"))).prepare() }.exceptionOrNull()
        assertTrue("$caught", caught is TvBoxException && caught.message!!.contains("下载失败：HTTP 503"))
        assertEquals(listOf("prepare"), calls)
    }

    private fun source(engine: PythonEngine) = SpiderVodSource(
        Site(key = "py", name = "听书站", type = 3, api = "https://example.com/a.py"),
        SpiderKind.PY,
        SourceEnv(TvBoxConfig(), "https://example.com/config.json", OkHttpClient()),
        SpiderRegistry(ApplicationProvider.getApplicationContext(), engine),
    )
}
