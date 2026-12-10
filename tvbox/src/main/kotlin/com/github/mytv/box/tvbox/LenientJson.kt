@file:OptIn(ExperimentalSerializationApi::class)

package com.github.mytv.box.tvbox

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonUnquotedLiteral

internal class LenientJsonException(message: String) : RuntimeException(message)

/**
 * 与 Gson lenient 等价的宽松 JSON 读取器（规范 §1.3 / §9.3 第 1、13 条）：
 * 接受 `//`、`/* */`、`#` 注释，单引号字符串，无引号键名与值，尾逗号，`;` 代替 `,`，`=` / `=>` 代替 `:`；
 * 只读取第一个完整值，尾部数据（拼接坏的配置）静默丢弃。
 */
internal object LenientJson {
    fun parse(text: String): JsonElement = Reader(text).readRoot()

    private val NUMBER = Regex("-?(?:0|[1-9]\\d*)(?:\\.\\d+)?(?:[eE][+-]?\\d+)?")
    private const val MAX_DEPTH = 256

    private class Reader(private val s: String) {
        private var i = 0

        fun readRoot(): JsonElement {
            skipWs()
            if (i >= s.length) fail("内容为空")
            return readValue(0)
        }

        private fun readValue(depth: Int): JsonElement {
            if (depth > MAX_DEPTH) fail("嵌套过深")
            skipWs()
            if (i >= s.length) fail("内容意外结束")
            return when (val c = s[i]) {
                '{' -> readObject(depth)
                '[' -> readArray(depth)
                '"', '\'' -> {
                    i++
                    JsonPrimitive(readString(c))
                }
                else -> readLiteral()
            }
        }

        private fun readObject(depth: Int): JsonObject {
            i++ // '{'
            val map = LinkedHashMap<String, JsonElement>()
            while (true) {
                skipWs()
                if (i >= s.length) fail("对象未闭合")
                val c = s[i]
                if (c == '}') {
                    i++
                    return JsonObject(map)
                }
                if (c == ',' || c == ';') { // 多余/尾随分隔符
                    i++
                    continue
                }
                val key = if (c == '"' || c == '\'') {
                    i++
                    readString(c)
                } else {
                    readUnquoted().ifEmpty { fail("无法识别的字符 '$c'") }
                }
                skipWs()
                if (i >= s.length) fail("对象未闭合")
                when (s[i]) {
                    ':' -> i++
                    '=' -> {
                        i++
                        if (i < s.length && s[i] == '>') i++
                    }
                    else -> fail("键 \"$key\" 后缺少冒号")
                }
                map[key] = readValue(depth + 1)
                skipWs()
                if (i >= s.length) fail("对象未闭合")
                when (s[i]) {
                    ',', ';' -> i++
                    '}' -> {
                        i++
                        return JsonObject(map)
                    }
                    else -> fail("对象成员之间缺少逗号")
                }
            }
        }

        private fun readArray(depth: Int): JsonArray {
            i++ // '['
            val list = ArrayList<JsonElement>()
            while (true) {
                skipWs()
                if (i >= s.length) fail("数组未闭合")
                when (s[i]) {
                    ']' -> {
                        i++
                        return JsonArray(list)
                    }
                    ',', ';' -> {
                        i++
                        continue
                    }
                }
                list += readValue(depth + 1)
                skipWs()
                if (i >= s.length) fail("数组未闭合")
                when (s[i]) {
                    ',', ';' -> i++
                    ']' -> {
                        i++
                        return JsonArray(list)
                    }
                    else -> fail("数组元素之间缺少逗号")
                }
            }
        }

        private fun readString(quote: Char): String {
            val sb = StringBuilder()
            while (i < s.length) {
                val c = s[i++]
                when {
                    c == quote -> return sb.toString()
                    c == '\\' && i < s.length -> {
                        when (val e = s[i++]) {
                            'n' -> sb.append('\n')
                            't' -> sb.append('\t')
                            'r' -> sb.append('\r')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'u' -> {
                                val hex = if (i + 4 <= s.length) s.substring(i, i + 4) else ""
                                val code = hex.toIntOrNull(16)
                                if (hex.length == 4 && code != null) {
                                    sb.append(code.toChar())
                                    i += 4
                                } else {
                                    sb.append("\\u")
                                }
                            }
                            else -> sb.append(e) // \" \' \\ \/ 及未知转义：保留字符本身
                        }
                    }
                    else -> sb.append(c)
                }
            }
            fail("字符串未闭合")
        }

        private fun readUnquoted(): String {
            val start = i
            while (i < s.length) {
                val c = s[i]
                if (c.isWhitespace() || c in ",:;={}[]#\"'") break
                if (c == '/' && i + 1 < s.length && (s[i + 1] == '/' || s[i + 1] == '*')) break
                i++
            }
            return s.substring(start, i)
        }

        private fun readLiteral(): JsonElement {
            val c = s[i]
            val text = readUnquoted()
            if (text.isEmpty()) fail("无法识别的字符 '$c'")
            return when {
                text == "true" -> JsonPrimitive(true)
                text == "false" -> JsonPrimitive(false)
                text == "null" -> JsonNull
                NUMBER.matches(text) -> JsonUnquotedLiteral(text)
                else -> JsonPrimitive(text)
            }
        }

        private fun skipWs() {
            while (i < s.length) {
                val c = s[i]
                when {
                    c.isWhitespace() || c == '﻿' -> i++
                    c == '#' -> skipLine()
                    c == '/' && i + 1 < s.length && s[i + 1] == '/' -> skipLine()
                    c == '/' && i + 1 < s.length && s[i + 1] == '*' -> {
                        val end = s.indexOf("*/", i + 2)
                        i = if (end < 0) s.length else end + 2
                    }
                    else -> return
                }
            }
        }

        private fun skipLine() {
            while (i < s.length && s[i] != '\n') i++
        }

        private fun fail(message: String): Nothing {
            // 附上行号，方便用户定位写坏的配置
            val line = s.substring(0, i.coerceAtMost(s.length)).count { it == '\n' } + 1
            throw LenientJsonException("$message（第 $line 行）")
        }
    }
}

// ---- JsonElement 小工具（容忍数字/字符串混用） ----

/** 原始值的文本内容；JsonNull、对象、数组返回 null。 */
internal fun JsonElement?.primitiveContent(): String? =
    (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

/** 依次取第一个非空白的原始值（字符串或数字），trim 后返回。 */
internal fun JsonObject.str(vararg keys: String): String? {
    for (key in keys) {
        val value = this[key].primitiveContent()?.trim()
        if (!value.isNullOrEmpty()) return value
    }
    return null
}

internal fun JsonObject.int(vararg keys: String): Int? {
    for (key in keys) {
        val value = this[key].toIntLenient()
        if (value != null) return value
    }
    return null
}

/** `2`、`"2"`、`"2.0"`、`true`/`false` 都能读成 Int；读不出返回 null。 */
internal fun JsonElement?.toIntLenient(): Int? {
    val content = primitiveContent()?.trim() ?: return null
    if (content.isEmpty()) return null
    content.toIntOrNull()?.let { return it }
    content.toDoubleOrNull()?.let { d ->
        if (d.isFinite() && d >= Int.MIN_VALUE && d <= Int.MAX_VALUE) return d.toInt()
    }
    return when (content.lowercase()) {
        "true" -> 1
        "false" -> 0
        else -> null
    }
}

/** 请求头：对象，或字符串化的 JSON 对象（规范 §5.1 `header`）。 */
internal fun JsonElement?.toHeaderMap(): Map<String, String> {
    val obj = when (this) {
        is JsonObject -> this
        is JsonPrimitive -> if (this is JsonNull) null else runCatching { LenientJson.parse(content) as? JsonObject }.getOrNull()
        else -> null
    } ?: return emptyMap()
    val out = LinkedHashMap<String, String>()
    for ((k, v) in obj) {
        val value = v.primitiveContent() ?: continue
        if (k.isNotBlank()) out[k.trim()] = value.trim()
    }
    return out
}

/** 字符串列表：数组（取原始值）或逗号分隔的字符串。 */
internal fun JsonElement?.toStringList(): List<String> = when (this) {
    is JsonArray -> mapNotNull { it.primitiveContent()?.trim()?.takeIf(String::isNotEmpty) }
    is JsonPrimitive -> primitiveContent()?.split(',')?.map(String::trim)?.filter(String::isNotEmpty).orEmpty()
    else -> emptyList()
}

/** 与 [toIntLenient] 相同的宽容规则，读成 Long。 */
internal fun JsonElement?.toLongLenient(): Long? {
    val content = primitiveContent()?.trim() ?: return null
    if (content.isEmpty()) return null
    content.toLongOrNull()?.let { return it }
    content.toDoubleOrNull()?.let { d ->
        if (d.isFinite() && d >= Long.MIN_VALUE.toDouble() && d <= Long.MAX_VALUE.toDouble()) return d.toLong()
    }
    return when (content.lowercase()) {
        "true" -> 1L
        "false" -> 0L
        else -> null
    }
}

/** `true`/`false`、`"1"`/`"0"`、`"yes"`/`"no"`、数字（非 0 为真）都能读成 Boolean；读不出返回 null。 */
internal fun JsonElement?.toBooleanLenient(): Boolean? {
    val content = primitiveContent()?.trim()?.lowercase() ?: return null
    return when (content) {
        "true", "yes", "on" -> true
        "false", "no", "off", "" -> false
        else -> content.toDoubleOrNull()?.let { it != 0.0 }
    }
}
