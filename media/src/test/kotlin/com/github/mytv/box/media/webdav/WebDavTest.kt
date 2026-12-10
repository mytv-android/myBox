package com.github.mytv.box.media.webdav

import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.RouteDispatcher
import com.github.mytv.box.media.TestHttp
import com.github.mytv.box.media.bodyText
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.time.Instant

class WebDavTest {

    // ------------------------------------------------------------------ multistatus 样本

    @Test
    fun nginxDavExt() {
        val list = WebDavParser.parse(NGINX.toByteArray(), "http://nas:8080/dav/movies/".toHttpUrl())
        assertEquals(3, list.size)
        val dir = list[0]
        assertTrue(dir.isCollection)
        assertEquals(listOf("dav", "movies"), dir.segments)
        val movie = list[1]
        assertFalse(movie.isCollection)
        assertEquals(listOf("dav", "movies", "北纬零度 (2025).mkv"), movie.segments)
        assertEquals(7_612_345_678L, movie.contentLength)
        assertEquals(Instant.parse("2025-12-02T10:00:00Z").toEpochMilli(), movie.lastModified)
        // 子目录：resourcetype 为 collection
        assertTrue(list[2].isCollection)
        assertEquals(-1L, list[2].contentLength)
    }

    @Test
    fun apacheModDavWithLp1PrefixAnd404Propstat() {
        val list = WebDavParser.parse(APACHE.toByteArray(), "http://nas/webdav/TV/".toHttpUrl())
        assertEquals(2, list.size)
        assertTrue(list[0].isCollection)
        val ep = list[1]
        assertEquals("Breaking Bad S01E01.mkv", ep.segments.last())
        assertEquals(1_468_006_400L, ep.contentLength)
        assertEquals("video/x-matroska", ep.contentType)
        assertEquals("\"577d0000-5f1\"", ep.etag)
        // 404 那段 propstat 里的 displayname 不算
        assertNull(ep.displayName)
    }

    @Test
    fun nextcloudSabre() {
        val list = WebDavParser.parse(NEXTCLOUD.toByteArray(), "https://cloud.example.com/remote.php/dav/files/alice/Movies/".toHttpUrl())
        assertEquals(3, list.size)
        assertTrue(list[0].isCollection)
        val file = list[1]
        assertEquals("Spirited Away + 千与千寻.mp4", file.segments.last())
        assertEquals(1_234_567_890L, file.contentLength)
        assertEquals("video/mp4", file.contentType)
        assertTrue(list[2].isCollection)
        assertEquals("Extras", list[2].segments.last())
    }

    @Test
    fun alistGoWebdavWithAbsoluteUrlHref() {
        val list = WebDavParser.parse(ALIST.toByteArray(), "http://192.168.1.5:5244/dav/阿里云盘/电影/".toHttpUrl())
        assertEquals(2, list.size)
        assertEquals(listOf("dav", "阿里云盘", "电影"), list[0].segments)
        val f = list[1]
        assertEquals("流浪地球2.2023.2160p.mkv", f.segments.last())
        assertEquals(30_000_000_000L, f.contentLength)
        // href 是完整地址（另一个主机名），解析成绝对地址
        assertEquals("nas.local", f.url.host)
    }

    @Test
    fun notMultistatusIsProtocolError() {
        try {
            WebDavParser.parse("<html><body>Login</body></html>".toByteArray(), "http://h/".toHttpUrl())
            fail()
        } catch (e: MediaException) {
            assertEquals(MediaErrorKind.Protocol, e.kind)
        }
    }

    @Test
    fun dateFormats() {
        assertEquals(Instant.parse("2025-12-02T10:00:00Z").toEpochMilli(), WebDavParser.parseDate("Tue, 02 Dec 2025 10:00:00 GMT"))
        assertEquals(Instant.parse("2025-11-30T12:00:00Z").toEpochMilli(), WebDavParser.parseDate("2025-11-30T12:00:00Z"))
        assertNull(WebDavParser.parseDate("garbage"))
    }

    // ------------------------------------------------------------------ 认证

    @Test
    fun digestRfc2617GoldenVector() {
        // RFC 2617 §3.5 的示例：Mufasa / "Circle Of Life"
        val challenge = DigestChallenge(
            realm = "testrealm@host.com",
            nonce = "dcd98b7102dd2f0e8b11d0f600bfb0c093",
            opaque = "5ccc069c403ebaf9f0171e9517f40e41",
            algorithm = "MD5",
            qop = "auth",
            stale = false,
        )
        val header = HttpAuth.digestHeader(challenge, "Mufasa", "Circle Of Life", "GET", "/dir/index.html", "00000001", "0a4f113b")
        assertTrue(header, header.startsWith("Digest "))
        assertTrue(header, header.contains("response=\"6629fae49393a05397450978507c4ef1\""))
        assertTrue(header, header.contains("username=\"Mufasa\""))
        assertTrue(header, header.contains("nc=00000001"))
        assertTrue(header, header.contains("opaque=\"5ccc069c403ebaf9f0171e9517f40e41\""))
    }

    private val server = MockWebServer()

    @Before
    fun setUp() = server.start()

    @After
    fun tearDown() = server.close()

    @Test
    fun listViaPropfindWithBasicAuth() = runBlocking {
        val dispatcher = RouteDispatcher { r ->
            when {
                r.headers["Authorization"] == null -> TestHttp.status(401, mapOf("WWW-Authenticate" to "Basic realm=\"dav\""))
                r.method == "PROPFIND" -> TestHttp.xml(NGINX.replace("/dav/movies/", "/dav/movies/"))
                else -> null
            }
        }
        server.dispatcher = dispatcher
        val client = WebDavClient(WebDavConfig(server.url("/dav/").toString(), "alice", "p@ss"), TestHttp.client)
        val listing = client.list("/movies")
        assertEquals(listOf("/movies/北纬零度 (2025).mkv", "/movies/Season 1"), listing.entries.map { it.path })
        val movie = listing.entries[0]
        assertEquals("video/x-matroska", movie.mimeType)
        assertFalse(movie.isDirectory)
        val req = dispatcher.requests.last()
        assertEquals("PROPFIND", req.method)
        assertEquals("1", req.headers["Depth"])
        assertEquals("/dav/movies/", req.url.encodedPath)
        assertTrue(req.bodyText().contains("getcontentlength"))
        // 预先带 Basic：除第一次外不再 401
        assertNotNull(req.headers["Authorization"])
        assertEquals(mapOf("Authorization" to okhttp3.Credentials.basic("alice", "p@ss")), client.playbackHeaders())
        assertFalse(client.requiresDigest)
    }

    @Test
    fun digestAuthFlow() = runBlocking {
        val dispatcher = RouteDispatcher { r ->
            val auth = r.headers["Authorization"]
            when {
                auth == null || !auth.startsWith("Digest ") -> TestHttp.status(
                    401,
                    mapOf("WWW-Authenticate" to "Digest realm=\"nas\", qop=\"auth\", nonce=\"abc123\", opaque=\"xyz\", algorithm=MD5"),
                )
                r.method == "PROPFIND" -> TestHttp.xml(APACHE)
                else -> null
            }
        }
        server.dispatcher = dispatcher
        val client = WebDavClient(WebDavConfig(server.url("/webdav/").toString(), "bob", "pw"), TestHttp.client)
        val listing = client.list("/TV")
        assertEquals(1, listing.entries.size)
        assertTrue(client.requiresDigest)
        // Digest 不能当静态头交给播放器
        assertTrue(client.playbackHeaders().isEmpty())
        val authed = dispatcher.requests.last().headers["Authorization"]!!
        assertTrue(authed, authed.contains("realm=\"nas\"") && authed.contains("uri=\"/webdav/TV/\""))
    }

    @Test
    fun unauthorizedWithoutCredentials() = runBlocking {
        server.dispatcher = RouteDispatcher { TestHttp.status(401, mapOf("WWW-Authenticate" to "Basic realm=\"dav\"")) }
        val client = WebDavClient(WebDavConfig(server.url("/").toString()), TestHttp.client)
        try {
            client.list("/")
            fail()
        } catch (e: MediaException) {
            assertEquals(MediaErrorKind.Unauthorized, e.kind)
        }
    }

    @Test
    fun urlNormalization() {
        assertEquals("http://192.168.1.5:5244/", WebDavConfig.normalizeUrl("192.168.1.5")?.toString())
        assertEquals("http://192.168.1.5:5244/dav/", WebDavConfig.normalizeUrl("192.168.1.5/dav")?.toString())
        assertEquals("https://dav.example.com/", WebDavConfig.normalizeUrl("https://dav.example.com")?.toString())
        val c = WebDavClient(WebDavConfig("http://nas/dav/"), TestHttp.client)
        assertEquals("http://nas/dav/%E7%94%B5%E5%BD%B1/a%20b.mkv", c.urlOf("/电影/a b.mkv").toString())
        assertEquals("http://nas/dav/%E7%94%B5%E5%BD%B1/", c.urlOf("/电影", directory = true).toString())
    }

    companion object {
        /** nginx + nginx-dav-ext-module。 */
        val NGINX = """<?xml version="1.0" encoding="utf-8" ?>
<D:multistatus xmlns:D="DAV:">
<D:response>
<D:href>/dav/movies/</D:href>
<D:propstat>
<D:prop>
<D:displayname>movies</D:displayname>
<D:getlastmodified>Mon, 01 Dec 2025 08:12:03 GMT</D:getlastmodified>
<D:resourcetype><D:collection/></D:resourcetype>
<D:lockdiscovery/>
<D:supportedlock>
</D:supportedlock>
</D:prop>
<D:status>HTTP/1.1 200 OK</D:status>
</D:propstat>
</D:response>
<D:response>
<D:href>/dav/movies/%E5%8C%97%E7%BA%AC%E9%9B%B6%E5%BA%A6%20(2025).mkv</D:href>
<D:propstat>
<D:prop>
<D:displayname>北纬零度 (2025).mkv</D:displayname>
<D:getcontentlength>7612345678</D:getcontentlength>
<D:getlastmodified>Tue, 02 Dec 2025 10:00:00 GMT</D:getlastmodified>
<D:resourcetype></D:resourcetype>
<D:lockdiscovery/>
</D:prop>
<D:status>HTTP/1.1 200 OK</D:status>
</D:propstat>
</D:response>
<D:response>
<D:href>/dav/movies/Season%201/</D:href>
<D:propstat>
<D:prop>
<D:displayname>Season 1</D:displayname>
<D:getlastmodified>Tue, 02 Dec 2025 10:00:00 GMT</D:getlastmodified>
<D:resourcetype><D:collection/></D:resourcetype>
</D:prop>
<D:status>HTTP/1.1 200 OK</D:status>
</D:propstat>
</D:response>
</D:multistatus>"""

        /** Apache httpd mod_dav：活属性用 lp1 前缀，缺失属性单独一段 404 propstat。 */
        val APACHE = """<?xml version="1.0" encoding="utf-8"?>
<D:multistatus xmlns:D="DAV:" xmlns:ns0="DAV:">
<D:response xmlns:lp1="DAV:" xmlns:lp2="http://apache.org/dav/props/">
<D:href>/webdav/TV/</D:href>
<D:propstat>
<D:prop>
<lp1:resourcetype><D:collection/></lp1:resourcetype>
<lp1:creationdate>2025-11-30T12:00:00Z</lp1:creationdate>
<lp1:getlastmodified>Sun, 30 Nov 2025 12:00:00 GMT</lp1:getlastmodified>
<lp1:getetag>"1000-5f0"</lp1:getetag>
<D:getcontenttype>httpd/unix-directory</D:getcontenttype>
</D:prop>
<D:status>HTTP/1.1 200 OK</D:status>
</D:propstat>
<D:propstat>
<D:prop>
<D:displayname/>
</D:prop>
<D:status>HTTP/1.1 404 Not Found</D:status>
</D:propstat>
</D:response>
<D:response xmlns:lp1="DAV:" xmlns:lp2="http://apache.org/dav/props/">
<D:href>/webdav/TV/Breaking%20Bad%20S01E01.mkv</D:href>
<D:propstat>
<D:prop>
<lp1:resourcetype/>
<lp1:creationdate>2025-12-01T09:30:00Z</lp1:creationdate>
<lp1:getcontentlength>1468006400</lp1:getcontentlength>
<lp1:getlastmodified>Mon, 01 Dec 2025 09:30:00 GMT</lp1:getlastmodified>
<lp1:getetag>"577d0000-5f1"</lp1:getetag>
<lp2:executable>F</lp2:executable>
<D:getcontenttype>video/x-matroska</D:getcontenttype>
</D:prop>
<D:status>HTTP/1.1 200 OK</D:status>
</D:propstat>
<D:propstat>
<D:prop>
<D:displayname>should-not-be-used</D:displayname>
</D:prop>
<D:status>HTTP/1.1 404 Not Found</D:status>
</D:propstat>
</D:response>
</D:multistatus>"""

        /** Nextcloud（Sabre/DAV）：d: 前缀，夹带 oc: / nc: 私有属性，文件名里有 + 和中文。 */
        val NEXTCLOUD = """<?xml version="1.0"?>
<d:multistatus xmlns:d="DAV:" xmlns:s="http://sabredav.org/ns" xmlns:oc="http://owncloud.org/ns" xmlns:nc="http://nextcloud.org/ns">
 <d:response>
  <d:href>/remote.php/dav/files/alice/Movies/</d:href>
  <d:propstat>
   <d:prop>
    <d:getlastmodified>Wed, 03 Dec 2025 01:02:03 GMT</d:getlastmodified>
    <d:resourcetype><d:collection/></d:resourcetype>
    <d:getetag>&quot;692f8a1b2c3d4&quot;</d:getetag>
    <oc:size>2469135780</oc:size>
   </d:prop>
   <d:status>HTTP/1.1 200 OK</d:status>
  </d:propstat>
  <d:propstat>
   <d:prop>
    <d:getcontentlength/>
    <d:getcontenttype/>
   </d:prop>
   <d:status>HTTP/1.1 404 Not Found</d:status>
  </d:propstat>
 </d:response>
 <d:response>
  <d:href>/remote.php/dav/files/alice/Movies/Spirited%20Away%20%2b%20%e5%8d%83%e4%b8%8e%e5%8d%83%e5%af%bb.mp4</d:href>
  <d:propstat>
   <d:prop>
    <d:getlastmodified>Wed, 03 Dec 2025 01:02:03 GMT</d:getlastmodified>
    <d:getcontentlength>1234567890</d:getcontentlength>
    <d:resourcetype/>
    <d:getetag>&quot;abc&quot;</d:getetag>
    <d:getcontenttype>video/mp4</d:getcontenttype>
   </d:prop>
   <d:status>HTTP/1.1 200 OK</d:status>
  </d:propstat>
 </d:response>
 <d:response>
  <d:href>/remote.php/dav/files/alice/Movies/Extras/</d:href>
  <d:propstat>
   <d:prop>
    <d:resourcetype><d:collection/></d:resourcetype>
   </d:prop>
   <d:status>HTTP/1.1 200 OK</d:status>
  </d:propstat>
 </d:response>
</d:multistatus>"""

        /** AList（golang.org/x/net/webdav）：完整 URL 形式的 href 也要认。 */
        val ALIST = """<?xml version="1.0" encoding="UTF-8"?><D:multistatus xmlns:D="DAV:"><D:response><D:href>/dav/%E9%98%BF%E9%87%8C%E4%BA%91%E7%9B%98/%E7%94%B5%E5%BD%B1/</D:href><D:propstat><D:prop><D:displayname>电影</D:displayname><D:getlastmodified>Thu, 04 Dec 2025 00:00:00 GMT</D:getlastmodified><D:resourcetype><D:collection xmlns:D="DAV:"/></D:resourcetype><D:supportedlock><D:lockentry xmlns:D="DAV:"><D:lockscope><D:exclusive/></D:lockscope><D:locktype><D:write/></D:locktype></D:lockentry></D:supportedlock></D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response><D:response><D:href>http://nas.local:5244/dav/%E9%98%BF%E9%87%8C%E4%BA%91%E7%9B%98/%E7%94%B5%E5%BD%B1/%E6%B5%81%E6%B5%AA%E5%9C%B0%E7%90%832.2023.2160p.mkv</D:href><D:propstat><D:prop><D:resourcetype></D:resourcetype><D:getcontentlength>30000000000</D:getcontentlength><D:getlastmodified>Thu, 04 Dec 2025 00:00:00 GMT</D:getlastmodified><D:displayname>流浪地球2.2023.2160p.mkv</D:displayname></D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response></D:multistatus>"""
    }
}
