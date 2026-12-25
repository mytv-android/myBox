package com.github.mytv.box.component.python

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.github.mytv.box.spider.SpiderKind
import com.github.mytv.box.spider.SpiderSpecs
import com.github.mytv.box.spider.SpiderVodSource
import com.github.mytv.box.spider.SpiderVodSourceProvider
import com.github.mytv.box.tvbox.LocalRequest
import com.github.mytv.box.tvbox.Site
import com.github.mytv.box.tvbox.SourceEnv
import com.github.mytv.box.tvbox.TvBoxConfig
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Python 组件（Chaquopy + pyramid）的端到端检查：本地样例（离线，覆盖 5 元组代理 / 占位符 / 依赖）与一个真实公开 `.py` 源。
 * 组件当普通应用装上，[PythonComponent] 从自己的安装包与原生库目录加载（app 里则是下载后从私有目录加载）。
 */
@RunWith(AndroidJUnit4::class)
class PythonRealSourceTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    private val engine = PythonComponent(
        context,
        context.applicationInfo.sourceDir,
        context.applicationInfo.nativeLibraryDir,
        File(context.filesDir, "python-test").path,
    )
    private val provider = SpiderVodSourceProvider(context, client, engine)
    private val env = SourceEnv(TvBoxConfig(), "", client)

    @Test
    fun localPyramidSpider() = runBlocking {
        val dir = File(context.filesDir, "pytest").apply { mkdirs() }
        File(dir, "dep_helper.py").writeText(
            """
            from base.spider import Spider
            class Spider(Spider):
                def init(self, extend=""):
                    self.ext = extend
                def hello(self):
                    return "dep:" + str(self.extend)
            """.trimIndent(),
        )
        File(dir, "py_local.py").writeText(
            """
            #coding=utf-8
            import json, sys
            sys.path.append('..')
            from base.spider import Spider
            import lxml, ujson, pyquery, jsonpath, cachetools, Crypto, bs4
            from base.htmlParser import jsoup
            class Spider(Spider):
                def getName(self):
                    return "本地样例"
                def getDependence(self):
                    return ["dep_helper"]
                def init(self, extend=""):
                    self.deps = extend if isinstance(extend, list) else []
                def homeContent(self, filter):
                    return {"class": [{"type_id": "1", "type_name": "电影"}], "list": [{"vod_id": "v1", "vod_name": self.deps[0].hello() if self.deps else "无依赖"}]}
                def categoryContent(self, tid, pg, filter, extend):
                    return {"page": int(pg), "pagecount": 3, "list": [{"vod_id": "v" + tid, "vod_name": "分类" + tid + json.dumps(extend, ensure_ascii=False)}]}
                def detailContent(self, ids):
                    return {"list": [{"vod_id": ids[0], "vod_name": "详情", "vod_play_from": "线路", "vod_play_url": "第1集${'$'}ep1"}]}
                def searchContent(self, key, quick, pg="1"):
                    return {"list": [{"vod_id": "s", "vod_name": key + "-" + str(pg)}]}
                def playerContent(self, flag, id, vipFlags):
                    return {"parse": 0, "url": "http://127.0.0.1:UndCover/proxy?do=py&id=" + id, "header": {"User-Agent": "py"}}
                def localProxy(self, param):
                    if param.get("type") == "b64":
                        return [200, "image/png", "aGVsbG8=", {"X-From": "py"}, 1]
                    return [200, "text/plain", "id=" + param.get("id", ""), None]
                def isVideoFormat(self, url):
                    return url.endswith(".m3u8")
                def manualVideoCheck(self):
                    return True
            """.trimIndent(),
        )
        val site = Site(key = "py_local", name = "本地 py", type = 3, api = "file://" + File(dir, "py_local.py").absolutePath)
        assertEquals(SpiderKind.PY, SpiderSpecs.kindOf(site))
        assertTrue(provider.supports(site))
        val source = provider.create(site, env) as SpiderVodSource
        try {
            val home = source.home()
            log("本地 py 首页：${home.classes.map { it.typeName }} ${home.items.map { it.vodName }}")
            assertEquals("电影", home.classes.single().typeName)
            assertTrue(home.items.single().vodName.startsWith("dep:")) // 依赖插件实例传进了 init
            val page = source.category("1", 2, mapOf("area" to "大陆"))
            assertEquals(2, page.page)
            assertEquals("分类1{\"area\": \"大陆\"}", page.items.single().vodName)
            assertEquals("关键词-2", source.search("关键词", false, 2).items.single().vodName)
            val detail = source.detail("v1")!!
            val play = source.play(detail.lines.single().flag, detail.lines.single().episodes.single().url)
            log("本地 py 播放：${play.url} ${play.headers}")
            assertTrue(play.url.startsWith("http://127.0.0.1:") && play.url.endsWith("/proxy?do=py&id=ep1"))
            assertEquals("py", play.headers["User-Agent"])
            assertTrue(source.manualVideoCheck())
            assertTrue(source.isVideoFormat("http://a/b.m3u8"))

            val text = provider.proxyRoute.handle(LocalRequest("GET", "/proxy", mapOf("do" to "py", "id" to "42"), emptyMap()))!!
            assertEquals("id=42", text.body!!.readBytes().toString(Charsets.UTF_8))
            val image = provider.proxyRoute.handle(LocalRequest("GET", "/proxy", mapOf("do" to "py", "siteKey" to "py_local", "type" to "b64"), emptyMap()))!!
            assertEquals("image/png", image.mimeType)
            assertEquals("py", image.headers["X-From"])
            assertEquals("hello", image.body!!.readBytes().toString(Charsets.UTF_8))
        } finally {
            source.close()
        }
    }

    @Test
    fun localHelperModuleAndNewSdk() = runBlocking {
        val dir = File(context.filesDir, "pytest-helper").apply { mkdirs() }
        File(dir, "M3U8Filter.py").writeText(
            """
            def clean(url):
                return url.replace("ad/", "")
            """.trimIndent(),
        )
        File(dir, "py_helper.py").writeText(
            """
            from base.spider import Spider as BaseSpider
            import M3U8Filter
            class Spider(BaseSpider):
                def getDependence(self):
                    return ["M3U8Filter"]
                def init(self, extend=""):
                    self.adfilter = self.loadModule("M3U8Filter")
                def homeContent(self, filter):
                    return {"class": [], "list": [{"vod_id": "v1", "vod_name": self.adfilter.clean("http://x/ad/a.m3u8")}]}
                def playerContent(self, flag, id, vipFlags):
                    return {"parse": 0, "url": self.proxyUrl({"id": str(id)})}
                def action(self, action):
                    self.local.set("k", {"a": 1})
                    saved = self.local.get("k")
                    self.local.delete("k")
                    self.net.cached("k", {"ttl": 60000}, lambda: {"v": 1})
                    cached = self.net.peek("k")
                    self.net.clearCache("k")
                    return {"local": saved, "deleted": self.local.get("k"), "cached": cached,
                            "page": self.page([1, 2, 3], 2, 2)}
            """.trimIndent(),
        )
        val site = Site(key = "py_helper", name = "本地模块", type = 3, api = "file://" + File(dir, "py_helper.py").absolutePath)
        val source = provider.create(site, env) as SpiderVodSource
        try {
            val home = source.home()
            assertEquals("http://x/a.m3u8", home.items.single().vodName)
            val play = source.play("line", "1", emptyList())
            assertTrue(play.url.startsWith("http://127.0.0.1:"))
            assertTrue(play.url.contains("/proxy?"))
            assertTrue(play.url.contains("do=py"))
            assertTrue(play.url.contains("siteKey=py_helper"))
            assertTrue(play.url.contains("id=1"))
            val action = org.json.JSONObject(source.action("x")!!)
            assertEquals(1, action.getJSONObject("local").getInt("a"))
            assertTrue(action.isNull("deleted"))
            assertEquals(1, action.getJSONObject("cached").getInt("v"))
            assertEquals(3, action.getJSONObject("page").getJSONArray("list").getInt(0))
        } finally {
            source.close()
        }
    }

    @Test
    fun publicPyramidSpider() = runBlocking {
        val site = Site(key = "py_cctv", name = "央视", type = 3, api = CCTV)
        val source = provider.create(site, env)
        try {
            val home = source.home()
            log("CCTV 首页：${home.classes.size} 个分类 ${home.classes.take(5).map { it.typeName }}")
            val cls = home.classes.first()
            val page = source.category(cls.typeId, 1)
            log("CCTV 分类「${cls.typeName}」：${page.items.size} 条 ${page.items.take(3).map { it.vodName }}")
            val detail = source.detail(page.items.first().vodId)!!
            val line = detail.lines.first()
            log("CCTV 详情「${detail.vodName}」：${line.flag} ${line.episodes.size} 集")
            val play = source.play(line.flag, line.episodes.first().url)
            log("CCTV 播放「${line.episodes.first().name}」→ ${play.url.take(160)} parse=${play.needsParse}")
            assertTrue(play.url.isNotEmpty())
        } finally {
            source.close()
        }
    }

    private fun log(msg: String) {
        Log.i("SpiderReal", msg)
    }

    private companion object {
        const val CCTV = "https://raw.githubusercontent.com/Dong-learn9/TVBox-zyjk/main/py/py_cctv.py"
    }
}
