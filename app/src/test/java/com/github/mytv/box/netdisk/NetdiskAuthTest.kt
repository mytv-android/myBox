package com.github.mytv.box.netdisk

import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 扫码登录对着 MockWebServer：夸克的换票与 Cookie 回填、百度的 JSONP、123 的轮询。 */
class NetdiskAuthTest {

    private val server = MockWebServer()

    @Before
    fun setUp() {
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun base(): String = server.url("/").toString().trimEnd('/')

    private fun endpoints() = NetdiskEndpoints(
        quarkUop = base(), quarkSu = base(), quarkPan = base(), quarkDrive = base(),
        ucOpen = base(), ucSu = base(), ucDrive = base(),
        baiduPassport = base(), baiduWappass = base(), baiduPan = base(),
        aliPassport = base(), pan115 = base(), pan123 = base(),
    )

    private fun ok(body: String, cookie: String? = null): MockResponse =
        MockResponse.Builder().code(200).body(body).apply { if (cookie != null) addHeader("Set-Cookie", cookie) }.build()

    @Test
    fun `quark qr start and confirmed poll exchange service ticket for cookies`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                return when (path) {
                    "/cas/ajax/getTokenForQrcodeLogin" ->
                        ok("""{"status":2000000,"data":{"members":{"token":"qr-token"}}}""")
                    "/cas/ajax/getServiceTicketByQrcodeToken" ->
                        ok("""{"status":2000000,"data":{"members":{"service_ticket":"service-ticket"}}}""")
                    "/account/info" ->
                        ok("""{"data":{"uid":"42"}}""", "__pus=pus-value; Path=/")
                    "/1/clouddrive/member" ->
                        ok("""{"data":{"member_id":"42"}}""", "__puus=puus-value; Path=/")
                    else -> MockResponse.Builder().code(404).build()
                }
            }
        }
        val auth = NetdiskAuth(OkHttpClient(), endpoints())

        val session = auth.start(NetdiskDrive.Quark)
        assertTrue(session.qrUrl.contains("token=qr-token"))

        val result = auth.poll(session)
        assertEquals(NetdiskAuth.State.Confirmed, result.state)
        assertEquals("__pus=pus-value; __puus=puus-value", result.credential)
        assertEquals("quark:uid:42", result.ownerId)
        assertTrue(NetdiskCredentials.isUsable(NetdiskDrive.Quark, result.credential))
    }

    @Test
    fun `quark reports waiting and expired states`() = runBlocking {
        var status = 50004001
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
                "/cas/ajax/getTokenForQrcodeLogin" ->
                    ok("""{"status":2000000,"data":{"members":{"token":"t"}}}""")
                "/cas/ajax/getServiceTicketByQrcodeToken" ->
                    ok("""{"status":$status,"data":{"members":{}}}""")
                else -> MockResponse.Builder().code(404).build()
            }
        }
        val auth = NetdiskAuth(OkHttpClient(), endpoints())
        val session = auth.start(NetdiskDrive.Quark)

        assertEquals(NetdiskAuth.State.Waiting, auth.poll(session).state)
        status = 50004002
        assertEquals(NetdiskAuth.State.Expired, auth.poll(session).state)
    }

    @Test
    fun `baidu qr parses jsonp and builds login url`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
                "/v2/api/getqrcode" ->
                    ok("""callback({"sign":"baidu-sign","time":1700000000});""", "BAIDUID=abc; Path=/")
                else -> MockResponse.Builder().code(404).build()
            }
        }
        val auth = NetdiskAuth(OkHttpClient(), endpoints())
        val session = auth.start(NetdiskDrive.Baidu)
        assertTrue(session.qrUrl.contains("sign=baidu-sign"))
        assertTrue(session.qrUrl.contains("t=1700000000"))
    }

    @Test
    fun `123 poll confirms with token`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
                "/api/user/qr-code/generate" ->
                    ok("""{"code":0,"data":{"uniID":"uni-1","url":"https://www.123pan.com/qr"}}""")
                "/api/user/qr-code/result" ->
                    ok("""{"code":0,"data":{"loginStatus":3,"token":"token-12345678"}}""")
                else -> MockResponse.Builder().code(404).build()
            }
        }
        val auth = NetdiskAuth(OkHttpClient(), endpoints())
        val session = auth.start(NetdiskDrive.Pan123)
        assertTrue(session.qrUrl.contains("uniID=uni-1"))

        val result = auth.poll(session)
        assertEquals(NetdiskAuth.State.Confirmed, result.state)
        assertEquals("token-12345678", result.credential)
    }
}
