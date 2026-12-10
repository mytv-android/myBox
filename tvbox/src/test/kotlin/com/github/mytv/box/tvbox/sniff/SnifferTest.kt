package com.github.mytv.box.tvbox.sniff

import com.github.mytv.box.tvbox.ConfigDocument
import com.github.mytv.box.tvbox.SniffRule
import com.github.mytv.box.tvbox.TvBoxConfigParser
import com.github.mytv.box.tvbox.net.AdBlocker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SnifferTest {

    private val plain = Sniffer()

    @Test
    fun generic_suffixRegexAndExclusions() {
        assertTrue(plain.isMedia("https://cdn.example.com/video/abc/index.m3u8?sign=1"))
        assertTrue(plain.isMedia("https://cdn.example.com/a/b/movie.mp4"))
        assertTrue(plain.isMedia("https://v26-web.douyinvod.com/video/tos/cn/tos-cn-ve-15/abc/?a=1"))
        assertTrue(plain.isMedia("rtmp://live.example.com/app/stream"))
        assertTrue(plain.isMedia("https://x.example.com/abcdefghijklmnopqrstu/m3u8?pt=m3u8&x=1"))
        assertTrue(plain.isMedia("https://default.ixigua.com/abc"))
        // 网页 / 解析页排除
        assertFalse(plain.isMedia("https://jx.example.com/?url=https://v.qq.com/a.m3u8"))
        assertFalse(plain.isMedia("https://jx.example.com/?v=http://a/b.mp4"))
        assertFalse(plain.isMedia("https://www.example.com/play/1.html?x=a.m3u8"))
        assertFalse(plain.isMedia("https://a.com/x.mp4")) // 主机后少于 12 个字符（FongMi 规则）
        assertFalse(plain.isMedia("https://cdn.example.com/hls/seg-001.ts")) // 不把切片当片源
        assertFalse(plain.isMedia(""))
        // 原版不看 Content-Type；这里只在 URL 判不出时作为补充
        assertTrue(plain.isMedia("https://cdn.example.com/stream", headers = mapOf("content-type" to "application/vnd.apple.mpegurl")))
        assertFalse(plain.isMedia("https://cdn.example.com/stream", headers = mapOf("Content-Type" to "text/html")))
        assertFalse(plain.isMedia("https://cdn.example.com/page.html", headers = mapOf("Content-Type" to "video/mp4")))
    }

    @Test
    fun modernRule_firstMatchExcludeRegexAndUrlParamHost() {
        val sniffer = Sniffer(
            listOf(
                SniffRule(name = "抖音嗅探", hosts = listOf("douyin.com"), regex = listOf("is_play_url="), exclude = listOf("/ad/"), script = listOf("s1")),
                SniffRule(name = "第二条", hosts = listOf("douyin.com", "v.qq.com"), regex = listOf("never"), click = listOf("c2")),
                SniffRule(name = "正则主机", hosts = listOf(".*\\.mgtv\\.com.*"), regex = listOf("pm=\\d+"), exclude = listOf("\\.mp4\\?ad=")),
            ),
        )
        val page = "https://www.douyin.com/video/1"
        assertTrue(sniffer.isMedia("https://api.example.com/aweme/v1/play/?is_play_url=1", page))
        assertFalse(sniffer.isMedia("https://cdn.example.com/ad/promo-video.mp4", page)) // exclude 优先
        assertEquals("抖音嗅探", sniffer.rule(page)?.name)
        assertEquals(listOf("s1"), sniffer.pageScripts(page))
        // 解析页 `url=` 参数里的主机也参与匹配
        assertEquals("第二条", sniffer.rule("https://jx.example.com/?url=https://v.qq.com/x/1.html")?.name)
        assertEquals(listOf("c2"), sniffer.clickScripts("https://jx.example.com/?url=https://v.qq.com/x/1.html"))
        // 正则 host / exclude
        val mg = "https://www.mgtv.com/b/1.html"
        assertTrue(sniffer.isMedia("https://pcvideo.example.com/x?pm=123", mg))
        assertFalse(sniffer.isMedia("https://pcvideo.example.com/aaaaaaaaaaaa.mp4?ad=1", mg))
        // 规则都不中 → 通用规则
        assertTrue(sniffer.isMedia("https://cdn.example.com/a/b/index.m3u8", page))
    }

    @Test
    fun legacyRules_andSemanticsHostFallbackFilterAndScripts() {
        val doc = TvBoxConfigParser.parse(
            """
            {"rules":[
              {"host":"api.52wyb.com","rule":["m3u8?pt=m3u8"]},
              {"host":"*","rule":["video_id=","sign="]},
              {"host":"www.maolvys.com","rule":["document.getElementsByClassName('swal-button')[0].click()"]},
              {"host":"vip.lz","filter":["ads\\.","\\.m3u8"]}
            ],"ads":["adhost.com"]}
            """.trimIndent(),
            "",
        ) as ConfigDocument.Single
        val sniffer = Sniffer.from(doc.config)
        // 精确主机规则：唯一一条正则命中即是视频
        assertTrue(sniffer.isMedia("https://x.com/play?m3u8?pt=m3u8", "https://api.52wyb.com/p/1"))
        // 找不到主机 → 用 *，组内正则全部命中才算
        assertTrue(sniffer.isMedia("https://x.com/play?video_id=1&sign=2", "https://other.com/p"))
        assertFalse(sniffer.isMedia("https://x.com/play?video_id=1", "https://other.com/p"))
        // 有精确主机规则时不再回退到 *
        assertFalse(sniffer.isMedia("https://x.com/play?video_id=1&sign=2", "https://api.52wyb.com/p/1"))
        // filter 黑名单：同组全部命中才丢弃
        assertFalse(sniffer.isMedia("https://ads.cdn.example/x/index.m3u8", "https://vip.lz/p"))
        assertTrue(sniffer.isMedia("https://cdn.example.com/x/index.m3u8", "https://vip.lz/p"))
        // ads 域名
        assertFalse(sniffer.isMedia("https://adhost.com/abcdefghijkl/a.m3u8", "https://vip.lz/p"))
        assertTrue(sniffer.isAd("https://adhost.com/x.js"))
        // 旧结构里的 JS 当点击脚本（M3 getHostScript：页面包含 host）
        assertEquals(
            listOf("document.getElementsByClassName('swal-button')[0].click()"),
            sniffer.clickScripts("https://www.maolvys.com/play/1.html"),
        )
    }

    @Test
    fun clickScripts_siteClickFragmentRuleAsIs() {
        val sniffer = Sniffer(listOf(SniffRule(hosts = listOf("a.com"), click = listOf("rule-click"))))
        // 片段命中 → 原样执行，不补 .click()
        assertEquals(
            listOf("document.querySelector('#btn').click()"),
            sniffer.clickScripts("https://a.com/play/1", "a.com/play;document.querySelector('#btn').click()"),
        )
        // 片段不中 → 回退到规则
        assertEquals(listOf("rule-click"), sniffer.clickScripts("https://a.com/other", "a.com/play;js()"))
        // 没有 `;` → 整段当脚本
        assertEquals(listOf("js()"), sniffer.clickScripts("https://b.com/", "js()"))
        assertEquals(emptyList<String>(), sniffer.clickScripts("https://b.com/"))
    }

    @Test
    fun adRegex_m3u8PurifyEntriesSeparated() {
        val sniffer = Sniffer(
            listOf(SniffRule(hosts = listOf("vip.lz", "hd.lz"), regex = listOf("#EXT-X-DISCONTINUITY[\\s\\S]*", "18.0", "\\.m3u8\\?k="))),
        )
        assertEquals(listOf("#EXT-X-DISCONTINUITY[\\s\\S]*", "18.0"), sniffer.adRegex("https://vip.lz/20240101/index.m3u8"))
        assertTrue(sniffer.adRegex("https://other/index.m3u8").isEmpty())
        // 去广告正则不参与地址判定；普通正则照常
        assertTrue(sniffer.isMedia("https://x/abc?y.m3u8?k=1", "https://vip.lz/p"))
        assertTrue(Sniffer.isM3u8AdRegex("#EXTINF:5.0,[\\s\\S]*?#EXT-X-DISCONTINUITY"))
        assertFalse(Sniffer.isM3u8AdRegex("is_play_url="))
    }

    @Test
    fun defaultsUseBuiltinAdHosts() {
        assertTrue(Sniffer.DEFAULT.isAd("https://hm.baidu.com/hm.js?abc"))
        assertFalse(Sniffer(adBlocker = AdBlocker(emptyList())).isAd("https://hm.baidu.com/hm.js"))
        assertEquals(20_000L, Sniffer.TIMEOUT_MILLIS)
        assertTrue(Sniffer.looksLikeScript("\$('.play').click()"))
        assertFalse(Sniffer.looksLikeScript("m3u8?pt=m3u8"))
    }
}
