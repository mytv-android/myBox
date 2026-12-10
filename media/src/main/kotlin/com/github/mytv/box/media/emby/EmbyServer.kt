package com.github.mytv.box.media.emby

import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.internal.NetResponse
import com.github.mytv.box.media.internal.parseRetryAfter
import com.github.mytv.box.media.internal.send
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
enum class ServerKind { Emby, Jellyfin }

/**
 * 一台媒体服务器（探测 `/System/Info/Public` 得到）。可序列化，由 app 保存。
 * [baseUrl] 不带结尾斜杠，可含路径（如 `https://host/jellyfin`、Emby 的 `/emby`）。
 */
@Serializable
data class EmbyServer(
    val id: String,
    val name: String,
    val baseUrl: String,
    val kind: ServerKind,
    val version: String,
    val localAddress: String? = null,
) {
    val isJellyfin: Boolean get() = kind == ServerKind.Jellyfin

    /** 版本号 ≥ major.minor（`10.10.3`、`4.8.10.0`、`12.4.0`）。 */
    fun versionAtLeast(major: Int, minor: Int = 0): Boolean {
        val parts = version.split('.', '-').mapNotNull(String::toIntOrNull)
        val ma = parts.getOrElse(0) { 0 }
        val mi = parts.getOrElse(1) { 0 }
        return ma > major || ma == major && mi >= minor
    }

    /**
     * Jellyfin 10.9 起：`/Items/{id}?userId=`、`/UserItems/Resume`、`/UserPlayedItems` 等新路由，
     * URL 里的令牌参数从 `api_key` 改为 `ApiKey`（10.11 / 12.x 默认关掉了旧式认证，`api_key` 与
     * `X-Emby-Token` 都会 401）。Emby 一直用旧路由与 `api_key`。
     */
    val usesModernJellyfinApi: Boolean get() = isJellyfin && versionAtLeast(10, 9)

    /** URL 里携带令牌用的参数名。 */
    val tokenQueryName: String get() = if (usesModernJellyfinApi) "ApiKey" else "api_key"
}

/**
 * 登录结果，app 持久化它（令牌长期有效，除非在服务端被注销）。
 * [deviceId] 是登录时用的设备 id：Jellyfin 按设备绑定令牌，之后的请求必须用同一个。
 */
@Serializable
data class EmbySession(
    val server: EmbyServer,
    val userId: String,
    val userName: String,
    val accessToken: String,
    val deviceId: String,
    val userImageTag: String? = null,
)

/**
 * 客户端身份，写进授权头（§10.3.1）。[deviceName] 会出现在服务器的设备列表里（「林的手机」）。
 * [deviceId] 需稳定（app 生成一次后保存）。
 */
@Serializable
data class ClientIdentity(
    val client: String = "myBox",
    val version: String,
    val deviceId: String,
    val deviceName: String,
)

/** 授权头（§10.3.1，jellyfin-sdk-kotlin `AuthorizationHeaderBuilder` 的格式）。 */
object EmbyAuthorization {
    const val SCHEME = "MediaBrowser"

    /**
     * `MediaBrowser Client="…", Version="…", DeviceId="…", Device="…", Token="…"`：
     * 固定顺序；[token] 为 null 时整项省略；值做 URL 分量编码（空格 → `%20`），换行先换成空格。
     */
    fun header(identity: ClientIdentity, token: String?): String {
        val params = buildList {
            add("Client" to identity.client)
            add("Version" to identity.version)
            add("DeviceId" to identity.deviceId)
            add("Device" to identity.deviceName)
            if (token != null) add("Token" to token)
        }
        return SCHEME + " " + params.joinToString(", ") { (k, v) -> parameter(k, v) }
    }

    fun parameter(key: String, value: String): String {
        require('=' !in key && ',' !in key && !key.startsWith('"') && !key.endsWith('"')) { "授权头的键不合法：$key" }
        return "$key=\"${encode(value.replace('\n', ' ').replace('\r', ' '))}\""
    }

    /** RFC 3986 非保留字符以外全部百分号编码（UTF-8）。 */
    fun encode(value: String): String {
        val sb = StringBuilder()
        for (b in value.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xFF
            val ch = c.toChar()
            if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '-' || ch == '_' || ch == '.' || ch == '~') sb.append(ch)
            else sb.append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 0xF])
        }
        return sb.toString()
    }
}

/**
 * 带授权头的 HTTP 调用（内部用）。
 * - Jellyfin：只发 `Authorization: MediaBrowser …`（新版本拒绝旧式头）；
 * - Emby：同时发 `Authorization` 与 `X-Emby-Authorization`，有令牌时再加 `X-Emby-Token`（§10.3.2 优先级 1/2）。
 */
internal class EmbyHttp(
    val server: EmbyServer,
    val identity: ClientIdentity,
    val token: String?,
    private val client: OkHttpClient,
) {
    val base: HttpUrl = (server.baseUrl.trimEnd('/') + "/").toHttpUrl()

    fun authHeaders(): Map<String, String> {
        val auth = EmbyAuthorization.header(identity, token)
        return buildMap {
            put("Authorization", auth)
            if (server.kind == ServerKind.Emby) {
                put("X-Emby-Authorization", auth)
                token?.let { put("X-Emby-Token", it) }
            }
        }
    }

    fun url(path: String, query: Map<String, String?> = emptyMap()): HttpUrl {
        val builder = base.newBuilder()
        path.trim('/').split('/').filter(String::isNotEmpty).forEach(builder::addPathSegment)
        for ((k, v) in query) if (v != null) builder.addQueryParameter(k, v)
        return builder.build()
    }

    /** 把服务端返回的相对地址（`/videos/…`）补成绝对地址；已是绝对地址原样返回。 */
    fun absolute(relativeOrAbsolute: String): String {
        if (relativeOrAbsolute.startsWith("http://") || relativeOrAbsolute.startsWith("https://")) return relativeOrAbsolute
        return server.baseUrl.trimEnd('/') + "/" + relativeOrAbsolute.trimStart('/')
    }

    private fun request(url: HttpUrl): Request.Builder = Request.Builder().url(url)
        .header("Accept", "application/json")
        .apply { authHeaders().forEach { (k, v) -> header(k, v) } }

    suspend fun get(path: String, query: Map<String, String?> = emptyMap()): NetResponse = execute(request(url(path, query)).get().build())

    suspend fun post(path: String, query: Map<String, String?> = emptyMap(), body: JsonElement? = null): NetResponse {
        val requestBody = (body?.toString() ?: "").toRequestBody(JSON)
        return execute(request(url(path, query)).post(requestBody).build())
    }

    suspend fun delete(path: String, query: Map<String, String?> = emptyMap()): NetResponse = execute(request(url(path, query)).delete().build())

    private suspend fun execute(request: Request): NetResponse {
        val response = client.send(request)
        if (!response.isSuccessful) throw error(response)
        return response
    }

    fun <T> decode(response: NetResponse, serializer: KSerializer<T>): T = try {
        EmbyJson.decodeFromString(serializer, response.text())
    } catch (e: Exception) {
        throw MediaException("服务器返回的数据无法解析", MediaErrorKind.Protocol, response.code, e)
    }

    private fun error(response: NetResponse): MediaException {
        val name = server.name.ifBlank { server.kind.name }
        val detail = response.text().take(200).trim().takeIf { it.isNotEmpty() && !it.startsWith("<") }
        return when (response.code) {
            401 -> MediaException("「$name」登录已失效或用户名密码错误", MediaErrorKind.Unauthorized, 401)
            403 -> MediaException("「$name」拒绝访问" + (detail?.let { "：$it" } ?: ""), MediaErrorKind.Forbidden, 403)
            404 -> MediaException("「$name」找不到请求的内容", MediaErrorKind.NotFound, 404)
            429 -> MediaException("「$name」请求太频繁", MediaErrorKind.RateLimited, 429, retryAfterMillis = parseRetryAfter(response.header("Retry-After")))
            else -> MediaException("「$name」返回 HTTP ${response.code}" + (detail?.let { "：$it" } ?: ""), MediaErrorKind.Server, response.code)
        }
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
