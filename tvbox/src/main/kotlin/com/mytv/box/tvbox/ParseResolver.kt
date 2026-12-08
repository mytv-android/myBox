package com.mytv.box.tvbox

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Resolve a needsParse target with the config's parses: type 1 = JSON parse (GET parse.url + url, read "url" and optional "header"/"headers"/"user-agent"). Returns null when nothing can resolve it (type 0 web sniffing is done later by the app with a WebView).
 *
 *  顺序（规范 §5.2 / §5.6，FongMi `ParseJob.setParse`）：
 *  1. 不需要解析 → 原样返回；
 *  2. 站点 `playUrl = "json:<接口>"` → 只用该接口；`"parse:<名称>"` → 只用同名解析（type 1 才能在这里解）；
 *     其它非空 `playUrl` 是网页嗅探前缀 → 返回 null；
 *  3. 否则依次尝试配置里的 type 1 解析：`ext.flag` 限定了平台的只用于对应 flag，一个都对不上时退回全部 type 1。 */
class ParseResolver(private val client: OkHttpClient) {

    /** 单个解析接口最多等这么久，避免一个挂掉的接口拖住整条链。 */
    private val http: OkHttpClient by lazy {
        if (client.callTimeoutMillis > 0) client else client.newBuilder().callTimeout(PARSE_TIMEOUT_SECONDS, TimeUnit.SECONDS).build()
    }

    suspend fun resolve(target: PlayTarget, parses: List<Parse>): PlayTarget? {
        if (!target.needsParse) return target
        val directive = target.playUrl.trim()
        when {
            directive.startsWith(JSON_PREFIX) -> {
                return jsonParse(Parse(name = "json", type = 1, url = directive.removePrefix(JSON_PREFIX).trim()), target)
            }
            directive.startsWith(PARSE_PREFIX) -> {
                val name = directive.removePrefix(PARSE_PREFIX).trim()
                val parse = parses.firstOrNull { it.name == name } ?: return null
                return if (parse.type == 1) jsonParse(parse, target) else null
            }
            directive.isNotEmpty() -> return null
        }
        for (parse in candidates(target.flag, parses, type = 1)) {
            jsonParse(parse, target)?.let { return it }
        }
        return null
    }

    /**
     * 交给 WebView 嗅探时依次尝试的页面地址（type 0 嗅探由 app 完成）：
     * 站点普通 `playUrl` 前缀 → `playUrl + url`；`parse:<名称>` 指向 type 0 → `parse.url + url`；
     * 否则是 type 0 解析页（按 flag 过滤）+ 原始页面本身。[vipFlags] 是配置顶层 `flags`：
     * 命中时解析页优先，否则原始页面优先（FongMi `isUseParse` 的取舍）。
     */
    fun sniffUrls(target: PlayTarget, parses: List<Parse>, vipFlags: List<String> = emptyList()): List<String> {
        if (!target.needsParse) return emptyList()
        val directive = target.playUrl.trim()
        when {
            directive.startsWith(JSON_PREFIX) -> return listOf(target.url)
            directive.startsWith(PARSE_PREFIX) -> {
                val name = directive.removePrefix(PARSE_PREFIX).trim()
                val parse = parses.firstOrNull { it.name == name && it.type == 0 && it.url.isNotBlank() }
                return listOf(if (parse != null) parse.url.trim() + target.url else target.url)
            }
            directive.isNotEmpty() -> return listOf(directive + target.url)
        }
        val pages = candidates(target.flag, parses, type = 0).map { it.url.trim() + target.url }
        val vip = vipFlags.any { it.equals(target.flag, ignoreCase = true) }
        return (if (vip) pages + target.url else listOf(target.url) + pages).distinct()
    }

    private fun candidates(flag: String, parses: List<Parse>, type: Int): List<Parse> {
        val typed = parses.filter { it.type == type && isUsableUrl(it.url) }
        if (flag.isBlank()) return typed
        val matched = typed.filter { parse ->
            val flags = parseFlags(parse.ext)
            flags.isEmpty() || flags.any { it.equals(flag, ignoreCase = true) }
        }
        return matched.ifEmpty { typed }
    }

    private suspend fun jsonParse(parse: Parse, target: PlayTarget): PlayTarget? {
        val requestUrl = (parse.url.trim() + target.url).toHttpUrlOrNull() ?: return null
        val headers = parse.header.toHeaderMap() + ((parse.ext as? JsonObject)?.get("header").toHeaderMap())
        val body = attempt { http.fetch(Http.request(requestUrl, headers)) }.getOrNull() ?: return null
        if (!body.isSuccessful) return null
        val root = attempt { LenientJson.parse(body.text()) }.getOrNull() as? JsonObject ?: return null
        val data = root["data"] as? JsonObject
        val url = (data?.str("url") ?: root.str("url"))?.trim().orEmpty()
        if (!isPlayable(url)) return null
        // 接口原样回显输入地址 = 没解出来
        if (url == target.url && !MediaUrls.isMediaUrl(url)) return null
        return PlayTarget(
            url = url,
            headers = responseHeaders(root) + (data?.let(::responseHeaders) ?: emptyMap()),
            needsParse = false,
            flag = target.flag,
        )
    }

    /** `header`/`headers` 对象（或字符串化的 JSON），加上顶层的 `user-agent`/`referer`/`cookie`。 */
    private fun responseHeaders(obj: JsonObject): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        out += obj["header"].toHeaderMap()
        out += obj["headers"].toHeaderMap()
        for ((key, value) in obj) {
            val canonical = TOP_LEVEL_HEADERS[key.lowercase()] ?: continue
            val content = value.primitiveContent()?.trim()?.takeIf(String::isNotEmpty) ?: continue
            out[canonical] = content
        }
        return out
    }

    private fun parseFlags(ext: JsonElement?): List<String> = when (ext) {
        is JsonObject -> ext["flag"].toStringList()
        else -> emptyList()
    }

    private fun isUsableUrl(url: String): Boolean {
        val u = url.trim().lowercase()
        return u.startsWith("http://") || u.startsWith("https://")
    }

    private fun isPlayable(url: String): Boolean {
        val u = url.lowercase()
        return u.startsWith("http://") || u.startsWith("https://") || MediaUrls.isMediaUrl(url)
    }

    private companion object {
        const val JSON_PREFIX = "json:"
        const val PARSE_PREFIX = "parse:"
        const val PARSE_TIMEOUT_SECONDS = 15L
        val TOP_LEVEL_HEADERS = mapOf("user-agent" to "User-Agent", "referer" to "Referer", "cookie" to "Cookie")
    }
}
