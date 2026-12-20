package com.github.mytv.box.ui.scan

import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.github.mytv.box.ui.vod.qrMatrix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrScanTest {

    @Test
    fun tvPushCodeIsADevice() {
        assertEquals(ScanTarget.Device("192.168.1.8", 9978, "http://192.168.1.8:9978/"), ScanTargets.classify("http://192.168.1.8:9978/"))
        assertEquals(ScanTarget.Device("10.0.0.5", 9979, "http://10.0.0.5:9979"), ScanTargets.classify(" http://10.0.0.5:9979 "))
        assertTrue(ScanTargets.classify("http://172.20.3.4:9978/index.html") is ScanTarget.Device)
        assertTrue(ScanTargets.classify("http://tv.local:9978/") is ScanTarget.Device)
    }

    @Test
    fun lanFileOrPublicAddressIsAConfig() {
        // 局域网里放在某个路径下的配置文件
        assertEquals(ScanTarget.Config("http://192.168.1.2:8080/tv.json"), ScanTargets.classify("http://192.168.1.2:8080/tv.json"))
        // 公网地址、没写端口、https 都按配置
        assertTrue(ScanTargets.classify("http://8.8.8.8:9978/") is ScanTarget.Config)
        assertTrue(ScanTargets.classify("http://192.168.1.8/") is ScanTarget.Config)
        assertTrue(ScanTargets.classify("https://192.168.1.8:9978/") is ScanTarget.Config)
        assertTrue(ScanTargets.classify("https://example.com/box.json;pk;secret") is ScanTarget.Config)
        assertTrue(ScanTargets.classify("clan://localhost/tv.json") is ScanTarget.Config)
        // 172.32 不在私有段里
        assertTrue(ScanTargets.classify("http://172.32.0.1:9978/") is ScanTarget.Config)
    }

    @Test
    fun p2pLinksPlayAndOtherTextIsShown() {
        val magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567"
        assertEquals(ScanTarget.Play(magnet), ScanTargets.classify(magnet))
        assertEquals(ScanTarget.Text("WIFI:S:home;T:WPA;P:secret;;"), ScanTargets.classify("WIFI:S:home;T:WPA;P:secret;;"))
        assertTrue(ScanTargets.classify("   ") is ScanTarget.Text)
    }

    @Test
    fun myboxLinksAreDeepLinks() {
        val link = "mybox://import?type=live&url=https%3A%2F%2Fa.com%2Flive.m3u"
        assertEquals(ScanTarget.DeepLink(link), ScanTargets.classify(link))
        assertEquals(ScanTarget.DeepLink("MYBOX://import?type=vod&url=https%3A%2F%2Fa.com%2Ftv.json"), ScanTargets.classify("MYBOX://import?type=vod&url=https%3A%2F%2Fa.com%2Ftv.json"))
    }

    @Test
    fun lanHosts() {
        assertTrue(ScanTargets.isLanHost("192.168.0.1"))
        assertTrue(ScanTargets.isLanHost("10.255.255.255"))
        assertFalse(ScanTargets.isLanHost("192.169.0.1"))
        assertFalse(ScanTargets.isLanHost("256.1.1.1"))
        assertFalse(ScanTargets.isLanHost("example.com"))
    }

    @Test
    fun decodesCameraLikeFrame() {
        val text = "http://192.168.1.8:9978/"
        val (pixels, side) = render(text, cell = 6, invert = false)
        // 模拟相机：亮度平面放在更宽的行跨度里
        val stride = side + 32
        val y = ByteArray(stride * side) { 0x80.toByte() }
        for (row in 0 until side) for (col in 0 until side) y[row * stride + col] = (pixels[row * side + col] and 0xFF).toByte()
        val source = PlanarYUVLuminanceSource(y, stride, side, 0, 0, side, side, false)
        assertEquals(text, QrDecoder.decode(source))
    }

    @Test
    fun decodesInvertedCodeFromImage() {
        val text = "https://example.com/tv.json"
        val (pixels, side) = render(text, cell = 5, invert = true)
        val argb = IntArray(pixels.size) { val v = pixels[it]; (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
        assertEquals(text, QrDecoder.decode(RGBLuminanceSource(side, side, argb), tryHarder = true))
    }

    @Test
    fun blankImageHasNoCode() {
        val side = 200
        assertNull(QrDecoder.decode(RGBLuminanceSource(side, side, IntArray(side * side) { -1 }), tryHarder = true))
    }

    /** 把二维码画成灰度像素（0–255），四周留 4 格空白。 */
    private fun render(text: String, cell: Int, invert: Boolean): Pair<IntArray, Int> {
        val m = qrMatrix(text)!!
        val quiet = 4
        val side = (m.width + quiet * 2) * cell
        val dark = if (invert) 255 else 0
        val light = 255 - dark
        val pixels = IntArray(side * side) { light }
        for (my in 0 until m.height) for (mx in 0 until m.width) if (m.get(mx, my)) {
            for (dy in 0 until cell) for (dx in 0 until cell) {
                pixels[((my + quiet) * cell + dy) * side + (mx + quiet) * cell + dx] = dark
            }
        }
        return pixels to side
    }
}
