package com.github.mytv.box.spider

import com.github.catvod.crawler.SpiderDebug
import com.github.mytv.box.tvbox.LocalRequest
import com.github.mytv.box.tvbox.LocalResponse
import com.github.mytv.box.tvbox.LocalRoute
import java.io.ByteArrayInputStream
import java.util.Locale

/**
 * 本地服务的 `/proxy` 路由（规范 §5.9）：把 `http://127.0.0.1:<port>/proxy?...` 交给爬虫处理。
 *
 * 参数 = 查询串（含 POST 表单），再并入请求头（键小写，查询参数同名时以查询参数为准，与 FongMi 一致地
 * 让爬虫能读到 `range` 等头）。分发规则见 [SpiderRegistry.proxy]。
 *
 * 爬虫返回 `Object[]{status, mime, body, headers?}`：body 可为 InputStream / byte[] / String；
 * 第 5 位为 1 时 String body 按 base64 解码（Python 的 5 元组）。302 等重定向通过 headers 的 `Location` 透传。
 */
class SpiderProxyRoute internal constructor(private val registry: SpiderRegistry) : LocalRoute {

    override val prefix: String = "/proxy"

    override fun handle(request: LocalRequest): LocalResponse? {
        if (request.path != prefix && !request.path.startsWith("$prefix/")) return null
        val params = LinkedHashMap<String, String>()
        request.headers.forEach { (k, v) -> params[k.lowercase(Locale.ROOT)] = v }
        params.putAll(request.params)
        val result = try {
            registry.proxy(params)
        } catch (t: Throwable) {
            SpiderDebug.log(t)
            return LocalResponse.text(500, "爬虫代理出错：${t.message ?: t.javaClass.simpleName}")
        } ?: return LocalResponse.text(404, "没有爬虫处理该代理请求")
        return toResponse(result)
    }

    internal companion object {
        fun toResponse(result: Array<Any?>): LocalResponse {
            val status = when (val s = result.getOrNull(0)) {
                is Number -> s.toInt()
                is String -> s.trim().toIntOrNull() ?: 200
                else -> 200
            }
            val mime = (result.getOrNull(1) as? String)?.takeIf(String::isNotBlank) ?: "application/octet-stream"
            val base64 = when (val f = result.getOrNull(4)) {
                is Number -> f.toInt() == 1
                is Boolean -> f
                is String -> f == "1" || f.equals("true", true)
                else -> false
            }
            val headers = LinkedHashMap<String, String>()
            (result.getOrNull(3) as? Map<*, *>)?.forEach { (k, v) -> if (k != null && v != null) headers[k.toString()] = v.toString() }
            val body = SpiderRegistry.body(result.getOrNull(2), base64)
            val length = (body as? ByteArrayInputStream)?.available()?.toLong() ?: -1L
            return LocalResponse(status, mime, body, length, headers)
        }
    }
}
