package com.github.mytv.box.tvbox

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class TvBoxConfigParserTest {

    private val base = "http://host/cfg/tv.json?token=1"

    private fun single(text: String, baseUrl: String = base): TvBoxConfig {
        val doc = TvBoxConfigParser.parse(text, baseUrl)
        assertTrue("expected Single, got $doc", doc is ConfigDocument.Single)
        return (doc as ConfigDocument.Single).config
    }

    @Test
    fun goldenVector_commentsAndTrailingComma() {
        // 规范 §9.4 配置解析黄金向量
        val text = """
            // 注释与尾逗号必须被接受
            {
              "spider": "./a.jar;md5;d41d8cd98f00b204e9800998ecf8427e",   // 尾逗号
              "sites": [{"key":"k","name":"n","type":1,"api":"http://x/api.php/provide/vod/"}],}
        """.trimIndent()
        val decoded = TvBoxConfigParser.decodeText(text.toByteArray())
        assertTrue(decoded.startsWith("{"))
        val config = single(decoded)
        assertEquals("http://host/cfg/a.jar;md5;d41d8cd98f00b204e9800998ecf8427e", config.spider)
        assertEquals(1, config.sites.size)
        assertEquals(Site(key = "k", name = "n", type = 1, api = "http://x/api.php/provide/vod/"), config.sites[0])
    }

    @Test
    fun decodeText_stripsCommentsOutsideStringsOnly() {
        val text = "﻿/* head */ {\"a\": \"http://x/y\", // c1\n \"b\": 'it''s /* not */', /* c2 */ \"c\": 1}\n# tail"
        val decoded = TvBoxConfigParser.decodeText(text.toByteArray())
        assertEquals("{\"a\": \"http://x/y\", \n \"b\": 'it''s /* not */',   \"c\": 1}", decoded)
    }

    @Test
    fun fullConfig_relativePathsUnknownKeysAndIntsAsStrings() {
        val text = """
            {
              "spider": "./jar/a.jar;md5;d41d8cd98f00b204e9800998ecf8427e",
              'wallpaper': './img/bg.jpg,./img/bg2.jpg',
              sites: [
                {"key":"k","name":"n","type":"1","api":"http://x/api.php/provide/vod/","searchable":"0",
                 "quickSearch": 0, "playerType":"2","timeout":"10","categories":"电影, 剧集","hide":"1",
                 "unknownKey":{"a":1}, "style": {"type":"rect"}},
                {"key":"js","type":3,"api":"./js/a.js","ext":"./json/a.json","jar":"../jar/b.jar;md5;./jar/b.md5"},
                {"key":"csp","type":3,"api":"csp_AList","ext":{"url":"./alist.json","header":{"Referer":"./keep"}}},
                {"name":"无键站","type":1,"api":"http://y/api.php","playUrl":"/jx/?url="},
                "garbage",
                {"key":"weird","type":{"x":1},"searchable":"yes","name":""},
                {"type":1}
              ],
              "lives": [
                {"name":"live","type":"0","url":"./tv.txt","epg":"http://epg/?ch={name}&date={date}",
                 "logo":"/logo/{name}.png","header":{"User-Agent":"okhttp/4"}},
                {"group":"央视","channels":[{"name":"CCTV1","urls":["http://a.m3u8"]}]}
              ],
              "parses": [
                {"name":"J","type":"1","url":"http://jx/?url=","ext":{"flag":["qq","qiyi"]}},
                {"name":"W","type":0,"url":"./web/?url="}
              ],
              "flags": ["qq", "qiyi", {"name":"obj"}],
              "ads": ["ad.com"],
              "rules": [{"host":"*","rule":["m3u8"]}],
              "doh": [{"name":"Google","url":"https://dns.google/dns-query"}]
            }
        """.trimIndent()
        val config = single(TvBoxConfigParser.decodeText(text.toByteArray()))

        assertEquals("http://host/cfg/jar/a.jar;md5;d41d8cd98f00b204e9800998ecf8427e", config.spider)
        assertEquals("http://host/cfg/img/bg.jpg", config.wallpaper)
        assertEquals(listOf("k", "js", "csp", "无键站", "weird"), config.sites.map { it.key })

        val k = config.sites[0]
        assertEquals(1, k.type)
        assertEquals(0, k.searchable)
        assertEquals(0, k.quickSearch)
        assertEquals(1, k.filterable)
        assertEquals(2, k.playerType)
        assertEquals(10, k.timeout)
        assertEquals(1, k.hide)
        assertEquals(listOf("电影", "剧集"), k.categories)

        val js = config.sites[1]
        assertEquals("http://host/cfg/js/a.js", js.api)
        assertEquals(JsonPrimitive("http://host/cfg/json/a.json"), js.ext)
        assertEquals("http://host/jar/b.jar;md5;http://host/cfg/jar/b.md5", js.jar)

        val csp = config.sites[2]
        assertEquals("csp_AList", csp.api)
        val ext = csp.ext as JsonObject
        assertEquals("http://host/cfg/alist.json", ext["url"]!!.jsonPrimitive.content)
        // header 下的值不参与路径解析
        assertEquals("./keep", (ext["header"] as JsonObject)["Referer"]!!.jsonPrimitive.content)

        val noKey = config.sites[3]
        assertEquals("无键站", noKey.name)
        assertEquals("http://host/jx/?url=", noKey.playUrl)

        val weird = config.sites[4]
        assertEquals(0, weird.type) // 无法识别的 int 回落默认值
        assertEquals(1, weird.searchable)
        assertEquals("weird", weird.name) // 空名称回落为 key

        // 形态 A 一项 + 形态 B 内联分组合并成的一项（url 为空，app 现有的直播页按 url 过滤掉它）
        assertEquals(2, config.lives.size)
        assertEquals(LiveKind.INLINE, config.lives[1].kind)
        assertEquals("", config.lives[1].url)
        val live = config.lives[0]
        assertEquals("http://host/cfg/tv.txt", live.url)
        assertEquals("http://epg/?ch={name}&date={date}", live.epg)
        assertEquals("http://host/logo/{name}.png", live.logo)
        assertEquals("okhttp/4", live.ua)

        assertEquals(listOf("J", "W"), config.parses.map { it.name })
        assertEquals(1, config.parses[0].type)
        assertEquals("http://jx/?url=", config.parses[0].url)
        assertEquals("http://host/cfg/web/?url=", config.parses[1].url)

        assertEquals(listOf("qq", "qiyi"), config.flags)
        assertEquals(listOf("ad.com"), config.ads)
    }

    @Test
    fun lenientSyntax_gsonCompatible() {
        val text = """
            # 井号注释
            {
              sites = [ {key: k1; name: '站点'; type: 1; api: "http://a/api.php"} ;
                        {'key' => 'k2', 'api': 'http://b/api.php',}, ],
              flags: [qq, youku,],
            }
            {"sites": [{"key":"second-config-ignored"}]}
        """.trimIndent()
        val config = single(text)
        assertEquals(listOf("k1", "k2"), config.sites.map { it.key })
        assertEquals("站点", config.sites[0].name)
        assertEquals(1, config.sites[0].type)
        assertEquals(listOf("qq", "youku"), config.flags)
    }

    @Test
    fun relativeResolution_variants() {
        val text = """{"sites":[
            {"key":"a","api":"../up/a.js"},
            {"key":"b","api":"/root/b.js"},
            {"key":"c","api":"//cdn.example.com/c.js"},
            {"key":"d","api":"./x/../y/./d.js?u=./keep"},
            {"key":"e","api":"https://abs/e.js"},
            {"key":"f","api":"./中文 路径/通用.js"}
        ]}"""
        val apis = single(text, "https://h.com/a/b/c.json").sites.map { it.api }
        assertEquals(
            listOf(
                "https://h.com/a/up/a.js",
                "https://h.com/root/b.js",
                "https://cdn.example.com/c.js",
                "https://h.com/a/b/y/d.js?u=./keep",
                "https://abs/e.js",
                "https://h.com/a/b/中文 路径/通用.js",
            ),
            apis,
        )
        // file:// 基准同样可用
        assertEquals("file:///sdcard/tv/x.js", single("""{"sites":[{"key":"a","api":"./x.js"}]}""", "file:///sdcard/tv/c.json").sites[0].api)
        // 没有 baseUrl 时原样保留
        assertEquals("./x.js", single("""{"sites":[{"key":"a","api":"./x.js"}]}""", "").sites[0].api)
    }

    @Test
    fun relativeResolution_safDocumentTree() {
        val base = "content://com.android.externalstorage.documents/tree/primary%3ADownload/document/primary%3ADownload%2Ftv%2Fconfig.json"
        val text = """{"spider":"./spider.jar","sites":[
            {"key":"a","api":"../jar/a.js"},
            {"key":"b","api":"/root.js"},
            {"key":"c","api":"./中文 名.js"}
        ]}"""
        val config = single(text, base)
        assertEquals(
            "content://com.android.externalstorage.documents/tree/primary%3ADownload/document/primary%3ADownload%2Ftv%2Fspider.jar",
            config.spider,
        )
        assertEquals(
            listOf(
                "content://com.android.externalstorage.documents/tree/primary%3ADownload/document/primary%3ADownload%2Fjar%2Fa.js",
                "content://com.android.externalstorage.documents/tree/primary%3ADownload/document/primary%3ADownload%2Froot.js",
                "content://com.android.externalstorage.documents/tree/primary%3ADownload/document/primary%3ADownload%2Ftv%2F%E4%B8%AD%E6%96%87%20%E5%90%8D.js",
            ),
            config.sites.map { it.api },
        )
    }

    @Test
    fun wallpaper_arrayAndObjectForms() {
        assertEquals("http://host/cfg/w.jpg", single("""{"wallpaper":[{"url":"./w.jpg"},"x.jpg"]}""").wallpaper)
        assertEquals("https://a.com/1.jpg", single("""{"wallpaper":["https://a.com/1.jpg"]}""").wallpaper)
        assertNull(single("""{"sites":[]}""").wallpaper)
    }

    @Test
    fun depotIndex_urls() {
        val text = """{"urls":[
            {"url":"./a.json","name":"线路A"},
            {"url":"加群 123456 获取更多","name":"广告"},
            {"url":"https://b.com/b.json"}
        ]}"""
        val doc = TvBoxConfigParser.parse(text, base)
        assertEquals(
            ConfigDocument.Depots(listOf(Depot("线路A", "http://host/cfg/a.json"), Depot("https://b.com/b.json", "https://b.com/b.json"))),
            doc,
        )
    }

    @Test
    fun depotIndex_duplicateUrlsKeepFirst() {
        val text = """{"urls":[
            {"url":"./a.json","name":"线路A"},
            {"url":"./a.json","name":"线路A 重复"},
            {"url":"https://b.com/b.json"}
        ]}"""
        val doc = TvBoxConfigParser.parse(text, base)
        assertEquals(
            ConfigDocument.Depots(listOf(Depot("线路A", "http://host/cfg/a.json"), Depot("https://b.com/b.json", "https://b.com/b.json"))),
            doc,
        )
    }

    @Test
    fun depotIndex_storeHouseAndBareArray() {
        val storeHouse = TvBoxConfigParser.parse("""{"storeHouse":[{"sourceName":"仓","sourceUrl":"./s.json"}]}""", base)
        assertEquals(ConfigDocument.Depots(listOf(Depot("仓", "http://host/cfg/s.json"))), storeHouse)
        val array = TvBoxConfigParser.parse("""[{"name":"一","url":"http://a/1.json"}]""", base)
        assertEquals(ConfigDocument.Depots(listOf(Depot("一", "http://a/1.json"))), array)
    }

    @Test
    fun decodeText_plainBase64() {
        val json = """{"sites":[{"key":"b64","api":"http://x/api.php"}]}"""
        val b64 = Base64.getMimeEncoder().encodeToString(json.toByteArray()) // 带换行
        assertEquals(json, TvBoxConfigParser.decodeText(b64.toByteArray()))
        // URL-safe 且无 padding
        val urlSafe = Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())
        assertEquals(json, TvBoxConfigParser.decodeText(urlSafe.toByteArray()))
    }

    @Test
    fun decodeText_imageEmbeddedConfig() {
        val json = """{"sites":[{"key":"img","name":"图片配置","api":"http://x/api.php"}]}"""
        val jpegHead = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10) +
            "JFIF".toByteArray() + ByteArray(300) { (it * 37 % 251).toByte() } +
            // 二进制里恰好出现一个假标记，后面不是有效配置
            "zzzzzzzz**".toByteArray() + ByteArray(50) { (it * 13 % 256).toByte() } +
            byteArrayOf(0xFF.toByte(), 0xD9.toByte())
        val raw = jpegHead + "AbCd1234**".toByteArray() + Base64.getEncoder().encode(json.toByteArray()) + "\n".toByteArray()
        val decoded = TvBoxConfigParser.decodeText(raw)
        assertEquals(json, decoded)
        assertEquals("图片配置", single(decoded).sites[0].name)
    }

    @Test
    fun decodeText_cbc2423() {
        val json = """{"sites":[{"key":"cbc","api":"http://x/api.php"}]}"""
        val key = "mykey"
        val iv = "abcdefghijklm" // 13 字符
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key.padEnd(16, '0').toByteArray(), "AES"),
            IvParameterSpec(iv.padEnd(16, '0').toByteArray()),
        )
        val data = hex("$#$key#$".toByteArray()) + hex(cipher.doFinal(json.toByteArray())) + hex(iv.toByteArray())
        assertTrue(data.startsWith("2423"))
        assertEquals(json, TvBoxConfigParser.decodeText(data.toByteArray()))
    }

    @Test
    fun decodeText_ecbWithPkKey() {
        val json = """{"sites":[{"key":"ecb","api":"http://x/api.php"}]}"""
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec("abc".padEnd(16, '0').toByteArray(), "AES"))
        val data = hex(cipher.doFinal(json.toByteArray()))
        assertEquals(json, TvBoxConfigParser.decodeText(data.toByteArray(), key = "abc"))
    }

    @Test
    fun parse_errorsAreTvBoxExceptions() {
        expectTvBoxException("JSON") { TvBoxConfigParser.parse("<html>404 Not Found</html>", base) }
        expectTvBoxException("为空") { TvBoxConfigParser.parse("   ", base) }
        expectTvBoxException("订阅已过期") { TvBoxConfigParser.parse("""{"msg":"订阅已过期"}""", base) }
    }

    @Test
    fun parse_unclosedObjectReportsLine() {
        expectTvBoxException("第 2 行") { TvBoxConfigParser.parse("{\n\"sites\": [", base) }
    }

    @Test
    fun siteModel_roundTripsThroughKotlinxSerialization() {
        val site = single("""{"sites":[{"key":"k","type":"1","api":"http://x","ext":{"a":[1,2]},"header":{"User-Agent":"u"}}]}""").sites[0]
        val json = TvBoxConfigParser.json
        val encoded = json.encodeToString(Site.serializer(), site)
        assertEquals(site, json.decodeFromString(Site.serializer(), encoded))
    }

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    private fun expectTvBoxException(messagePart: String, block: () -> Unit) {
        try {
            block()
            fail("expected TvBoxException")
        } catch (e: TvBoxException) {
            assertTrue("message '${e.message}' should contain '$messagePart'", e.message!!.contains(messagePart))
        }
    }

    @Test
    fun parse_resolvesRelativeRefsAnywhereInExtObject() {
        val text = """{"sites":[{"key":"a","type":3,"api":"csp_Bili","ext":{"json":"./json/少儿教育.json","list":["../x.txt","plain"],"path":"/v1/list","headers":{"Referer":"./keep"}}}]}"""
        val ext = single(text, "file:///storage/emulated/0/TVBoxOSC/tvbox/api.json").sites.single().ext as JsonObject
        assertEquals("file:///storage/emulated/0/TVBoxOSC/tvbox/json/少儿教育.json", ext["json"]!!.jsonPrimitive.content)
        assertEquals(
            listOf("file:///storage/emulated/0/TVBoxOSC/x.txt", "plain"),
            (ext["list"] as kotlinx.serialization.json.JsonArray).map { it.jsonPrimitive.content },
        )
        assertEquals("/v1/list", ext["path"]!!.jsonPrimitive.content)
        assertEquals("./keep", (ext["headers"] as JsonObject)["Referer"]!!.jsonPrimitive.content)
    }
}
