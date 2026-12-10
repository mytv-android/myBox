package com.github.mytv.box.media.internal

import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Buffer
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 默认响应体上限：JSON 接口最大也就几 MB。 */
internal const val DEFAULT_MAX_BODY = 16L * 1024 * 1024

/** 宽松 JSON：服务端字段时有时无、类型偶尔不一致，一律忽略未知字段、强制默认值。 */
internal val MediaJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
    encodeDefaults = true
}

internal class NetResponse(
    val code: Int,
    val headers: Headers,
    val bytes: ByteArray,
    val url: HttpUrl,
    val contentType: MediaType?,
) {
    val isSuccessful: Boolean get() = code in 200..299

    fun header(name: String): String? = headers[name]

    fun text(): String {
        val charset = runCatching { contentType?.charset() }.getOrNull() ?: Charsets.UTF_8
        return decodeText(bytes, charset)
    }
}

/** 去掉 UTF-8 BOM 后按 [fallback] 解码。 */
internal fun decodeText(bytes: ByteArray, fallback: Charset = Charsets.UTF_8): String {
    val hasBom = bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
    return if (hasBom) String(bytes, 3, bytes.size - 3, Charsets.UTF_8) else String(bytes, fallback)
}

/**
 * 在 IO 调度器上执行请求并读完响应体（超过 [maxBytes] 抛 [MediaErrorKind.TooLarge]）；
 * 协程取消会取消底层 Call。网络异常统一翻成 [MediaException]，HTTP 状态码由调用方判断。
 */
internal suspend fun OkHttpClient.send(request: Request, maxBytes: Long = DEFAULT_MAX_BODY): NetResponse =
    withContext(Dispatchers.IO) {
        val call = newCall(request)
        try {
            suspendCancellableCoroutine { cont ->
                cont.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        cont.resumeWithException(e)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        val result = runCatching {
                            response.use { res ->
                                NetResponse(res.code, res.headers, readLimited(res, maxBytes), res.request.url, res.body.contentType())
                            }
                        }
                        result.fold(onSuccess = { cont.resume(it) }, onFailure = { cont.resumeWithException(it) })
                    }
                })
            }
        } catch (e: MediaException) {
            throw e
        } catch (e: IOException) {
            throw e.toMediaException()
        }
    }

private fun readLimited(response: Response, maxBytes: Long): ByteArray {
    val declared = response.body.contentLength()
    if (declared > maxBytes) throw MediaException("响应过大（${declared / 1024} KB）", MediaErrorKind.TooLarge, response.code)
    val source = response.body.source()
    val buffer = Buffer()
    while (true) {
        val read = source.read(buffer, 64 * 1024)
        if (read == -1L) break
        if (buffer.size > maxBytes) throw MediaException("响应过大", MediaErrorKind.TooLarge, response.code)
    }
    return buffer.readByteArray()
}

/** 把网络异常翻成简短的中文原因。 */
internal fun IOException.toMediaException(): MediaException = when (this) {
    is MediaException -> this
    is UnknownHostException -> MediaException("无法解析服务器地址", MediaErrorKind.Network, cause = this)
    is ConnectException, is NoRouteToHostException -> MediaException("无法连接服务器，设备可能不在线", MediaErrorKind.Network, cause = this)
    is SocketTimeoutException, is InterruptedIOException -> MediaException("连接超时", MediaErrorKind.Timeout, cause = this)
    is SSLException -> MediaException("SSL 握手失败", MediaErrorKind.Network, cause = this)
    else -> MediaException("网络错误" + (message?.takeIf(String::isNotBlank)?.let { "（$it）" } ?: ""), MediaErrorKind.Network, cause = this)
}

/** 按 HTTP 状态码给出统一的异常；[what] 是出错对象的名字（如「WebDAV」）。 */
internal fun httpError(code: Int, what: String, retryAfterMillis: Long? = null): MediaException = when (code) {
    401 -> MediaException("$what：认证失败（401），请检查用户名和密码", MediaErrorKind.Unauthorized, code)
    403 -> MediaException("$what：没有访问权限（403）", MediaErrorKind.Forbidden, code)
    404 -> MediaException("$what：路径不存在（404）", MediaErrorKind.NotFound, code)
    429 -> MediaException("$what：请求太频繁，请稍后再试", MediaErrorKind.RateLimited, code, retryAfterMillis = retryAfterMillis)
    in 500..599 -> MediaException("$what：服务器出错（HTTP $code）", MediaErrorKind.Server, code)
    else -> MediaException("$what：服务器返回 HTTP $code", MediaErrorKind.Server, code)
}

/** `Retry-After`：秒数或 HTTP 日期；解析不了返回 null。 */
internal fun parseRetryAfter(value: String?, nowMillis: Long = System.currentTimeMillis()): Long? {
    val v = value?.trim().orEmpty()
    if (v.isEmpty()) return null
    v.toLongOrNull()?.let { return (it.coerceAtLeast(0) * 1000) }
    val date = runCatching {
        java.time.ZonedDateTime.parse(v, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
    }.getOrNull() ?: return null
    return (date - nowMillis).coerceAtLeast(0)
}

/** 给 client 套上连接 / 读取超时（秒）。 */
internal fun OkHttpClient.withTimeouts(connectSeconds: Long, readSeconds: Long): OkHttpClient = newBuilder()
    .connectTimeout(connectSeconds, TimeUnit.SECONDS)
    .readTimeout(readSeconds, TimeUnit.SECONDS)
    .writeTimeout(readSeconds, TimeUnit.SECONDS)
    .build()

/** 写入请求头；非法头（中文值等）只跳过该条。 */
internal fun Request.Builder.headersSafely(headers: Map<String, String>): Request.Builder = apply {
    for ((name, value) in headers) {
        try {
            header(name, value)
        } catch (_: IllegalArgumentException) {
            // 跳过
        }
    }
}
