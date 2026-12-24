@file:OptIn(ExperimentalSerializationApi::class)

package com.github.mytv.box.tvbox

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.decodeHex
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

object TvBoxConfigParser {

    /** 与 TVBox 一致的宽松反序列化设置；app 侧缓存/恢复配置模型时也可以直接用它。 */
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
        allowTrailingComma = true
        allowComments = true
    }

    /** 规范 §3.8：只有这些键的字符串值参与相对路径解析（`ext` 对象见 [resolveExt]）；`header` 下的值不递归。 */
    private val PATH_KEYS = setOf(
        "spider", "jar", "api", "ext", "url", "sourceUrl", "playUrl", "wallpaper", "epg", "logo",
    )
    private val HEADER_KEYS = setOf("header", "headers")

    private val MARKER = Regex("[A-Za-z0-9]{8}\\*\\*")
    private val BASE64_TEXT = Regex("^[A-Za-z0-9+/=_\\-\\s]+$")
    private val HEX_TEXT = Regex("^[0-9A-Fa-f]+$")
    private const val MAX_DECODE_DEPTH = 4

    // ------------------------------------------------------------------------------------------
    // decodeText
    // ------------------------------------------------------------------------------------------

    /** Turn raw downloaded bytes into JSON text: strip BOM, decode plain base64, decode image-embedded configs
     *  (text after the `**` marker in a jpg/png is base64), strip // and /* */ comments outside strings.
     *
     *  另外按规范 §3.1.1 的顺序容错：`2423` 开头的 AES-CBC 密文；带 `;pk;` 密钥（[key]）的 AES-ECB 密文。
     *  无法识别时原样返回（去注释后），由 [parse] 给出错误。 */
    fun decodeText(raw: ByteArray, key: String? = null): String = decode(raw, key, 0)

    private fun decode(raw: ByteArray, key: String?, depth: Int): String {
        val text = bytesToText(raw)
        val cleaned = stripComments(text).trim()
        if (looksLikeJson(cleaned) || depth >= MAX_DECODE_DEPTH) return cleaned
        val trimmed = text.trim()

        // 1) 图片/文本里嵌入的 `xxxxxxxx**<base64>`
        extractMarked(raw, key, depth)?.let { return it }
        // 2) `2423` 开头的专用 CBC
        if (trimmed.startsWith("2423")) {
            runCatching { cbc(trimmed) }.getOrNull()?.let { plain ->
                val decoded = decode(plain.toByteArray(Charsets.UTF_8), key, depth + 1)
                if (looksLikeJson(decoded)) return decoded
            }
        }
        // 3) `;pk;` 密钥 → AES-ECB
        if (!key.isNullOrEmpty() && HEX_TEXT.matches(trimmed)) {
            runCatching { ecb(trimmed, key) }.getOrNull()?.let { plain ->
                val decoded = decode(plain.toByteArray(Charsets.UTF_8), null, depth + 1)
                if (looksLikeJson(decoded)) return decoded
            }
        }
        // 4) 整段 base64
        if (trimmed.length >= 8 && BASE64_TEXT.matches(trimmed)) {
            decodeBase64Lenient(trimmed)?.let { bytes ->
                val decoded = decode(bytes, key, depth + 1)
                if (looksLikeJson(decoded)) return decoded
            }
        }
        return cleaned
    }

    private fun extractMarked(raw: ByteArray, key: String?, depth: Int): String? {
        // ISO-8859-1 是逐字节映射，图片二进制不会把后面的 ASCII 尾巴搅乱
        val latin = String(raw, Charsets.ISO_8859_1)
        for (match in MARKER.findAll(latin)) {
            val payload = latin.substring(match.range.last + 1)
            val bytes = decodeBase64Lenient(payload) ?: continue
            val decoded = decode(bytes, key, depth + 1)
            if (looksLikeJson(decoded)) return decoded
        }
        return null
    }

    private fun looksLikeJson(text: String): Boolean = text.startsWith("{") || text.startsWith("[")

    private fun bytesToText(raw: ByteArray): String {
        val (charset, offset) = when {
            raw.size >= 3 && raw[0] == 0xEF.toByte() && raw[1] == 0xBB.toByte() && raw[2] == 0xBF.toByte() ->
                Charsets.UTF_8 to 3
            raw.size >= 2 && raw[0] == 0xFE.toByte() && raw[1] == 0xFF.toByte() -> Charsets.UTF_16BE to 2
            raw.size >= 2 && raw[0] == 0xFF.toByte() && raw[1] == 0xFE.toByte() -> Charsets.UTF_16LE to 2
            else -> Charsets.UTF_8 to 0
        }
        return String(raw, offset, raw.size - offset, charset).removePrefix("﻿")
    }

    /** 去掉字符串外的 `//`、`/* */` 注释与行首 `#` 注释（双引号、单引号字符串都识别）。 */
    internal fun stripComments(text: String): String {
        val sb = StringBuilder(text.length)
        var i = 0
        var quote = 0.toChar()
        var lineStart = true
        while (i < text.length) {
            if (quote == 0.toChar() && lineStart) {
                val c = text[i]
                if (c == '#') {
                    while (i < text.length && text[i] != '\n') i++
                    continue
                }
                if (c != ' ' && c != '\t' && c != '\r' && c != '\n') lineStart = false
            }
            if (text[i] == '\n') lineStart = true
            val c = text[i]
            if (quote != 0.toChar()) {
                sb.append(c)
                if (c == '\\' && i + 1 < text.length) {
                    sb.append(text[i + 1])
                    i += 2
                    continue
                }
                if (c == quote) quote = 0.toChar()
                i++
                continue
            }
            when {
                c == '"' || c == '\'' -> {
                    quote = c
                    sb.append(c)
                    i++
                }
                c == '/' && i + 1 < text.length && text[i + 1] == '/' -> {
                    while (i < text.length && text[i] != '\n') i++
                }
                c == '/' && i + 1 < text.length && text[i + 1] == '*' -> {
                    val end = text.indexOf("*/", i + 2)
                    i = if (end < 0) text.length else end + 2
                    sb.append(' ')
                }
                else -> {
                    sb.append(c)
                    i++
                }
            }
        }
        return sb.toString()
    }

    /** 宽容的 base64：标准/URL-safe 字母表，忽略空白与杂字符，补齐可省略的 `=`。 */
    internal fun decodeBase64Lenient(text: String): ByteArray? {
        val filtered = buildString(text.length) {
            for (c in text) if (c.isLetterOrDigit() && c.code < 128 || c == '+' || c == '/' || c == '-' || c == '_') append(c)
        }
        if (filtered.isEmpty()) return null
        return filtered.decodeBase64()?.toByteArray()?.takeIf { it.isNotEmpty() }
    }

    /** `2423` 专用 CBC（规范 §3.1.1；与 FongMi `Decoder.cbc` 等价）。 */
    private fun cbc(data: String): String {
        val decoded = String(data.decodeHex().toByteArray(), Charsets.ISO_8859_1).lowercase()
        val key = padKey(decoded.substring(decoded.indexOf("$#") + 2, decoded.indexOf("#$")))
        val iv = padKey(decoded.substring(decoded.length - 13))
        val body = data.substring(data.indexOf("2324") + 4, data.length - 26)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(iv.toByteArray(Charsets.UTF_8)),
        )
        return String(cipher.doFinal(body.decodeHex().toByteArray()), Charsets.UTF_8)
    }

    /** `url;pk;key` → AES-ECB，key 右补 `0` 到 16 字节。 */
    private fun ecb(data: String, key: String): String {
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(padKey(key).toByteArray(Charsets.UTF_8), "AES"))
        return String(cipher.doFinal(data.decodeHex().toByteArray()), Charsets.UTF_8)
    }

    private fun padKey(key: String): String = when {
        key.length < 16 -> key.padEnd(16, '0')
        key.length == 16 || key.length == 24 || key.length == 32 -> key
        else -> key.take(16)
    }

    // ------------------------------------------------------------------------------------------
    // parse
    // ------------------------------------------------------------------------------------------

    /** Parse JSON text; resolve relative urls ("./x", "../x", "/x") in spider/api/ext/jar/lives/parses/wallpaper against baseUrl.
     *  失败时抛 [TvBoxException]。 */
    fun parse(text: String, baseUrl: String): ConfigDocument {
        val parsed = try {
            LenientJson.parse(text)
        } catch (e: LenientJsonException) {
            throw TvBoxException(if (text.isBlank()) "配置内容为空" else "配置不是有效的 JSON：${e.message}", e)
        }
        // 宽松模式下 HTML 错误页之类会被读成一个裸字符串
        if (parsed is JsonPrimitive) throw TvBoxException("配置不是有效的 JSON（内容以「${text.trim().take(20)}」开头）")
        val root = if (baseUrl.isBlank()) parsed else resolveTree(parsed, baseUrl.trim())

        if (root is JsonArray) {
            val depots = parseDepots(root)
            if (depots.isNotEmpty()) return ConfigDocument.Depots(depots)
            throw TvBoxException("配置格式不正确：不是 TVBox 配置")
        }
        val obj = root as? JsonObject ?: throw TvBoxException("配置格式不正确：不是 TVBox 配置")

        parseDepots(obj["urls"]).takeIf { it.isNotEmpty() }?.let { return ConfigDocument.Depots(it) }
        parseDepots(obj["storeHouse"]).takeIf { it.isNotEmpty() }?.let { return ConfigDocument.Depots(it) }

        val includes = ArrayList<ConfigInclude>()
        val wallpapers = parseWallpapers(obj["wallpaper"])
        val config = TvBoxConfig(
            spider = obj["spider"].primitiveContent()?.trim()?.takeIf(String::isNotEmpty),
            wallpaper = wallpapers.firstOrNull(),
            sites = (obj["sites"] as? JsonArray).orEmpty().mapNotNull(::parseSite),
            lives = parseLives(obj["lives"]),
            parses = (obj["parses"] as? JsonArray).orEmpty().mapNotNull(::parseParse),
            flags = obj["flags"].toStringList(),
            ads = obj["ads"].toStringList(),
            wallpapers = wallpapers,
            logo = obj["logo"].primitiveContent()?.trim()?.takeIf(String::isNotEmpty),
            notice = parseNotice(obj["notice"]),
            rules = parseExtras(KEY_RULES, obj[KEY_RULES], baseUrl, includes),
            hosts = obj["hosts"].toStringList(),
            doh = parseExtras(KEY_DOH, obj[KEY_DOH], baseUrl, includes),
            headers = parseExtras(KEY_HEADERS, obj[KEY_HEADERS], baseUrl, includes),
            proxy = parseExtras(KEY_PROXY, obj[KEY_PROXY], baseUrl, includes),
            ijk = (obj["ijk"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { o -> decodeItem(IjkGroup.serializer(), o) } },
            epg = obj["epg"].primitiveContent()?.trim()?.takeIf(String::isNotEmpty),
            danmaku = parseDanmaku(obj["danmaku"]),
            assrt = (obj["assrt"] as? JsonObject)?.str("api", "url", "token") ?: obj["assrt"].primitiveContent()?.trim()?.takeIf(String::isNotEmpty),
            jarCache = obj["jarCache"].toBooleanLenient() ?: true,
            includes = includes,
        )
        if (config.sites.isEmpty() && config.lives.isEmpty() && config.parses.isEmpty() && config.spider == null) {
            // 服务端常用 {"msg":"订阅已过期"} 之类的提示代替配置
            obj.str("msg", "message")?.let { throw TvBoxException("配置提示：$it") }
        }
        return ConfigDocument.Single(config)
    }

    private fun resolveTree(element: JsonElement, base: String): JsonElement = when (element) {
        is JsonObject -> JsonObject(
            element.mapValues { (k, v) ->
                when (k) {
                    in HEADER_KEYS -> v
                    "ext" -> if (v is JsonPrimitive) resolveValue(v, base) else resolveExt(v, base)
                    in PATH_KEYS -> resolveValue(v, base)
                    else -> resolveTree(v, base)
                }
            },
        )
        is JsonArray -> JsonArray(element.map { resolveTree(it, base) })
        else -> element
    }

    private fun resolveValue(value: JsonElement, base: String): JsonElement = when (value) {
        is JsonPrimitive -> if (value.isString) JsonPrimitive(UrlResolver.resolve(base, value.content.trim())) else value
        is JsonArray -> JsonArray(value.map { resolveValue(it, base) })
        is JsonObject -> resolveTree(value, base)
    }

    /**
     * `ext` 是对象时，里面的键名由各爬虫自己定（`{"json":"./json/课堂.json"}`、`{"rule":"../r.js"}`）：
     * 不看键名，`./`、`../` 开头的一律相对配置解析（TVBox 是把整份配置里的 `"./` 全部替换）。
     * `/` 开头的可能是接口路径，仍然只对 [PATH_KEYS] 里的键解析。
     */
    private fun resolveExt(value: JsonElement, base: String, key: String? = null): JsonElement = when (value) {
        is JsonObject -> JsonObject(value.mapValues { (k, v) -> if (k in HEADER_KEYS) v else resolveExt(v, base, k) })
        is JsonArray -> JsonArray(value.map { resolveExt(it, base, key) })
        is JsonPrimitive -> {
            val text = value.content.trim()
            if (value.isString && (key in PATH_KEYS || text.startsWith("./") || text.startsWith("../"))) resolveValue(value, base) else value
        }
    }

    private fun parseDepots(element: JsonElement?): List<Depot> {
        val array = element as? JsonArray ?: return emptyList()
        return array.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val url = obj.str("url", "sourceUrl") ?: return@mapNotNull null
            // 参考仓库的多仓列表里混着广告文字，只保留像地址的条目
            if (!url.contains("://")) return@mapNotNull null
            Depot(name = obj.str("name", "sourceName") ?: url, url = url)
        }.distinctBy { it.url }
    }

    /** 壁纸三种写法（规范 §3.7）：逗号分隔字符串、字符串数组、`[{"url"}]`；对象单项也接受。 */
    private fun parseWallpapers(element: JsonElement?): List<String> = when (element) {
        is JsonPrimitive -> element.toStringList()
        is JsonArray -> element.mapNotNull { item ->
            when (item) {
                is JsonObject -> item.str("url")
                else -> item.primitiveContent()?.trim()?.takeIf(String::isNotEmpty)
            }
        }
        is JsonObject -> listOfNotNull(element.str("url"))
        null -> emptyList()
    }.distinct()

    private fun parseSite(element: JsonElement): Site? {
        val obj = element as? JsonObject ?: return null
        val key = obj.str("key") ?: obj.str("name") ?: obj.str("api") ?: return null
        val site = decodeItem(Site.serializer(), JsonObject(obj + ("key" to JsonPrimitive(key)))) ?: return null
        return if (site.name.isBlank()) site.copy(name = site.key) else site
    }

    /** `notice`：字符串，或 `{"msg"|"text"|"content"|"notice"}` 对象。 */
    private fun parseNotice(element: JsonElement?): String? = when (element) {
        is JsonObject -> element.str("msg", "text", "content", "notice")
        else -> element.primitiveContent()?.trim()?.takeIf(String::isNotEmpty)
    }

    /** `danmaku`：接口地址字符串，或 `{"api"|"url"}` 对象。 */
    private fun parseDanmaku(element: JsonElement?): String? = when (element) {
        is JsonObject -> element.str("api", "url")
        else -> element.primitiveContent()?.trim()?.takeIf(String::isNotEmpty)
    }

    /**
     * `lives[]`（规范 §6.1）：
     * - 源描述符（形态 A）逐项解析；
     * - 内联分组（形态 B，`{"group","channels"}`）合并成一个 [Live]，原始数组放进 [Live.groups]；
     * - 内联分组里的频道地址全是 `proxy://` 的（经典「redirect」写法，形态 C）→ 每个频道变成一个以该地址为 [Live.url] 的源。
     */
    private fun parseLives(element: JsonElement?): List<Live> {
        val array = element as? JsonArray ?: return emptyList()
        val out = ArrayList<Live>()
        val inline = ArrayList<JsonElement>()
        var inlineIndex = -1
        for (item in array) {
            val obj = item as? JsonObject ?: continue
            if (isInlineGroup(obj)) {
                val redirects = proxyRedirects(obj)
                if (redirects.isNotEmpty()) {
                    out += redirects
                    continue
                }
                if (inlineIndex < 0) inlineIndex = out.size
                inline += obj
                continue
            }
            parseLive(obj)?.let(out::add)
        }
        if (inline.isNotEmpty()) out.add(inlineIndex, Live(name = INLINE_LIVE_NAME, groups = JsonArray(inline)))
        return out
    }

    private fun isInlineGroup(obj: JsonObject): Boolean =
        obj.containsKey("channels") && obj["url"].primitiveContent().isNullOrBlank() && obj["api"].primitiveContent().isNullOrBlank()

    private fun proxyRedirects(group: JsonObject): List<Live> {
        val channels = (group["channels"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        if (channels.isEmpty()) return emptyList()
        val lives = channels.map { channel ->
            val urls = channel["urls"].toStringList().ifEmpty { channel["url"].toStringList() }
            val first = urls.firstOrNull()?.substringBefore('$')?.trim().orEmpty()
            if (!first.startsWith("proxy://", ignoreCase = true)) return emptyList()
            Live(name = channel.str("name") ?: group.str("group") ?: INLINE_LIVE_NAME, url = first)
        }
        return lives
    }

    private fun parseLive(obj: JsonObject): Live? {
        val live = decodeItem(Live.serializer(), obj) ?: return null
        // 没有地址、不是爬虫、也没有内联分组 → 无从拉取
        if (live.url.isBlank() && live.api.isNullOrBlank() && live.type != 3 && live.groups == null) return null
        val ua = live.ua ?: obj["header"].toHeaderMap().entries.firstOrNull { it.key.equals("User-Agent", true) }?.value
        return live.copy(ua = ua)
    }

    /**
     * `rules` / `doh` / `headers` / `proxy`：数组里的对象按各自模型解析，字符串当外部 JSON 记进 [includes]
     * （规范 §3.1.1 第 4 条）；单个对象当一项；整个值是字符串时同样当外部引用。
     */
    @Suppress("UNCHECKED_CAST")
    private fun <T> parseExtras(key: String, element: JsonElement?, baseUrl: String, includes: MutableList<ConfigInclude>): List<T> {
        val out = ArrayList<T>()
        fun include(value: String) {
            val url = UrlResolver.resolve(baseUrl, value.trim())
            if (url.isNotBlank()) includes += ConfigInclude(key, url)
        }
        fun item(obj: JsonObject) {
            when (key) {
                KEY_RULES -> decodeItem(SniffRule.serializer(), obj)?.let { out += it as T }
                KEY_DOH -> decodeItem(Doh.serializer(), obj)?.takeIf { it.url.isNotBlank() || it.name.isNotBlank() }?.let { out += it as T }
                KEY_PROXY -> decodeItem(ProxyRule.serializer(), obj)?.takeIf { it.urls.isNotEmpty() }?.let { out += it as T }
                KEY_HEADERS -> hostHeaders(obj).forEach { out += it as T }
            }
        }
        when (element) {
            is JsonArray -> for (child in element) {
                when (child) {
                    is JsonObject -> item(child)
                    is JsonPrimitive -> if (child.isString) child.content.takeIf(String::isNotBlank)?.let(::include)
                    else -> Unit
                }
            }
            is JsonObject -> item(element)
            is JsonPrimitive -> if (element.isString) element.content.takeIf(String::isNotBlank)?.let(::include)
            null -> Unit
        }
        return out
    }

    /**
     * `headers` 的几种写法：`{"host","header":{…}}`（FongMi）；`{"域名":{…}}` 映射；
     * 只有字符串值的对象 = 对所有主机生效的全局请求头。
     */
    private fun hostHeaders(obj: JsonObject): List<HostHeader> {
        if (obj.containsKey("header") || obj.containsKey("host")) {
            return listOfNotNull(decodeItem(HostHeader.serializer(), obj)?.takeIf { it.header.isNotEmpty() })
        }
        if (obj.values.all { it is JsonPrimitive }) {
            return listOf(HostHeader(host = "*", header = obj.toHeaderMap())).filter { it.header.isNotEmpty() }
        }
        return obj.mapNotNull { (host, value) ->
            value.toHeaderMap().takeIf { it.isNotEmpty() }?.let { HostHeader(host = host.trim(), header = it) }
        }
    }

    /**
     * 把拉到的外部 JSON（[include]）合并进 [config]：文本可以是数组，也可以是带同名键的对象
     * （`{"rules":[…]}`）或单个对象；其中的相对路径与再次出现的字符串以外部文件自身地址为基准。
     * 解析失败时原样返回 [config]。
     */
    fun mergeInclude(config: TvBoxConfig, include: ConfigInclude, text: String): TvBoxConfig {
        val parsed = runCatching { LenientJson.parse(text) }.getOrNull() ?: return config
        if (parsed is JsonPrimitive) return config
        val root = resolveTree(parsed, include.url)
        val element = (root as? JsonObject)?.get(include.key) ?: root
        val nested = ArrayList<ConfigInclude>()
        return when (include.key) {
            KEY_RULES -> config.copy(rules = config.rules + parseExtras<SniffRule>(KEY_RULES, element, include.url, nested))
            KEY_DOH -> config.copy(doh = config.doh + parseExtras<Doh>(KEY_DOH, element, include.url, nested))
            KEY_HEADERS -> config.copy(headers = config.headers + parseExtras<HostHeader>(KEY_HEADERS, element, include.url, nested))
            KEY_PROXY -> config.copy(proxy = config.proxy + parseExtras<ProxyRule>(KEY_PROXY, element, include.url, nested))
            else -> return config
        }.let { it.copy(includes = it.includes + nested) }
    }

    private fun parseParse(element: JsonElement): Parse? {
        val obj = element as? JsonObject ?: return null
        val parse = decodeItem(Parse.serializer(), obj) ?: return null
        return if (parse.name.isBlank() && parse.url.isBlank()) null else parse
    }

    /** 单条解析失败只丢弃该条（规范 §3.1「解析失败的降级行为」）。 */
    private fun <T> decodeItem(serializer: KSerializer<T>, obj: JsonObject): T? =
        runCatching { json.decodeFromJsonElement(serializer, normalize(obj, serializer.descriptor)) }.getOrNull()

    /**
     * 按目标类型规整宽松字段：`"2"`/`2.0`/`true` → Int，读不出的 Int 去掉（回落默认值）；
     * 字符串字段接受数字；`List<String>` 字段接受逗号分隔的字符串；`Boolean` 接受 `1`/`"true"`；
     * `Map<String, String>` 接受字符串化的 JSON；嵌套对象与对象列表递归规整，坏项丢弃。
     */
    private fun normalize(obj: JsonObject, descriptor: SerialDescriptor): JsonObject {
        val out = LinkedHashMap<String, JsonElement>(obj)
        for (index in 0 until descriptor.elementsCount) {
            val name = descriptor.getElementName(index)
            val value = obj[name] ?: continue
            val normalized = normalizeValue(value, descriptor.getElementDescriptor(index))
            if (normalized != null) out[name] = normalized else out.remove(name)
        }
        return JsonObject(out)
    }

    private fun normalizeValue(value: JsonElement, descriptor: SerialDescriptor): JsonElement? = when (descriptor.kind) {
        PrimitiveKind.INT, PrimitiveKind.SHORT, PrimitiveKind.BYTE -> value.toIntLenient()?.let(::JsonPrimitive)
        PrimitiveKind.LONG -> value.toLongLenient()?.let(::JsonPrimitive)
        PrimitiveKind.BOOLEAN -> value.toBooleanLenient()?.let(::JsonPrimitive)
        PrimitiveKind.STRING -> value.primitiveContent()?.let(::JsonPrimitive)
        StructureKind.LIST -> {
            val element = descriptor.getElementDescriptor(0)
            if (element.kind == PrimitiveKind.STRING) {
                JsonArray(value.toStringList().map(::JsonPrimitive))
            } else {
                val items = when (value) {
                    is JsonArray -> value
                    is JsonObject -> listOf(value)
                    else -> emptyList()
                }
                JsonArray(items.mapNotNull { normalizeValue(it, element) })
            }
        }
        StructureKind.MAP ->
            if (descriptor.getElementDescriptor(1).kind == PrimitiveKind.STRING) {
                JsonObject(value.toHeaderMap().mapValues { JsonPrimitive(it.value) })
            } else {
                value as? JsonObject
            }
        StructureKind.CLASS -> (value as? JsonObject)?.let { normalize(it, descriptor) }
        else -> value.takeUnless { it is JsonNull }
    }

    private const val KEY_RULES = "rules"
    private const val KEY_DOH = "doh"
    private const val KEY_HEADERS = "headers"
    private const val KEY_PROXY = "proxy"

    /** 形态 B 内联分组合并后的源名称。 */
    const val INLINE_LIVE_NAME = "直播"
}
