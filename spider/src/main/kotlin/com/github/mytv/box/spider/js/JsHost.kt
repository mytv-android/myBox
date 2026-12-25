package com.github.mytv.box.spider.js

import android.content.Context
import android.util.Base64
import com.github.catvod.Proxy
import com.github.catvod.Runtime
import com.github.catvod.crawler.SpiderDebug
import com.github.catvod.net.Net
import com.github.catvod.net.OkHttp
import com.github.catvod.utils.Crypto
import com.github.catvod.utils.Local
import com.github.catvod.utils.Trans
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.github.mytv.box.spider.SpiderResultParser
import com.github.mytv.box.tvbox.LocalEndpoint
import com.whl.quickjs.wrapper.JSCallFunction
import com.whl.quickjs.wrapper.JSFunction
import com.whl.quickjs.wrapper.JSObject
import com.whl.quickjs.wrapper.QuickJSContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.Charset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.atomic.AtomicInteger

/**
 * 注入 QuickJS 全局对象的宿主函数（规范 §4.4.3 b / §7.1.2）。
 * 函数集合与签名对齐 TVBoxOS-M3 `crawler/js/Global.java`（AGPL-3.0）；`_http` 的请求/响应规则对齐 M3 `Connect` / `Req`：
 * - `options.complete` 存在 → 异步，回调回到 JS 线程，返回 null；否则同步返回 `{code, headers, content}`；
 * - `buffer`：0 文本（按请求头 Content-Type 的 charset 解码，默认 UTF-8）、1 字节数组、2 base64；
 * - `method`：get / post / header(HEAD)；`postType`：json / form / form-data（`data`），或原样 `body`。
 */
internal class JsHost(
    private val spider: JsSpider,
    private val ctx: QuickJSContext,
    private val net: Net?,
    private val local: Local?,
) {

    private val timers = ConcurrentHashMap<Int, ScheduledFuture<*>>()
    private val timerId = AtomicInteger()

    fun install() {
        val g = ctx.globalObject
        fn(g, "getPort") { LocalEndpoint.port }
        fn(g, "getProxy") { a -> Proxy.getUrl(bool(a, 0, true)) + "?do=js" }
        fn(g, "js2Proxy") { a ->
            val dynamic = bool(a, 0, false)
            val headers = (a.getOrNull(4) as? JSObject)?.stringify() ?: str(a, 4).ifEmpty { "{}" }
            Proxy.getUrl(!dynamic) + "?do=js&from=catvod&siteType=" + str(a, 1) + "&siteKey=" + str(a, 2) +
                "&header=" + URLEncoder.encode(headers, "UTF-8") + "&url=" + URLEncoder.encode(str(a, 3), "UTF-8")
        }
        fn(g, "joinUrl") { a -> HtmlParser.joinUrl(str(a, 0), str(a, 1)) }
        fn(g, "pd") { a -> HtmlParser.parseDomForUrl(str(a, 0), str(a, 1), str(a, 2)) }
        fn(g, "pdfh") { a -> HtmlParser.parseDomForUrl(str(a, 0), str(a, 1), "") }
        fn(g, "pdfa") { a -> ctx.parse(GSON.toJson(HtmlParser.parseDomForArray(str(a, 0), str(a, 1)))) }
        val pdfla = JSCallFunction { a -> ctx.parse(GSON.toJson(HtmlParser.parseDomForList(str(a, 0), str(a, 1), str(a, 2), str(a, 3), str(a, 4)))) }
        g.setProperty("pdfla", pdfla)
        g.setProperty("pdfl", pdfla)
        fn(g, "s2t") { a -> runCatching { Trans.s2t(false, str(a, 0)) }.getOrDefault("") }
        fn(g, "t2s") { a -> runCatching { Trans.t2s(false, str(a, 0)) }.getOrDefault("") }
        fn(g, "md5X") { a -> Crypto.md5(str(a, 0)) }
        fn(g, "sha256X") { a -> Crypto.sha256(str(a, 0)) }
        fn(g, "randomX") { a -> Crypto.randomUrlSafe((a.getOrNull(0) as? Number)?.toInt() ?: 0) }
        fn(g, "aesX") { a -> Crypto.aes(str(a, 0), bool(a, 1, true), str(a, 2), bool(a, 3, false), str(a, 4), str(a, 5).ifEmpty { null }, bool(a, 6, true)) }
        fn(g, "desX") { a -> Crypto.des(str(a, 0), bool(a, 1, true), str(a, 2), bool(a, 3, false), str(a, 4), str(a, 5).ifEmpty { null }, bool(a, 6, true)) }
        fn(g, "rsaX") { a -> Crypto.rsa(str(a, 0), bool(a, 1, true), bool(a, 2, true), str(a, 3), bool(a, 4, false), str(a, 5), bool(a, 6, true)) }
        fn(g, "rsaEncrypt") { a -> rsa(true, str(a, 0), str(a, 1), a.getOrNull(2) as? JSObject) }
        fn(g, "rsaDecrypt") { a -> rsa(false, str(a, 0), str(a, 1), a.getOrNull(2) as? JSObject) }
        fn(g, "_http") { a -> http(str(a, 0), a.getOrNull(1) as? JSObject) }
        fn(g, "setTimeout") { a -> setTimeout(a.getOrNull(0) as? JSFunction, (a.getOrNull(1) as? Number)?.toLong() ?: 0L) }
        fn(g, "clearTimeout") { a ->
            (a.getOrNull(0) as? Number)?.toInt()?.let { timers.remove(it)?.cancel(false) }
            null
        }
        fn(g, "__mybox_local") { a -> sourceLocal(str(a, 0), str(a, 1), a.getOrNull(2) as? String) }
        fn(g, "__mybox_local_legacy") { a -> legacyLocal(str(a, 0), str(a, 1), str(a, 2), a.getOrNull(3) as? String) }
        fn(g, "__mybox_proxyUrl") { a -> proxyUrl(str(a, 0), bool(a, 1, true)) }
        fn(g, "__mybox_eval") { a -> JsSandbox.evaluate(str(a, 0), "{}").get() }
        fn(g, "__mybox_cookie") { a ->
            when (str(a, 0)) {
                "get" -> runCatching { net?.getCookie(str(a, 1)) }.getOrNull().orEmpty()
                "set" -> runCatching { net?.setCookie(str(a, 1), str(a, 2)) == true }.getOrDefault(false)
                else -> null
            }
        }
    }

    private fun fn(target: JSObject, name: String, body: (Array<out Any?>) -> Any?) {
        target.setProperty(name, JSCallFunction { args ->
            try {
                body(args ?: emptyArray())
            } catch (t: Throwable) {
                SpiderDebug.log("JS 宿主函数 $name 失败：${t.message}")
                null
            }
        })
    }

    // ---- _http ----

    private fun http(url: String, options: JSObject?): Any? {
        val json = options?.stringify()?.let { runCatching { JsonParser.parseString(it) as? JsonObject }.getOrNull() } ?: JsonObject()
        val request = buildRequest(url, json)
        val timeout = (json["timeout"]?.takeIf { it.isJsonPrimitive }?.asLong ?: 10_000L).coerceAtLeast(1_000L)
        val redirect = json["redirect"]?.takeIf { it.isJsonPrimitive }?.asInt?.let { it == 1 } ?: true
        val client = OkHttp.client(redirect, timeout)
        val complete = options?.getJSFunction("complete")
        if (complete == null) {
            return try {
                client.newCall(request).execute().use { res -> ctx.parse(success(json, res)) }
            } catch (e: Exception) {
                ctx.parse(error())
            }
        }
        complete.hold()
        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = deliver(complete, error())

            override fun onResponse(call: Call, response: Response) {
                val body = response.use { runCatching { success(json, it) }.getOrElse { error() } }
                deliver(complete, body)
            }
        })
        return null
    }

    private fun deliver(complete: JSFunction, body: String) {
        spider.post(Runnable {
            try {
                complete.call(ctx.parse(body))
            } catch (t: Throwable) {
                SpiderDebug.log("JS http 回调失败：${t.message}")
            } finally {
                complete.release()
            }
        })
    }

    private fun buildRequest(url: String, options: JsonObject): Request {
        val headers = Headers.Builder()
        val headerMap = SpiderResultParser.headerMap(options["headers"])
        headerMap.forEach { (k, v) ->
            try {
                headers.set(k, v)
            } catch (_: IllegalArgumentException) {
                runCatching { headers.addUnsafeNonAscii(k, v) }
            }
        }
        val builder = Request.Builder().url(url).headers(headers.build())
        when (options["method"]?.takeIf { it.isJsonPrimitive }?.asString?.lowercase().orEmpty()) {
            "post" -> builder.post(body(options, headerMap))
            "put" -> builder.put(body(options, headerMap))
            "header", "head" -> builder.head()
            else -> builder.get()
        }
        return builder.build()
    }

    private fun body(options: JsonObject, headers: Map<String, String>): RequestBody {
        val data = options["data"]
        val postType = options["postType"]?.takeIf { it.isJsonPrimitive }?.asString?.lowercase()?.ifEmpty { null } ?: "json"
        val contentType = headers.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value
        if (data != null && !data.isJsonNull) {
            when (postType) {
                "form" -> {
                    val form = FormBody.Builder()
                    toMap(data).forEach { (k, v) -> form.add(k, v) }
                    return form.build()
                }
                "form-data" -> {
                    val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
                    toMap(data).forEach { (k, v) -> multipart.addFormDataPart(k, v) }
                    return multipart.build()
                }
                else -> {
                    val text = if (data.isJsonPrimitive) data.asString else data.toString()
                    return text.toRequestBody((contentType ?: "application/json").toMediaTypeOrNull())
                }
            }
        }
        val raw = options["body"]?.let { if (it.isJsonPrimitive) it.asString else if (it.isJsonNull) null else it.toString() }
        if (raw != null) return raw.toRequestBody(contentType?.toMediaTypeOrNull())
        return ByteArray(0).toRequestBody(null)
    }

    private fun toMap(data: JsonElement): Map<String, String> {
        val obj = when {
            data.isJsonObject -> data.asJsonObject
            data.isJsonPrimitive -> runCatching { JsonParser.parseString(data.asString).asJsonObject }.getOrNull()
            else -> null
        } ?: return emptyMap()
        return obj.entrySet().associate { (k, v) -> k to (if (v.isJsonPrimitive) v.asString else if (v.isJsonNull) "" else v.toString()) }
    }

    private fun success(options: JsonObject, res: Response): String {
        val out = JsonObject()
        out.addProperty("code", res.code)
        val headers = JsonObject()
        res.headers.toMultimap().forEach { (k, v) ->
            if (v.size == 1) headers.addProperty(k, v[0]) else headers.add(k, JsonArray().apply { v.forEach(::add) })
        }
        out.add("headers", headers)
        val bytes = res.body.bytes()
        when (options["buffer"]?.takeIf { it.isJsonPrimitive }?.asInt ?: 0) {
            1 -> out.add("content", JsonArray().apply { bytes.forEach { add(it.toInt()) } })
            2 -> out.addProperty("content", Base64.encodeToString(bytes, Base64.DEFAULT or Base64.NO_WRAP))
            else -> out.addProperty("content", String(bytes, charset(options, res)))
        }
        return out.toString()
    }

    /** M3 `Req.getCharset`：请求头 Content-Type 里的 charset 优先，其次响应头，默认 UTF-8。 */
    private fun charset(options: JsonObject, res: Response): Charset {
        val requested = SpiderResultParser.headerMap(options["headers"]).entries
            .firstOrNull { it.key.equals("Content-Type", true) }?.value?.let(::charsetOf)
        val name = requested ?: res.body.contentType()?.charset()?.name() ?: "UTF-8"
        return runCatching { Charset.forName(name) }.getOrDefault(Charsets.UTF_8)
    }

    private fun charsetOf(contentType: String): String? =
        contentType.split(';').map(String::trim).firstOrNull { it.startsWith("charset=", true) }?.substringAfter('=')?.trim('"', ' ')

    private fun error(): String = """{"headers":{},"content":""}"""

    // ---- 其它 ----

    private fun setTimeout(func: JSFunction?, delay: Long): Int {
        if (func == null) return 0
        func.hold()
        val id = timerId.incrementAndGet()
        timers[id] = spider.schedule(Runnable {
            timers.remove(id)
            try {
                if (!spider.isDestroyed()) func.call()
            } catch (t: Throwable) {
                SpiderDebug.log("JS setTimeout 回调失败：${t.message}")
            } finally {
                func.release()
            }
        }, delay)
        return id
    }

    private fun rsa(encrypt: Boolean, data: String, key: String, options: JSObject?): String {
        val op = options?.stringify()?.let { runCatching { JsonParser.parseString(it).asJsonObject }.getOrNull() }
        val config = op?.get("config")?.takeIf { it.isJsonPrimitive }?.asString
        val type = op?.get("type")?.takeIf { it.isJsonPrimitive }?.asInt ?: 1
        val long = op?.get("long")?.takeIf { it.isJsonPrimitive }?.asInt ?: 1
        val block = op?.get("block")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true
        return runCatching {
            when {
                encrypt && type == 1 -> if (config != null) RSAEncrypt.encryptByPublicKey(data, key, config, long, block) else RSAEncrypt.encryptByPublicKey(data, key, long, block)
                encrypt && type == 2 -> if (config != null) RSAEncrypt.encryptByPrivateKey(data, key, config, long, block) else RSAEncrypt.encryptByPrivateKey(data, key, long, block)
                !encrypt && type == 1 -> if (config != null) RSAEncrypt.decryptByPrivateKey(data, key, config, long, block) else RSAEncrypt.decryptByPrivateKey(data, key, long, block)
                !encrypt && type == 2 -> if (config != null) RSAEncrypt.decryptByPublicKey(data, key, config, long, block) else RSAEncrypt.decryptByPublicKey(data, key, long, block)
                else -> ""
            }
        }.getOrDefault("").orEmpty()
    }

    /** 源级存储（按站点隔离），值是 JSON 文本。 */
    private fun sourceLocal(op: String, key: String, value: String?): Any? {
        val store = local ?: return null
        if (key.isEmpty()) return null
        return when (op) {
            "get" -> store.get(key)
            "set" -> {
                store.set(key, value ?: "null")
                null
            }
            "delete" -> {
                store.delete(key)
                null
            }
            else -> null
        }
    }

    /** M3 `local(rule, key[, value])`：键 `jsRuntime_<rule>_<key>`，全局共享。 */
    private fun legacyLocal(op: String, rule: String, key: String, value: String?): Any? {
        val prefs = Runtime.context().getSharedPreferences("spider_js_local", Context.MODE_PRIVATE)
        val name = "jsRuntime_${rule}_$key"
        return when (op) {
            "get" -> prefs.getString(name, "")
            "set" -> {
                prefs.edit().putString(name, value.orEmpty()).apply()
                null
            }
            "delete" -> {
                prefs.edit().remove(name).apply()
                null
            }
            else -> null
        }
    }

    private fun proxyUrl(paramsJson: String, local: Boolean): String {
        val params = runCatching { JsonParser.parseString(paramsJson).asJsonObject }.getOrNull() ?: JsonObject()
        val sb = StringBuilder(Proxy.getUrl(local)).append("?do=js&siteKey=").append(URLEncoder.encode(spider.siteKey.orEmpty(), "UTF-8"))
        for ((k, v) in params.entrySet()) {
            if (k == "do" || k == "siteKey") continue
            sb.append('&').append(URLEncoder.encode(k, "UTF-8")).append('=').append(URLEncoder.encode(if (v.isJsonPrimitive) v.asString else v.toString(), "UTF-8"))
        }
        return sb.toString()
    }

    private fun str(a: Array<out Any?>, i: Int): String = when (val v = a.getOrNull(i)) {
        null -> ""
        is String -> v
        is Double -> if (v % 1.0 == 0.0 && !v.isInfinite()) v.toLong().toString() else v.toString()
        is JSObject -> v.stringify()
        else -> v.toString()
    }

    private fun bool(a: Array<out Any?>, i: Int, default: Boolean): Boolean = when (val v = a.getOrNull(i)) {
        is Boolean -> v
        is Number -> v.toInt() != 0
        is String -> v == "true" || v == "1"
        else -> default
    }

    companion object {
        private val GSON = Gson()
    }
}
