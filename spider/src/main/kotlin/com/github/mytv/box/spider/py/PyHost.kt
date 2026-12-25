package com.github.mytv.box.spider.py

import android.content.Context
import com.github.catvod.Runtime
import com.github.catvod.net.Net
import com.github.catvod.net.OkHttp
import com.github.catvod.utils.Js
import com.github.catvod.utils.Local
import com.github.mytv.box.spider.AndroidLocalContentReader
import com.google.gson.Gson
import com.google.gson.JsonObject
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Python 侧回调宿主的入口（`from com.github.mytv.box.spider.py import PyHost`），全部是静态方法。
 * 放在宿主里（而不是 Python 组件里）：组件经 DexClassLoader 加载，宿主类对它可见；方法签名是组件接口的一部分。
 *
 * - [request]：§7.13.7 的 HTTPS → Java HTTP 兜底，改用宿主 OkHttp（TLS 指纹与浏览器一致）。
 *   移植自 TVBoxOS-M3 `com.undcover.freedom.pyramid.PythonHttp`（AGPL-3.0）；
 * - [cacheGet] / [cacheSet] / [cacheDel]：pyramid 基类的 `getCache/setCache/delCache`，
 *   直接落在 SharedPreferences，不依赖本地服务的 `/cache` 路由（§7.13.6）。
 */
object PyHost {

    private val GSON = Gson()
    private const val PREFS = "spider_py_cache"

    /** 返回 `{"status_code","headers","text","url"}`，出错时 `{"error"}`。 */
    @JvmStatic
    fun request(method: String, url: String, headersJson: String?, body: String?, followRedirects: Boolean): String {
        val result = JsonObject()
        try {
            val builder = Request.Builder().url(url)
            var contentType: String? = null
            if (!headersJson.isNullOrEmpty()) {
                val headers = GSON.fromJson(headersJson, JsonObject::class.java)
                for ((key, value) in headers.entrySet()) {
                    val text = if (value.isJsonNull) "" else value.asString
                    if (key.equals("Content-Type", true)) contentType = text
                    runCatching { builder.header(key, text) }.onFailure { runCatching { builder.addHeader(key, text) } }
                }
            }
            val m = method.uppercase()
            val requestBody = if (m == "GET" || m == "HEAD") null
            else (body ?: "").toRequestBody((contentType ?: "application/json; charset=utf-8").toMediaTypeOrNull())
            val client = OkHttp.client(followRedirects, 15_000)
            client.newCall(builder.method(m, requestBody).build()).execute().use { res ->
                result.addProperty("status_code", res.code)
                val headers = JsonObject()
                for (name in res.headers.names()) headers.addProperty(name, res.headers(name).joinToString(", "))
                result.add("headers", headers)
                result.addProperty("url", res.request.url.toString())
                result.addProperty("text", res.body.string())
            }
        } catch (t: Throwable) {
            return JsonObject().apply { addProperty("error", t.toString()) }.toString()
        }
        return result.toString()
    }

    @JvmStatic
    fun cacheGet(key: String): String = prefs()?.getString(key, "") ?: ""

    @JvmStatic
    fun cacheSet(key: String, value: String) {
        prefs()?.edit()?.putString(key, value)?.apply()
    }

    @JvmStatic
    fun cacheDel(key: String) {
        prefs()?.edit()?.remove(key)?.apply()
    }

    /** 按地址读本机文本：支持 `file://`、绝对路径、`content://` 与已授权的 SAF 目录（同目录模块用）。 */
    @JvmStatic
    fun readText(address: String): String = AndroidLocalContentReader(Runtime.context()).read(address).toString(Charsets.UTF_8)

    /** FongMi 新版 Python SDK 的 `self.net` / `self.local` / `self.js` 背后的宿主对象。 */
    @JvmStatic
    fun newNet(siteKey: String): Any = Net(null, siteKey)

    @JvmStatic
    fun newLocal(siteKey: String): Any = Local(siteKey)

    @JvmStatic
    fun newJs(): Any = Js()

    private fun prefs() = Runtime.contextOrNull()?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
