package com.github.mytv.box.tvbox

import com.github.mytv.box.tvbox.live.Catchup
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigExtrasTest {

    private val base = "http://host/cfg/tv.json"

    private fun single(text: String, baseUrl: String = base): TvBoxConfig =
        (TvBoxConfigParser.parse(text, baseUrl) as ConfigDocument.Single).config

    @Test
    fun rules_bothGenerationsAndLenientLists() {
        val config = single(
            """
            {"rules":[
              {"host":"api.52wyb.com","rule":["m3u8?pt=m3u8"]},
              {"host":"www.maolvys.com","rule":["document.getElementsByClassName('swal-button')[0].click()"],"filter":"ad\\.m3u8"},
              {"hosts":["vip.lz","hd.lz"],"regex":["#EXT-X-DISCONTINUITY[\\s\\S]*","18.0"]},
              {"name":"抖音嗅探","hosts":"douyin.com","regex":["is_play_url="],"exclude":["/ad/"],"script":["document.querySelector('.play').click()"],"click":"x"},
              "./rules.json",
              42
            ]}
            """.trimIndent(),
        )
        assertEquals(4, config.rules.size)
        val legacy = config.rules[0]
        assertTrue(legacy.isLegacy)
        assertEquals("api.52wyb.com", legacy.host)
        assertEquals(listOf("m3u8?pt=m3u8"), legacy.rule)
        assertEquals(listOf("ad\\.m3u8"), config.rules[1].filter)
        val m3 = config.rules[2]
        assertFalse(m3.isLegacy)
        assertEquals(listOf("vip.lz", "hd.lz"), m3.hosts)
        val modern = config.rules[3]
        assertEquals("抖音嗅探", modern.name)
        assertEquals(listOf("douyin.com"), modern.hosts)
        assertEquals(listOf("/ad/"), modern.exclude)
        assertEquals(listOf("x"), modern.click)
        assertEquals(listOf(ConfigInclude("rules", "http://host/cfg/rules.json")), config.includes)
    }

    @Test
    fun hostsDohHeadersProxyIjk() {
        val config = single(
            """
            {
              "hosts": ["img1.wsyzy.org=1.2.3.4", "fiizvfck.top=fan.cloudflare.182682.xyz"],
              "doh": [
                {"name":"Google","url":"https://dns.google/dns-query","ips":["8.8.4.4","8.8.8.8"]},
                {"name":"Cloudflare","url":"https://cloudflare-dns.com/dns-query","ips":"1.1.1.1,1.0.0.1"},
                {"bad": true}
              ],
              "headers": [
                {"host":"img.x.com","header":{"Referer":"https://x.com/","User-Agent":"PC_UA"}},
                {"host":"api.y.com","header":"{\"Cookie\":\"a=1\"}"},
                "../headers.json"
              ],
              "proxy": [{"name":"p","hosts":["*.google.com","youtube.com"],"urls":["http://u:p@10.0.0.1:8080","socks5://10.0.0.2:1080"]}],
              "ijk": [{"group":"软解码","options":[{"category":"4","name":"opensles","value":0},{"category":1,"name":"fflags","value":"fastseek"}]}]
            }
            """.trimIndent(),
        )
        assertEquals(listOf("img1.wsyzy.org=1.2.3.4", "fiizvfck.top=fan.cloudflare.182682.xyz"), config.hosts)
        assertEquals(2, config.doh.size)
        assertEquals(Doh("Google", "https://dns.google/dns-query", listOf("8.8.4.4", "8.8.8.8")), config.doh[0])
        assertEquals(listOf("1.1.1.1", "1.0.0.1"), config.doh[1].ips)
        assertEquals(2, config.headers.size)
        assertEquals(HostHeader("img.x.com", mapOf("Referer" to "https://x.com/", "User-Agent" to "PC_UA")), config.headers[0])
        assertEquals(mapOf("Cookie" to "a=1"), config.headers[1].header)
        assertEquals(listOf(ConfigInclude("headers", "http://host/headers.json")), config.includes)
        assertEquals(ProxyRule("p", listOf("*.google.com", "youtube.com"), listOf("http://u:p@10.0.0.1:8080", "socks5://10.0.0.2:1080")), config.proxy.single())
        val ijk = config.ijk.single()
        assertEquals("软解码", ijk.group)
        assertEquals(listOf(IjkOption(4, "opensles", "0"), IjkOption(1, "fflags", "fastseek")), ijk.options)
    }

    @Test
    fun headers_objectForms() {
        val global = single("""{"headers":{"User-Agent":"okhttp/4","Referer":"https://r/"}}""")
        assertEquals(listOf(HostHeader("*", mapOf("User-Agent" to "okhttp/4", "Referer" to "https://r/"))), global.headers)
        val byHost = single("""{"headers":{"a.com":{"Referer":"https://a/"},"b.com":"{\"Cookie\":\"c=1\"}"}}""")
        assertEquals(listOf(HostHeader("a.com", mapOf("Referer" to "https://a/")), HostHeader("b.com", mapOf("Cookie" to "c=1"))), byHost.headers)
        val includeOnly = single("""{"headers":"./h.json","proxy":"./p.json","doh":["./d.json"],"rules":"./r.json"}""")
        assertEquals(
            listOf("headers", "proxy", "doh", "rules").sorted(),
            includeOnly.includes.map { it.key }.sorted(),
        )
    }

    @Test
    fun wallpapersLogoNoticeEpgDanmakuJarCache() {
        val config = single(
            """
            {"wallpaper":["./a.jpg",{"url":"https://b/2.jpg"},"./a.jpg"],"logo":"./logo.gif","notice":{"msg":"公告内容"},
             "epg":"https://epg/?ch={name}&date={date}","danmaku":{"api":"https://dm.example/"},"assrt":"token123","jarCache":"false"}
            """.trimIndent(),
        )
        assertEquals(listOf("http://host/cfg/a.jpg", "https://b/2.jpg"), config.wallpapers)
        assertEquals("http://host/cfg/a.jpg", config.wallpaper)
        assertEquals("http://host/cfg/logo.gif", config.logo)
        assertEquals("公告内容", config.notice)
        assertEquals("https://epg/?ch={name}&date={date}", config.epg)
        assertEquals("https://dm.example/", config.danmaku)
        assertEquals("token123", config.assrt)
        assertFalse(config.jarCache)

        val plain = single("""{"notice":"hello","danmaku":"https://d/","wallpaper":"https://w/1.jpg, https://w/2.jpg"}""")
        assertEquals("hello", plain.notice)
        assertEquals("https://d/", plain.danmaku)
        assertEquals(listOf("https://w/1.jpg", "https://w/2.jpg"), plain.wallpapers)
        assertTrue(plain.jarCache)
    }

    @Test
    fun lives_threeFormsAndExtendedFields() {
        val config = single(
            """
            {"lives":[
              {"name":"A","url":"./tv.m3u","ua":"UA1","referer":"https://r/","origin":"https://o/","timeZone":"Asia/Shanghai",
               "header":{"X-A":"1"},"catchup":{"type":"append","source":"?ps=${'$'}{(b)yyyyMMddHHmmss}","days":"3"},"timeout":"10",
               "playerType":"2","pass":true,"boot":1,"click":"js","logo":"https://logo/{name}.png"},
              {"group":"央视_1234","channels":[{"name":"CCTV1","urls":["http://a.m3u8","http://b.flv${'$'}备用源"]}]},
              {"group":"redirect","channels":[{"name":"远程","urls":["proxy://do=live&type=txt&ext=aHR0cDovL2EvdHYudHh0"]}]},
              {"group":"卫视","channels":[{"name":"湖南","urls":["http://c.m3u8"]}]},
              {"name":"爬虫直播","type":3,"api":"csp_Live","ext":"./live.json","jar":"./l.jar"},
              {"name":"py","api":"./live.py"},
              {"name":"空","type":0}
            ]}
            """.trimIndent(),
        )
        assertEquals(listOf("A", "直播", "远程", "爬虫直播", "py"), config.lives.map { it.name })
        val a = config.lives[0]
        assertEquals(LiveKind.REMOTE, a.kind)
        assertEquals("http://host/cfg/tv.m3u", a.url)
        assertEquals("Asia/Shanghai", a.timeZone)
        assertEquals(10, a.timeout)
        assertEquals(2, a.playerType)
        assertTrue(a.pass)
        assertTrue(a.boot)
        assertEquals(Catchup(type = "append", source = "?ps=\${(b)yyyyMMddHHmmss}", days = 3), a.catchup)
        assertEquals(
            mapOf("X-A" to "1", "User-Agent" to "UA1", "Referer" to "https://r/", "Origin" to "https://o/"),
            a.headers,
        )
        val inline = config.lives[1]
        assertEquals(LiveKind.INLINE, inline.kind)
        assertEquals(2, (inline.groups as JsonArray).size)
        assertEquals("央视_1234", (inline.groups[0] as JsonObject).str("group"))
        assertEquals("proxy://do=live&type=txt&ext=aHR0cDovL2EvdHYudHh0", config.lives[2].url)
        assertEquals(LiveKind.REMOTE, config.lives[2].kind)
        val spider = config.lives[3]
        assertEquals(LiveKind.SPIDER, spider.kind)
        assertEquals("csp_Live", spider.api)
        assertEquals("http://host/cfg/l.jar", spider.jar)
        assertEquals(LiveKind.SPIDER, config.lives[4].kind)
        assertEquals("http://host/cfg/live.py", config.lives[4].api)
    }

    @Test
    fun cacheRoundTrip_allNewFieldsSerializable() {
        val config = single(
            """
            {"rules":[{"host":"*","rule":["m3u8"]}],"doh":[{"name":"d","url":"https://d/q"}],"headers":[{"host":"h","header":{"a":"b"}}],
             "proxy":[{"hosts":["x"],"urls":["http://1.2.3.4:8"]}],"ijk":[{"group":"g","options":[]}],
             "lives":[{"group":"g","channels":[{"name":"c","urls":["http://a"]}]},{"name":"L","url":"http://l","catchup":{"source":"?x"}}],
             "parses":[{"name":"W","type":0,"url":"https://w/?url=","click":"js"}],"sites":[{"key":"k","api":"http://a","click":"frag;js"}]}
            """.trimIndent(),
        )
        val text = TvBoxConfigParser.json.encodeToString(TvBoxConfig.serializer(), config)
        assertEquals(config, TvBoxConfigParser.json.decodeFromString(TvBoxConfig.serializer(), text))
        assertEquals("js", config.parses.single().click)
        assertEquals("frag;js", config.sites.single().click)
    }

    @Test
    fun mergeInclude_arrayOrKeyedObject_relativeToIncludeUrl() {
        val config = single("""{"rules":["./r.json"],"doh":"./d.json"}""")
        val rules = config.includes.first { it.key == "rules" }
        val merged = TvBoxConfigParser.mergeInclude(config.copy(includes = emptyList()), rules, """{"rules":[{"name":"n","hosts":["a.com"],"regex":["\\.m3u8"]},"./more.json"]}""")
        assertEquals("n", merged.rules.single().name)
        assertEquals(listOf(ConfigInclude("rules", "http://host/cfg/more.json")), merged.includes)
        val doh = config.includes.first { it.key == "doh" }
        val merged2 = TvBoxConfigParser.mergeInclude(merged, doh, """[{"name":"x","url":"./dns-query"}]""")
        assertEquals("http://host/cfg/dns-query", merged2.doh.single().url)
        // 坏文本不改变配置
        assertEquals(merged2, TvBoxConfigParser.mergeInclude(merged2, doh, "<html>"))
    }

    @Test
    fun loader_fetchesIncludesOnceAndIgnoresFailures() = runTest {
        RoutedServer { req ->
            when (req.url.encodedPath) {
                "/cfg.json" -> jsonResponse(
                    """{"sites":[{"key":"k","api":"http://a/api.php"}],"rules":["./r.json","./r.json","./missing.json"],
                       "headers":["./h.json"],"proxy":"./p.json"}""",
                )
                "/r.json" -> jsonResponse("""[{"host":"*","rule":["m3u8"]},"./r2.json"]""")
                "/r2.json" -> jsonResponse("""{"rules":[{"name":"deep","hosts":["x"]}]}""")
                "/h.json" -> jsonResponse("""[{"host":"a","header":{"User-Agent":"UA"}}]""")
                "/p.json" -> jsonResponse("""[{"name":"p","hosts":["b"],"urls":["http://1.1.1.1:80"]}]""")
                else -> notFound()
            }
        }.use { server ->
            val doc = TvBoxConfigLoader(testClient()).load(server.url("/cfg.json")) as ConfigDocument.Single
            val config = doc.config
            assertEquals(listOf("", "deep"), config.rules.map { it.name })
            assertEquals("*", config.rules[0].host)
            assertEquals("UA", config.headers.single().header["User-Agent"])
            assertEquals("p", config.proxy.single().name)
            assertTrue(config.includes.isEmpty())
            assertEquals(1, server.requests.count { it.url.encodedPath == "/r.json" })
        }
    }

    @Test
    fun lenientHelpers() {
        val obj = LenientJson.parse("""{"a":"1","b":true,"c":"yes","d":0,"e":"2.5","f":"x"}""") as JsonObject
        assertEquals(true, obj["a"].toBooleanLenient())
        assertEquals(true, obj["b"].toBooleanLenient())
        assertEquals(true, obj["c"].toBooleanLenient())
        assertEquals(false, obj["d"].toBooleanLenient())
        assertNull(obj["f"].toBooleanLenient())
        assertEquals(2L, obj["e"].toLongLenient())
        assertNull(obj["f"].toLongLenient())
    }
}
