package com.mytv.box.vod

import com.mytv.box.tvbox.VodItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 首页推荐 › 豆瓣热播（设定键 `home_rec = 0`，规范 §5.8.0）：取豆瓣「热门」电影和电视剧各一页，交替排在首页。
 * 豆瓣条目在任何站点都没有 id，卡片的 vodId 写成 `msearch:片名`（TVBox 的约定），点开走全站搜索。
 */
object DoubanHot {
    const val SEARCH_PREFIX = "msearch:"
    const val TITLE = "豆瓣热播"

    private const val TAG_HOT = "%E7%83%AD%E9%97%A8" // 「热门」
    val urls: List<String> = listOf("movie", "tv").map { type ->
        "https://movie.douban.com/j/search_subjects?type=$type&tag=$TAG_HOT&page_limit=30&page_start=0"
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun isSearch(item: VodItem): Boolean = item.vodId.startsWith(SEARCH_PREFIX)

    /** 解析 `search_subjects`（`subjects`）或 `new_search_subjects`（`data`）的返回；不认识的格式返回空表。 */
    fun parse(body: String): List<VodItem> {
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return emptyList()
        val list = (root["subjects"] ?: root["data"]) as? JsonArray ?: return emptyList()
        return list.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val title = o.str("title")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val rate = o.str("rate")?.takeIf { it.isNotBlank() && it != "0" }
            val episodes = o.str("episodes_info")?.takeIf { it.isNotBlank() }
            VodItem(
                vodId = SEARCH_PREFIX + title,
                vodName = title,
                vodPic = o.str("cover")?.takeIf { it.startsWith("http") },
                vodRemarks = listOfNotNull(rate?.let { "豆瓣 $it" }, episodes).joinToString(" · ").ifEmpty { null },
            )
        }
    }

    /** 电影、电视剧交替合并，同名只留一个。 */
    fun merge(lists: List<List<VodItem>>): List<VodItem> {
        val out = LinkedHashMap<String, VodItem>()
        val max = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until max) for (l in lists) l.getOrNull(i)?.let { out.putIfAbsent(it.vodName, it) }
        return out.values.toList()
    }

    /** 请求豆瓣；两页都失败时抛出最后一个错误。 */
    suspend fun fetch(okHttp: OkHttpClient): List<VodItem> = withContext(Dispatchers.IO) {
        val http = okHttp.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()
        val results = coroutineScope {
            urls.map { url ->
                async {
                    runCatching {
                        val req = Request.Builder().url(url)
                            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36")
                            .header("Referer", "https://movie.douban.com/")
                            .build()
                        http.newCall(req).execute().use { r ->
                            if (!r.isSuccessful) error("豆瓣返回 HTTP ${r.code}")
                            parse(r.body.string())
                        }
                    }
                }
            }.map { it.await() }
        }
        val ok = results.mapNotNull { it.getOrNull() }
        if (ok.isEmpty()) throw results.firstNotNullOf { it.exceptionOrNull() }
        merge(ok)
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.content
}
