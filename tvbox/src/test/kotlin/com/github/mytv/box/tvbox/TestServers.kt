package com.github.mytv.box.tvbox

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.Buffer
import java.nio.charset.Charset
import java.util.Collections
import java.util.concurrent.TimeUnit

/** 按请求路由的 MockWebServer；记录所有请求，方便断言请求参数与请求头。 */
internal class RoutedServer(private val route: (RecordedRequest) -> MockResponse) : AutoCloseable {
    val requests: MutableList<RecordedRequest> = Collections.synchronizedList(mutableListOf())
    val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                return route(request)
            }
        }
        start()
    }

    fun url(path: String): String = server.url(path).toString()

    override fun close() = server.close()
}

internal fun jsonResponse(body: String, code: Int = 200): MockResponse =
    MockResponse.Builder().code(code).setHeader("Content-Type", "application/json; charset=utf-8").body(body).build()

internal fun textResponse(body: String, code: Int = 200, contentType: String = "text/plain; charset=utf-8"): MockResponse =
    MockResponse.Builder().code(code).setHeader("Content-Type", contentType).body(body).build()

internal fun bytesResponse(bytes: ByteArray, contentType: String): MockResponse =
    MockResponse.Builder().code(200).setHeader("Content-Type", contentType).body(Buffer().write(bytes)).build()

internal fun xmlResponse(body: String, charset: Charset = Charsets.UTF_8): MockResponse =
    bytesResponse(body.toByteArray(charset), "text/xml")

internal fun notFound(): MockResponse = MockResponse.Builder().code(404).body("not found").build()

internal fun testClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(5, TimeUnit.SECONDS)
    .readTimeout(5, TimeUnit.SECONDS)
    .build()
