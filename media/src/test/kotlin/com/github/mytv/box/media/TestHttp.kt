package com.github.mytv.box.media

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/** 测试用的 HTTP 小工具。 */
object TestHttp {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    fun json(body: String, code: Int = 200, headers: Map<String, String> = emptyMap()): MockResponse =
        MockResponse.Builder().code(code).addHeader("Content-Type", "application/json; charset=utf-8").apply {
            headers.forEach { (k, v) -> addHeader(k, v) }
        }.body(body).build()

    fun xml(body: String, code: Int = 207): MockResponse =
        MockResponse.Builder().code(code).addHeader("Content-Type", "application/xml; charset=utf-8").body(body).build()

    fun status(code: Int, headers: Map<String, String> = emptyMap()): MockResponse =
        MockResponse.Builder().code(code).apply { headers.forEach { (k, v) -> addHeader(k, v) } }.build()

    fun text(body: String, code: Int = 200): MockResponse =
        MockResponse.Builder().code(code).addHeader("Content-Type", "text/plain; charset=utf-8").body(body).build()
}

/** 按「方法 + 路径」分发，记录所有请求。 */
class RouteDispatcher(private val routes: (RecordedRequest) -> MockResponse?) : Dispatcher() {
    val requests = CopyOnWriteArrayList<RecordedRequest>()

    override fun dispatch(request: RecordedRequest): MockResponse {
        requests += request
        return routes(request) ?: TestHttp.status(404)
    }

    fun find(method: String, path: String): RecordedRequest? =
        requests.lastOrNull { it.method == method && it.url.encodedPath.equals(path, ignoreCase = true) }
}

fun RecordedRequest.bodyText(): String = body?.utf8() ?: ""
