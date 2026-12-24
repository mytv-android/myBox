package com.github.mytv.box.tvbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileNotFoundException

class LocalFilesTest {
    @Test
    fun `电视上手填的绝对路径就是本机文件`() {
        val path = "/storage/emulated/0/TV/JSIPTV.m3u"
        assertTrue(LocalFiles.isLocal(path))
        assertEquals(path, LocalFiles.pathOf(path))
        assertEquals("file://$path", LocalFiles.normalize("  $path "))
        assertEquals("file://$path", LocalFiles.normalize("file://$path"))
    }

    @Test
    fun `file 地址对回文件`() {
        val file = File.createTempFile("直播 列表", ".m3u")
        try {
            assertEquals(file.path, LocalFiles.pathOf(file.toURI().toString()))
            assertEquals(file.path, LocalFiles.fileOf(file.toURI().toString()).path)
            assertTrue(LocalFiles.isLocal(file.toURI().toString()))
            // 路径里有中文、空格时 file:// 不是合法 URI，按原样取路径
            assertEquals(file.name, LocalFiles.fileOf("file://" + file.path).name)
        } finally {
            file.delete()
        }
    }

    @Test
    fun `网址和其它协议不是本机文件`() {
        assertFalse(LocalFiles.isLocal("https://example.com/tv.m3u"))
        // `//主机/路径` 是协议相对网址
        assertFalse(LocalFiles.isLocal("//example.com/tv.m3u"))
        assertFalse(LocalFiles.isLocal("assets://config.json"))
        assertFalse(LocalFiles.isLocal("clan://localhost/tv.json"))
        assertFalse(LocalFiles.isLocal("proxy://do=live&type=txt&ext="))
        assertFalse(LocalFiles.isLocal("magnet:?xt=urn:btih:1"))
        assertFalse(LocalFiles.isLocal("TV/JSIPTV.m3u"))
        assertNull(LocalFiles.pathOf("https://example.com/tv.m3u"))
        assertNull(LocalFiles.pathOf("assets://config.json"))
    }

    @Test
    fun `系统文档地址是本机文件但不是路径`() {
        val address = "content://com.android.externalstorage.documents/document/primary%3ATV%2FJSIPTV.m3u"
        assertTrue(LocalFiles.isLocal(address))
        assertNull(LocalFiles.pathOf(address))
        assertEquals(address, LocalFiles.normalize(address))
    }

    @Test
    fun `系统拒绝访问和文件不存在是两回事`() {
        assertTrue(LocalFiles.isPermissionDenied(FileNotFoundException("open failed: EACCES (Permission denied)")))
        assertTrue(LocalFiles.isPermissionDenied(FileNotFoundException("Permission denied")))
        assertTrue(LocalFiles.isPermissionDenied(FileNotFoundException("open failed: EPERM (Operation not permitted)")))
        assertTrue(LocalFiles.isPermissionDenied(SecurityException("Permission Denial: opening provider")))
        assertFalse(LocalFiles.isPermissionDenied(FileNotFoundException("open failed: ENOENT (No such file or directory)")))
        assertFalse(LocalFiles.isPermissionDenied(FileNotFoundException("revoked")))
        assertFalse(LocalFiles.isPermissionDenied(null))
    }

    @Test
    fun `从共享存储根目录写起的地址对到真实路径`() {
        assertNull(LocalFiles.pathOf("clan://localhost/TVBoxOSC/tvbox/api.json"))
        LocalFiles.sharedRoot = "/storage/emulated/0"
        try {
            val real = "/storage/emulated/0/TVBoxOSC/tvbox/api.json"
            fun path(address: String) = LocalFiles.pathOf(address)?.replace('\\', '/')
            assertEquals(real, path("clan://localhost/TVBoxOSC/tvbox/api.json"))
            assertEquals(real, path("clan:///TVBoxOSC/tvbox/api.json"))
            assertEquals(real, path("file://TVBoxOSC/tvbox/api.json"))
            assertEquals(real, path("file://localhost/TVBoxOSC/tvbox/api.json"))
            assertEquals(real, path("file:///TVBoxOSC/tvbox/api.json"))
            assertEquals(real, path("/TVBoxOSC/tvbox/api.json"))
            assertEquals("/storage/emulated/0/TV/少儿 教育.json", path("clan://localhost/TV/%E5%B0%91%E5%84%BF%20教育.json"))
            // 系统目录开头的是绝对路径
            assertEquals(real, path("file://$real"))
            assertEquals("/sdcard/TV/a.json", path("/sdcard/TV/a.json"))
            // 其它主机上的 clan 不是本机文件
            assertNull(LocalFiles.pathOf("clan://192.168.1.8/TV/a.json"))
            assertFalse(LocalFiles.isLocal("clan://192.168.1.8/TV/a.json"))
            assertNull(LocalFiles.pathOf("https://example.com/a.json"))
        } finally {
            LocalFiles.sharedRoot = null
        }
    }
}
