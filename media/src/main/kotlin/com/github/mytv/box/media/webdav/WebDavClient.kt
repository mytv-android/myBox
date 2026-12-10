package com.github.mytv.box.media.webdav

import com.github.mytv.box.media.MediaEntry
import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.MediaFileSystem
import com.github.mytv.box.media.MediaFiles
import com.github.mytv.box.media.MediaListing
import com.github.mytv.box.media.MediaPaths
import com.github.mytv.box.media.Playable
import com.github.mytv.box.media.internal.httpError
import com.github.mytv.box.media.internal.send
import com.github.mytv.box.media.stream.HttpRelayRoute
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** WebDAV 设置（§5.8.0 的 `webdav_url` / `webdav_username` / `webdav_password`）。可序列化，由 app 加密保存。 */
@Serializable
data class WebDavConfig(
    /** 填到 `/dav/` 这一级，如 `http://192.168.1.10:5244/dav/`。 */
    val url: String,
    val username: String = "",
    val password: String = "",
) {
    override fun toString(): String = "WebDavConfig(url=$url, user=$username)"

    companion object {
        /** AList 的 WebDAV 默认端口（§4.9）。 */
        const val DEFAULT_PORT = 5244

        /**
         * 规范化用户输入：没写协议时补 `http://`，且没写端口时用 5244；
         * 写了 `http(s)://` 的按标准端口理解（Nextcloud 等走 443）；路径补结尾斜杠。无效返回 null。
         */
        fun normalizeUrl(input: String): HttpUrl? {
            var s = input.trim()
            if (s.isEmpty()) return null
            val hasScheme = s.contains("://")
            if (!hasScheme) {
                val hostPart = s.substringBefore('/')
                val hasPort = hostPart.substringAfterLast(']').contains(':')
                s = "http://" + if (hasPort) s else hostPart + ":" + DEFAULT_PORT + s.removePrefix(hostPart)
            }
            val url = s.toHttpUrlOrNull() ?: return null
            if (url.scheme != "http" && url.scheme != "https") return null
            return if (url.encodedPath.endsWith("/")) url else url.newBuilder().addPathSegment("").build()
        }
    }
}

/**
 * WebDAV 客户端（§4.9）。资源边界按 §4.9.2：列表响应 4 MiB、2000 项，单个字幕 8 MiB，连接 10 秒、读取 20 秒。
 */
class WebDavClient(val config: WebDavConfig, baseClient: OkHttpClient) {

    val rootUrl: HttpUrl = WebDavConfig.normalizeUrl(config.url) ?: throw MediaException("WebDAV 地址无效", MediaErrorKind.Other)

    private val auth = HttpAuth(config.username, config.password)

    /** 列目录、读小文件用：连接 10 秒、读取 20 秒，带 Basic / Digest 认证。 */
    val http: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .addInterceptor(auth)
        .authenticator(auth)
        .build()

    /** 转发播放用：读取超时放宽（暂停后继续时上游可能慢）。 */
    val streamClient: OkHttpClient = http.newBuilder().readTimeout(60, TimeUnit.SECONDS).build()

    /** 位置路径 → 绝对地址；[directory] = true 时带结尾斜杠（避免 PROPFIND 被 301）。 */
    fun urlOf(path: String, directory: Boolean = false): HttpUrl {
        val builder = rootUrl.newBuilder()
        for (segment in MediaPaths.segments(path)) builder.addPathSegment(segment)
        if (directory && MediaPaths.segments(path).isNotEmpty()) builder.addPathSegment("")
        return builder.build()
    }

    /** 播放器能直接带的头：Basic 时为 `Authorization`；匿名或 Digest 时为空。 */
    fun playbackHeaders(): Map<String, String> = auth.basicHeader()?.let { mapOf("Authorization" to it) }.orEmpty()

    /** 已确认服务端要 Digest（播放需走本地转发）。 */
    val requiresDigest: Boolean get() = auth.usesDigest

    /** PROPFIND，[depth] = 0（单个资源）或 1（目录及其直接子项）。 */
    suspend fun propfind(path: String, depth: Int, directory: Boolean = true): List<DavResource> {
        val url = urlOf(path, directory)
        val request = Request.Builder()
            .url(url)
            .method("PROPFIND", PROPFIND_BODY.toRequestBody(XML))
            .header("Depth", depth.toString())
            .header("Accept", "application/xml, text/xml")
            .build()
        val response = http.send(request, MAX_LIST_BYTES)
        if (response.code == 404) throw httpError(404, "WebDAV")
        if (response.code != 207 && !response.isSuccessful) throw httpError(response.code, "WebDAV")
        return WebDavParser.parse(response.bytes, response.url)
    }

    /** 列目录：去掉自身那一项，超过 [maxEntries] 截断。 */
    suspend fun list(path: String, maxEntries: Int = MAX_ENTRIES): MediaListing {
        val dir = MediaPaths.normalize(path)
        val resources = propfind(dir, 1)
        val rootSegments = rootUrl.pathSegments.filter(String::isNotEmpty)
        val dirSegments = MediaPaths.segments(dir)
        val entries = ArrayList<MediaEntry>()
        for (r in resources) {
            val rel = relativeSegments(r, rootSegments, dirSegments) ?: continue
            if (rel == dirSegments) continue // 自身
            entries += r.toEntry(rel)
        }
        val unique = entries.distinctBy(MediaEntry::path)
        return MediaListing(dir, unique.take(maxEntries), truncated = unique.size > maxEntries)
    }

    /** 单个资源的信息；不存在返回 null。 */
    suspend fun stat(path: String): MediaEntry? {
        val p = MediaPaths.normalize(path)
        val resources = try {
            propfind(p, 0, directory = false)
        } catch (e: MediaException) {
            if (e.kind == MediaErrorKind.NotFound) return null
            throw e
        }
        val r = resources.firstOrNull() ?: return null
        return r.toEntry(MediaPaths.segments(p))
    }

    /** 把 href 换算成相对根目录的段；不在根下时按「请求目录 + 最后一段」兜底。 */
    private fun relativeSegments(r: DavResource, root: List<String>, dir: List<String>): List<String>? {
        val segs = r.segments
        if (segs.size >= root.size && segs.subList(0, root.size) == root) return segs.drop(root.size)
        val last = segs.lastOrNull() ?: return null
        return dir + last
    }

    private fun DavResource.toEntry(rel: List<String>): MediaEntry {
        val name = rel.lastOrNull() ?: displayName ?: ""
        val path = "/" + rel.joinToString("/")
        return MediaEntry(
            path = MediaPaths.normalize(path),
            name = name,
            isDirectory = isCollection,
            size = contentLength,
            modified = lastModified,
            mimeType = if (isCollection) null else contentType?.substringBefore(';')?.trim() ?: MediaFiles.mimeType(name),
            isHidden = name.startsWith('.'),
            extra = buildMap { etag?.let { put("etag", it) } },
        )
    }

    /** 读小文件（NFO、字幕）。 */
    suspend fun get(path: String, maxBytes: Long): ByteArray {
        val response = http.send(Request.Builder().url(urlOf(path)).build(), maxBytes)
        if (!response.isSuccessful) throw httpError(response.code, "WebDAV")
        return response.bytes
    }

    /** 分段读取（S21 文件指纹取头尾各 64 KB）：发 Range，服务端不支持时退回从头读再截取。 */
    suspend fun getRange(path: String, position: Long, length: Int): ByteArray {
        if (position < 0 || length <= 0) return ByteArray(0)
        val end = position + length - 1
        val request = Request.Builder().url(urlOf(path)).header("Range", "bytes=$position-$end").build()
        val response = http.send(request, length.toLong() + 1)
        if (response.code == 206) return response.bytes
        if (!response.isSuccessful) throw httpError(response.code, "WebDAV")
        // 服务器忽略了 Range（200 全量）：只截需要的区间
        val bytes = response.bytes
        if (position >= bytes.size.toLong()) return ByteArray(0)
        val n = minOf(length, bytes.size - position.toInt())
        return bytes.copyOfRange(position.toInt(), position.toInt() + n)
    }

    suspend fun put(path: String, bytes: ByteArray, contentType: String = "application/octet-stream") {
        val response = http.send(Request.Builder().url(urlOf(path)).put(bytes.toRequestBody(contentType.toMediaType())).build(), 1L shl 20)
        if (!response.isSuccessful) throw httpError(response.code, "WebDAV 写入")
    }

    suspend fun delete(path: String) {
        val response = http.send(Request.Builder().url(urlOf(path)).delete().build(), 1L shl 20)
        if (!response.isSuccessful && response.code != 404) throw httpError(response.code, "WebDAV 删除")
    }

    /** MOVE（RFC 4918 §9.9），`Overwrite: T`。 */
    suspend fun move(from: String, to: String) {
        val request = Request.Builder()
            .url(urlOf(from))
            .method("MOVE", null)
            .header("Destination", urlOf(to).toString())
            .header("Overwrite", "T")
            .build()
        val response = http.send(request, 1L shl 20)
        if (!response.isSuccessful) throw httpError(response.code, "WebDAV 移动")
    }

    /** 测试连接（S16「测试连接」）：实际列一次根目录，返回项数；失败抛带原因的异常。 */
    suspend fun testConnection(): Int = list("/").entries.size

    companion object {
        /** §4.9.2：单次列表响应体 4 MiB、2000 项。 */
        const val MAX_LIST_BYTES: Long = 4L * 1024 * 1024
        const val MAX_ENTRIES: Int = 2000

        private val XML = "application/xml; charset=utf-8".toMediaType()

        /** §4.9.1 的四个属性，加上修改时间与 ETag（增量刮削要用）。 */
        internal const val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8" ?>
<d:propfind xmlns:d="DAV:">
  <d:prop>
    <d:displayname/>
    <d:resourcetype/>
    <d:getcontentlength/>
    <d:getcontenttype/>
    <d:getlastmodified/>
    <d:getetag/>
  </d:prop>
</d:propfind>"""
    }
}

/**
 * WebDAV 位置作为 [MediaFileSystem]。播放：Basic / 匿名直接给远程地址 + 请求头；
 * Digest 或需要「不带头」的地址时经 [relay] 本地转发。
 */
class WebDavFileSystem(
    override val id: String,
    override val displayName: String,
    val client: WebDavClient,
    private val relay: HttpRelayRoute? = null,
) : MediaFileSystem {

    override suspend fun list(path: String): MediaListing = client.list(path)

    override suspend fun stat(path: String): MediaEntry? = client.stat(path)

    override suspend fun playable(path: String): Playable {
        val p = MediaPaths.normalize(path)
        val url = client.urlOf(p).toString()
        val name = MediaPaths.name(p)
        val relayed = relay?.let { it.urlOf(it.register(url, name, client.streamClient, key = "$id\u0000$p")) }
        val headers = client.playbackHeaders()
        return if (client.requiresDigest && relayed != null) {
            Playable(url = relayed, mimeType = MediaFiles.mimeType(name))
        } else {
            Playable(url = url, headers = headers, mimeType = MediaFiles.mimeType(name), headerlessUrl = if (headers.isEmpty()) null else relayed)
        }
    }

    override suspend fun readBytes(path: String, maxBytes: Long): ByteArray = client.get(path, maxBytes)

    override suspend fun readAt(path: String, position: Long, length: Int): ByteArray = client.getRange(path, position, length)

    override val supportsWrite: Boolean get() = true

    override suspend fun writeBytes(path: String, bytes: ByteArray) =
        client.put(path, bytes, MediaFiles.mimeType(path) ?: "application/octet-stream")

    override suspend fun delete(path: String) = client.delete(path)

    override suspend fun move(from: String, to: String) = client.move(from, to)
}
