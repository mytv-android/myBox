package com.github.mytv.box.media.stream

import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.MediaFiles
import com.github.mytv.box.tvbox.LocalEndpoint
import com.github.mytv.box.tvbox.LocalRequest
import com.github.mytv.box.tvbox.LocalResponse
import com.github.mytv.box.tvbox.LocalRoute
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URLEncoder
import java.security.SecureRandom

// ---------------------------------------------------------------------------------------------
// 把「不是 HTTP 的文件」（SMB）或「需要特殊认证的 HTTP 文件」（WebDAV Digest）经本地服务
// 变成 `http://127.0.0.1:<port>/<prefix>/<token>/<文件名>`，交给 ExoPlayer、外部播放器与投屏。
//
// - URL 里只有随机令牌，**不含账号密码**；令牌只在本进程内有效，重启应用后失效；
// - 文件名放在最后一段，播放器靠扩展名识别容器，外部播放器也能显示名字；
// - 完整支持 Range（206 / Content-Range / Accept-Ranges / 416），拖动进度不用从头读。
// ---------------------------------------------------------------------------------------------

/** 一条注册：怎么打开、叫什么、MIME。 */
private class StreamRegistration(
    val key: String?,
    val fileName: String,
    val mimeType: String,
    val chunkSize: Int,
    val opener: RandomAccessOpener,
)

/**
 * 按令牌提供可随机读取文件的路由；[SmbStreamRoute] 是它的一个实例。
 * 线程安全：注册与查找加锁，读取在服务端线程里阻塞执行。
 */
open class RangeStreamRoute(
    final override val prefix: String,
    /** 最多保留多少条注册（LRU），防止长时间运行后无限增长。 */
    private val capacity: Int = 1024,
) : LocalRoute {

    private val lock = Any()
    private val entries = object : LinkedHashMap<String, StreamRegistration>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, StreamRegistration>): Boolean {
            val remove = size > capacity
            if (remove) eldest.value.key?.let(keyToToken::remove)
            return remove
        }
    }
    private val keyToToken = HashMap<String, String>()

    /**
     * 注册一个文件，返回路径（`/smb/<token>/<文件名>`），用 [urlOf] 拼成完整地址。
     * 同一个 [key]（如「位置 id + 路径」）重复注册时复用令牌，地址保持不变。
     */
    fun register(
        fileName: String,
        key: String? = null,
        mimeType: String? = null,
        chunkSize: Int = 1 shl 20,
        opener: RandomAccessOpener,
    ): String {
        val registration = StreamRegistration(
            key = key,
            fileName = fileName.ifBlank { "media" },
            mimeType = mimeType ?: MediaFiles.mimeType(fileName) ?: "application/octet-stream",
            chunkSize = chunkSize,
            opener = opener,
        )
        val token = synchronized(lock) {
            val existing = key?.let(keyToToken::get)?.takeIf(entries::containsKey)
            val t = existing ?: newToken()
            entries[t] = registration
            if (key != null) keyToToken[key] = t
            t
        }
        return "$prefix/$token/${encodeSegment(registration.fileName)}"
    }

    /** 完整地址：本机播放器用 `127.0.0.1`，投屏给其它设备用局域网地址（[local] = false）。 */
    fun urlOf(path: String, local: Boolean = true): String = LocalEndpoint.baseUrl(local) + path

    fun unregister(path: String) {
        val token = tokenOf(path) ?: return
        synchronized(lock) { entries.remove(token)?.key?.let(keyToToken::remove) }
    }

    fun clear() = synchronized(lock) {
        entries.clear()
        keyToToken.clear()
    }

    private fun tokenOf(path: String): String? {
        if (!path.startsWith("$prefix/")) return null
        return path.removePrefix("$prefix/").substringBefore('/').takeIf(String::isNotEmpty)
    }

    override fun handle(request: LocalRequest): LocalResponse? {
        val token = tokenOf(request.path) ?: return null
        val registration = synchronized(lock) { entries[token] } ?: return LocalResponse.text(404, "链接已失效")
        val method = request.method.uppercase()
        if (method != "GET" && method != "HEAD") {
            return LocalResponse(405, "text/plain", null, 0, mapOf("Allow" to "GET, HEAD"))
        }
        val source = try {
            registration.opener.open()
        } catch (e: MediaException) {
            return LocalResponse.text(statusOf(e), e.message ?: "打开失败")
        } catch (e: IOException) {
            return LocalResponse.text(502, e.message ?: "打开失败")
        } catch (e: RuntimeException) {
            return LocalResponse.text(502, e.message ?: "打开失败")
        }
        return serve(source, registration.mimeType, registration.chunkSize, request.header("Range"), head = method == "HEAD")
    }

    private fun statusOf(e: MediaException): Int = when (e.kind) {
        MediaErrorKind.NotFound -> 404
        MediaErrorKind.Forbidden -> 403
        MediaErrorKind.Unauthorized -> 401
        MediaErrorKind.Timeout -> 504
        else -> 502
    }

    companion object {
        private val random = SecureRandom()

        private fun newToken(): String {
            val bytes = ByteArray(16)
            random.nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it) }
        }

        private fun encodeSegment(name: String): String = URLEncoder.encode(name, "UTF-8").replace("+", "%20")

        /** 按 Range 头把 [source] 变成响应；HEAD 不带响应体。负责在不需要时关闭 [source]。 */
        fun serve(source: RandomAccessSource, mimeType: String, chunkSize: Int, rangeHeader: String?, head: Boolean): LocalResponse {
            val total = try {
                source.length
            } catch (e: Exception) {
                source.close()
                return LocalResponse.text(502, e.message ?: "读取失败")
            }
            val base = mapOf("Accept-Ranges" to "bytes", "Cache-Control" to "no-store")
            return when (val range = HttpRange.parse(rangeHeader, total)) {
                RangeRequest.Unsatisfiable -> {
                    source.close()
                    LocalResponse(416, "text/plain", null, 0, base + ("Content-Range" to "bytes */$total"))
                }

                RangeRequest.Full -> {
                    val body = if (head || total == 0L) null.also { source.close() } else RangeInputStream(source, 0, total - 1, chunkSize)
                    LocalResponse(200, mimeType, body, total, base)
                }

                is RangeRequest.Partial -> {
                    val r = range.range
                    val body = if (head) null.also { source.close() } else RangeInputStream(source, r.start, r.endInclusive, chunkSize)
                    LocalResponse(206, mimeType, body, r.length, base + ("Content-Range" to r.contentRange(total)))
                }
            }
        }
    }
}

/** 请求头按名字不区分大小写查找（不同服务端实现对头名大小写处理不一）。 */
internal fun LocalRequest.header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

/**
 * 转发 HTTP 文件：给 Digest 认证的 WebDAV、以及外部播放器 / 投屏（带不了请求头）用。
 * 把客户端的 `Range` / `If-Range` 透传给上游，原样回传 200 / 206 / 416 与 Content-Range。
 */
class HttpRelayRoute(override val prefix: String = "/relay", private val capacity: Int = 1024) : LocalRoute {

    private class Target(val url: String, val headers: Map<String, String>, val client: OkHttpClient, val fileName: String)

    private val lock = Any()
    private val targets = object : LinkedHashMap<String, Target>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Target>) = size > capacity
    }
    private val keyToToken = HashMap<String, String>()

    /** 注册上游地址；[client] 可带认证器（Digest）。返回路径 `/relay/<token>/<文件名>`。 */
    fun register(url: String, fileName: String, client: OkHttpClient, headers: Map<String, String> = emptyMap(), key: String? = null): String {
        val token = synchronized(lock) {
            val existing = key?.let(keyToToken::get)?.takeIf(targets::containsKey)
            val t = existing ?: ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
            targets[t] = Target(url, headers, client, fileName)
            if (key != null) keyToToken[key] = t
            t
        }
        return "$prefix/$token/${URLEncoder.encode(fileName.ifBlank { "media" }, "UTF-8").replace("+", "%20")}"
    }

    fun urlOf(path: String, local: Boolean = true): String = LocalEndpoint.baseUrl(local) + path

    override fun handle(request: LocalRequest): LocalResponse? {
        if (!request.path.startsWith("$prefix/")) return null
        val token = request.path.removePrefix("$prefix/").substringBefore('/')
        val target = synchronized(lock) { targets[token] } ?: return LocalResponse.text(404, "链接已失效")
        val method = request.method.uppercase()
        if (method != "GET" && method != "HEAD") return LocalResponse(405, "text/plain", null, 0, mapOf("Allow" to "GET, HEAD"))
        val builder = Request.Builder().url(target.url)
        for ((k, v) in target.headers) runCatching { builder.header(k, v) }
        request.header("Range")?.let { builder.header("Range", it) }
        request.header("If-Range")?.let { builder.header("If-Range", it) }
        if (method == "HEAD") builder.head()
        val response = try {
            target.client.newCall(builder.build()).execute()
        } catch (e: IOException) {
            return LocalResponse.text(502, e.message ?: "上游连接失败")
        }
        val headers = buildMap {
            put("Accept-Ranges", response.header("Accept-Ranges") ?: "bytes")
            response.header("Content-Range")?.let { put("Content-Range", it) }
            response.header("Last-Modified")?.let { put("Last-Modified", it) }
            response.header("ETag")?.let { put("ETag", it) }
        }
        val body = response.body
        val mime = body.contentType()?.toString() ?: MediaFiles.mimeType(target.fileName) ?: "application/octet-stream"
        if (method == "HEAD") {
            val length = response.header("Content-Length")?.toLongOrNull() ?: -1
            response.close()
            return LocalResponse(response.code, mime, null, length, headers)
        }
        val stream: InputStream = object : FilterInputStream(body.byteStream()) {
            override fun close() {
                runCatching { super.close() }
                response.close()
            }
        }
        return LocalResponse(response.code, mime, stream, body.contentLength(), headers)
    }
}
