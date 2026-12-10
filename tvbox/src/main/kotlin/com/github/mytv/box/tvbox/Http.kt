package com.github.mytv.box.tvbox

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Buffer
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** TVBox 客户端常见的默认 UA；很多采集站对浏览器 UA 反而会拦。 */
internal const val DEFAULT_USER_AGENT = "okhttp/3.12.13"

/** 单次响应体上限：配置/采集站 JSON 最大也就几 MB，防止误下大文件把内存撑爆。 */
private const val MAX_BODY_BYTES = 32L * 1024 * 1024

internal class HttpBody(
    val code: Int,
    val bytes: ByteArray,
    val finalUrl: String,
    val contentType: MediaType?,
) {
    val isSuccessful: Boolean get() = code in 200..299
    val charset: Charset? get() = runCatching { contentType?.charset() }.getOrNull()

    fun text(): String {
        val cs = charset ?: Charsets.UTF_8
        val hasBom = bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        return if (hasBom) String(bytes, 3, bytes.size - 3, Charsets.UTF_8) else String(bytes, cs)
    }
}

internal object Http {
    fun request(url: HttpUrl, headers: Map<String, String> = emptyMap()): Request {
        val builder = Request.Builder().url(url)
        for ((name, value) in headers) {
            // 非法头（中文值等）只跳过该条，不让整个请求失败
            try {
                builder.header(name, value)
            } catch (_: IllegalArgumentException) {
                // 跳过
            }
        }
        if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            builder.header("User-Agent", DEFAULT_USER_AGENT)
        }
        return builder.build()
    }

    /** 站点级超时（秒，钳制到 5..60）；未设置时沿用调用方给的 client。 */
    fun withTimeout(client: OkHttpClient, seconds: Int?): OkHttpClient {
        val t = seconds?.takeIf { it > 0 }?.coerceIn(5, 60)?.toLong() ?: return client
        return client.newBuilder()
            .connectTimeout(t, TimeUnit.SECONDS)
            .readTimeout(t, TimeUnit.SECONDS)
            .writeTimeout(t, TimeUnit.SECONDS)
            .build()
    }

    /** 把网络异常翻成简短的中文原因。 */
    fun describe(e: IOException): String = when (e) {
        is UnknownHostException -> "无法解析域名"
        is ConnectException -> "无法连接服务器"
        is SSLException -> "SSL 握手失败"
        is InterruptedIOException -> "连接超时"
        else -> "网络错误" + (e.message?.takeIf(String::isNotBlank)?.let { "（$it）" } ?: "")
    }
}

/**
 * 在 IO 调度器上执行请求并读完响应体；协程取消会取消底层 Call。
 * 只抛 IOException（网络/响应过大）与 CancellationException，HTTP 状态码由调用方判断。
 */
internal suspend fun OkHttpClient.fetch(request: Request): HttpBody = withContext(Dispatchers.IO) {
    val call = newCall(request)
    suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                val result = runCatching {
                    response.use { res ->
                        HttpBody(res.code, readLimited(res), res.request.url.toString(), res.body.contentType())
                    }
                }
                result.fold(onSuccess = { cont.resume(it) }, onFailure = { cont.resumeWithException(it) })
            }
        })
    }
}

private fun readLimited(response: Response): ByteArray {
    val source = response.body.source()
    val buffer = Buffer()
    while (true) {
        val read = source.read(buffer, 64 * 1024)
        if (read == -1L) break
        if (buffer.size > MAX_BODY_BYTES) throw IOException("响应过大")
    }
    return buffer.readByteArray()
}
