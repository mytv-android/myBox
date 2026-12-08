@file:OptIn(ExperimentalSerializationApi::class)

package com.mytv.box.tvbox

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

    /** 规范 §3.8：只有这些键的字符串值参与相对路径解析；`header` 下的值不递归。 */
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

        val config = TvBoxConfig(
            spider = obj["spider"].primitiveContent()?.trim()?.takeIf(String::isNotEmpty),
            wallpaper = parseWallpaper(obj["wallpaper"]),
            sites = (obj["sites"] as? JsonArray).orEmpty().mapNotNull(::parseSite),
            lives = (obj["lives"] as? JsonArray).orEmpty().mapNotNull(::parseLive),
            parses = (obj["parses"] as? JsonArray).orEmpty().mapNotNull(::parseParse),
            flags = obj["flags"].toStringList(),
            ads = obj["ads"].toStringList(),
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

    private fun parseDepots(element: JsonElement?): List<Depot> {
        val array = element as? JsonArray ?: return emptyList()
        return array.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val url = obj.str("url", "sourceUrl") ?: return@mapNotNull null
            // 参考仓库的多仓列表里混着广告文字，只保留像地址的条目
            if (!url.contains("://")) return@mapNotNull null
            Depot(name = obj.str("name", "sourceName") ?: url, url = url)
        }
    }

    private fun parseWallpaper(element: JsonElement?): String? = when (element) {
        is JsonPrimitive -> element.primitiveContent()?.split(',')?.map(String::trim)?.firstOrNull(String::isNotEmpty)
        is JsonArray -> element.firstNotNullOfOrNull { item ->
            when (item) {
                is JsonObject -> item.str("url")
                else -> item.primitiveContent()?.trim()?.takeIf(String::isNotEmpty)
            }
        }
        is JsonObject -> element.str("url")
        null -> null
    }

    private fun parseSite(element: JsonElement): Site? {
        val obj = element as? JsonObject ?: return null
        val key = obj.str("key") ?: obj.str("name") ?: obj.str("api") ?: return null
        val site = decodeItem(Site.serializer(), JsonObject(obj + ("key" to JsonPrimitive(key)))) ?: return null
        return if (site.name.isBlank()) site.copy(name = site.key) else site
    }

    private fun parseLive(element: JsonElement): Live? {
        val obj = element as? JsonObject ?: return null
        val live = decodeItem(Live.serializer(), obj) ?: return null
        // 形态 B（内联 group/channels）与爬虫直播没有可拉取的地址，这一层不支持
        if (live.url.isBlank()) return null
        val ua = live.ua ?: obj["header"].toHeaderMap().entries.firstOrNull { it.key.equals("User-Agent", true) }?.value
        return live.copy(ua = ua)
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
     * 字符串字段接受数字；`List<String>` 字段接受逗号分隔的字符串。
     */
    private fun normalize(obj: JsonObject, descriptor: SerialDescriptor): JsonObject {
        val out = LinkedHashMap<String, JsonElement>(obj)
        for (index in 0 until descriptor.elementsCount) {
            val name = descriptor.getElementName(index)
            val value = obj[name] ?: continue
            val element = descriptor.getElementDescriptor(index)
            when (element.kind) {
                PrimitiveKind.INT, PrimitiveKind.LONG, PrimitiveKind.SHORT, PrimitiveKind.BYTE -> {
                    val number = value.toIntLenient()
                    if (number != null) out[name] = JsonPrimitive(number) else out.remove(name)
                }
                PrimitiveKind.STRING -> {
                    val content = value.primitiveContent()
                    if (content != null) out[name] = JsonPrimitive(content) else out.remove(name)
                }
                StructureKind.LIST -> out[name] = JsonArray(value.toStringList().map(::JsonPrimitive))
                else -> if (value is JsonNull) out.remove(name)
            }
        }
        return JsonObject(out)
    }
}
