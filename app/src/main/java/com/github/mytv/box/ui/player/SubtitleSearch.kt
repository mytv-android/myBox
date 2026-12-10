package com.github.mytv.box.ui.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder

/**
 * 在线搜索字幕（设计稿 S10「在线搜索」）：
 * - 配置里的 `assrt` 是地址时直接请求它（支持 `{name}` / `{episode}` 占位符）；
 * - 是 token 时走 Assrt 开放接口 `https://api.assrt.net/v1/sub/search`；
 * - 返回 JSON 或结果页 HTML 都能解析，只收带直链的结果。
 *
 * 失败时把原因写进 [SubtitleSearchState.message]，界面直接显示，不静默吞掉。
 */
class SubtitleSearch(private val client: OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun search(assrt: String?, title: String, episode: String?): SubtitleSearchState {
        val name = title.trim()
        if (name.isEmpty()) return SubtitleSearchState(message = "没有片名，没法搜字幕")
        val config = assrt?.trim().orEmpty()
        if (config.isEmpty()) return SubtitleSearchState(message = "当前配置没有字幕搜索接口（assrt）")
        val query = listOfNotNull(name, episode?.takeIf { it.isNotBlank() }).joinToString(" ")
        val url = when {
            config.startsWith("http://", true) || config.startsWith("https://", true) -> buildUrl(config, name, episode.orEmpty())
            else -> "https://api.assrt.net/v1/sub/search?token=${enc(config)}&q=${enc(query)}&cnt=10"
        }
        return withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder().url(url)
                    .header("User-Agent", "myBox")
                    .apply { if (url.contains("assrt.net")) header("Referer", "https://secure.assrt.net/") }
                    .build()
                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext SubtitleSearchState(message = "字幕搜索失败：HTTP ${resp.code}")
                    val body = resp.body.string().take(2 * 1024 * 1024)
                    val hits = parse(body, resp.request.url.toString())
                    if (hits.isEmpty()) SubtitleSearchState(message = "没有找到「$query」的字幕")
                    else SubtitleSearchState(results = hits)
                }
            } catch (e: IOException) {
                SubtitleSearchState(message = "字幕搜索失败：${e.message ?: e.javaClass.simpleName}")
            } catch (e: Exception) {
                SubtitleSearchState(message = "字幕搜索失败：${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    /** 配置给的是地址：有占位符就替换，否则按常见的 `q` / `searchword` 拼查询串。 */
    private fun buildUrl(base: String, title: String, episode: String): String {
        if (base.contains("{name}") || base.contains("{episode}") || base.contains("{title}")) {
            return base.replace("{name}", enc(title))
                .replace("{title}", enc(title))
                .replace("{episode}", enc(episode))
        }
        val key = if (base.contains("assrt.net")) "searchword" else "q"
        val query = listOfNotNull(title, episode.takeIf { it.isNotBlank() }).joinToString(" ")
        val sep = if (base.contains('?')) '&' else '?'
        return base + sep + key + "=" + enc(query)
    }

    private fun parse(body: String, baseUrl: String): List<SubtitleHit> {
        runCatching { json.parseToJsonElement(body) }.getOrNull()?.let { root ->
            val list = findArray(root)
            if (list != null) {
                return list.mapNotNull { item -> hitOf(item as? JsonObject, baseUrl) }.distinctBy { it.url ?: it.title }
            }
        }
        // 结果页 HTML：抓字幕链接
        val regex = Regex("""href=["']([^"']+\.(?:srt|ass|ssa|vtt|zip))["'][^>]*>([^<]{1,120})""", RegexOption.IGNORE_CASE)
        return regex.findAll(body).mapNotNull { m ->
            val href = m.groupValues[1]
            val url = when {
                href.startsWith("http", true) -> href
                href.startsWith("//") -> "https:$href"
                else -> runCatching { baseUrl.toHttpUrl().resolve(href)?.toString() }.getOrNull()
            } ?: return@mapNotNull null
            SubtitleHit(title = m.groupValues[2].trim().ifBlank { url.substringAfterLast('/') }, url = url)
        }.take(20).toList()
    }

    /** 不同接口把数组放在 `subs` / `sub.subs` / `data` 里，都试一遍。 */
    private fun findArray(root: JsonElement): JsonArray? = when (root) {
        is JsonArray -> root
        is JsonObject -> {
            val direct = root["subs"] as? JsonArray ?: root["data"] as? JsonArray ?: root["result"] as? JsonArray
            direct ?: (root["sub"] as? JsonObject)?.let { findArray(it) }
        }
        else -> null
    }

    private fun hitOf(obj: JsonObject?, baseUrl: String): SubtitleHit? {
        if (obj == null) return null
        val title = listOf("native_name", "videoname", "title", "name", "filename", "lang")
            .firstNotNullOfOrNull { key -> (obj[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } }
            ?: return null
        val url = listOf("url", "download", "link", "address")
            .firstNotNullOfOrNull { key -> (obj[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.startsWith("http", true) } }
        val lang = (obj["lang"] as? JsonPrimitive)?.contentOrNull
        val format = listOf("format", "ext", "suffix")
            .firstNotNullOfOrNull { key -> (obj[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } }
        return SubtitleHit(title = title, url = url, lang = lang, format = format)
    }

    private fun enc(text: String): String = URLEncoder.encode(text, "UTF-8")
}
