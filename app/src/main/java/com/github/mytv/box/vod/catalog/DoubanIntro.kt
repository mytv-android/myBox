package com.github.mytv.box.vod.catalog

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 豆瓣条目简介（S24 精选 Hero）：榜单接口不带简介，这里按片名 + 年份查 subject_suggest，
 * 再用 subject_abstract 取 intro；取不到时静默失败，Hero 只显示片名与评分。
 *
 * 结果按「片名|年份」缓存（LRU 64），与 S21 的限速策略一致：只在切换 Hero 时按需请求。
 */
object DoubanIntro {
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"
    private const val MISSING = "-"

    private val cache = object : LinkedHashMap<String, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 64
    }

    suspend fun find(okHttp: OkHttpClient, title: String, year: Int?): String? = withContext(Dispatchers.IO) {
        val name = title.trim().takeIf { it.isNotEmpty() } ?: return@withContext null
        val key = "$name|${year ?: ""}"
        synchronized(cache) { cache[key] }?.let { return@withContext if (it == MISSING) null else it }
        val text = runCatching { lookup(okHttp, name, year) }.getOrNull()
        synchronized(cache) { cache[key] = text ?: MISSING }
        text
    }

    private fun lookup(okHttp: OkHttpClient, name: String, year: Int?): String? {
        val client = okHttp.newBuilder().callTimeout(8, TimeUnit.SECONDS).build()
        val suggest = get(client, "https://movie.douban.com/j/subject_suggest?q=" + URLEncoder.encode(name, "UTF-8"))
            ?: return null
        val root = runCatching { JSONArray(suggest) }.getOrNull() ?: return null
        var fallback: String? = null
        for (i in 0 until root.length()) {
            val o = root.optJSONObject(i) ?: continue
            val candidateTitle = o.optString("title").trim()
            if (!sameTitle(candidateTitle, name)) continue
            val candidateYear = o.optString("year").trim().toIntOrNull()
            if (year != null && candidateYear != null && candidateYear != year) continue
            val id = o.optString("id").trim().takeIf { it.isNotEmpty() } ?: continue
            val intro = abstract(client, id) ?: continue
            if (candidateYear == year || year == null) return intro
            if (fallback == null) fallback = intro
        }
        return fallback
    }

    private fun sameTitle(candidate: String, name: String): Boolean {
        if (candidate.equals(name, ignoreCase = true)) return true
        val a = candidate.replace(Regex("[\\s·:：\\-—_()（）]"), "")
        val b = name.replace(Regex("[\\s·:：\\-—_()（）]"), "")
        return a.isNotEmpty() && b.isNotEmpty() && (a == b || a.contains(b) || b.contains(a))
    }

    private fun abstract(client: OkHttpClient, id: String): String? {
        val json = get(client, "https://movie.douban.com/j/subject_abstract?subject_id=$id")
        val intro = json
            ?.let { runCatching { JSONObject(it).optJSONObject("subject")?.optString("intro") }.getOrNull() }
            ?.let(::strip)
            ?.takeIf { it.isNotEmpty() }
        if (intro != null) return intro
        val html = get(client, "https://movie.douban.com/subject/$id/") ?: return null
        val match = Regex("<span[^>]*property=\"v:summary\"[^>]*>([\\s\\S]*?)</span>").find(html) ?: return null
        return strip(match.groupValues[1]).takeIf { it.isNotEmpty() }
    }

    private fun get(client: OkHttpClient, url: String): String? = runCatching {
        val request = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Referer", "https://movie.douban.com/")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .build()
        client.newCall(request).execute().use { response -> if (response.isSuccessful) response.body.string() else null }
    }.getOrNull()

    private fun strip(text: String): String = text
        .replace(Regex("<[^>]+>"), "")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace(Regex("[\\s　]+"), " ")
        .trim()
}
