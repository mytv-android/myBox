package com.github.mytv.box.tvbox

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.util.Base64
import java.util.concurrent.TimeUnit

/** Resolve a needsParse target with the config's parses: type 1 = JSON parse (GET parse.url + url, read "url" and optional "header"/"headers"/"user-agent"). Returns null when nothing can resolve it (type 0 web sniffing is done later by the app with a WebView).
 *
 *  顺序（规范 §5.2 / §5.6，FongMi `ParseJob.setParse`）：
 *  1. 不需要解析 → 原样返回；
 *  2. 站点 `playUrl = "json:<接口>"` → 只用该接口；`"parse:<名称>"` → 只用同名解析（type 1 才能在这里解）；
 *     其它非空 `playUrl` 是网页嗅探前缀 → 返回 null；
 *  3. 否则依次尝试配置里的 type 1 解析：`ext.flag` 限定了平台的只用于对应 flag，一个都对不上时退回全部 type 1。 */
class ParseResolver(
    private val client: OkHttpClient,
    /** JAR 内的 `Json{key}` / `Mix{key}` 解析器（type 2 / 3），由 app 的爬虫层提供；没有时这两类解析直接失败。 */
    private val extension: ParseExtension? = null,
) {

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

    // ------------------------------------------------------------------------------------------
    // 完整的解析流程（规范 §5.6）：plan → execute，界面可以逐步展示、计时、跳过（设计稿 s11）
    // ------------------------------------------------------------------------------------------

    /**
     * 自动选择时依次尝试的解析步骤（每一步交给 [execute]）：
     * 1. 站点 `playUrl` 指令：`json:<接口>` → 只有这一个 type 1；`parse:<名称>` → 只有同名解析；
     *    其它非空前缀 → 一个以前缀为地址的网页解析；
     * 2. 否则：type 1（按 `ext.flag` 过滤，规则同 [resolve]）→ type 2 / 3 扩展 → 网页嗅探。网页嗅探里
     *    [vipFlags] 命中 flag 时 type 0 解析页优先，否则原始页面（[ORIGINAL_PAGE]，`url` 为空）优先。
     *
     * 不需要解析时返回空列表。type 4（自动）不在计划里 —— 用户在解析列表里选中它时直接 [execute] 即可。
     */
    fun plan(target: PlayTarget, parses: List<Parse>, vipFlags: List<String> = emptyList()): List<Parse> {
        if (!target.needsParse) return emptyList()
        val directive = target.playUrl.trim()
        when {
            directive.startsWith(JSON_PREFIX) ->
                return listOf(Parse(name = "json", type = 1, url = directive.removePrefix(JSON_PREFIX).trim()))
            directive.startsWith(PARSE_PREFIX) -> {
                val name = directive.removePrefix(PARSE_PREFIX).trim()
                return listOf(parses.firstOrNull { it.name == name } ?: ORIGINAL_PAGE)
            }
            directive.isNotEmpty() -> return listOf(Parse(name = SITE_PARSE_NAME, type = 0, url = directive))
        }
        val json = candidates(target.flag, parses, type = 1)
        val ext = parses.filter { (it.type == 2 || it.type == 3) && it.url.isNotBlank() }.let { typed ->
            if (target.flag.isBlank()) typed else typed.filter { matchesFlag(it, target.flag) }.ifEmpty { typed }
        }
        val web = candidates(target.flag, parses, type = 0)
        val vip = vipFlags.any { it.equals(target.flag, ignoreCase = true) }
        return json + ext + if (vip) web + ORIGINAL_PAGE else listOf(ORIGINAL_PAGE) + web
    }

    /**
     * 用 [parse] 解析一次：
     * - type 0 → [ParseOutcome.Sniff]（一个页面：`extUrl(parse) + url`，[ORIGINAL_PAGE] 是原始页面）；
     * - type 1 → `GET extUrl(parse) + url`（`ext` 以 `cat_ext` 传给接口），读 `url`/`data.url` 与请求头；
     * - type 2 → [ParseExtension.jsonExt]：`jxs` = 全部 type 1 解析的 名称 → 地址；
     * - type 3 → [ParseExtension.mixExt]：`jxs` = 全部 type 0 / 1 解析的 名称 → `{type, ext, url}`；
     * - type 4 → 自动（god）：所有 type 1 并发，第一个成功的赢；都失败时返回所有 type 0 页面的**并发**嗅探。
     *
     * 扩展返回的 JSON 里 `parse == 1` 表示地址还要嗅探，同样返回 [ParseOutcome.Sniff]。
     * 网络错误不抛出，返回 [ParseOutcome.Failed]；协程取消照常传播。
     */
    suspend fun execute(parse: Parse, target: PlayTarget, parses: List<Parse> = emptyList()): ParseOutcome = when (parse.type) {
        0 -> ParseOutcome.Sniff(listOf(sniffPage(parse, target)))
        1 -> jsonParse(parse.copy(url = extUrl(parse)), target)?.let { ParseOutcome.Resolved(it, parse) }
            ?: ParseOutcome.Failed(parse, "解析接口没有返回可播放地址")
        2 -> jsonExt(parse, target, parses)
        3 -> mixExt(parse, target, parses)
        4 -> god(parse, target, parses)
        else -> ParseOutcome.Failed(parse, "不支持的解析类型 ${parse.type}")
    }

    /**
     * 按 [plan] 依次 [execute]，第一个 [ParseOutcome.Resolved] 直接返回；网页嗅探步骤合并成一个
     * [ParseOutcome.Sniff]（按计划顺序）交给 app 的 WebView；什么都没有时返回 [ParseOutcome.Failed]。
     * [onStep] 在每一步开始前回调（界面显示步骤用）。
     */
    suspend fun resolveAll(
        target: PlayTarget,
        parses: List<Parse>,
        vipFlags: List<String> = emptyList(),
        onStep: (Parse) -> Unit = {},
    ): ParseOutcome {
        if (!target.needsParse) return ParseOutcome.Resolved(target, null)
        val pages = ArrayList<SniffPage>()
        var lastFailure: ParseOutcome.Failed? = null
        for (step in plan(target, parses, vipFlags)) {
            onStep(step)
            when (val outcome = execute(step, target, parses)) {
                is ParseOutcome.Resolved -> return outcome
                is ParseOutcome.Sniff -> pages += outcome.pages
                is ParseOutcome.Failed -> lastFailure = outcome
            }
        }
        if (pages.isNotEmpty()) return ParseOutcome.Sniff(pages.distinctBy { it.url })
        return lastFailure ?: ParseOutcome.Failed(null, "没有可用的解析")
    }

    private fun sniffPage(parse: Parse, target: PlayTarget): SniffPage {
        if (parse.url.isBlank()) return SniffPage(target.url, target.headers, target.click, parse.name)
        val headers = parse.header.toHeaderMap() + ((parse.ext as? JsonObject)?.get("header").toHeaderMap())
        return SniffPage(extUrl(parse) + target.url, headers, parse.click ?: target.click, parse.name)
    }

    private suspend fun jsonExt(parse: Parse, target: PlayTarget, parses: List<Parse>): ParseOutcome {
        val ext = extension ?: return ParseOutcome.Failed(parse, "Json 扩展解析需要爬虫支持")
        val jxs = LinkedHashMap<String, String>()
        for (p in parses) if (p.type == 1 && p.url.isNotBlank()) jxs[p.name] = extUrl(p)
        val text = attempt { ext.jsonExt(parse.url.trim(), jxs, target.url) }.getOrNull()
        return outcomeFromJson(parse, target, text)
    }

    private suspend fun mixExt(parse: Parse, target: PlayTarget, parses: List<Parse>): ParseOutcome {
        val ext = extension ?: return ParseOutcome.Failed(parse, "Mix 扩展解析需要爬虫支持")
        val jxs = LinkedHashMap<String, Map<String, String>>()
        for (p in parses) {
            if ((p.type == 0 || p.type == 1) && p.url.isNotBlank()) {
                jxs[p.name] = mapOf("type" to p.type.toString(), "ext" to (p.ext?.toString() ?: "{}"), "url" to localUrl(p.url.trim()))
            }
        }
        val text = attempt { ext.mixExt(parse.url.trim(), jxs, parse.name, target.flag, target.url) }.getOrNull()
        return outcomeFromJson(parse, target, text)
    }

    private fun outcomeFromJson(parse: Parse, target: PlayTarget, text: String?): ParseOutcome {
        val root = text?.let { attempt { LenientJson.parse(it) }.getOrNull() } as? JsonObject
            ?: return ParseOutcome.Failed(parse, "扩展解析没有结果")
        val data = root["data"] as? JsonObject
        val url = (data?.str("url") ?: root.str("url"))?.trim().orEmpty()
        val headers = responseHeaders(root) + (data?.let(::responseHeaders) ?: emptyMap())
        if (url.isEmpty()) return ParseOutcome.Failed(parse, "扩展解析没有返回地址")
        if (root.int("parse") == 1 || data?.int("parse") == 1) {
            return ParseOutcome.Sniff(listOf(SniffPage(url, headers, target.click, parse.name)))
        }
        if (!isPlayable(url) || (url == target.url && !MediaUrls.isMediaUrl(url))) {
            return ParseOutcome.Failed(parse, "扩展解析没有返回可播放地址")
        }
        return ParseOutcome.Resolved(PlayTarget(url = url, headers = headers, needsParse = false, flag = target.flag), parse)
    }

    /** 自动解析（FongMi `Parse.god`）：type 1 并发竞速，失败则把 type 0 全部交给 WebView 并发嗅探。 */
    private suspend fun god(god: Parse, target: PlayTarget, parses: List<Parse>): ParseOutcome {
        val jsons = candidates(target.flag, parses, type = 1)
        if (jsons.isNotEmpty()) {
            val winner = coroutineScope {
                val result = CompletableDeferred<Pair<PlayTarget, Parse>?>()
                val jobs = jsons.map { p ->
                    launch { jsonParse(p.copy(url = extUrl(p)), target)?.let { result.complete(it to p) } }
                }
                launch {
                    jobs.joinAll()
                    result.complete(null)
                }
                val value = result.await()
                coroutineContext.cancelChildren()
                value
            }
            if (winner != null) return ParseOutcome.Resolved(winner.first, winner.second)
        }
        val webs = candidates(target.flag, parses, type = 0)
        if (webs.isEmpty()) return ParseOutcome.Failed(god, "没有可用的解析")
        return ParseOutcome.Sniff(webs.map { sniffPage(it, target) }, concurrent = true)
    }

    private fun matchesFlag(parse: Parse, flag: String): Boolean {
        val flags = parseFlags(parse.ext)
        return flags.isEmpty() || flags.any { it.equals(flag, ignoreCase = true) }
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

    companion object {
        private const val JSON_PREFIX = "json:"
        private const val PARSE_PREFIX = "parse:"
        private const val PARSE_TIMEOUT_SECONDS = 15L
        private val TOP_LEVEL_HEADERS = mapOf("user-agent" to "User-Agent", "referer" to "Referer", "cookie" to "Cookie")
        private const val SITE_PARSE_NAME = "站点解析"

        /** 自动解析的名称（规范 §5.6：`parses` 非空时客户端在索引 0 插入 `{"name":"自动","type":4}`）。 */
        const val GOD_NAME = "自动"

        /** 自动解析项。 */
        val GOD: Parse = Parse(name = GOD_NAME, type = 4)

        /** [plan] 里代表「直接嗅探原始页面」的步骤（type 0、url 为空）。 */
        val ORIGINAL_PAGE: Parse = Parse(name = "原始页面", type = 0)

        /** 解析选择列表：非空时在最前面插入 [GOD]（已有 type 4 时不重复插入）。 */
        fun withGod(parses: List<Parse>): List<Parse> =
            if (parses.isEmpty() || parses.any { it.type == 4 }) parses else listOf(GOD) + parses

        /**
         * 解析地址的实际前缀（FongMi `Parse.extUrl`）：`proxy://` 换成本地代理；地址含 `?` 且 `ext` 有 `flag`/`header` 时，
         * 在 `?` 之后插入 `cat_ext=<URL_SAFE_BASE64(ext)>&`（规范 §3.5；插在前面是为了不破坏末尾的 `url=` 拼接）。
         */
        fun extUrl(parse: Parse): String {
            val url = localUrl(parse.url.trim())
            val index = url.indexOf('?')
            val ext = parse.ext as? JsonObject
            if (index < 0 || ext == null) return url
            val compact = buildMap {
                ext["flag"]?.let { put("flag", it) }
                ext["header"]?.let { put("header", it) }
            }
            if (compact.isEmpty()) return url
            val encoded = Base64.getUrlEncoder().encodeToString(JsonObject(compact).toString().toByteArray(Charsets.UTF_8))
            return url.substring(0, index + 1) + "cat_ext=" + encoded + "&" + url.substring(index + 1)
        }

        /** `proxy://xxx` → `http://127.0.0.1:<port>/proxy?xxx`（规范 §3.5）；其它原样返回。 */
        fun localUrl(url: String): String =
            if (url.startsWith("proxy://", ignoreCase = true)) LocalEndpoint.proxyUrl() + "?" + url.substring("proxy://".length) else url

        /**
         * `SpiderApi.webParse(url, flag)`（规范 §4.3.3.1 / §9.4）：
         * `proxy://go=SuperParse&flag=<flag>&url=<URL_SAFE_BASE64(url)>`（`URL_SAFE | NO_WRAP`，保留 `=` 填充）。
         */
        fun webParse(url: String, flag: String?): String =
            "proxy://go=SuperParse&flag=" + (flag ?: "") + "&url=" +
                Base64.getUrlEncoder().encodeToString(url.toByteArray(Charsets.UTF_8))

        /**
         * 解开 [webParse] 生成的地址（`proxy://` 或本地代理 `…/proxy?go=SuperParse…` 两种写法），
         * 返回 (页面地址, flag)；不是 SuperParse 地址时返回 null。
         */
        fun decodeWebParse(url: String): Pair<String, String>? {
            val query = when {
                url.startsWith("proxy://", ignoreCase = true) -> url.substring("proxy://".length)
                url.contains("/proxy?") -> url.substringAfter("/proxy?")
                else -> return null
            }
            val params = query.split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
            if (params["go"] != "SuperParse") return null
            val encoded = params["url"]?.let { java.net.URLDecoder.decode(it, "UTF-8") } ?: return null
            val decoded = runCatching { String(Base64.getUrlDecoder().decode(encoded), Charsets.UTF_8) }.getOrNull()
                ?: runCatching { String(Base64.getDecoder().decode(encoded), Charsets.UTF_8) }.getOrNull()
                ?: return null
            return decoded to params["flag"].orEmpty()
        }
    }
}

/** [ParseResolver.execute] 的结果。 */
sealed interface ParseOutcome {
    /** 解析成功；[parse] 是成功的那个解析（不需要解析时为 null）。 */
    data class Resolved(val target: PlayTarget, val parse: Parse?) : ParseOutcome

    /**
     * 需要 WebView 嗅探 [pages]：[concurrent] = false 时依次打开（每页最多 20 秒，第一个命中即停，规范 §5.7），
     * true 时同时打开（自动解析的 SuperParse 行为）。命中判定用 [com.github.mytv.box.tvbox.sniff.Sniffer]。
     */
    data class Sniff(val pages: List<SniffPage>, val concurrent: Boolean = false) : ParseOutcome

    data class Failed(val parse: Parse?, val reason: String) : ParseOutcome
}

/** 一个待嗅探的网页：[headers] 是解析配置的请求头，[click] 是要注入的脚本，[parseName] 用于界面显示。 */
data class SniffPage(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val click: String? = null,
    val parseName: String = "",
)

/**
 * JAR 解析扩展（规范 §5.6 type 2 / 3），由 app 的爬虫层实现，返回 JAR 给出的 JSON 文本：
 * - [jsonExt] ↔ `com.github.catvod.parser.Json<key>.parse(jxs, url)`；
 * - [mixExt] ↔ `com.github.catvod.parser.Mix<key>.parse(jxs, name, flag, url)`。
 * [key] 是 `parses[].url`（如 `Parallel`、`Demo`）。不支持时返回 null。
 */
interface ParseExtension {
    suspend fun jsonExt(key: String, jxs: Map<String, String>, url: String): String?

    suspend fun mixExt(key: String, jxs: Map<String, Map<String, String>>, name: String, flag: String, url: String): String?
}
