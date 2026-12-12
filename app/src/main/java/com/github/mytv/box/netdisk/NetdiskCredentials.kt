package com.github.mytv.box.netdisk

import java.security.MessageDigest
import java.util.Locale

/**
 * 网盘凭据的识别、校验与规范化（照搬 MarcoMovie `NetdiskStore` / `NetdiskCookieSync` 的规则）。
 *
 * 夸克 / UC 真正能用的是 `__pus` / `__puus` 这俩 Cookie；百度看 BDUSS；阿里云盘存 refresh_token；
 * 其余网盘各家格式不一，只做「不像占位符、不像网页、长度够」的通用校验。
 * 这里不碰 Android API，方便单元测试。
 */
object NetdiskCredentials {

    /** 有人会把整行 Set-Cookie 贴进来，这些属性不是 Cookie 本身。 */
    private val COOKIE_ATTRIBUTES = setOf("path", "domain", "expires", "max-age", "secure", "httponly", "samesite", "priority")

    /** 解析 `k=v; k2=v2`，忽略属性段；键名大小写保留。 */
    fun parseCookieMap(raw: String?): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        if (raw.isNullOrBlank()) return out
        val normalized = raw.replace('\r', ';').replace('\n', ';')
        for (part in normalized.split(';')) {
            val item = part.trim()
            if (item.isEmpty()) continue
            val eq = item.indexOf('=')
            if (eq <= 0) continue
            val key = item.substring(0, eq).trim()
            val value = item.substring(eq + 1).trim()
            if (key.lowercase() in COOKIE_ATTRIBUTES) continue
            if (key.isNotEmpty() && value.isNotEmpty()) out[key] = value
        }
        return out
    }

    fun cookieValueIgnoreCase(cookies: Map<String, String>, key: String): String =
        cookies.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value?.trim().orEmpty()

    fun formatCookieMap(cookies: Map<String, String>): String =
        cookies.entries.filter { it.key.isNotBlank() && it.value.isNotBlank() }
            .joinToString("; ") { "${it.key}=${it.value}" }

    /** 夸克旧版把 Cookie 包在 `{"cookie":"…"}` 里，这里取出真正的 Cookie。 */
    fun extractQuarkCookie(raw: String?): String {
        val t = raw?.trim().orEmpty()
        if (t.isEmpty()) return ""
        if (t.startsWith("{")) {
            val cookie = runCatching {
                val obj = kotlinx.serialization.json.Json.parseToJsonElement(t).let { it as? kotlinx.serialization.json.JsonObject }
                (obj?.get("cookie") as? kotlinx.serialization.json.JsonPrimitive)?.content
            }.getOrNull()
            if (!cookie.isNullOrBlank()) return cookie.trim()
        }
        return t
    }

    /** 阿里云盘统一存 refresh_token；接受裸 token、`ali_token=…`、Cookie 串或 JSON。 */
    fun extractAliRefreshToken(raw: String?): String {
        var t = raw?.trim().orEmpty()
        if (t.isEmpty() || t.startsWith("http://", true) || t.startsWith("https://", true)) return ""
        if (t.startsWith("{")) {
            val fromJson = runCatching {
                val obj = kotlinx.serialization.json.Json.parseToJsonElement(t) as? kotlinx.serialization.json.JsonObject
                listOf("refresh_token", "refreshToken", "token")
                    .firstNotNullOfOrNull { (obj?.get(it) as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim()?.takeIf(String::isNotEmpty) }
            }.getOrNull()
            if (!fromJson.isNullOrEmpty()) t = fromJson
        }
        when {
            t.startsWith("ali_token=", ignoreCase = true) -> {
                t = t.substringAfter('=').substringBefore(';').trim()
            }
            t.contains('=') -> {
                val map = parseCookieMap(t)
                val found = cookieValueIgnoreCase(map, "ali_token").ifEmpty { cookieValueIgnoreCase(map, "refresh_token") }
                if (found.isNotEmpty()) t = found
            }
        }
        if (t.any { it == ' ' || it == '\n' || it == '\r' }) return ""
        return t
    }

    private fun looksLikeHttpUrl(value: String): Boolean {
        val t = value.trim().lowercase(Locale.ROOT)
        return t.startsWith("http://") || t.startsWith("https://")
    }

    /** 通用检查：排除空值、网址、网页错误页和常见的「未登录」占位符。 */
    private fun genericUsable(raw: String): Boolean {
        val t = raw.trim()
        if (t.length < 8) return false
        val lower = t.lowercase(Locale.ROOT)
        if (lower in setOf("null", "undefined", "{}", "[]", "none", "<none>")) return false
        if (looksLikeHttpUrl(t)) return false
        if (t.startsWith("./") || t.startsWith("/")) return false
        if (lower.contains("<html") || lower.contains("<!doctype") || lower.contains("404 not found") || lower.contains("502 bad gateway")) return false
        if (t.contains("未登录") || t.contains("未绑定") || t.contains("请扫码")) return false
        return true
    }

    fun isUsable(drive: NetdiskDrive, raw: String?): Boolean {
        val t = raw?.trim().orEmpty()
        if (t.isEmpty()) return false
        return when (drive) {
            NetdiskDrive.Quark -> {
                val cookie = parseCookieMap(extractQuarkCookie(t))
                cookieValueIgnoreCase(cookie, "__pus").isNotEmpty() || cookieValueIgnoreCase(cookie, "__puus").isNotEmpty()
            }
            NetdiskDrive.Uc -> {
                val cookie = parseCookieMap(t)
                cookieValueIgnoreCase(cookie, "__pus").isNotEmpty() || cookieValueIgnoreCase(cookie, "__puus").isNotEmpty()
            }
            NetdiskDrive.Baidu -> cookieValueIgnoreCase(parseCookieMap(t), "BDUSS").length >= 12
            NetdiskDrive.Ali -> extractAliRefreshToken(t).length >= 16
            else -> genericUsable(t)
        }
    }

    /** 校验通过后换成落盘格式；不通过返回空串。 */
    fun normalize(drive: NetdiskDrive, raw: String?): String {
        if (!isUsable(drive, raw)) return ""
        val t = raw!!.trim()
        return when (drive) {
            NetdiskDrive.Quark -> extractQuarkCookie(t)
            NetdiskDrive.Ali -> "ali_token=" + extractAliRefreshToken(t)
            else -> t
        }
    }

    fun invalidMessage(drive: NetdiskDrive): String = when (drive) {
        NetdiskDrive.Quark -> "这不是有效的夸克 Cookie：需要包含 __pus 或 __puus"
        NetdiskDrive.Uc -> "这不是有效的 UC Cookie：需要包含 __pus 或 __puus"
        NetdiskDrive.Baidu -> "这不是有效的百度 Cookie：需要包含 BDUSS"
        NetdiskDrive.Ali -> "这不是有效的阿里云盘 token：需要 refresh_token"
        NetdiskDrive.Pan115 -> "这不是有效的 115 凭据：需要包含 UID 和 SEID"
        NetdiskDrive.Pan123 -> "这不是有效的 123 云盘 token"
        else -> "这不像 ${drive.title} 的 Cookie 或 token"
    }

    /**
     * 与凭据无关的账号标识：换一次登录票但同一账号，历史/收藏仍能对上。
     * 只用于本机隔离，不参与鉴权。
     */
    fun deriveAccountId(drive: NetdiskDrive, raw: String?): String {
        if (!isUsable(drive, raw)) return ""
        val t = raw!!.trim()
        return when (drive) {
            NetdiskDrive.Quark -> {
                val cookie = parseCookieMap(extractQuarkCookie(t))
                val pus = cookieValueIgnoreCase(cookie, "__pus")
                val puus = cookieValueIgnoreCase(cookie, "__puus")
                if (pus.isNotEmpty()) "quark:pus:" + sha256Hex("quark|__pus=$pus").take(16)
                else "quark:puus:" + sha256Hex("quark|__puus=$puus").take(16)
            }
            NetdiskDrive.Uc -> {
                val cookie = parseCookieMap(t)
                val uid = cookieValueIgnoreCase(cookie, "uid")
                when {
                    uid.isNotEmpty() -> "uc:uid:$uid"
                    cookieValueIgnoreCase(cookie, "__pus").isNotEmpty() ->
                        "uc:v2:" + sha256Hex("uc|__pus=" + cookieValueIgnoreCase(cookie, "__pus")).take(16)
                    else -> "uc:v2:" + sha256Hex("uc|__puus=" + cookieValueIgnoreCase(cookie, "__puus")).take(16)
                }
            }
            NetdiskDrive.Baidu ->
                "baidu:v2:" + sha256Hex("baidu|BDUSS=" + cookieValueIgnoreCase(parseCookieMap(t), "BDUSS")).take(16)
            NetdiskDrive.Ali ->
                "ali:v2:" + sha256Hex("ali|rt=" + extractAliRefreshToken(t)).take(16)
            else -> "${drive.key}:" + sha256Hex(drive.key + "|" + t).take(16)
        }
    }

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) { digest.forEach { append("%02x".format(it.toInt() and 0xff)) } }
    }
}
