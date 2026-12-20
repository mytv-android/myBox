package com.github.mytv.box.share

import com.github.mytv.box.media.smb.SmbLocation
import com.github.mytv.box.netdisk.NetdiskDrive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportLinksTest {

    private fun ok(link: String): ImportSource {
        val result = ImportLinks.parse(link)
        assertTrue("应该解析成功，实际：$result", result is ImportParseResult.Ok)
        return (result as ImportParseResult.Ok).source
    }

    private fun error(link: String): String {
        val result = ImportLinks.parse(link)
        assertTrue("应该解析失败，实际：$result", result is ImportParseResult.Error)
        return (result as ImportParseResult.Error).message
    }

    private fun roundTrip(source: ImportSource) {
        val link = ImportLinks.encode(source)
        assertEquals("encode → parse 应保持不变", ImportParseResult.Ok(source), ImportLinks.parse(link))
    }

    @Test
    fun `点播配置保留 pk 密钥、名称和编码`() {
        val source = ok(
            "mybox://import?type=vod&url=https%3A%2F%2Fcfg.example.com%2Ftv.json%3Bpk%3Bsecret&name=%E6%98%9F%E6%B2%B3",
        ) as ImportSource.Vod
        assertEquals("https://cfg.example.com/tv.json;pk;secret", source.url)
        assertEquals("星河", source.name)
        assertEquals(ImportKind.Vod, source.kind)
        // 展示时密钥要打码
        val shown = ImportLinks.displayAddress(source)
        assertTrue(shown.contains(";pk;"))
        assertFalse(shown.contains("secret"))
        roundTrip(source)
    }

    @Test
    fun `查询参数里的敏感值在确认页打码`() {
        val source = ok("mybox://import?type=config&url=https%3A%2F%2Fa.com%2Fc.json%3Ftoken%3Dabc%26x%3D1&name=test")
        val shown = ImportLinks.displayAddress(source)
        assertTrue(shown.contains("token=••••••"))
        assertFalse(shown.contains("abc"))
        assertTrue(shown.contains("x=1"))
        assertEquals("a.com", ImportLinks.defaultName(source))
    }

    @Test
    fun `别名、路径写法和大小写都认`() {
        assertEquals(ImportSource.Live("https://a.com/live.m3u", null), ok("mybox://import?type=m3u&url=https%3A%2F%2Fa.com%2Flive.m3u"))
        assertEquals(ImportSource.Vod("https://a.com/c.json", null), ok("mybox://import/vod?url=https%3A%2F%2Fa.com%2Fc.json"))
        assertEquals(ImportSource.Vod("https://a.com/c.json", null), ok("MYBOX://IMPORT?type=repo&url=https%3A%2F%2Fa.com%2Fc.json"))
        assertTrue(ok("mybox://import?type=extension&url=https%3A%2F%2Fa.com%2Fx.js") is ImportSource.Conflux)
        assertTrue(ok("mybox://import?type=subscription&url=https%3A%2F%2Fa.com%2Fcat.json") is ImportSource.ConfluxSubscription)
        assertTrue(ok("mybox://import?type=jellyfin&url=http%3A%2F%2Fa.com%3A8096&username=lin") is ImportSource.Emby)
        assertTrue(ok("mybox://import?type=dav&url=https%3A%2F%2Fa.com%2Fdav%2F") is ImportSource.WebDav)
    }

    @Test
    fun `不合法链接给出明确原因`() {
        assertTrue(error("https://a.com/c.json").contains("mybox://"))
        assertTrue(error("mybox://play?site=a&id=1").contains("mybox://import"))
        assertTrue(error("mybox://import?url=https%3A%2F%2Fa.com%2Fc.json").contains("type"))
        assertTrue(error("mybox://import?type=unknown&url=https%3A%2F%2Fa.com%2Fc.json").contains("不支持的来源类型"))
        assertTrue(error("mybox://import?type=vod").contains("url"))
        assertTrue(error("mybox://import?type=vod&url=file%3A%2F%2F%2Fetc%2Fpasswd").contains("http"))
        assertTrue(error("mybox://import?type=vod&url=javascript%3Aalert(1)").contains("http"))
        assertTrue(error("mybox://import?type=vod&url=not-a-url").contains("http"))
        // http(s) 地址里不允许夹带账号密码，统一用参数
        assertTrue(error("mybox://import?type=webdav&url=https%3A%2F%2Flin%3Asecret%40nas.example.com%2Fdav%2F").contains("账号密码"))
        assertTrue(error("mybox://import?type=vod&url=https%3A%2F%2Fa.com%2Fc.json&name=" + "x".repeat(200)).contains("太长"))
        assertTrue(error("mybox://import?type=vod&url=https%3A%2F%2Fa.com%2Fc.json&" + "x=" + "y".repeat(17_000)).contains("太长"))
        // URI 解析不了
        assertTrue(error("mybox://import?type=vod&url=abc def").isNotEmpty())
    }

    @Test
    fun `直播源与默认名`() {
        val live = ok("mybox://import?type=live&url=https%3A%2F%2Flive.example.com%2Fiptv.m3u&name=%E7%94%B5%E8%A7%86")
        assertEquals(ImportSource.Live("https://live.example.com/iptv.m3u", "电视"), live)
        assertEquals("iptv", ImportLinks.defaultName(live))
        assertEquals("example", ImportLinks.defaultName(ImportSource.Live("https://example.com/")))
        roundTrip(live)
    }

    @Test
    fun `Conflux 扩展包与订阅`() {
        val ext = ImportSource.Conflux("https://ext.example.com/demo.js")
        assertEquals(ext, ok(ImportLinks.encode(ext)))
        assertEquals("demo", ImportLinks.defaultName(ext))
        val sub = ImportSource.ConfluxSubscription("https://ext.example.com/catalog.json")
        assertEquals(sub, ok(ImportLinks.encode(sub)))
        assertEquals("catalog", ImportLinks.defaultName(sub))
        assertTrue(ImportLinks.warnings(ext).any { it.contains("JavaScript") })
    }

    @Test
    fun `Emby 登录参数与特殊字符往返`() {
        val source = ImportSource.Emby("http://192.168.1.10:8096", "lin", "p&+ =;@# 密码")
        roundTrip(source)
        assertTrue(ImportLinks.accountSummary(source)!!.contains("用户 lin"))
        assertTrue(ImportLinks.accountSummary(source)!!.contains("密码已提供"))
        assertFalse(ImportLinks.displayAddress(source).contains("p&+"))
        assertTrue(ImportLinks.hasCredentials(source))
        assertTrue(ImportLinks.warnings(source).any { it.contains("不要再转发") })
        assertTrue(error("mybox://import?type=emby&url=http%3A%2F%2Fa.com%3A8096").contains("username"))
    }

    @Test
    fun `WebDAV 与 AList 往返和展示`() {
        val dav = ImportSource.WebDav("https://nas.example.com:5006/dav/", "lin", "p@ss & more", "家里的 NAS")
        roundTrip(dav)
        assertEquals("家里的 NAS", dav.name)
        assertEquals("nas.example.com", ImportLinks.defaultName(ImportSource.WebDav(dav.url)))
        assertTrue(ImportLinks.accountSummary(dav)!!.contains("用户 lin"))
        assertTrue(ImportLinks.warnings(dav).any { it.contains("不要再转发") })
        assertTrue(ImportLinks.accountSummary(ImportSource.WebDav(dav.url)) == "匿名访问")

        val alist = ImportSource.AList("http://192.168.1.10:5244", "/阿里分享", "lin", "secret", "tok", "AList")
        roundTrip(alist)
        val summary = ImportLinks.accountSummary(alist)!!
        assertTrue(summary.contains("目录 /阿里分享"))
        assertTrue(summary.contains("令牌已提供"))
        assertEquals("192.168.1.10", ImportLinks.defaultName(alist))
        assertTrue(ImportLinks.accountSummary(ImportSource.AList(alist.url, token = "tok"))!!.contains("令牌已提供"))
        assertTrue(ImportLinks.accountSummary(ImportSource.AList(alist.url)) == "匿名访问")
    }

    @Test
    fun `SMB 地址解析、覆盖参数与脱敏`() {
        val location = SmbLocation(
            host = "192.168.1.10", port = 4450, share = "影视", path = "电影/2026",
            username = "lin", password = "p@ss & 词", domain = "WORK",
            encrypt = true, smb1 = true, encoding = "GBK",
        )
        val source = ImportSource.Smb(location, "家里 NAS")
        roundTrip(source)
        assertEquals("家里 NAS", source.name)
        assertEquals("影视", ImportLinks.defaultName(ImportSource.Smb(location)))
        val shown = ImportLinks.displayAddress(source)
        assertEquals("smb://192.168.1.10:4450/影视/电影/2026", shown)
        assertFalse(shown.contains("p@ss"))
        val summary = ImportLinks.accountSummary(source)!!
        assertTrue(summary.contains("用户 lin"))
        assertTrue(summary.contains("域 WORK"))
        assertTrue(summary.contains("强制加密"))
        assertTrue(summary.contains("SMB1"))
        assertTrue(summary.contains("编码 GBK"))
        assertTrue(summary.contains("起始路径 /电影/2026"))
        assertTrue(ImportLinks.hasCredentials(source))

        // host + share 的写法，以及布尔开关
        val guest = ok("mybox://import?type=samba&host=192.168.1.10&share=media&guest=true&port=4450&encoding=UTF-8") as ImportSource.Smb
        assertEquals(SmbLocation(host = "192.168.1.10", port = 4450, share = "media", guest = true, encoding = "UTF-8"), guest.location)
        assertFalse(ImportLinks.hasCredentials(guest))

        // 查询参数覆盖 url 里的账号
        val override = ok("mybox://import?type=smb&url=smb%3A%2F%2Fold%2Fshare&username=new&password=pw").rawSmb()
        assertEquals("new", override.username)
        assertEquals("pw", override.password)

        assertTrue(error("mybox://import?type=smb&url=smb%3A%2F%2F192.168.1.10").contains("共享名"))
        assertTrue(error("mybox://import?type=smb&url=smb%3A%2F%2F192.168.1.10%2Fmedia&port=70000").contains("port"))
        assertTrue(error("mybox://import?type=smb&url=smb%3A%2F%2F192.168.1.10%2Fmedia&encoding=ShiftJIS").contains("encoding"))
        assertTrue(error("mybox://import?type=smb&url=http%3A%2F%2F192.168.1.10%2Fmedia").contains("SMB"))
        assertTrue(error("mybox://import?type=smb&host=192.168.1.10").contains("共享名"))
    }

    private fun ImportSource.rawSmb(): SmbLocation = (this as ImportSource.Smb).location

    @Test
    fun `网盘凭据校验、规范化与隐藏`() {
        val valid = ok("mybox://import?type=netdisk&drive=quark&credential=__pus%3Dabc%3B%20__puus%3Ddef123") as ImportSource.Netdisk
        assertEquals(NetdiskDrive.Quark, valid.drive)
        assertEquals("__pus=abc; __puus=def123", valid.credential)
        roundTrip(valid)
        assertEquals("夸克网盘", ImportLinks.defaultName(valid))
        assertEquals("夸克网盘（凭据已隐藏）", ImportLinks.displayAddress(valid))
        assertFalse(ImportLinks.accountSummary(valid)!!.contains("def123"))
        assertTrue(ImportLinks.warnings(valid).any { it.contains("Cookie / token") })
        assertTrue(ImportLinks.warnings(valid).any { it.contains("不要再转发") })

        // 阿里云盘存 refresh_token，规范化成 ali_token=
        val ali = ok("mybox://import?type=pan&drive=ali&credential=refresh_token%3Dabcdefghijklmnopqrstuv") as ImportSource.Netdisk
        assertEquals("ali_token=abcdefghijklmnopqrstuv", ali.credential)

        // cookie / token 也认作 credential
        val baidu = ok("mybox://import?type=netdisk&drive=baidu&cookie=BDUSS%3Dabcdefghijklmnop") as ImportSource.Netdisk
        assertEquals("BDUSS=abcdefghijklmnop", baidu.credential)

        assertTrue(error("mybox://import?type=netdisk&drive=quark&credential=short").contains("__pus"))
        assertTrue(error("mybox://import?type=netdisk&drive=quark").contains("credential"))
        assertTrue(error("mybox://import?type=netdisk&credential=__pus%3Dabc").contains("drive"))
        assertTrue(error("mybox://import?type=netdisk&drive=unknown&credential=__pus%3Dabc").contains("无法识别网盘"))
    }

    @Test
    fun `从分享文字里提取 mybox 链接`() {
        assertEquals(
            "mybox://import?type=live&url=https%3A%2F%2Fa.com%2Flive.m3u&name=test",
            DeepLinks.extract("试试这个 mybox://import?type=live&url=https%3A%2F%2Fa.com%2Flive.m3u&name=test，挺好用"),
        )
        assertNull(DeepLinks.extract("没有深链接 https://a.com/x.json"))
    }

    @Test
    fun `DeepLinks 把 import 链接交给确认流程，错误也只返回原因`() {
        val target = DeepLinks.parse("mybox://import?type=live&url=https%3A%2F%2Fa.com%2Flive.m3u")
        assertEquals(DeepLinkTarget.Import(ImportSource.Live("https://a.com/live.m3u", null)), target)
        val failed = DeepLinks.parse("mybox://import?type=vod&url=file%3A%2F%2Fx") as DeepLinkTarget.ImportFailed
        assertTrue(failed.message.contains("http"))
        assertNull(DeepLinks.parse("mybox://importx?type=vod&url=https%3A%2F%2Fa.com%2Fc.json"))
    }
}
