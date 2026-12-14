package com.github.mytv.box.conflux

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * `ctx.http`（协议 · 运行时 · http）：请求 origin 必须包含在包的 `permissions.network` 里；
 * 非 2xx 不抛异常，交给脚本判断。所有调用都在 JS 线程上同步执行。
 */
internal class ConfluxHttp(private val client: OkHttpClient) {

    fun request(
        manifest: ConfluxPackageManifest,
        method: String,
        url: String,
        body: String?,
        options: JsonObject,
    ): String {
        val base = url.toHttpUrlOrNull() ?: throw ConfluxException.invalid("无效的请求地址：$url")
        val target = withQuery(base, options["query"])
        checkPermission(manifest, target)
        val headers = options["headers"] as? JsonObject
        val timeout = (options["timeoutMs"]?.primitiveLong() ?: DEFAULT_TIMEOUT_MS).coerceIn(1_000L, MAX_TIMEOUT_MS)
        val follow = (options["followRedirects"] as? JsonPrimitive)?.booleanOrNull ?: true
        val callClient = client.newBuilder()
            .followRedirects(follow)
            .followSslRedirects(follow)
            .callTimeout(timeout, TimeUnit.MILLISECONDS)
            .readTimeout(timeout, TimeUnit.MILLISECONDS)
            .build()

        val builder = Request.Builder().url(target)
        headers?.forEach { (k, v) ->
            val value = (v as? JsonPrimitive)?.contentOrNull ?: return@forEach
            runCatching { builder.header(k, value) }
        }
        if (method.equals("POST", true)) {
            val contentType = headers?.entries?.firstOrNull { it.key.equals("Content-Type", true) }
                ?.value?.let { (it as? JsonPrimitive)?.contentOrNull }
            val requestBody = (body ?: "").toByteArray(Charsets.UTF_8)
                .toRequestBody((contentType ?: "application/json").toMediaTypeOrNull())
            builder.post(requestBody)
        } else {
            builder.get()
        }

        return try {
            callClient.newCall(builder.build()).execute().use { response ->
                val bytes = response.body.bytes()
                val charset = runCatching { response.body.contentType()?.charset() }.getOrNull() ?: Charsets.UTF_8
                val out = JsonObject(
                    linkedMapOf(
                        "status" to JsonPrimitive(response.code),
                        "headers" to JsonObject(response.headers.toMultimap().mapValues { (_, values) ->
                            JsonPrimitive(values.joinToString(", "))
                        }),
                        "data" to JsonPrimitive(String(bytes, charset)),
                    ),
                )
                out.toString()
            }
        } catch (e: ConfluxException) {
            throw e
        } catch (e: Exception) {
            throw ConfluxException.unavailable("请求失败：${e.message ?: url}", e)
        }
    }

    private fun withQuery(url: HttpUrl, query: JsonElement?): HttpUrl {
        val obj = query as? JsonObject ?: return url
        val builder = url.newBuilder()
        obj.forEach { (key, value) ->
            when (value) {
                is JsonArray -> value.forEach { item -> (item as? JsonPrimitive)?.contentOrNull?.let { builder.addQueryParameter(key, it) } }
                is JsonPrimitive -> value.contentOrNull?.let { builder.addQueryParameter(key, it) }
                else -> Unit
            }
        }
        return builder.build()
    }

    private fun checkPermission(manifest: ConfluxPackageManifest, url: HttpUrl) {
        val allowed = manifest.permissions?.network.orEmpty()
        if (allowed.isEmpty()) throw ConfluxException.invalid("扩展没有声明网络权限：${url.origin()}")
        val ok = allowed.any { entry ->
            val perm = entry.trim().toHttpUrlOrNull() ?: return@any false
            perm.scheme.equals(url.scheme, true) &&
                perm.host.equals(url.host, true) &&
                (perm.port == url.port || perm.port == defaultPort(perm.scheme))
        }
        if (!ok) throw ConfluxException.invalid("扩展没有访问 ${url.origin()} 的网络权限")
    }

    private fun defaultPort(scheme: String): Int = if (scheme.equals("https", true)) 443 else 80

    private fun HttpUrl.origin(): String = "$scheme://$host${if (port == defaultPort(scheme)) "" else ":$port"}"

    private fun JsonElement.primitiveLong(): Long? = (this as? JsonPrimitive)?.longOrNull

    companion object {
        private const val DEFAULT_TIMEOUT_MS = 15_000L
        private const val MAX_TIMEOUT_MS = 30_000L
    }
}
