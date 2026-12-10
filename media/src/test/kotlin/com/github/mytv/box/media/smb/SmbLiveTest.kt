package com.github.mytv.box.media.smb

import com.github.mytv.box.media.MediaPaths
import com.github.mytv.box.tvbox.LocalRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 对真 SMB 服务器联调（默认跳过）。共享根目录下要有一个 `probe.bin`，内容是 0..255 循环：
 * `./gradlew :media:test --tests '*SmbLiveTest' -Pmedia.smbUrl=smb://user:pass@127.0.0.1:4455/SHARE`
 */
class SmbLiveTest {

    @Test
    fun realServer() = runBlocking {
        val url = System.getProperty("media.smbUrl").orEmpty()
        assumeTrue("需要 -Pmedia.smbUrl=smb://…", url.isNotBlank())
        val location = SmbLocation.parse(url)!!
        val connector = SmbConnector(location)
        try {
            val info = connector.connect()
            println("协商：${info.dialect} smb3=${info.isSmb3} 加密=${info.encrypted} 签名=${info.signingRequired} 访客=${info.guest} 读块=${info.maxReadSize}")

            val shares = connector.listShares(includeSpace = true, includeHidden = true)
            println("共享（SRVSVC NetrShareEnum）：${shares.map { "${it.name}${if (it.isSpecial) "[特殊]" else ""} 剩余=${it.freeSpace}" }}")
            assertTrue(shares.any { it.name.equals(location.share, ignoreCase = true) })

            val route = SmbStreamRoute()
            val fs = SmbFileSystem("live", "联调", connector, route)
            val root = fs.list("/")
            println("根目录：${root.entries.map { "${it.name}${if (it.isDirectory) "/" else " ${it.size}B"}" }}")
            for (dir in root.entries.filter { it.isDirectory }) println("  ${dir.path}：${fs.list(dir.path).entries.map { it.name }}")
            val probe = root.entries.first { it.name == "probe.bin" }
            assertEquals(probe.size, fs.stat("/probe.bin")!!.size)

            val playable = fs.playable("/probe.bin")
            println("播放地址：${playable.url}")
            assertTrue(playable.url.contains("/smb/"))
            if (location.password.isNotEmpty()) assertFalse(playable.url.contains(location.password))
            val path = "/smb/" + playable.url.substringAfter("/smb/")
            val expected = ByteArray(probe.size.toInt()) { it.toByte() }

            val full = route.handle(LocalRequest("GET", path, emptyMap(), emptyMap()))!!
            assertEquals(200, full.status)
            assertArrayEquals(expected, full.body!!.use { it.readBytes() })

            val start = probe.size / 3
            val end = start + 70_000
            val part = route.handle(LocalRequest("GET", path, emptyMap(), mapOf("Range" to "bytes=$start-$end")))!!
            assertEquals(206, part.status)
            assertArrayEquals(expected.copyOfRange(start.toInt(), end.toInt() + 1), part.body!!.use { it.readBytes() })
            println("Range：${part.headers["Content-Range"]} 校验一致")

            if (fs.supportsWrite) {
                val p = MediaPaths.join("/", "mybox-write-test.nfo")
                fs.writeBytes(p, "<movie><title>写入测试</title></movie>".toByteArray())
                assertEquals("<movie><title>写入测试</title></movie>", String(fs.readBytes(p, 1024)))
                fs.delete(p)
                println("写入 / 读回 / 删除 成功")
            }
        } finally {
            connector.close()
        }
    }
}
