package com.github.mytv.box.sync

import com.github.mytv.box.media.webdav.WebDavClient
import com.github.mytv.box.media.webdav.WebDavConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.security.MessageDigest

// ---------------------------------------------------------------------------------------------
// 同步后端（设计稿 S23「同步后端」）：WebDAV、GitHub Gist、Gitee 代码片段，同步文件都叫 mybox-sync.json。
// 做法沿用 myMusic（PlaylistSyncProvider / WebDavSyncProvider）：
// - WebDAV：GET / PUT，带 If-Match（新建用 If-None-Match: *），收到 412 抛 Precondition，由调用方重新读、
//   重新合并再写；目录不存在就逐级 MKCOL。
// - Gist：api.github.com，令牌只要 gist 权限；没有 Gist ID 时先在自己的 Gist 里找同名文件，找不到再新建。
// - Gitee：gitee.com/api/v5 代码片段，只有秒级的 updated_at，版本号用「时间 + 内容哈希」，写之前再读一次比对。
// Gist / Gitee 没有条件写入，写之前再读一次，版本变了同样抛 Precondition。
// ---------------------------------------------------------------------------------------------

/** 后端种类。[id] 写进本机的账号配置。 */
enum class SyncBackendKind(val id: String, val label: String) {
    WebDav("webdav", "WebDAV"),
    Gist("gist", "GitHub Gist"),
    Gitee("gitee", "Gitee 代码片段"),
    ;

    companion object {
        fun of(id: String?): SyncBackendKind? = entries.firstOrNull { it.id == id }
    }
}

/**
 * 同步账号（不含密码和令牌，可以随系统备份迁移）。WebDAV 用 [url]、[username]、[directory]；
 * Gist / Gitee 用 [remoteId]（为空时第一次同步会找或新建）。[login] 是测试连接时读到的账号名，只用来显示。
 */
@Serializable
data class SyncAccount(
    val kind: String,
    val url: String = "",
    val username: String = "",
    val directory: String = DEFAULT_DIRECTORY,
    val remoteId: String = "",
    val login: String = "",
) {
    val backend: SyncBackendKind? get() = SyncBackendKind.of(kind)

    /** 这个账号指向的同步文件：换了位置，上次同步的快照就不能再用。 */
    val identity: String
        get() = when (backend) {
            SyncBackendKind.WebDav -> "webdav|${normalizeWebDavUrl(url) ?: url}|${username}|${normalizeDirectory(directory)}"
            else -> "$kind|$remoteId"
        }

    /** 状态卡片上的标题：「坚果云 WebDAV」「GitHub Gist」。 */
    val title: String
        get() = when (backend) {
            SyncBackendKind.WebDav -> webDavVendor(url)?.let { "$it WebDAV" } ?: "WebDAV"
            SyncBackendKind.Gist -> "GitHub Gist"
            SyncBackendKind.Gitee -> "Gitee 代码片段"
            null -> kind
        }

    /** 「同步到坚果云」里的名字。 */
    val shortName: String
        get() = when (backend) {
            SyncBackendKind.WebDav -> webDavVendor(url) ?: normalizeWebDavUrl(url)?.host ?: "WebDAV"
            SyncBackendKind.Gist -> "GitHub Gist"
            SyncBackendKind.Gitee -> "Gitee"
            null -> kind
        }

    /** 状态卡片上的位置：「dav.jianguoyun.com/dav/myBox/」「gist 1a2b3c…」。 */
    val location: String
        get() = when (backend) {
            SyncBackendKind.WebDav -> {
                val base = normalizeWebDavUrl(url)
                val dir = normalizeDirectory(directory)
                if (base == null) url else base.host + (if (base.port != HttpUrl.defaultPort(base.scheme)) ":${base.port}" else "") +
                    base.encodedPath + (if (dir.isEmpty()) "" else "$dir/")
            }
            SyncBackendKind.Gist, SyncBackendKind.Gitee ->
                listOfNotNull(login.takeIf(String::isNotBlank), remoteId.takeIf(String::isNotBlank)?.let { "片段 ${it.take(8)}" })
                    .joinToString(" · ").ifEmpty { "第一次同步时新建" }
            null -> ""
        }

    companion object {
        const val DEFAULT_DIRECTORY = "myBox"
    }
}

/** 密码和令牌：只存在本机的加密文件里（[SyncSecretStore]），不上传、不随备份迁移。 */
data class SyncCredentials(val password: String = "", val token: String = "") {
    val isEmpty: Boolean get() = password.isEmpty() && token.isEmpty()

    override fun toString(): String = "SyncCredentials(***)"
}

/** 读到的同步文件。[revision] 用来判断写入前云端有没有被别的设备改过。 */
data class RemoteFile(val id: String, val content: String, val revision: String)

interface SyncBackend {
    /** 测试连接：能登录、能读写同步目录。返回显示用的账号名。 */
    suspend fun test(): String

    /** 读同步文件；还没有返回 null。 */
    suspend fun read(): RemoteFile?

    /**
     * 写同步文件。[expected] 是写之前读到的（null = 云端还没有，新建）。云端在这期间被别的设备改了，
     * 抛 [SyncFailure.Precondition]，调用方重新读、重新合并再写。
     */
    suspend fun write(content: String, expected: RemoteFile?): RemoteFile
}

/** 一轮读写里读完以后做什么：不用写（或不能写）就 [Stop]；要写就 [Upload]，写成功后调 [onWritten]。 */
sealed interface SyncStep<out R> {
    class Stop<R>(val result: R) : SyncStep<R>
    class Upload<R>(val content: String, val onWritten: suspend (RemoteFile) -> R) : SyncStep<R>
}

/**
 * 读 → [step]（合并）→ 写。写的时候云端被别的设备改了（WebDAV 412、Gist / Gitee 版本变了）就重新读、
 * 重新合并再写，最多 [maxRounds] 轮，还不行把 [SyncFailure.Precondition] 抛出去（Worker 稍后重试）。
 */
suspend fun <R> readMergeWrite(backend: SyncBackend, maxRounds: Int, step: suspend (RemoteFile?) -> SyncStep<R>): R {
    var round = 0
    while (true) {
        val remote = backend.read()
        when (val s = step(remote)) {
            is SyncStep.Stop -> return s.result
            is SyncStep.Upload -> {
                val written = try {
                    backend.write(s.content, remote)
                } catch (e: SyncException) {
                    if (e.kind != SyncFailure.Precondition || ++round >= maxRounds) throw e
                    continue
                }
                return s.onWritten(written)
            }
        }
    }
}

/** 按账号建后端。 */
fun createSyncBackend(account: SyncAccount, credentials: SyncCredentials, http: OkHttpClient): SyncBackend = when (account.backend) {
    SyncBackendKind.WebDav -> WebDavSyncBackend(account, credentials.password, http)
    SyncBackendKind.Gist -> GistSyncBackend(credentials.token, account.remoteId, http)
    SyncBackendKind.Gitee -> GiteeSyncBackend(credentials.token, account.remoteId, http)
    null -> throw SyncException(SyncFailure.Unknown, "不认识的同步方式：${account.kind}")
}

// ---------------------------------------------------------------------------------------------- 工具

private val jsonMedia = "application/json; charset=utf-8".toMediaType()
private val lenient = Json { ignoreUnknownKeys = true }
private const val USER_AGENT = "myBox-Android"

/** 同步文件上限：16 MB（历史封顶 1000 条，正常远小于这个）。 */
private const val MAX_FILE_BYTES = 16L * 1024 * 1024

internal fun sha256(text: String): String =
    MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

/** WebDAV 地址：没写协议的按 https；路径补结尾斜杠。无效返回 null。 */
fun normalizeWebDavUrl(input: String): HttpUrl? {
    var s = input.trim()
    if (s.isEmpty()) return null
    if (!s.contains("://")) s = "https://$s"
    val url = s.toHttpUrlOrNull() ?: return null
    if (url.scheme != "http" && url.scheme != "https") return null
    return if (url.encodedPath.endsWith("/")) url else url.newBuilder().addPathSegment("").build()
}

/** 目录：去掉两头的斜杠和空白，「/myBox/」→「myBox」。 */
fun normalizeDirectory(input: String): String =
    input.trim().split('/').map(String::trim).filter(String::isNotEmpty).joinToString("/")

/** 认得出的网盘名字（只用来显示）。 */
fun webDavVendor(url: String): String? {
    val host = normalizeWebDavUrl(url)?.host ?: return null
    return when {
        host.endsWith("jianguoyun.com") -> "坚果云"
        host.endsWith("teracloud.jp") -> "InfiniCLOUD"
        host.endsWith("4shared.com") -> "4shared"
        else -> null
    }
}

/** 粘贴的链接里取出 Gist / 代码片段的 ID：「https://gist.github.com/lin/1a2b3c」→「1a2b3c」。 */
fun extractRemoteId(input: String): String {
    val value = input.trim().trimEnd('/')
    if (value.isBlank()) return ""
    val noQuery = value.substringBefore('?').substringBefore('#')
    return noQuery.substringAfterLast('/').ifBlank { noQuery }
}

private fun httpFailure(code: Int, raw: String, what: String): SyncException {
    val detail = runCatching { lenient.parseToJsonElement(raw).jsonObject["message"]?.let { (it as? JsonPrimitive)?.contentOrNull } }
        .getOrNull().orEmpty().take(120)
    return when (code) {
        401 -> SyncException(SyncFailure.Auth, "令牌无效或已过期，请重新生成。")
        403 -> SyncException(SyncFailure.Permission, "令牌权限不足，$what 需要代码片段（gist）权限。")
        404 -> SyncException(SyncFailure.NotFound, "找不到云端的同步文件，请确认 ID 或链接。")
        412 -> SyncException(SyncFailure.Precondition, "云端在这期间被别的设备改了")
        else -> SyncException(SyncFailure.Unknown, if (detail.isBlank()) "$what 返回错误（HTTP $code）" else "$what 返回错误：$detail")
    }
}

private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) {
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: SyncException) {
        throw e
    } catch (e: IOException) {
        throw SyncException(SyncFailure.Network, "网络不可达：${e.message ?: "请检查连接"}")
    } catch (e: Exception) {
        throw SyncException(SyncFailure.Unknown, e.message?.takeIf(String::isNotBlank) ?: "同步失败（${e.javaClass.simpleName}）")
    }
}

private fun Response.bodyText(): String {
    val body = body
    val length = body.contentLength()
    if (length > MAX_FILE_BYTES) throw SyncException(SyncFailure.Unknown, "云端的同步文件超过 16 MB，读不了")
    val bytes = body.source().let { src ->
        src.request(MAX_FILE_BYTES + 1)
        if (src.buffer.size > MAX_FILE_BYTES) throw SyncException(SyncFailure.Unknown, "云端的同步文件超过 16 MB，读不了")
        src.readByteArray()
    }
    return bytes.toString(Charsets.UTF_8)
}

private fun JsonObject.str(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull

// ---------------------------------------------------------------------------------------------- WebDAV

/**
 * 同步文件放在 WebDAV 目录里：`<地址>/<目录>/mybox-sync.json`。认证（Basic / Digest）复用媒体库的
 * [WebDavClient]。防覆盖靠 ETag；服务器不给 ETag 时退回「内容哈希」，写之前再读一次比对。
 */
class WebDavSyncBackend(
    private val account: SyncAccount,
    password: String,
    http: OkHttpClient,
) : SyncBackend {
    private val base: HttpUrl = normalizeWebDavUrl(account.url)
        ?: throw SyncException(SyncFailure.Unknown, "WebDAV 地址不对，要以 https:// 或 http:// 开头")
    private val client = WebDavClient(WebDavConfig(base.toString(), account.username, password), http)
    private val directory = normalizeDirectory(account.directory)
    private val filePath = if (directory.isEmpty()) "/${SyncDocument.FILE_NAME}" else "/$directory/${SyncDocument.FILE_NAME}"

    override suspend fun test(): String {
        ensureDirectory()
        // 实际读一次同步文件（没有也行），确认有读权限
        read()
        return account.username.ifBlank { base.host }
    }

    override suspend fun read(): RemoteFile? = io {
        val request = Request.Builder().url(client.urlOf(filePath)).header("Cache-Control", "no-cache").get().build()
        client.http.newCall(request).execute().use { response ->
            when {
                response.code == 404 -> null
                !response.isSuccessful -> throw davFailure(response.code)
                else -> {
                    val text = response.bodyText()
                    val etag = response.header("ETag")?.takeIf(String::isNotBlank)
                    RemoteFile(filePath, text, etag ?: hashRevision(text))
                }
            }
        }
    }

    override suspend fun write(content: String, expected: RemoteFile?): RemoteFile {
        if (expected == null) ensureDirectory()
        // 没有 ETag 的服务器：写之前再读一次，内容变了就当成云端被改了
        if (expected != null && expected.revision.startsWith(HASH_PREFIX)) {
            val latest = read()
            if (latest == null || latest.revision != expected.revision) {
                throw SyncException(SyncFailure.Precondition, "云端在这期间被别的设备改了")
            }
        }
        return io {
            val builder = Request.Builder().url(client.urlOf(filePath)).put(content.toByteArray(Charsets.UTF_8).toRequestBody(jsonMedia))
            when {
                expected == null -> builder.header("If-None-Match", "*")
                !expected.revision.startsWith(HASH_PREFIX) -> builder.header("If-Match", expected.revision)
            }
            val etag = client.http.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) throw davFailure(response.code)
                response.header("ETag")?.takeIf(String::isNotBlank)
            }
            RemoteFile(filePath, content, etag ?: headEtag() ?: hashRevision(content))
        }
    }

    /** 不少服务器 PUT 不回 ETag，补一次 HEAD。 */
    private fun headEtag(): String? = runCatching {
        client.http.newCall(Request.Builder().url(client.urlOf(filePath)).head().build()).execute().use { r ->
            if (r.isSuccessful) r.header("ETag")?.takeIf(String::isNotBlank) else null
        }
    }.getOrNull()

    /** 逐级 MKCOL：201 新建，405 / 301 已经有了。 */
    private suspend fun ensureDirectory() = io {
        if (directory.isEmpty()) {
            // 根目录本身要能访问：PROPFIND 一下，401 / 404 早点报出来
            val request = Request.Builder().url(client.urlOf("/", directory = true))
                .method("PROPFIND", PROPFIND_BODY.toRequestBody(XML)).header("Depth", "0").build()
            client.http.newCall(request).execute().use { r -> if (!r.isSuccessful && r.code != 207) throw davFailure(r.code) }
            return@io
        }
        var path = ""
        for (segment in directory.split('/')) {
            path += "/$segment"
            val request = Request.Builder().url(client.urlOf(path, directory = true)).method("MKCOL", null).build()
            client.http.newCall(request).execute().use { r ->
                if (!r.isSuccessful && r.code != 405 && r.code != 301 && r.code != 302) throw davFailure(r.code)
            }
        }
    }

    private fun davFailure(code: Int): SyncException = when (code) {
        401 -> SyncException(SyncFailure.Auth, "WebDAV 用户名或密码不对（坚果云要用第三方应用密码）")
        403 -> SyncException(SyncFailure.Permission, "WebDAV 没有写这个目录的权限")
        404, 409 -> SyncException(SyncFailure.NotFound, "WebDAV 地址或目录不存在，请检查服务器地址")
        412 -> SyncException(SyncFailure.Precondition, "云端在这期间被别的设备改了")
        507 -> SyncException(SyncFailure.Unknown, "WebDAV 空间已满")
        else -> SyncException(SyncFailure.Unknown, "WebDAV 返回错误（HTTP $code）")
    }

    companion object {
        const val HASH_PREFIX = "sha256:"
        private val XML = "application/xml; charset=utf-8".toMediaType()
        private const val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8" ?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/></d:prop></d:propfind>"""

        fun hashRevision(content: String): String = HASH_PREFIX + sha256(content)
    }
}

// ---------------------------------------------------------------------------------------------- Gist

/** GitHub Gist：令牌只要 `gist` 权限。[gistId] 为空时先找自己名下带同步文件的 Gist，找不到再新建一个私密的。 */
class GistSyncBackend(
    private val token: String,
    gistId: String,
    private val http: OkHttpClient,
    private val api: HttpUrl = "https://api.github.com".toHttpUrl(),
) : SyncBackend {
    private var id: String = gistId

    private fun Request.Builder.auth() = apply {
        header("Authorization", "Bearer $token")
        header("Accept", "application/vnd.github+json")
        header("X-GitHub-Api-Version", "2022-11-28")
        header("User-Agent", USER_AGENT)
    }

    private fun call(request: Request): JsonObject = http.newCall(request).execute().use { response ->
        val raw = response.bodyText()
        if (!response.isSuccessful) throw httpFailure(response.code, raw, "GitHub")
        runCatching { lenient.parseToJsonElement(raw).jsonObject }.getOrElse { JsonObject(emptyMap()) }
    }

    override suspend fun test(): String = io {
        val user = call(Request.Builder().url(api.newBuilder().addPathSegment("user").build()).auth().build())
        val login = user.str("login").orEmpty()
        if (login.isBlank()) throw SyncException(SyncFailure.Auth, "令牌读不到 GitHub 账号")
        // 令牌要有 gist 权限：列一次自己的 Gist（细粒度令牌没开 Gists 读写会是 403 / 404）
        locate()
        login
    }

    override suspend fun read(): RemoteFile? = io {
        if (id.isBlank()) id = locate().orEmpty()
        if (id.isBlank()) return@io null
        parse(call(Request.Builder().url(gistUrl()).auth().build()))
    }

    override suspend fun write(content: String, expected: RemoteFile?): RemoteFile = io {
        if (id.isBlank()) {
            val payload = buildJsonObject {
                put("description", DESCRIPTION)
                put("public", false)
                put("files", buildJsonObject { put(SyncDocument.FILE_NAME, buildJsonObject { put("content", content) }) })
            }
            val created = parse(call(Request.Builder().url(api.newBuilder().addPathSegment("gists").build()).auth().post(payload.toString().toRequestBody(jsonMedia)).build()))
            id = created.id
            return@io created
        }
        // 没有条件写入：写之前再读一次，版本变了让调用方重新合并
        if (expected != null) {
            val latest = parse(call(Request.Builder().url(gistUrl()).auth().build()))
            if (latest.revision != expected.revision) throw SyncException(SyncFailure.Precondition, "云端在这期间被别的设备改了")
        }
        val payload = buildJsonObject {
            put("files", buildJsonObject { put(SyncDocument.FILE_NAME, buildJsonObject { put("content", content) }) })
        }
        parse(call(Request.Builder().url(gistUrl()).auth().patch(payload.toString().toRequestBody(jsonMedia)).build()))
    }

    /** 自己的 Gist 里带 mybox-sync.json 的那一个（最近改过的优先，GitHub 默认就这么排）。 */
    private fun locate(): String? {
        val url = api.newBuilder().addPathSegment("gists").addQueryParameter("per_page", "100").build()
        val list = http.newCall(Request.Builder().url(url).auth().build()).execute().use { response ->
            val raw = response.bodyText()
            if (!response.isSuccessful) throw httpFailure(response.code, raw, "GitHub")
            runCatching { lenient.parseToJsonElement(raw).jsonArray }.getOrNull()
        } ?: return null
        return list.firstNotNullOfOrNull { el ->
            val o = el as? JsonObject ?: return@firstNotNullOfOrNull null
            if ((o["files"] as? JsonObject)?.containsKey(SyncDocument.FILE_NAME) == true) o.str("id") else null
        }
    }

    private fun gistUrl() = api.newBuilder().addPathSegment("gists").addPathSegment(id).build()

    private fun parse(root: JsonObject): RemoteFile {
        val gist = root.str("id").orEmpty().ifEmpty { id }
        val file = (root["files"] as? JsonObject)?.get(SyncDocument.FILE_NAME) as? JsonObject
        val revision = runCatching { (root["history"]?.jsonArray?.firstOrNull() as? JsonObject)?.str("version") }.getOrNull()
            ?.takeIf(String::isNotBlank) ?: root.str("updated_at").orEmpty()
        if (file == null) return RemoteFile(gist, "", revision)
        // 超过 1 MB 的文件 API 只给截断的内容，完整的要从 raw_url 读
        val truncated = (file["truncated"] as? JsonPrimitive)?.booleanOrNull == true
        val content = if (truncated) {
            val raw = file.str("raw_url") ?: throw SyncException(SyncFailure.Corrupt, "云端文件太大，读不到完整内容")
            http.newCall(Request.Builder().url(raw).auth().build()).execute().use { r ->
                if (!r.isSuccessful) throw httpFailure(r.code, "", "GitHub")
                r.bodyText()
            }
        } else {
            file.str("content").orEmpty()
        }
        return RemoteFile(gist, content, revision)
    }

    private companion object {
        const val DESCRIPTION = "myBox 同步（收藏、观看历史、配置）"
    }
}

// ---------------------------------------------------------------------------------------------- Gitee

/**
 * Gitee 代码片段（gitee.com/api/v5/gists）。Gitee 只给秒级的 `updated_at`：同一秒里两次不同的写入会拿到
 * 同一个时间，所以版本号拼上内容哈希；写之前再读一次比对。
 */
class GiteeSyncBackend(
    private val token: String,
    gistId: String,
    private val http: OkHttpClient,
    private val api: HttpUrl = "https://gitee.com/api/v5".toHttpUrl(),
) : SyncBackend {
    private var id: String = gistId

    private fun call(request: Request): String = http.newCall(request).execute().use { response ->
        val raw = response.bodyText()
        if (!response.isSuccessful) throw httpFailure(response.code, raw, "Gitee")
        raw
    }

    private fun get(url: HttpUrl): String =
        call(Request.Builder().url(url.newBuilder().addQueryParameter("access_token", token).build()).header("User-Agent", USER_AGENT).get().build())

    private fun obj(raw: String): JsonObject = runCatching { lenient.parseToJsonElement(raw).jsonObject }.getOrElse { JsonObject(emptyMap()) }

    override suspend fun test(): String = io {
        val user = obj(get(api.newBuilder().addPathSegment("user").build()))
        val login = user.str("login").orEmpty()
        if (login.isBlank()) throw SyncException(SyncFailure.Auth, "令牌读不到 Gitee 账号")
        locate()
        login
    }

    override suspend fun read(): RemoteFile? = io {
        if (id.isBlank()) id = locate().orEmpty()
        if (id.isBlank()) return@io null
        readNow()
    }

    private fun readNow(): RemoteFile = parse(obj(get(api.newBuilder().addPathSegment("gists").addPathSegment(id).build())))

    override suspend fun write(content: String, expected: RemoteFile?): RemoteFile = io {
        val files = buildJsonObject {
            put(SyncDocument.FILE_NAME, buildJsonObject { put("content", content); put("type", "application/json") })
        }
        if (id.isBlank()) {
            val payload = buildJsonObject {
                put("access_token", token)
                put("description", DESCRIPTION)
                put("public", false)
                put("files", files)
            }
            val created = parse(obj(call(Request.Builder().url(api.newBuilder().addPathSegment("gists").build())
                .header("User-Agent", USER_AGENT).post(payload.toString().toRequestBody(jsonMedia)).build())))
            id = created.id
            return@io created
        }
        if (expected != null) {
            val latest = readNow()
            if (latest.revision != expected.revision) throw SyncException(SyncFailure.Precondition, "云端在这期间被别的设备改了")
        }
        val payload = buildJsonObject {
            put("access_token", token)
            put("description", DESCRIPTION)
            put("files", files)
        }
        parse(obj(call(Request.Builder().url(api.newBuilder().addPathSegment("gists").addPathSegment(id).build())
            .header("User-Agent", USER_AGENT).patch(payload.toString().toRequestBody(jsonMedia)).build())))
    }

    private fun locate(): String? {
        val raw = get(api.newBuilder().addPathSegment("gists").addQueryParameter("per_page", "100").build())
        val list = runCatching { lenient.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return null
        return list.firstNotNullOfOrNull { el ->
            val o = el as? JsonObject ?: return@firstNotNullOfOrNull null
            if ((o["files"] as? JsonObject)?.containsKey(SyncDocument.FILE_NAME) == true) o.str("id") else null
        }
    }

    private fun parse(root: JsonObject): RemoteFile {
        val gist = root.str("id").orEmpty().ifEmpty { id }
        val file = (root["files"] as? JsonObject)?.get(SyncDocument.FILE_NAME) as? JsonObject
        val content = file?.str("content").orEmpty()
        return RemoteFile(gist, content, giteeRevision(root.str("updated_at").orEmpty(), content))
    }

    companion object {
        private const val DESCRIPTION = "myBox 同步（收藏、观看历史、配置）"

        /** 「时间 + 内容哈希」：秒级时间撞上了也分得清。 */
        fun giteeRevision(updatedAt: String, content: String): String = "$updatedAt:${sha256(content)}"
    }
}
