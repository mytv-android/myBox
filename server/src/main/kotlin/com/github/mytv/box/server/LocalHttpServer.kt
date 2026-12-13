package com.github.mytv.box.server

import com.github.mytv.box.tvbox.LocalEndpoint
import com.github.mytv.box.tvbox.LocalRequest
import com.github.mytv.box.tvbox.LocalResponse
import com.github.mytv.box.tvbox.LocalRoute
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 本地 HTTP 服务（规范 §5.9 / §8.2 / §8.8）。爬虫代理 `/proxy`、远程管理、SMB 播放转发都挂在这一个端口上，
 * 路由由各模块通过 [register] 注册（契约见 `:tvbox` 的 `LocalServer.kt`）。
 *
 * - 端口：从 [preferredPort]（[LocalEndpoint.DEFAULT_PORT]）开始，被占用就依次 +1，最多试 [portAttempts] 次；
 *   这些都被占用时交给系统分配一个空闲端口，端口因此不固定，避免和其它应用抢端口。
 *   启动成功后写入 [LocalEndpoint.port]，局域网地址写入 [LocalEndpoint.lanHost]。
 * - 监听 0.0.0.0：手机推送、远程管理页要能从局域网访问。[lanEnabled] = false 时只接受本机连接
 *   （设计稿 S19：关掉「允许局域网设备管理」后，播放用的本地代理照常工作）。
 * - HTTP/1.1 持久连接：ExoPlayer 拖进度会连发多个 Range 请求，复用连接能省掉握手。
 * - 请求体超过 [MEMORY_BODY_LIMIT] 落临时文件（[LocalRequest.bodyFile]），处理完删除。
 */
class LocalHttpServer(
    private val preferredPort: Int = LocalEndpoint.DEFAULT_PORT,
    private val portAttempts: Int = 20,
    /** 大请求体的临时目录（Android 上传 cacheDir）。 */
    private val tempDir: File = File(System.getProperty("java.io.tmpdir")),
    /** 记录错误（Android 上接 Log）。 */
    private val logger: (String, Throwable?) -> Unit = { _, _ -> },
) {
    private val routes = CopyOnWriteArrayList<LocalRoute>()
    private val connections = AtomicInteger()

    @Volatile private var socket: ServerSocket? = null
    @Volatile private var pool: ExecutorService? = null

    /** 是否接受局域网（非本机）连接。 */
    @Volatile var lanEnabled: Boolean = true

    val isRunning: Boolean get() = socket?.isClosed == false
    val port: Int get() = socket?.localPort ?: -1

    fun register(route: LocalRoute) {
        routes.removeAll { it === route }
        routes.add(route)
    }

    fun unregister(route: LocalRoute) {
        routes.removeAll { it === route }
    }

    /** 启动并返回实际端口；已在运行时直接返回当前端口。 */
    @Synchronized
    fun start(): Int {
        socket?.takeIf { !it.isClosed }?.let { return it.localPort }
        val server = bind()
        socket = server
        val executor = ThreadPoolExecutor(
            2, MAX_CONNECTIONS, 30, TimeUnit.SECONDS, SynchronousQueue(),
            { r -> Thread(r, "local-http-${connections.incrementAndGet()}").apply { isDaemon = true } },
            ThreadPoolExecutor.AbortPolicy(),
        )
        pool = executor
        LocalEndpoint.port = server.localPort
        LocalEndpoint.lanHost = lanAddress()
        Thread({ acceptLoop(server, executor) }, "local-http-accept").apply { isDaemon = true }.start()
        return server.localPort
    }

    @Synchronized
    fun stop() {
        runCatching { socket?.close() }
        socket = null
        pool?.shutdownNow()
        pool = null
    }

    /** 网络变化（换 Wi-Fi）后刷新局域网地址。 */
    fun refreshLanAddress() {
        LocalEndpoint.lanHost = lanAddress()
    }

    private fun bind(): ServerSocket {
        var last: IOException? = null
        val first = preferredPort
        if (first != 0) {
            for (i in 0 until portAttempts) {
                try {
                    return ServerSocket().apply {
                        reuseAddress = true
                        bind(InetSocketAddress(first + i), 64)
                    }
                } catch (e: IOException) {
                    last = e
                }
            }
        }
        // 候选端口全被占用：交给系统分配一个空闲端口，服务（管理网页、代理）照常起来
        try {
            return ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(0), 64)
            }
        } catch (e: IOException) {
            last?.let(e::addSuppressed)
            throw IOException("本地服务启动失败：端口 $first 起的 $portAttempts 个端口都被占用，也没有可用的空闲端口", e)
        }
    }

    private fun acceptLoop(server: ServerSocket, executor: ExecutorService) {
        while (!server.isClosed) {
            val client = try {
                server.accept()
            } catch (e: IOException) {
                if (!server.isClosed) logger("accept 失败", e)
                continue
            }
            if (!lanEnabled && !client.inetAddress.isLoopbackAddress) {
                runCatching { client.close() }
                continue
            }
            try {
                executor.execute { serve(client) }
            } catch (e: Exception) {
                // 连接数已满：直接回 503，不让新连接无限排队
                runCatching { client.use { writeSimple(it.getOutputStream(), 503, "服务繁忙") } }
            }
        }
    }

    private fun serve(client: Socket) {
        client.use { s ->
            s.soTimeout = IDLE_TIMEOUT_MS
            s.tcpNoDelay = true
            val input = BufferedInputStream(s.getInputStream(), 16 * 1024)
            val output = s.getOutputStream().buffered(64 * 1024)
            try {
                while (!s.isClosed) {
                    val request = readRequest(input, s.inetAddress) ?: return
                    val keepAlive = handle(request, output)
                    output.flush()
                    if (!keepAlive) return
                }
            } catch (_: SocketTimeoutException) {
                // 空闲超时：正常关闭
            } catch (_: SocketException) {
                // 对端断开（播放器拖进度时会主动断开旧连接）
            } catch (e: Exception) {
                logger("处理请求出错", e)
            }
        }
    }

    // ------------------------------------------------------------------------------------ 请求解析

    private fun readRequest(input: InputStream, remote: InetAddress): ParsedRequest? {
        var requestLine: String
        do {
            requestLine = readLine(input) ?: return null
        } while (requestLine.isBlank())
        val parts = requestLine.split(' ')
        if (parts.size < 2) throw IOException("请求行无效：$requestLine")
        val method = parts[0].uppercase()
        val target = parts[1]
        val version = parts.getOrElse(2) { "HTTP/1.0" }
        val headers = LinkedHashMap<String, String>()
        var headerBytes = 0
        while (true) {
            val line = readLine(input) ?: throw IOException("请求头不完整")
            if (line.isEmpty()) break
            headerBytes += line.length
            if (headerBytes > MAX_HEADER_BYTES) throw IOException("请求头过大")
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            val name = line.substring(0, idx).trim()
            val value = line.substring(idx + 1).trim()
            // 同名头合并（Cookie 等）；键保留原样，查找时不区分大小写
            val existing = headers.keys.firstOrNull { it.equals(name, ignoreCase = true) }
            if (existing != null) headers[existing] = headers[existing] + ", " + value else headers[name] = value
        }

        val path = decode(target.substringBefore('?').substringBefore('#'))
        val params = LinkedHashMap<String, String>()
        target.substringAfter('?', "").substringBefore('#').takeIf { it.isNotEmpty() }?.let { parseQuery(it, params) }

        var body: ByteArray? = null
        var bodyFile: File? = null
        val length = header(headers, "Content-Length")?.toLongOrNull() ?: 0L
        val chunked = header(headers, "Transfer-Encoding")?.contains("chunked", ignoreCase = true) == true
        if (length > 0 || chunked) {
            val source = if (chunked) ChunkedInputStream(input) else LimitedInputStream(input, length)
            if (!chunked && length <= MEMORY_BODY_LIMIT) {
                body = source.readBytes()
            } else {
                val file = File.createTempFile("upload", ".tmp", tempDir)
                file.outputStream().use { out -> source.copyTo(out) }
                bodyFile = file
            }
        }
        val contentType = header(headers, "Content-Type").orEmpty()
        if (body != null && contentType.startsWith("application/x-www-form-urlencoded", ignoreCase = true)) {
            parseQuery(String(body, Charsets.UTF_8), params)
        }

        val connection = header(headers, "Connection")
        val keepAlive = when {
            connection.equals("close", ignoreCase = true) -> false
            version == "HTTP/1.0" -> connection.equals("keep-alive", ignoreCase = true)
            else -> true
        }
        return ParsedRequest(
            LocalRequest(method, path, params, headers, body, bodyFile, remote.hostAddress),
            keepAlive,
            http10 = version == "HTTP/1.0",
        )
    }

    private class ParsedRequest(val request: LocalRequest, val keepAlive: Boolean, val http10: Boolean)

    // ------------------------------------------------------------------------------------ 分发与响应

    /** 处理一个请求并写回响应；返回连接能否继续复用。 */
    private fun handle(parsed: ParsedRequest, out: OutputStream): Boolean {
        val request = parsed.request
        var keepAlive = parsed.keepAlive
        try {
            if (request.method == "OPTIONS") {
                writeHead(out, 204, "text/plain", 0, CORS_HEADERS + ("Access-Control-Allow-Methods" to "GET, POST, PUT, DELETE, OPTIONS"), keepAlive)
                return keepAlive
            }
            val response = dispatch(request) ?: LocalResponse.text(404, "Not Found: ${request.path}")
            val head = request.method == "HEAD"
            // 长度未知：HTTP/1.1 用分块传输；HTTP/1.0 不认分块，只能写完后关连接
            val chunkedBody = response.length < 0 && !head && !parsed.http10
            if (response.length < 0 && !head && parsed.http10) keepAlive = false
            response.body.use { body ->
                writeHead(out, response.status, response.mimeType, response.length, CORS_HEADERS + response.headers, keepAlive, chunkedBody)
                if (!head && body != null) {
                    when {
                        chunkedBody -> writeChunked(body, out)
                        response.length < 0 -> body.copyTo(out, 32 * 1024)
                        // 路由给的长度比实际内容长：连接上的字节流已对不齐，不能再复用
                        !copyExactly(body, out, response.length) -> keepAlive = false
                    }
                } else if (!head && body == null && response.length > 0) {
                    keepAlive = false
                } else if (!head && chunkedBody) {
                    out.write("0\r\n\r\n".toByteArray())
                }
            }
            return keepAlive
        } finally {
            request.bodyFile?.delete()
        }
    }

    private fun dispatch(request: LocalRequest): LocalResponse? {
        val matching = routes.filter { matches(it.prefix, request.path) }.sortedByDescending { it.prefix.length }
        for (route in matching) {
            val response = try {
                route.handle(request)
            } catch (e: Exception) {
                logger("路由 ${route.prefix} 出错：${request.path}", e)
                return LocalResponse.text(500, "Internal Error: ${e.message ?: e.javaClass.simpleName}")
            }
            if (response != null) return response
        }
        return null
    }

    private fun matches(prefix: String, path: String): Boolean =
        prefix == "/" || path == prefix || path.startsWith(prefix.trimEnd('/') + "/") ||
            (prefix.endsWith("/") && path.startsWith(prefix))

    private fun writeHead(
        out: OutputStream, status: Int, mime: String, length: Long,
        headers: Map<String, String>, keepAlive: Boolean, chunked: Boolean = false,
    ) {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(status).append(' ').append(reason(status)).append("\r\n")
        sb.append("Content-Type: ").append(mime).append("\r\n")
        if (chunked) sb.append("Transfer-Encoding: chunked\r\n") else if (length >= 0) sb.append("Content-Length: ").append(length).append("\r\n")
        sb.append("Connection: ").append(if (keepAlive) "keep-alive" else "close").append("\r\n")
        headers.forEach { (k, v) ->
            if (!k.equals("Content-Type", true) && !k.equals("Content-Length", true) && !k.equals("Connection", true) &&
                !k.equals("Transfer-Encoding", true)
            ) {
                sb.append(k).append(": ").append(v.replace("\r", "").replace("\n", "")).append("\r\n")
            }
        }
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.UTF_8))
    }

    private fun writeSimple(out: OutputStream, status: Int, text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        writeHead(out, status, "text/plain; charset=utf-8", bytes.size.toLong(), emptyMap(), keepAlive = false)
        out.write(bytes)
        out.flush()
    }

    private fun writeChunked(body: InputStream, out: OutputStream) {
        val buf = ByteArray(32 * 1024)
        while (true) {
            val n = body.read(buf)
            if (n < 0) break
            if (n == 0) continue
            out.write(Integer.toHexString(n).toByteArray())
            out.write(CRLF)
            out.write(buf, 0, n)
            out.write(CRLF)
        }
        out.write("0\r\n\r\n".toByteArray())
    }

    /** 按声明的长度写出；内容不够长时返回 false。 */
    private fun copyExactly(body: InputStream, out: OutputStream, length: Long): Boolean {
        val buf = ByteArray(32 * 1024)
        var remaining = length
        while (remaining > 0) {
            val n = body.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (n < 0) return false
            out.write(buf, 0, n)
            remaining -= n
        }
        return true
    }

    companion object {
        /** 内存里保留的请求体上限，超过就落盘。 */
        const val MEMORY_BODY_LIMIT = 4L * 1024 * 1024
        private const val MAX_HEADER_BYTES = 64 * 1024
        private const val MAX_CONNECTIONS = 64
        private const val IDLE_TIMEOUT_MS = 20_000
        private val CRLF = "\r\n".toByteArray()
        private val CORS_HEADERS = mapOf(
            "Access-Control-Allow-Origin" to "*",
            "Access-Control-Allow-Headers" to "*",
        )

        fun header(headers: Map<String, String>, name: String): String? =
            headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

        private fun decode(s: String): String = runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)

        /** 查询串：`+` 视为空格（表单约定），`%xx` 按 UTF-8 解码；重复的键保留第一个。 */
        fun parseQuery(query: String, into: MutableMap<String, String>) {
            for (pair in query.split('&')) {
                if (pair.isEmpty()) continue
                val k = pair.substringBefore('=')
                val v = pair.substringAfter('=', "")
                val key = runCatching { URLDecoder.decode(k, "UTF-8") }.getOrDefault(k)
                val value = runCatching { URLDecoder.decode(v, "UTF-8") }.getOrDefault(v)
                into.putIfAbsent(key, value)
            }
        }

        private fun readLine(input: InputStream): String? {
            val buf = ByteArrayOutputStream(128)
            while (true) {
                val b = input.read()
                if (b < 0) return if (buf.size() == 0) null else buf.toString(Charsets.UTF_8.name())
                if (b == '\n'.code) break
                if (b != '\r'.code) buf.write(b)
                if (buf.size() > MAX_HEADER_BYTES) throw IOException("请求行过长")
            }
            return buf.toString(Charsets.UTF_8.name())
        }

        /** 本机的局域网 IPv4 地址：优先 wlan / eth，排除回环、虚拟网卡和链路本地地址。 */
        fun lanAddress(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && !it.isVirtual }
                .sortedBy { iface ->
                    val n = iface.name.lowercase()
                    when {
                        n.startsWith("wlan") -> 0
                        n.startsWith("eth") -> 1
                        n.startsWith("ap") || n.startsWith("swlan") -> 2
                        else -> 3
                    }
                }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is java.net.Inet4Address && !it.isLoopbackAddress && it.isSiteLocalAddress }
                ?.hostAddress
        }.getOrNull()

        private fun reason(status: Int): String = when (status) {
            200 -> "OK"; 204 -> "No Content"; 206 -> "Partial Content"
            301 -> "Moved Permanently"; 302 -> "Found"; 304 -> "Not Modified"
            400 -> "Bad Request"; 401 -> "Unauthorized"; 403 -> "Forbidden"; 404 -> "Not Found"
            405 -> "Method Not Allowed"; 416 -> "Range Not Satisfiable"
            500 -> "Internal Server Error"; 502 -> "Bad Gateway"; 503 -> "Service Unavailable"
            else -> "Status"
        }
    }
}

/** 只读 [limit] 字节的视图（Content-Length 请求体）。 */
private class LimitedInputStream(private val source: InputStream, private var remaining: Long) : InputStream() {
    override fun read(): Int {
        if (remaining <= 0) return -1
        val b = source.read()
        if (b >= 0) remaining--
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (remaining <= 0) return -1
        val n = source.read(b, off, minOf(len.toLong(), remaining).toInt())
        if (n > 0) remaining -= n
        return n
    }
}

/** `Transfer-Encoding: chunked` 请求体解码。 */
private class ChunkedInputStream(private val source: InputStream) : InputStream() {
    private var chunkRemaining = 0L
    private var done = false

    private fun nextChunk(): Boolean {
        if (done) return false
        val line = StringBuilder()
        while (true) {
            val b = source.read()
            if (b < 0) { done = true; return false }
            if (b == '\n'.code) break
            if (b != '\r'.code) line.append(b.toChar())
        }
        if (line.isEmpty()) return nextChunk() // 上一块末尾的 CRLF
        chunkRemaining = line.toString().substringBefore(';').trim().toLong(16)
        if (chunkRemaining == 0L) {
            // 跳过 trailer
            while (true) {
                val sb = StringBuilder()
                while (true) {
                    val b = source.read()
                    if (b < 0 || b == '\n'.code) break
                    if (b != '\r'.code) sb.append(b.toChar())
                }
                if (sb.isEmpty()) break
            }
            done = true
            return false
        }
        return true
    }

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (chunkRemaining == 0L && !nextChunk()) return -1
        val n = source.read(b, off, minOf(len.toLong(), chunkRemaining).toInt())
        if (n > 0) chunkRemaining -= n
        return n
    }
}
