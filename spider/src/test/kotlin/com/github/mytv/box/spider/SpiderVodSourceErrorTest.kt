package com.github.mytv.box.spider

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.catvod.crawler.Spider
import com.github.mytv.box.tvbox.Site
import com.github.mytv.box.tvbox.SourceEnv
import com.github.mytv.box.tvbox.TvBoxConfig
import com.github.mytv.box.tvbox.TvBoxException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 坏 jar（缺类、ABI 不符等）在调用期抛出的 Error 必须转成 TvBoxException，不能让单个站点拖垮 App。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SpiderVodSourceErrorTest {

    @Test
    fun `searchContent 抛 NoClassDefFoundError 转成 TvBoxException`() = runBlocking {
        val error = NoClassDefFoundError("Failed resolution of: Lcom/github/catvod/spider/AppFQ;")
        val source = source(SpiderError(error))
        val caught = runCatching { source.search("法医", false) }.exceptionOrNull()

        assertTrue("期望 TvBoxException，实际 $caught", caught is TvBoxException)
        assertTrue(caught?.message.orEmpty().contains("搜索失败"))
        assertTrue(caught?.message.orEmpty().contains("AppFQ"))
        assertTrue(caught?.cause is NoClassDefFoundError)
    }

    @Test
    fun `categoryContent 抛 NoClassDefFoundError 转成 TvBoxException`() = runBlocking {
        val source = source(SpiderError(NoClassDefFoundError("Failed resolution of: Lcom/github/catvod/spider/AppFQ;")))

        val caught = runCatching { source.category("1", 1) }.exceptionOrNull()

        assertTrue("期望 TvBoxException，实际 $caught", caught is TvBoxException)
        assertTrue(caught?.message.orEmpty().contains("分类失败"))
        assertTrue(caught?.cause is NoClassDefFoundError)
    }

    private fun source(spider: Spider): SpiderVodSource {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val source = SpiderVodSource(
            site(),
            SpiderKind.JAR,
            SourceEnv(TvBoxConfig(), "https://example.com/config.json", OkHttpClient()),
            SpiderRegistry(context, null),
        )
        val field = SpiderVodSource::class.java.getDeclaredField("spider")
        field.isAccessible = true
        field.set(source, spider)
        return source
    }

    private fun site() = Site(key = "测试", name = "测试站点", type = 3, api = "csp_Test")

    private class SpiderError(private val error: Error) : Spider() {
        override fun searchContent(key: String?, quick: Boolean): String = throw error
        override fun categoryContent(tid: String?, pg: String?, filter: Boolean, extend: HashMap<String, String>?): String = throw error
    }
}
