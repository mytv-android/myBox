package com.github.mytv.box.ui.scan

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.github.mytv.box.AppContainer
import com.github.mytv.box.remote.control.RemoteClient
import com.github.mytv.box.torrent.P2pLinks
import com.github.mytv.box.ui.navigation.Navigator
import kotlinx.serialization.Serializable

// ---------------------------------------------------------------------------------------------
// 设计稿 S02「扫码」：扫配置二维码，或扫电视上的推送码（手机扫电视上的码，认出是 myBox / TVBox 设备，
// 直接进推送页把本机的源推过去）。桌面快捷方式「扫码推送」也打开这一页。
// ---------------------------------------------------------------------------------------------

/** 扫码页。电视没有相机，不提供入口。 */
@Serializable data object QrScanRoute : NavKey

fun EntryProviderScope<NavKey>.scanEntries(container: AppContainer, nav: Navigator) {
    entry<QrScanRoute> { QrScanScreen(container, nav) }
}

/** 扫出来的内容是什么。 */
sealed interface ScanTarget {
    /** 局域网里的管理页地址（电视上的推送码）：先探测是不是 myBox / TVBox，是就进推送页。 */
    data class Device(val host: String, val port: Int, val url: String) : ScanTarget

    /** 配置地址（TVBox 仓库、单仓、加密配置）：进添加配置页预检。 */
    data class Config(val url: String) : ScanTarget

    /** 磁力、种子、迅雷链接：直接播。 */
    data class Play(val url: String) : ScanTarget

    /** `mybox://` 深链接（导入各类来源、继续播放等）：交给 ShareInbox 统一处理。 */
    data class DeepLink(val url: String) : ScanTarget

    /** 认不出的文字：给用户看，可以复制或当配置地址试试。 */
    data class Text(val text: String) : ScanTarget
}

object ScanTargets {
    private val CONFIG_SCHEMES = listOf("http://", "https://", "clan://", "file://")
    private val ROOT_PATHS = setOf("", "/", "/index.html")

    fun classify(raw: String): ScanTarget {
        val text = raw.trim().removePrefix("﻿")
        if (text.isEmpty()) return ScanTarget.Text(raw)
        if (P2pLinks.isP2p(text)) return ScanTarget.Play(text)
        val lower = text.lowercase()
        if (lower.startsWith("mybox://")) return ScanTarget.DeepLink(text)
        device(text)?.let { return it }
        if (CONFIG_SCHEMES.any { lower.startsWith(it) } || ";pk;" in text) return ScanTarget.Config(text)
        return ScanTarget.Text(text)
    }

    /**
     * 电视上的推送码编码的是管理页地址：`http://<局域网 IP>:<端口>/`。只认私有地址、显式端口、根路径，
     * 局域网里放在某个路径下的配置文件（`http://192.168.1.2:8080/tv.json`）仍按配置处理。
     */
    private fun device(text: String): ScanTarget.Device? {
        if (!text.startsWith("http://", ignoreCase = true)) return null
        val rest = text.substring(7)
        val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        val path = rest.substring(authority.length).substringBefore('?').substringBefore('#')
        if (path !in ROOT_PATHS) return null
        val host = authority.substringBeforeLast(':', "")
        val port = authority.substringAfterLast(':', "").toIntOrNull() ?: return null
        if (port !in 1..65535 || !isLanHost(host)) return null
        return ScanTarget.Device(host, port, text)
    }

    fun isLanHost(host: String): Boolean {
        if (host.endsWith(".local", ignoreCase = true)) return true
        val p = host.split('.').map { it.toIntOrNull() ?: return false }
        if (p.size != 4 || p.any { it !in 0..255 }) return false
        return p[0] == 10 || (p[0] == 172 && p[1] in 16..31) || (p[0] == 192 && p[1] == 168)
    }

    /** 推送页用的默认端口（地址里没写端口时）。 */
    const val DEFAULT_PORT = RemoteClient.DEFAULT_PORT
}

/** ZXing 解码（只认二维码）。相机帧和相册图片都走这里；黑白反色的码（深色背景上的白码）也试一次。 */
object QrDecoder {
    private val HINTS = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.CHARACTER_SET to "UTF-8",
    )
    private val HARD_HINTS = HINTS + (DecodeHintType.TRY_HARDER to true)

    /** [tryHarder]：相册图片只解一次，多花点时间；相机帧每秒十几帧，不必。 */
    fun decode(source: LuminanceSource, tryHarder: Boolean = false): String? {
        val reader = MultiFormatReader().apply { setHints(if (tryHarder) HARD_HINTS else HINTS) }
        return decodeWith(reader, source) ?: decodeWith(reader, source.invert())
    }

    private fun decodeWith(reader: MultiFormatReader, source: LuminanceSource): String? = try {
        reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text
    } catch (_: NotFoundException) {
        null
    } catch (_: ReaderException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } finally {
        reader.reset()
    }
}
