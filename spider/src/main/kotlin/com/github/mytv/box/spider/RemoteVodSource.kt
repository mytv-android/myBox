package com.github.mytv.box.spider

import com.google.gson.Gson
import com.github.mytv.box.tvbox.PlayTarget
import com.github.mytv.box.tvbox.Site
import com.github.mytv.box.tvbox.SUB_TYPE_FILTER_KEY
import com.github.mytv.box.tvbox.TvBoxException
import com.github.mytv.box.tvbox.VodDetail
import com.github.mytv.box.tvbox.VodHome
import com.github.mytv.box.tvbox.VodItem
import com.github.mytv.box.tvbox.VodPage
import com.github.mytv.box.tvbox.VodSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.ByteString.Companion.encodeUtf8
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * type 4 HTTP API 源（规范 §4.6）。请求规则对齐 FongMi `SiteApi`：
 * - 首页：`?filter=true`；
 * - 分类：`?ac=detail&t=<tid>&pg=<pg>&ext=<base64url(json(筛选))>`；
 * - 详情：`?ac=detail&ids=<id>`；
 * - 搜索：`?wd=<kw>&quick=<bool>&extend=`（非第 1 页加 `pg`）；
 * - 播放：`?play=<id>&flag=<flag>`，返回与 `playerContent` 同构；
 * - 站点 `ext` 非空时附加 `extend=<ext>`，超过 1000 字符改为 POST 表单；站点 `header` 随每个请求发送。
 * 返回 JSON 与 type 3 爬虫完全同构，统一交给 [SpiderResultParser]。
 */
class RemoteVodSource(override val site: Site, client: OkHttpClient) : VodSource {

    private val http: OkHttpClient = site.timeout?.takeIf { it > 0 }?.coerceIn(5, 60)?.let { t ->
        client.newBuilder().connectTimeout(t.toLong(), TimeUnit.SECONDS).readTimeout(t.toLong(), TimeUnit.SECONDS).writeTimeout(t.toLong(), TimeUnit.SECONDS).build()
    } ?: client
    private val headers: Map<String, String> by lazy { SpiderSpecs.siteHeaders(site) }
    private val ext: String by lazy { SpiderSpecs.extText(site) }

    override suspend fun home(): VodHome = SpiderResultParser.home(call(linkedMapOf("filter" to "true")), null, site.categories)

    override suspend fun category(typeId: String, page: Int, filters: Map<String, String>): VodPage {
        val pg = page.coerceAtLeast(1)
        // 「分类」组的值是二级分类的 type_id：换作 tid，不混进 extend
        val requestType = filters[SUB_TYPE_FILTER_KEY]?.trim()?.takeIf(String::isNotEmpty) ?: typeId
        val extend = filters.filterKeys { it != SUB_TYPE_FILTER_KEY }
        val params = linkedMapOf(
            "ext" to GSON.toJson(extend).encodeUtf8().base64Url(), // = Android Base64.URL_SAFE | NO_WRAP（保留 = 填充）
            "ac" to "detail",
            "t" to requestType,
            "pg" to pg.toString(),
        )
        return SpiderResultParser.page(call(params), pg)
    }

    override suspend fun detail(vodId: String): VodDetail? =
        SpiderResultParser.detail(call(linkedMapOf("ac" to "detail", "ids" to vodId)), vodId)

    override suspend fun search(keyword: String, quick: Boolean): List<VodItem> = search(keyword, quick, 1).items

    suspend fun search(keyword: String, quick: Boolean, page: Int): VodPage {
        val pg = page.coerceAtLeast(1)
        val params = linkedMapOf("wd" to keyword, "quick" to quick.toString(), "extend" to "")
        if (pg > 1) params["pg"] = pg.toString()
        return SpiderResultParser.page(call(params), pg)
    }

    override suspend fun play(flag: String, episodeUrl: String, vipFlags: List<String>): PlayTarget {
        val json = call(linkedMapOf("play" to episodeUrl, "flag" to flag))
        val target = SpiderResultParser.play(json, flag, episodeUrl, vipFlags, site.playUrl, headers)
        if (target.url.isEmpty() && !target.needsParse) throw TvBoxException("「${site.name}」" + (target.message ?: "没有返回播放地址"))
        return target
    }

    /** type 4 的卡片动作：`action` 本身是地址，GET 它（FongMi 同款）。 */
    override suspend fun action(action: String): String? {
        if (action.toHttpUrlOrNull() == null) return null
        return SpiderResultParser.action(execute(Request.Builder().url(action).headers(okHeaders()).build()))
    }

    private suspend fun call(params: LinkedHashMap<String, String>): String {
        if (ext.isNotEmpty()) params["extend"] = ext
        val base = site.api.trim().toHttpUrlOrNull() ?: throw TvBoxException("「${site.name}」接口地址无效")
        val request = if (ext.length <= 1000) {
            Request.Builder().url(base.newBuilder().apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }.build()).headers(okHeaders()).build()
        } else {
            val form = FormBody.Builder().apply { params.forEach { (k, v) -> add(k, v) } }.build()
            Request.Builder().url(base).headers(okHeaders()).post(form).build()
        }
        return execute(request)
    }

    private suspend fun execute(request: Request): String = try {
        runInterruptible(Dispatchers.IO) {
            http.newCall(request).execute().use { res ->
                if (!res.isSuccessful) throw TvBoxException("「${site.name}」服务器返回 HTTP ${res.code}")
                res.body.string()
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: TvBoxException) {
        throw e
    } catch (e: IOException) {
        throw TvBoxException("「${site.name}」网络错误：${e.message ?: e.javaClass.simpleName}", e)
    }

    private fun okHeaders(): okhttp3.Headers {
        val builder = okhttp3.Headers.Builder()
        headers.forEach { (k, v) -> runCatching { builder.set(k, v) }.onFailure { runCatching { builder.addUnsafeNonAscii(k, v) } } }
        if (headers.keys.none { it.equals("User-Agent", true) }) builder.set("User-Agent", "okhttp/3.12.13")
        return builder.build()
    }

    companion object {
        private val GSON = Gson()
    }
}
