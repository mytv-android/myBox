package com.github.mytv.box.media.alist

import com.github.mytv.box.media.MediaEntry
import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.MediaFileSystem
import com.github.mytv.box.media.MediaFiles
import com.github.mytv.box.media.MediaListing
import com.github.mytv.box.media.MediaPaths
import com.github.mytv.box.media.Playable
import com.github.mytv.box.media.internal.MediaJson
import com.github.mytv.box.media.internal.httpError
import com.github.mytv.box.media.internal.send
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.OffsetDateTime

/**
 * AList 客户端（§4.7 `csp_AList` 协议）：全部 POST + JSON，`User-Agent` 用 Chrome，有 token 时带 `Authorization: <token>`。
 * - 版本 0 时用 `/api/public/settings` 探测（响应含 `"v2."` → v2）；
 * - `message` 含 `Guest user is disabled` / token 失效时，有账号就自动登录并**重试一次**；
 * - `code != 200` 抛 `AList API <code>: <message>`；需要目录密码时抛 [MediaErrorKind.PasswordRequired]。
 */
class AListClient(
    val drive: AListDrive,
    client: OkHttpClient,
    /** 登录拿到新 token 时回调，app 据此持久化。 */
    private val onTokenChanged: (String) -> Unit = {},
) {
    private val http = client

    /** 主机（scheme + authority），API 都挂在它下面。 */
    val host: HttpUrl
    /** 网盘的起始目录（AList 路径），位置路径 `/` 对应这里。 */
    val rootPath: String

    init {
        val url = drive.server.trim().let { if (it.contains("://")) it else "http://$it" }.toHttpUrlOrNull()
            ?: throw MediaException("AList 地址无效", MediaErrorKind.Other)
        host = url.newBuilder().encodedPath("/").query(null).build()
        val serverPath = MediaPaths.normalize(url.pathSegments.joinToString("/"))
        rootPath = if (drive.path.isNotBlank()) MediaPaths.normalize(drive.path) else serverPath
    }

    @Volatile
    var token: String = drive.token
        private set

    @Volatile
    private var version: Int = drive.version

    private val loginMutex = Mutex()

    /** 运行时补充的目录密码（用户在弹框里输入的）。 */
    private val extraPasswords = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun setPassword(path: String, password: String) {
        extraPasswords[MediaPaths.normalize(path)] = password
    }

    /** 位置路径 → AList 路径。 */
    fun alistPath(path: String): String = MediaPaths.normalize(rootPath + "/" + MediaPaths.normalize(path))

    /** 最具体（最长）的匹配目录密码。 */
    fun passwordFor(alistPath: String): String {
        val candidates = drive.params.map { MediaPaths.normalize(it.path) to it.pass } + extraPasswords.map { (k, v) -> alistPath(k) to v }
        return candidates.filter { (p, _) -> MediaPaths.isUnder(alistPath, p) }.maxByOrNull { it.first.length }?.second.orEmpty()
    }

    suspend fun detectVersion(): Int {
        if (version == 2 || version == 3) return version
        val response = http.send(baseRequest(apiUrl("api/public/settings")).get().build())
        version = if (response.text().contains("\"v2.")) 2 else 3
        return version
    }

    /** 登录（`/api/auth/login`）拿 token；没有账号返回 null。 */
    suspend fun login(): String? = loginMutex.withLock {
        val login = drive.login?.takeIf { it.username.isNotBlank() } ?: return@withLock null
        val body = buildJsonObject {
            put("username", login.username)
            put("password", login.password)
        }
        val envelope = post("api/auth/login", body, withToken = false)
        if (envelope.code != 200) throw apiError(envelope)
        val data = envelope.data?.let { MediaJson.decodeFromJsonElement<AListLoginData>(it) }
        val t = data?.token?.takeIf(String::isNotBlank) ?: throw MediaException("AList 登录失败：没有返回 token", MediaErrorKind.Unauthorized)
        token = t
        onTokenChanged(t)
        t
    }

    private fun apiUrl(path: String): HttpUrl = host.newBuilder().addPathSegments(path).build()

    private fun baseRequest(url: HttpUrl, withToken: Boolean = true): Request.Builder = Request.Builder()
        .url(url)
        .header("User-Agent", CHROME_UA)
        .apply { if (withToken && token.isNotBlank()) header("Authorization", token) }

    private suspend fun post(path: String, body: JsonElement, withToken: Boolean = true): AListEnvelope {
        val request = baseRequest(apiUrl(path), withToken).post(body.toString().toRequestBody(JSON)).build()
        val response = http.send(request)
        if (!response.isSuccessful) throw httpError(response.code, "AList")
        return try {
            MediaJson.decodeFromString(AListEnvelope.serializer(), response.text())
        } catch (e: Exception) {
            throw MediaException("AList 返回的数据无法解析", MediaErrorKind.Protocol, cause = e)
        }
    }

    /** 调接口；游客被禁 / token 失效且配了账号时登录后重试一次。 */
    private suspend fun call(path: String, body: JsonElement): JsonElement? {
        var envelope = post(path, body)
        if (envelope.code != 200 && needsLogin(envelope) && drive.login?.username?.isNotBlank() == true) {
            login()
            envelope = post(path, body)
        }
        if (envelope.code != 200) throw apiError(envelope)
        return envelope.data?.takeIf { it !is JsonNull }
    }

    private fun needsLogin(e: AListEnvelope): Boolean =
        e.code == 401 || e.message.contains("Guest user is disabled", ignoreCase = true) ||
            e.message.contains("token is expired", ignoreCase = true) || e.message.contains("token is invalidated", ignoreCase = true)

    private fun apiError(e: AListEnvelope): MediaException {
        val msg = "AList API ${e.code}: ${e.message}"
        val kind = when {
            e.message.contains("password", ignoreCase = true) && (e.code == 403 || e.code == 500) -> MediaErrorKind.PasswordRequired
            e.code == 401 || e.message.contains("Guest user is disabled", ignoreCase = true) -> MediaErrorKind.Unauthorized
            e.code == 403 -> MediaErrorKind.Forbidden
            e.message.contains("not found", ignoreCase = true) -> MediaErrorKind.NotFound
            else -> MediaErrorKind.Server
        }
        return MediaException(msg, kind, e.code)
    }

    /** 列目录（v3 `fs/list` 分页拉取，最多 [maxEntries] 项；v2 `public/path`）。 */
    suspend fun list(path: String, maxEntries: Int = 2000): MediaListing {
        val dir = MediaPaths.normalize(path)
        val apath = alistPath(dir)
        if (detectVersion() == 2) {
            val data = call("api/public/path", buildJsonObject { put("path", apath); put("password", passwordFor(apath)) })
            val v2 = data?.let { MediaJson.decodeFromJsonElement<AListV2PathData>(it) } ?: AListV2PathData()
            val entries = v2.files.map { f ->
                val isDir = f.type == 1
                MediaEntry(
                    path = MediaPaths.join(dir, f.name), name = f.name, isDirectory = isDir, size = if (isDir) -1 else f.size,
                    modified = parseTime(f.updatedAt), mimeType = if (isDir) null else MediaFiles.mimeType(f.name),
                    extra = buildMap { f.thumbnail?.takeIf(String::isNotBlank)?.let { put("thumb", it) } },
                )
            }
            return MediaListing(dir, entries.take(maxEntries), entries.size > maxEntries)
        }
        val pageSize = 500
        val all = ArrayList<AListObject>()
        var page = 1
        var total = Long.MAX_VALUE
        while (all.size < total && all.size <= maxEntries) {
            val body = buildJsonObject {
                put("path", apath)
                put("password", passwordFor(apath))
                put("page", page)
                put("per_page", pageSize)
                put("refresh", false)
            }
            val data = call("api/fs/list", body)?.let { MediaJson.decodeFromJsonElement<AListListData>(it) } ?: break
            val content = data.content.orEmpty()
            all += content
            total = data.total.takeIf { it > 0 } ?: all.size.toLong()
            if (content.size < pageSize) break
            page++
        }
        val entries = all.map { it.toEntry(MediaPaths.join(dir, it.name)) }
        return MediaListing(dir, entries.take(maxEntries), truncated = entries.size > maxEntries)
    }

    /** `fs/get`：文件详情与直链（`raw_url`）。 */
    suspend fun get(path: String): AListObject {
        val apath = alistPath(path)
        if (detectVersion() == 2) {
            val data = call("api/public/path", buildJsonObject { put("path", apath); put("password", passwordFor(apath)) })
            val v2 = data?.let { MediaJson.decodeFromJsonElement<AListV2PathData>(it) } ?: AListV2PathData()
            val f = v2.files.firstOrNull() ?: throw MediaException("文件不存在", MediaErrorKind.NotFound)
            return AListObject(name = f.name, size = f.size, isDir = f.type == 1, modified = f.updatedAt, thumb = f.thumbnail, rawUrl = f.url)
        }
        val data = call("api/fs/get", buildJsonObject { put("path", apath); put("password", passwordFor(apath)) })
            ?: throw MediaException("文件不存在", MediaErrorKind.NotFound)
        return MediaJson.decodeFromJsonElement(data)
    }

    /** 搜索（v3 `fs/search`，v2 `public/search`）；返回位置路径下的结果。 */
    suspend fun search(keyword: String, page: Int = 1): List<MediaEntry> {
        if (detectVersion() == 2) {
            val data = call("api/public/search", buildJsonObject { put("keyword", keyword); put("path", rootPath) }) ?: return emptyList()
            val files = runCatching { MediaJson.decodeFromJsonElement<List<AListObject>>(data) }.getOrDefault(emptyList())
            return files.mapNotNull { o -> toLocationPath(o.parent ?: rootPath, o.name)?.let { o.toEntry(it) } }
        }
        val body = buildJsonObject {
            put("keywords", keyword)
            put("page", page)
            put("parent", rootPath)
            put("per_page", 100)
            put("scope", 0)
            put("password", passwordFor(rootPath))
        }
        val data = call("api/fs/search", body)?.let { MediaJson.decodeFromJsonElement<AListSearchData>(it) } ?: return emptyList()
        return data.content.orEmpty().mapNotNull { o -> toLocationPath(o.parent ?: rootPath, o.name)?.let { o.toEntry(it) } }
    }

    private fun toLocationPath(parent: String, name: String): String? {
        val full = MediaPaths.join(parent, name)
        if (!MediaPaths.isUnder(full, rootPath)) return null
        return MediaPaths.normalize(full.removePrefix(rootPath.takeIf { it != "/" }.orEmpty()))
    }

    /** 播放地址：优先 `raw_url`（`//` 开头补 `http:`），没有时用 `/d{path}?sign=`；请求头按域名特判。 */
    suspend fun playable(path: String): Playable {
        val obj = get(path)
        val raw = obj.rawUrl?.trim().orEmpty().let { if (it.startsWith("//")) "http:$it" else it }
        val url = raw.ifEmpty { downloadUrl(path, obj.sign) }
        return Playable(url = url, headers = playHeaders(url), mimeType = MediaFiles.mimeType(obj.name.ifEmpty { path }))
    }

    /** AList 的下载地址 `/d/<路径>?sign=`（经 AList 302 到网盘直链）。 */
    fun downloadUrl(path: String, sign: String?): String {
        val builder = host.newBuilder().addPathSegment("d")
        MediaPaths.segments(alistPath(path)).forEach { builder.addPathSegment(it) }
        if (!sign.isNullOrBlank()) builder.addQueryParameter("sign", sign)
        return builder.build().toString()
    }

    private fun AListObject.toEntry(path: String): MediaEntry = MediaEntry(
        path = path,
        name = name,
        isDirectory = isDir,
        size = if (isDir) -1 else size,
        modified = parseTime(modified),
        mimeType = if (isDir) null else MediaFiles.mimeType(name),
        isHidden = name.startsWith('.'),
        extra = buildMap {
            sign?.takeIf(String::isNotBlank)?.let { put("sign", it) }
            thumb?.takeIf(String::isNotBlank)?.let { put("thumb", it) }
            provider?.takeIf(String::isNotBlank)?.let { put("provider", it) }
        },
    )

    companion object {
        /** §4.7：AList 请求与 115 直链都用 Chrome UA。 */
        const val CHROME_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        private val JSON = "application/json; charset=utf-8".toMediaType()

        /**
         * 直链的播放请求头（§4.7 按域名特判）：115 → Chrome UA；百度 `baidupcs.com` → `User-Agent: pan.baidu.com`；
         * 阿里云盘直链要 `Referer: https://www.aliyundrive.com/`（否则 403）。
         */
        fun playHeaders(url: String): Map<String, String> {
            val host = url.toHttpUrlOrNull()?.host?.lowercase() ?: return emptyMap()
            return when {
                host.contains("115.com") || host.contains("115cdn") -> mapOf("User-Agent" to CHROME_UA)
                host.contains("baidupcs.com") -> mapOf("User-Agent" to "pan.baidu.com")
                host.contains("aliyundrive") || host.contains("alipan") -> mapOf("Referer" to "https://www.aliyundrive.com/")
                else -> emptyMap()
            }
        }

        fun parseTime(text: String?): Long? {
            val t = text?.trim().orEmpty()
            if (t.isEmpty() || t.startsWith("0001-")) return null
            return runCatching { OffsetDateTime.parse(t).toInstant().toEpochMilli() }.getOrNull()
        }
    }
}

/** AList 网盘作为 [MediaFileSystem]（只读）。 */
class AListFileSystem(
    override val id: String,
    override val displayName: String,
    val client: AListClient,
    private val httpClient: OkHttpClient,
) : MediaFileSystem {
    override suspend fun list(path: String): MediaListing = client.list(path)

    override suspend fun stat(path: String): MediaEntry? = try {
        val obj = client.get(path)
        val p = MediaPaths.normalize(path)
        MediaEntry(p, obj.name.ifEmpty { MediaPaths.name(p) }, obj.isDir, if (obj.isDir) -1 else obj.size, AListClient.parseTime(obj.modified), MediaFiles.mimeType(obj.name))
    } catch (e: MediaException) {
        if (e.kind == MediaErrorKind.NotFound) null else throw e
    }

    override suspend fun playable(path: String): Playable = client.playable(path)

    override suspend fun readBytes(path: String, maxBytes: Long): ByteArray {
        val target = client.playable(path)
        val request = Request.Builder().url(target.url).apply { target.headers.forEach { (k, v) -> header(k, v) } }.build()
        val response = httpClient.send(request, maxBytes)
        if (!response.isSuccessful) throw httpError(response.code, "AList")
        return response.bytes
    }

    /** 分段读取（S21 文件指纹取头尾各 64 KB）。直链不支持 Range 时由调用方降级。 */
    override suspend fun readAt(path: String, position: Long, length: Int): ByteArray {
        if (position < 0 || length <= 0) return ByteArray(0)
        val target = client.playable(path)
        val end = position + length - 1
        val request = Request.Builder().url(target.url)
            .apply { target.headers.forEach { (k, v) -> header(k, v) } }
            .header("Range", "bytes=$position-$end")
            .build()
        val response = httpClient.send(request, length.toLong() + 1)
        if (!response.isSuccessful) throw httpError(response.code, "AList")
        return response.bytes
    }
}
