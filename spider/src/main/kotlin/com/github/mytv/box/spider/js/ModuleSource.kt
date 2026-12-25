package com.github.mytv.box.spider.js

import android.content.Context
import com.github.catvod.crawler.SpiderDebug
import com.github.catvod.net.OkHttp
import com.github.mytv.box.spider.AndroidLocalContentReader
import com.github.mytv.box.spider.SpiderSpecs
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * JS 模块来源（规范 §4.4.2）：`http(s)://` 网络、`assets://` / `lib/` 宿主资源、`file://` 本地文件、`catvod` 内置模块。
 *
 * - 网络模块进程内缓存，并落盘到 `filesDir/spider/js/`；网络失败时退回磁盘缓存（断网也能起爬虫）。
 * - `assets://js/lib/X` / `lib/X`：myBox 不内置 drpy2 / cheerio 等第三方库；宿主 assets 里没有时，
 *   按配置地址解析 `./lib/X`（几乎所有 drpy2 配置都把库放在配置同级的 `lib/` 下），这是 myBox 的兼容扩展。
 */
internal class ModuleSource(private val context: Context, private val configUrl: String) {

    private val dir = File(context.filesDir, "spider/js").apply { mkdirs() }
    private val localContent = AndroidLocalContentReader(context)

    fun load(name: String): String? {
        val n = name.trim()
        return when {
            n == "catvod" || n == "catvod.js" || n == "assets://js/lib/catvod.js" -> JsScripts.CATVOD
            // FongMi 的脚本会直接从内置 net.js 导入 net / local / proxyUrl 等，myBox 用同一份 catvod 模块提供
            n == "assets://js/lib/net.js" -> JsScripts.CATVOD
            n.startsWith("http://", true) || n.startsWith("https://", true) -> fetch(n)
            n.startsWith("assets://") -> asset(n.removePrefix("assets://"))
            n.startsWith("assets/") -> asset(n.removePrefix("assets/"))
            n.startsWith("lib/") -> asset("js/$n")
            n.startsWith("file://") || n.startsWith("file:/") || n.startsWith("content:", true) -> local(n)
            n.startsWith("/") -> local(n)
            else -> null
        }?.let(::clean)?.takeUnless(::isInvalid)
    }

    private fun fetch(url: String): String? {
        MEMORY[url]?.let { return it }
        val file = File(dir, SpiderSpecs.md5Hex(url) + ".js")
        val text = try {
            OkHttp.client().newCall(Request.Builder().url(url).build()).execute().use { res ->
                if (!res.isSuccessful) null else res.body.string()
            }
        } catch (e: Exception) {
            SpiderDebug.log("JS 模块下载失败：$url（${e.message}）")
            null
        }
        if (text != null && !isInvalid(clean(text))) {
            MEMORY[url] = text
            runCatching { file.writeText(text) }
            return text
        }
        return if (file.isFile) file.readText().also { MEMORY[url] = it } else text
    }

    private fun asset(path: String): String? {
        val bundled = runCatching { context.assets.open(path).use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
        if (bundled != null) return bundled
        val fileName = path.substringAfterLast('/')
        if (configUrl.startsWith("http", true) && fileName.isNotEmpty()) {
            return fetch(SpiderSpecs.resolve(configUrl, "./lib/$fileName"))
        }
        if ((configUrl.startsWith("content:", true) || configUrl.startsWith("file:", true)) && fileName.isNotEmpty()) {
            return local(SpiderSpecs.resolve(configUrl, "./lib/$fileName"))
        }
        return null
    }

    private fun local(address: String): String? = runCatching {
        localContent.read(address).toString(Charsets.UTF_8)
    }.getOrNull()

    companion object {
        private val MEMORY = ConcurrentHashMap<String, String>()

        fun clean(text: String): String = text.removePrefix("﻿")

        /** M3 `isInvalidModuleContent`：HTML 错误页、404 文本。 */
        fun isInvalid(content: String?): Boolean {
            if (content.isNullOrBlank()) return true
            val lower = content.trim().removePrefix("﻿").trim().lowercase()
            return lower.startsWith("<") || lower.startsWith("{\"code\":404") || lower.startsWith("404") || lower.startsWith("not found")
        }
    }
}
