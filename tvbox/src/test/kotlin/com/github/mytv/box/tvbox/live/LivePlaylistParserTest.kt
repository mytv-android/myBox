package com.github.mytv.box.tvbox.live

import com.github.mytv.box.tvbox.Live
import com.github.mytv.box.tvbox.LenientJson
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePlaylistParserTest {

    private fun resource(name: String): String =
        javaClass.getResourceAsStream("/live/$name")!!.use { String(it.readBytes(), Charsets.UTF_8) }

    // ---------------------------------------------------------------- 规范 §9.4 黄金向量

    @Test
    fun golden_txtHashSeparatedSources() {
        val playlist = LivePlaylistParser.parse("CCTV1,http://a/1.m3u8#http://a/2.m3u8")
        val channel = playlist.channels.single()
        assertEquals("CCTV1", channel.name)
        assertEquals(listOf("http://a/1.m3u8", "http://a/2.m3u8"), channel.sources.map { it.url })
        assertEquals(LivePlaylistParser.DEFAULT_GROUP, channel.group)
    }

    @Test
    fun golden_m3uGroupTvgIdAndPipeHeaders() {
        val text = "#EXTM3U x-tvg-url=\"https://epg/x.xml\"\n" +
            "#EXTINF:-1 tvg-id=\"CCTV1\" tvg-logo=\"http://l/1.png\" group-title=\"央视\",CCTV1综合\n" +
            "http://a/1.m3u8|user-agent=okhttp&referer=https://x.com"
        val playlist = LivePlaylistParser.parse(text)
        assertEquals(listOf("https://epg/x.xml"), playlist.epgUrls)
        val group = playlist.groups.single()
        assertEquals("央视", group.name)
        val channel = group.channels.single()
        assertEquals("CCTV1综合", channel.name)
        assertEquals("CCTV1", channel.tvgId)
        assertEquals("http://l/1.png", channel.logo)
        val source = channel.sources.single()
        assertEquals("http://a/1.m3u8", source.url)
        assertEquals("okhttp", source.headers["User-Agent"])
        assertEquals("https://x.com", source.headers["Referer"])
    }

    // ---------------------------------------------------------------- 格式判定

    @Test
    fun formatDetection_contentNotExtension() {
        assertTrue(LivePlaylistParser.isM3u(resource("interface_m3u.txt")))
        // 判定按行：某一行含 #EXTM3U 且同一行没有 #genre# 即为 m3u（FongMi 正则 MULTILINE 语义）
        assertTrue(LivePlaylistParser.isM3u("央视,#genre#\n#EXTM3U\nCCTV1,http://a"))
        assertFalse(LivePlaylistParser.isM3u("央视,#genre#,#EXTM3U"))
        assertTrue(LivePlaylistParser.isM3u("\n\n#EXTM3U\n#EXTINF:-1,a\nhttp://a"))
    }

    // ---------------------------------------------------------------- txt

    @Test
    fun txt_realSample_dollarLineNameStripped() {
        val playlist = LivePlaylistParser.parse(resource("tvlive.txt"))
        val group = playlist.groups.single()
        assertEquals("电视频道", group.name)
        assertEquals(listOf("CCTV1", "CCTV2", "CCTV3", "CCTV4", "CCTV5"), group.channels.map { it.name })
        val source = group.channels[0].sources.single()
        assertEquals("http://112.123.243.37:50085/tsfile/live/0001_1.m3u8?key=txiptv&playlive=0&authid=0", source.url)
        assertEquals("LR—IPV4", source.name)
        assertEquals(listOf("001", "002", "003", "004", "005"), group.channels.map { it.number })
    }

    @Test
    fun txt_groupsMergeRepeatedNamesSchemesAndSettings() {
        val text = """
            ua=Global-UA
            央视,#genre#
            CCTV1,http://a/1.m3u8${'$'}线路A
            CCTV1,http://a/2.m3u8#http://a/1.m3u8
            # 注释行
            CCTV2,ftp://bad#p2p://bad
            CCTV3,rtp://239.0.0.1:5000|referer=https://r/&User-Agent=Line-UA
            卫视_8888,#genre#
            referer=https://tv/
            header={"X-Token":"t"}
            湖南卫视,http://h/1.m3u8
            parse=1
            click=document.querySelector('#play').click()
            网页台,https://page/live.html
            ,http://no-name
            只有名字
            相对,./rel/1.m3u8
        """.trimIndent()
        val live = Live(name = "src", url = "http://host/dir/list.txt", ua = "Live-UA", referer = "https://live/")
        val playlist = LivePlaylistParser.parse(text, live, baseUrl = "http://host/dir/list.txt")
        assertEquals(listOf("央视", "卫视"), playlist.groups.map { it.name })

        val cctv1 = playlist.groups[0].channels[0]
        assertEquals(listOf("http://a/1.m3u8", "http://a/2.m3u8"), cctv1.sources.map { it.url }) // 重名合并 + 去重
        assertEquals("线路A", cctv1.sources[0].name)
        // `ua=` 设置行在第一个 #genre# 被清空；源级 ua 兜底
        assertEquals("Live-UA", cctv1.sources[0].headers["User-Agent"])
        assertEquals("https://live/", cctv1.sources[0].headers["Referer"])
        assertEquals(listOf("CCTV1", "CCTV3"), playlist.groups[0].channels.map { it.name }) // ftp/p2p 被丢弃
        val cctv3 = playlist.groups[0].channels[1].sources.single()
        assertEquals("rtp://239.0.0.1:5000", cctv3.url)
        assertEquals(mapOf("User-Agent" to "Line-UA", "Referer" to "https://r/"), cctv3.headers)

        val weishi = playlist.groups[1]
        assertTrue(weishi.locked)
        assertEquals("8888", weishi.password)
        assertTrue(weishi.unlock("8888"))
        assertFalse(weishi.unlock("0000"))
        assertEquals(1, playlist.visibleGroups.size)
        val hunan = weishi.channels.first { it.name == "湖南卫视" }.sources.single()
        assertEquals("https://tv/", hunan.headers["Referer"])
        assertEquals("t", hunan.headers["X-Token"])
        assertFalse(hunan.parse)
        val web = weishi.channels.first { it.name == "网页台" }.sources.single()
        assertTrue(web.parse)
        assertEquals("document.querySelector('#play').click()", web.click)
        assertEquals("http://host/dir/rel/1.m3u8", weishi.channels.first { it.name == "相对" }.url)
        assertEquals(listOf("001", "002", "003", "004", "005"), playlist.channels.map { it.number })
    }

    @Test
    fun txt_passFlagKeepsUnderscoreAsNameOnly() {
        val playlist = LivePlaylistParser.parse("卫视_8888,#genre#\nA,http://a", Live(pass = true))
        assertEquals("卫视", playlist.groups.single().name)
        assertFalse(playlist.groups.single().locked)
    }

    // ---------------------------------------------------------------- m3u

    @Test
    fun m3u_realAptvSample_catchupUaReferer() {
        val playlist = LivePlaylistParser.parse(resource("aptv.m3u"), baseUrl = "https://gh/iptv.m3u")
        assertEquals(listOf("https://epg.aptv.app/pp.xml.gz", "https://epg.aptv.app/xml"), playlist.epgUrls)
        val group = playlist.groups.single()
        assertEquals("央视IPV4", group.name)
        val cctv1 = group.channels.first()
        assertEquals("CCTV1", cctv1.tvgId)
        assertEquals("CCTV1", cctv1.tvgName)
        assertEquals("AptvPlayer-UA", cctv1.sources.single().headers["User-Agent"])
        assertEquals(
            Catchup(type = "append", source = "?playbackbegin=\${(b)yyyyMMddHHmmss}&playbackend=\${(e)yyyyMMddHHmmss}"),
            cctv1.catchup,
        )
        // 属性名写错（ghttp-user-agent）不算 http-user-agent
        val cctv13 = group.channels.first { it.name == "CCTV13" }
        assertNull(cctv13.sources.single().headers["User-Agent"])
        val cctv16 = group.channels.first { it.name == "CCTV16" }
        assertEquals("https:/aptv.app/", cctv16.sources.single().headers["Referer"])
        assertNull(cctv16.catchup) // 没有频道级也没有列表级回看
    }

    @Test
    fun m3u_realFanmingmingSample_playlistCatchupInherited() {
        val playlist = LivePlaylistParser.parse(resource("fanmingming_ipv6.m3u"))
        assertEquals(listOf("https://live.fanmingming.cn/e.xml"), playlist.epgUrls)
        val expected = Catchup(type = "append", source = "?playseek=\${(b)yyyyMMddHHmmss}-\${(e)yyyyMMddHHmmss}")
        assertEquals(expected, playlist.catchup)
        val channel = playlist.channels.first()
        assertEquals("CCTV-1综合", channel.name)
        assertEquals("CCTV1", channel.tvgName)
        assertEquals("央视频道", channel.group)
        assertEquals(expected, channel.catchup)
        assertTrue(channel.url.startsWith("http://[2409:8087:8:21::18]:6610/otttv.bj.chinamobile.com/PLTV/"))
    }

    @Test
    fun m3u_realInterfaceSample_multipleEpgUrls() {
        val playlist = LivePlaylistParser.parse(resource("interface_m3u.txt"))
        assertEquals(4, playlist.epgUrls.size)
        assertTrue(playlist.catchup!!.source.startsWith("&playbackbegin="))
        assertEquals("CCTV1综合", playlist.channels.first().tvgId)
    }

    @Test
    fun m3u_vlcKodiExtgrpAndPerUrlReset() {
        val text = """
            #EXTM3U url-tvg="./epg.xml" catchup="default" catchup-source="http://cu/{utc}-{utcend}" tvg-shift="1"
            #EXTGRP:前置分组
            #EXTINF:-1 group-title="被覆盖" tvg-chno="5",频道A
            #EXTVLCOPT:http-user-agent=VLC-UA
            #EXTVLCOPT:http-referrer=https://ref/
            #EXTVLCOPT:http-origin=https://origin/
            #EXTVLCOPT:http-cookie=k=v
            http://a/1.m3u8
            http://a/2.m3u8
            #EXTINF:-1 group-title='单引号' tvg-name=裸值 catchup="append" catchup-source="?s={utc}" catchup-days="3" tvg-shift="-2",频道B, 带逗号
            #EXTGRP:后置分组
            #KODIPROP:inputstream.adaptive.manifest_type=mpd
            #KODIPROP:inputstream.adaptive.license_type=com.widevine.alpha
            #KODIPROP:inputstream.adaptive.license_key=https://lic/wv|X-Lic=1&Y=2
            #KODIPROP:inputstream.adaptive.stream_headers=User-Agent=Kodi&Referer=https://k/
            https://b/manifest.mpd
            #EXTINF:-1 group-title="CK",ClearKey
            #KODIPROP:inputstream.adaptive.license_type=clearkey
            #KODIPROP:inputstream.adaptive.license_key=0123456789abcdef0123456789abcdef:fedcba9876543210fedcba9876543210
            #EXTHTTP:{"X-Http":"h"}
            http://c/1.m3u8
            #EXTINF:-1,无地址频道
            #EXTINF:-1,频道A
            http://a/3.m3u8
        """.trimIndent()
        val playlist = LivePlaylistParser.parse(text, baseUrl = "http://host/x/list.m3u")
        assertEquals(listOf("http://host/x/epg.xml"), playlist.epgUrls)
        assertEquals(listOf("前置分组", "后置分组", "CK", LivePlaylistParser.DEFAULT_GROUP), playlist.groups.map { it.name })

        val a = playlist.groups[0].channels.single()
        assertEquals("频道A", a.name)
        assertEquals("5", a.number)
        assertEquals(1.0, a.tvgShift!!, 0.0)
        assertEquals(Catchup(type = "default", source = "http://cu/{utc}-{utcend}"), a.catchup)
        assertEquals(listOf("http://a/1.m3u8", "http://a/2.m3u8"), a.sources.map { it.url })
        assertEquals(
            mapOf("Cookie" to "k=v", "User-Agent" to "VLC-UA", "Referer" to "https://ref/", "Origin" to "https://origin/"),
            a.sources[0].headers,
        )
        assertTrue(a.sources[1].headers.isEmpty()) // 设置只作用于紧随其后的一条地址

        val b = playlist.groups[1].channels.single()
        assertEquals("频道B, 带逗号", b.name)
        assertEquals("裸值", b.tvgName)
        assertEquals(-2.0, b.tvgShift!!, 0.0)
        assertEquals(Catchup(type = "append", source = "?s={utc}", days = 3), b.catchup)
        val mpd = b.sources.single()
        assertEquals("application/dash+xml", mpd.format)
        assertEquals("widevine", mpd.drm!!.type)
        assertEquals("https://lic/wv", mpd.drm.key)
        assertEquals(mapOf("X-Lic" to "1", "Y" to "2"), mpd.drm.headers)
        assertEquals(mapOf("User-Agent" to "Kodi", "Referer" to "https://k/"), mpd.headers)

        val ck = playlist.groups[2].channels.single().sources.single()
        assertEquals("clearkey", ck.drm!!.type)
        assertEquals(
            "{\"keys\":[{\"kty\":\"oct\",\"k\":\"_ty6mHZUMhD-3LqYdlQyEA\",\"kid\":\"ASNFZ4mrze8BI0VniavN7w\"}],\"type\":\"temporary\"}",
            ck.drm.key,
        )
        assertEquals("h", ck.headers["X-Http"])

        // 「频道A」在未分组里重新出现：不同分组不合并；没有地址的 EXTINF 被忽略
        val again = playlist.groups[3].channels.single()
        assertEquals("频道A", again.name)
        assertEquals(listOf("5", "001", "002", "003"), playlist.channels.map { it.number })
    }

    @Test
    fun m3u_numbersOnlyForUnnumbered() {
        val text = "#EXTM3U\n#EXTINF:-1,A\nhttp://a\n#EXTINF:-1 tvg-chno=\"88\",B\nhttp://b\n#EXTINF:-1,C\nhttp://c"
        assertEquals(listOf("001", "88", "002"), LivePlaylistParser.parse(text).channels.map { it.number })
    }

    // ---------------------------------------------------------------- JSON 分组（形态 B / FongMi）

    @Test
    fun groups_classicFormB_nestedInheritanceAndTvgId() {
        val json = LenientJson.parse(
            """
            [
              {"group":"央视_密码","ua":"G-UA","epg":"https://e/{name}","channels":[
                 {"name":"CCTV1","urls":["http://a.m3u8","http://b.flv${'$'}备用源"],"epg":"cctv1"},
                 {"name":"CCTV2","url":"http://c.m3u8","referer":"https://ch/","logo":"http://l/2.png","number":"2"}
               ],
               "groups":[{"group":"子分组","channels":[{"name":"子台","urls":["http://d.m3u8"],"epg":"http://x/e.xml"}]}]},
              {"name":"FongMi","pass":"1234","channel":[{"name":"F1","urls":["http://f.m3u8"],"tvgId":"f1","format":"hls",
                "header":{"X-F":"1"},"catchup":{"type":"append","source":"?t={utc}","days":2}}]},
              {"group":"空","channels":[{"name":"无地址","urls":["mms2://x"]}]}
            ]
            """.trimIndent(),
        )
        val playlist = LivePlaylistParser.parseGroups(json, Live(name = "内联"))
        assertEquals(listOf("央视", "子分组", "FongMi"), playlist.groups.map { it.name })
        val cctv = playlist.groups[0]
        assertEquals("密码", cctv.password)
        val cctv1 = cctv.channels[0]
        assertEquals("cctv1", cctv1.tvgId) // 不像地址的 epg 是 tvg-id
        assertNull(cctv1.epg)
        assertEquals(listOf("" to "http://a.m3u8", "备用源" to "http://b.flv"), cctv1.sources.map { it.name to it.url })
        assertEquals("G-UA", cctv1.sources[0].headers["User-Agent"])
        val cctv2 = cctv.channels[1]
        assertEquals("https://e/{name}", cctv2.epg) // 继承分组级 epg 模板
        assertEquals(mapOf("User-Agent" to "G-UA", "Referer" to "https://ch/"), cctv2.sources.single().headers)
        assertEquals("2", cctv2.number)
        assertEquals("http://l/2.png", cctv2.logo)
        val sub = playlist.groups[1].channels.single()
        assertEquals("http://x/e.xml", sub.epg)
        assertEquals("G-UA", sub.sources.single().headers["User-Agent"]) // 子分组继承
        val f1 = playlist.groups[2]
        assertEquals("1234", f1.password)
        val f = f1.channels.single()
        assertEquals("f1", f.tvgId)
        assertEquals("application/x-mpegURL", f.sources.single().format)
        assertEquals("1", f.sources.single().headers["X-F"])
        assertEquals(Catchup(type = "append", source = "?t={utc}", days = 2), f.catchup)
    }

    @Test
    fun parse_jsonTextDispatchesToGroups() {
        val playlist = LivePlaylistParser.parse("""[{"name":"组","channel":[{"name":"台","urls":["http://a"]}]}]""")
        assertEquals("组", playlist.groups.single().name)
        assertEquals("台", playlist.channels.single().name)
    }

    // ---------------------------------------------------------------- 源级继承（FongMi Channel.live）

    @Test
    fun liveInheritance_headersClickCatchupEpgLogoTemplates() {
        val live = Live(
            name = "源",
            ua = "Live-UA",
            origin = "https://o/",
            click = "live-click",
            header = JsonPrimitive("{\"X-L\":\"1\"}"),
            catchup = Catchup(type = "append", source = "?live={utc}"),
            epg = "https://epg/?ch={name}&date={date}",
            logo = "https://logo/{name}.png",
        )
        val text = "#EXTM3U\n" +
            "#EXTINF:-1 tvg-name=\"湖南 卫视\" http-user-agent=\"Own-UA\",湖南\nhttp://a/1.m3u8\n" +
            "#EXTINF:-1 tvg-logo=\"https://own/logo.png\" catchup-source=\"?own={utc}\",自带\nhttp://b/1.m3u8"
        val playlist = LivePlaylistParser.parse(text, live)
        val hunan = playlist.channels[0]
        assertEquals(mapOf("X-L" to "1", "User-Agent" to "Own-UA", "Origin" to "https://o/"), hunan.sources.single().headers)
        assertEquals("live-click", hunan.sources.single().click)
        assertEquals(Catchup(type = "append", source = "?live={utc}"), hunan.catchup)
        assertEquals("https://epg/?ch={name}&date={date}", hunan.epg)
        assertTrue(hunan.logo!!.startsWith("https://logo/"))
        val own = playlist.channels[1]
        assertEquals("https://own/logo.png", own.logo)
        assertEquals("?own={utc}", own.catchup!!.source)
        assertEquals("Live-UA", own.sources.single().headers["User-Agent"])
    }
}
