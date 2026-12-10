package com.github.mytv.box.spider

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.github.mytv.box.tvbox.ConfigDocument
import com.github.mytv.box.tvbox.LocalRequest
import com.github.mytv.box.tvbox.SourceEnv
import com.github.mytv.box.tvbox.TvBoxConfigLoader
import com.github.mytv.box.tvbox.VodSource
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/**
 * 真实公开源的端到端检查（需要联网）：用 :tvbox 解析公开配置，再用 [SpiderVodSourceProvider] 跑
 * 首页 → 分类 → 详情 → 播放。结果写进 logcat（tag `SpiderReal`）。
 *
 * 公开源随时可能失效，所以每类准备几个候选站点，**每类至少一个跑通**即算通过。
 */
@RunWith(AndroidJUnit4::class)
class RealSourcesTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private val provider = SpiderVodSourceProvider(context, client)

    private fun env(url: String): SourceEnv = runBlocking {
        val doc = TvBoxConfigLoader(client).load(url)
        val config = (doc as? ConfigDocument.Single)?.config ?: error("不是单仓配置：$url")
        log("配置 $url：${config.sites.size} 个站点，spider=${config.spider}")
        SourceEnv(config, url, client)
    }

    /**
     * jinenge 的 jar 带 ARM-only 的加固 .so（`assets/ftyguard_v7/v8.so`，x86_64 模拟器上 dlopen 失败），
     * 所以先试纯 dex 的 jar（a736240087/tvbox 的 cc.jar、通用.jar），最后才试 jinenge。
     */
    @Test
    fun jarSpiders() {
        val passed = ArrayList<String>()
        for ((url, keys) in listOf(
            A2 to listOf("csp_Dm84", "csp_Anime1", "csp_Kuaikan", "csp_Zxzj", "Lib", "csp_77", "少儿教育"),
            A1 to listOf("csp_Kuaikan", "csp_Nmys", "csp_Auete", "荐片", "csp_xifan", "少儿"),
            JINENGE to listOf("Dm84", "Anime1", "厂长"),
        )) {
            if (passed.size >= 2) break
            val env = runCatching { env(url) }.getOrElse { log("配置不可用：$url ${it.message}"); continue }
            passed += tryCandidates(env, keys, SpiderKind.JAR, 2 - passed.size)
            // jar 的静态 Proxy（csp_Proxy 约定 do=ck 回 ok）走一遍 /proxy 路由
            val ck = provider.proxyRoute.handle(LocalRequest("GET", "/proxy", mapOf("do" to "ck"), emptyMap()))
            log("JAR /proxy?do=ck → ${ck?.status} ${ck?.body?.readBytes()?.toString(Charsets.UTF_8)?.take(40)}")
            provider.destroyAll()
        }
        assertTrue("没有一个 jar 站点跑通", passed.isNotEmpty())
    }

    @Test
    fun jsSpiders() {
        val passed = ArrayList<String>()
        for ((url, keys) in listOf(
            JINENGE to listOf("dr_兔小贝", "TX", "AQY", "YK", "MG"),
            A1 to listOf("drpy_js_360影视", "儿童", "drpy_哔哩", "drpy_js_310直播", "厂长"),
            A2 to listOf("drpy_js_花猫TV", "drpy_js_子子影视", "douban"),
        )) {
            if (passed.size >= 3) break
            val env = runCatching { env(url) }.getOrElse { log("配置不可用：$url ${it.message}"); continue }
            passed += tryCandidates(env, keys, SpiderKind.JS, 3 - passed.size)
            provider.destroyAll()
        }
        assertTrue("没有一个 JS / drpy2 站点跑通", passed.isNotEmpty())
    }

    private fun tryCandidates(env: SourceEnv, keys: List<String>, kind: SpiderKind, want: Int): List<String> {
        val passed = ArrayList<String>()
        for (key in keys) {
            val site = env.config.sites.firstOrNull { it.key == key } ?: continue
            if (SpiderSpecs.kindOf(site) != kind || !provider.supports(site)) continue
            val source = provider.create(site, env)
            val started = System.currentTimeMillis()
            try {
                runBlocking { walk(source, env) }
                passed += key
                log("✔ [$key] 通过，用时 ${System.currentTimeMillis() - started} ms")
                if (passed.size >= want) break
            } catch (t: Throwable) {
                log("✘ [$key] ${t.javaClass.simpleName}: ${t.message}")
                Log.w(TAG, t)
            } finally {
                source.close()
            }
        }
        log("$kind 通过：$passed")
        return passed
    }

    private suspend fun walk(source: VodSource, env: SourceEnv) {
        val name = "[${source.site.key}]"
        val home = source.home()
        log("$name 首页：${home.classes.size} 个分类 ${home.classes.take(6).map { it.typeName }}，推荐 ${home.items.size} 条 ${home.items.take(3).map { it.vodName }}，筛选 ${home.filters.size} 组")
        val cls = home.classes.firstOrNull { !it.folder } ?: home.classes.firstOrNull()
        val page = if (cls != null) source.category(cls.typeId, 1) else null
        if (page != null) log("$name 分类「${cls?.typeName}」第 ${page.page}/${page.pageCount} 页：${page.items.size} 条 ${page.items.take(3).map { it.vodName }}")
        val item = (page?.items.orEmpty() + home.items).firstOrNull { !it.isFolder } ?: error("首页与分类都没有可看的条目")
        val detail = source.detail(item.vodId) ?: error("详情为空：${item.vodId}")
        log("$name 详情「${detail.vodName}」：${detail.lines.size} 条线路 ${detail.lines.map { "${it.flag}(${it.episodes.size})" }.take(4)}")
        val line = detail.lines.firstOrNull { it.episodes.isNotEmpty() } ?: error("详情没有剧集")
        val ep = line.episodes.first()
        val play = source.play(line.flag, ep.url, env.config.flags)
        log("$name 播放「${ep.name}」→ url=${play.url.take(160)} parse=${play.needsParse} jx=${play.jx} headers=${play.headers.keys} 画质=${play.qualities.size} 字幕=${play.subtitles.size}")
        check(play.url.isNotEmpty()) { "播放地址为空" }
    }

    private fun log(msg: String) {
        Log.i(TAG, msg)
        println("$TAG: $msg")
    }

    companion object {
        const val TAG = "SpiderReal"
        const val JINENGE = "https://jinenge.us.kg/app/tvbox/tvbox.json"
        const val A1 = "https://raw.githubusercontent.com/a736240087/tvbox/main/1.json"
        const val A2 = "https://raw.githubusercontent.com/a736240087/tvbox/main/2.json"
    }
}
