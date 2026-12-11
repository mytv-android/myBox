package com.github.mytv.box.spider

import com.github.mytv.box.tvbox.PlayTarget
import com.github.mytv.box.tvbox.Site
import com.github.mytv.box.tvbox.SUB_TYPE_FILTER_KEY
import com.github.mytv.box.tvbox.TvBoxException
import com.github.mytv.box.tvbox.VodDetail
import com.github.mytv.box.tvbox.VodHome
import com.github.mytv.box.tvbox.VodItem
import com.github.mytv.box.tvbox.VodPage
import com.github.mytv.box.tvbox.VodSource
import com.google.gson.Gson
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * CatVodOpen Node 源（`index.js.md5`）里的一个站点。
 *
 * 源由本机的 Node 进程跑起来，站点 `api` 是 `http://127.0.0.1:<port>/spider/<key>/<type>`；
 * 每种操作都是向该地址下的方法 POST 一个 JSON 请求体，响应与 type 3 爬虫同构，统一交给 [SpiderResultParser]：
 * `init` / `home` / `category` / `detail` / `search` / `play`。
 * 请求体同时带几组常见别名（`id`/`ids`、`page`/`pg`、`wd`/`key`、`filters`/`extend`），
 * 因为不同爬虫读的字段名不一致（对齐 CatVodOpen 客户端）。
 */
class NodeVodSource(override val site: Site, client: OkHttpClient) : VodSource {

    private val base = site.api.trim().trimEnd('/')
    /** Node 源只在本机回环地址上，不能走系统/配置里的 HTTP 代理。 */
    private val http: OkHttpClient = client.newBuilder().proxy(java.net.Proxy.NO_PROXY).let { b ->
        site.timeout?.takeIf { it > 0 }?.coerceIn(5, 60)?.let { t ->
            b.connectTimeout(t.toLong(), TimeUnit.SECONDS).readTimeout(t.toLong(), TimeUnit.SECONDS).writeTimeout(t.toLong(), TimeUnit.SECONDS)
        } ?: b
    }.build()
    private val headers: Map<String, String> by lazy { SpiderSpecs.siteHeaders(site) }
    private val ext: String by lazy { SpiderSpecs.extText(site) }
    private val extJson by lazy {
        if (ext.isBlank()) null else runCatching { JsonParser.parseString(ext) }.getOrNull() ?: ext
    }

    private val initLock = Mutex()

    @Volatile
    private var inited = false

    override suspend fun home(): VodHome {
        ensureInit()
        return SpiderResultParser.home(post("home", linkedMapOf()), null, site.categories)
    }

    override suspend fun category(typeId: String, page: Int, filters: Map<String, String>): VodPage {
        ensureInit()
        val pg = page.coerceAtLeast(1)
        val requestType = filters[SUB_TYPE_FILTER_KEY]?.trim()?.takeIf(String::isNotEmpty) ?: typeId
        val extend = filters.filterKeys { it != SUB_TYPE_FILTER_KEY }
        return SpiderResultParser.page(
            post("category", linkedMapOf("id" to requestType, "page" to pg, "filters" to extend, "extend" to extend)),
            pg,
        )
    }

    override suspend fun detail(vodId: String): VodDetail? {
        ensureInit()
        return SpiderResultParser.detail(post("detail", linkedMapOf("id" to vodId, "ids" to listOf(vodId))), vodId)
    }

    override suspend fun search(keyword: String, quick: Boolean): List<VodItem> = search(keyword, quick, 1).items

    suspend fun search(keyword: String, quick: Boolean, page: Int): VodPage {
        ensureInit()
        val pg = page.coerceAtLeast(1)
        return SpiderResultParser.page(post("search", linkedMapOf("wd" to keyword, "key" to keyword, "page" to pg, "pg" to pg)), pg)
    }

    override suspend fun play(flag: String, episodeUrl: String, vipFlags: List<String>): PlayTarget {
        ensureInit()
        val json = post("play", linkedMapOf("id" to episodeUrl, "flag" to flag, "vipFlags" to vipFlags))
        val target = SpiderResultParser.play(json, flag, episodeUrl, vipFlags, site.playUrl, headers)
        if (target.url.isEmpty() && !target.needsParse) {
            throw TvBoxException("「${site.name}」" + (target.message ?: "没有返回播放地址"))
        }
        return target
    }

    /** Node 爬虫的 `init(ext)` 只调一次；失败时下次调用重试。 */
    private suspend fun ensureInit() {
        if (inited) return
        initLock.withLock {
            if (inited) return
            post("init", linkedMapOf<String, Any?>("ext" to extJson, "extend" to extJson))
            inited = true
        }
    }

    private suspend fun post(method: String, body: LinkedHashMap<String, Any?>): String {
        val payload = GSON.toJson(body)
        val request = Request.Builder()
            .url("$base/$method")
            .post(payload.toRequestBody(JSON))
            .headers(okHeaders())
            .build()
        return try {
            runInterruptible(Dispatchers.IO) {
                http.newCall(request).execute().use { res ->
                    val text = res.body.string()
                    if (!res.isSuccessful) throw TvBoxException("「${site.name}」Node 爬虫返回 HTTP ${res.code}${text.take(200).let { if (it.isBlank()) "" else "：$it" }}")
                    text
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: TvBoxException) {
            throw e
        } catch (e: IOException) {
            throw TvBoxException("「${site.name}」Node 源没有响应：${e.message ?: e.javaClass.simpleName}", e)
        }
    }

    private fun okHeaders(): okhttp3.Headers {
        val builder = okhttp3.Headers.Builder()
        headers.forEach { (k, v) -> runCatching { builder.set(k, v) }.onFailure { runCatching { builder.addUnsafeNonAscii(k, v) } } }
        if (headers.keys.none { it.equals("User-Agent", true) }) builder.set("User-Agent", "okhttp/3.12.13")
        return builder.build()
    }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
        val GSON = Gson()
    }
}
