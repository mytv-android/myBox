package com.github.mytv.box.media.emby

import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

/**
 * 未登录阶段：探测服务器、列公开用户、用户名密码登录、Jellyfin 快速连接（§10.2 / §10.3）。
 * 登录成功得到 [EmbySession]，交给 [EmbyClient]。
 */
class EmbyConnector(private val client: OkHttpClient, private val identity: ClientIdentity) {

    private fun anonymous(server: EmbyServer) = EmbyHttp(server, identity, null, client)

    /**
     * 探测地址（S15「手动输入」）：先请求 `GET /System/Info/Public`，确认是 Emby 还是 Jellyfin、版本多少。
     * - 写了 `http(s)://` 的按原样（不写端口就是 80 / 443）；
     * - 没写协议时依次试 `http://host:8096`、`https://host:8920`（写了端口就用那个端口）；
     * - 地址末尾多余的 `/web/index.html` 之类会去掉。
     */
    suspend fun probe(address: String): EmbyServer {
        var last: MediaException? = null
        for (candidate in candidates(address)) {
            try {
                return probeExact(candidate)
            } catch (e: MediaException) {
                last = e
            }
        }
        throw last ?: MediaException("服务器地址无效", MediaErrorKind.Other)
    }

    internal fun candidates(address: String): List<String> {
        val input = address.trim().trimEnd('/')
        if (input.isEmpty()) return emptyList()
        val stripped = input.replace(Regex("""/web(/.*)?$""", RegexOption.IGNORE_CASE), "")
        if (stripped.contains("://")) return listOf(stripped)
        val hostPart = stripped.substringBefore('/')
        val rest = stripped.removePrefix(hostPart)
        val hasPort = hostPart.substringAfterLast(']').contains(':')
        return if (hasPort) {
            listOf("http://$stripped", "https://$stripped")
        } else {
            listOf("http://$hostPart:8096$rest", "https://$hostPart:8920$rest")
        }
    }

    /** 不做地址猜测，直接探测 [baseUrl]。 */
    suspend fun probeExact(baseUrl: String): EmbyServer {
        val base = baseUrl.trimEnd('/')
        base.toHttpUrlOrNull() ?: throw MediaException("服务器地址无效", MediaErrorKind.Other)
        val probe = EmbyServer(id = "", name = "", baseUrl = base, kind = ServerKind.Jellyfin, version = "")
        val http = anonymous(probe)
        val info = http.decode(http.get("System/Info/Public"), PublicSystemInfo.serializer())
        val version = info.version?.takeIf(String::isNotBlank) ?: throw MediaException("这不是 Emby / Jellyfin 服务器", MediaErrorKind.Protocol)
        return EmbyServer(
            id = info.id.orEmpty(),
            name = info.serverName?.takeIf(String::isNotBlank) ?: base.toHttpUrlOrNull()?.host.orEmpty(),
            baseUrl = base,
            kind = detectKind(info),
            version = version,
            localAddress = info.localAddress,
        )
    }

    /** 局域网发现 + 逐个探测（S15「局域网里找到 2 台」）；探测失败的丢弃。 */
    suspend fun discover(timeoutMillis: Long = 3000): List<EmbyServer> = coroutineScope {
        EmbyDiscovery.discover(timeoutMillis)
            .map { found -> async { runCatching { probeExact(found.address) }.getOrNull() } }
            .awaitAll()
            .filterNotNull()
            .distinctBy { it.id.ifEmpty { it.baseUrl } }
    }

    /** 服务器公开的用户（S15 用户头像）；Emby 关闭了公开用户时返回空。 */
    suspend fun publicUsers(server: EmbyServer): List<EmbyUser> {
        val http = anonymous(server)
        return try {
            http.decode(http.get("Users/Public"), ListSerializer(EmbyUser.serializer())).filter { it.policy?.isHidden != true }
        } catch (e: MediaException) {
            if (e.kind == MediaErrorKind.NotFound || e.kind == MediaErrorKind.Unauthorized) emptyList() else throw e
        }
    }

    /** 用户头像地址（公开用户列表用）。 */
    fun userImageUrl(server: EmbyServer, user: EmbyUser, maxWidth: Int = 200): String? {
        val tag = user.primaryImageTag ?: return null
        return anonymous(server).url("Users/${user.id}/Images/Primary", mapOf("tag" to tag, "maxWidth" to maxWidth.toString(), "quality" to "90")).toString()
    }

    /** 用户名密码登录（`POST /Users/AuthenticateByName`，体 `{"Username","Pw"}`）。 */
    suspend fun login(server: EmbyServer, username: String, password: String): EmbySession {
        val http = anonymous(server)
        val body = buildJsonObject {
            put("Username", username)
            put("Pw", password)
        }
        val result = try {
            http.decode(http.post("Users/AuthenticateByName", body = body), AuthenticationResult.serializer())
        } catch (e: MediaException) {
            if (e.kind == MediaErrorKind.Unauthorized) throw MediaException("用户名或密码错误", MediaErrorKind.Unauthorized, 401, e) else throw e
        }
        return result.toSession(server)
    }

    private fun AuthenticationResult.toSession(server: EmbyServer): EmbySession {
        val token = accessToken?.takeIf(String::isNotBlank) ?: throw MediaException("登录失败：服务器没有返回令牌", MediaErrorKind.Unauthorized)
        val u = user ?: throw MediaException("登录失败：服务器没有返回用户", MediaErrorKind.Protocol)
        val fixedServer = if (server.id.isEmpty() && !serverId.isNullOrBlank()) server.copy(id = serverId) else server
        return EmbySession(fixedServer, u.id, u.name, token, identity.deviceId, u.primaryImageTag)
    }

    // ------------------------------------------------------------------ Jellyfin 快速连接

    /** 服务器是否开启了快速连接（Emby 没有这个功能，直接返回 false）。 */
    suspend fun isQuickConnectEnabled(server: EmbyServer): Boolean {
        if (!server.isJellyfin) return false
        val http = anonymous(server)
        return try {
            http.get("QuickConnect/Enabled").text().trim().equals("true", ignoreCase = true)
        } catch (e: MediaException) {
            false
        }
    }

    /** 发起快速连接，拿到 6 位码（10.9+ 用 POST，老版本 GET）。 */
    suspend fun initiateQuickConnect(server: EmbyServer): QuickConnectState {
        if (!server.isJellyfin) throw MediaException("Emby 服务器只有密码登录", MediaErrorKind.Unsupported)
        val http = anonymous(server)
        val response = try {
            http.post("QuickConnect/Initiate")
        } catch (e: MediaException) {
            if (e.httpCode == 405 || e.httpCode == 404) http.get("QuickConnect/Initiate")
            else if (e.kind == MediaErrorKind.Unauthorized) throw MediaException("服务器没有开启快速连接", MediaErrorKind.Unsupported, e.httpCode, e)
            else throw e
        }
        return http.decode(response, QuickConnectState.serializer())
    }

    /** 查询授权状态（`GET /QuickConnect/Connect?secret=`）。 */
    suspend fun pollQuickConnect(server: EmbyServer, secret: String): QuickConnectState {
        val http = anonymous(server)
        return http.decode(http.get("QuickConnect/Connect", mapOf("secret" to secret)), QuickConnectState.serializer())
    }

    /** 已授权后换取令牌（`POST /Users/AuthenticateWithQuickConnect`）。 */
    suspend fun loginWithQuickConnect(server: EmbyServer, secret: String): EmbySession {
        val http = anonymous(server)
        val body = buildJsonObject { put("Secret", secret) }
        return http.decode(http.post("Users/AuthenticateWithQuickConnect", body = body), AuthenticationResult.serializer()).toSession(server)
    }

    /**
     * 轮询直到用户在另一台已登录设备上授权（S15「授权后自动进入媒体库」），然后登录。
     * 超时返回 null；可取消。码过期（服务端 404 / 401）时抛异常，界面换一个码重来。
     */
    suspend fun awaitQuickConnect(
        server: EmbyServer,
        state: QuickConnectState,
        intervalMillis: Long = 3000,
        timeoutMillis: Long = 5 * 60_000,
    ): EmbySession? = withTimeoutOrNull(timeoutMillis) {
        while (true) {
            val current = pollQuickConnect(server, state.secret)
            if (current.authenticated) return@withTimeoutOrNull loginWithQuickConnect(server, state.secret)
            delay(intervalMillis)
        }
        @Suppress("UNREACHABLE_CODE")
        null
    }

    companion object {
        /** `ProductName` 含 Jellyfin → Jellyfin；没有该字段时看版本号（Jellyfin 10+，Emby 3.x / 4.x）。 */
        fun detectKind(info: PublicSystemInfo): ServerKind {
            val product = info.productName.orEmpty()
            if (product.contains("Jellyfin", ignoreCase = true)) return ServerKind.Jellyfin
            if (product.contains("Emby", ignoreCase = true)) return ServerKind.Emby
            val major = info.version?.substringBefore('.')?.toIntOrNull() ?: 0
            return if (major >= 10) ServerKind.Jellyfin else ServerKind.Emby
        }
    }
}
