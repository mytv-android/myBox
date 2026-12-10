package com.github.mytv.box.ui.cast

import com.github.mytv.box.remote.control.PushUrl
import com.github.mytv.box.torrent.P2pKind
import com.github.mytv.box.torrent.P2pLinks

/** 剪贴板里认出来的链接种类。 */
enum class ClipKind {
    /** 直接能播的视频地址（m3u8、mp4、mkv……）。 */
    Video,

    /** 磁力、种子、迅雷、ed2k。 */
    P2p,

    /** 看起来是点播配置（.json）。 */
    Config,

    /** 看起来是直播源（.m3u、.txt）。 */
    Live,

    /** 其它网页地址：推送页里可以推过去试试，但不主动打扰。 */
    Web,
    ;

    /** 能直接播放（回到前台时主动提示「播放 / 推到电视」）。 */
    val playable: Boolean get() = this == Video || this == P2p
}

/** [url] 不含 `|` 后面的请求头，请求头在 [headers]。 */
data class ClipLink(val url: String, val kind: ClipKind, val headers: Map<String, String> = emptyMap()) {
    /** 推送用的写法：`url|k=v&…`（规范 §8.2.1）。 */
    val pushText: String get() = PushUrl.format(url, headers)

    /** 「剪贴板里有一个视频链接」。 */
    val label: String
        get() = when (kind) {
            ClipKind.Video -> "视频链接"
            ClipKind.P2p -> if (url.startsWith("magnet:", true)) "磁力链接" else "下载链接"
            ClipKind.Config -> "配置地址"
            ClipKind.Live -> "直播源"
            ClipKind.Web -> "链接"
        }
}

/**
 * 剪贴板链接识别（设计稿 S17「剪贴板识别」）：http(s) 视频地址与 m3u8、磁力、迅雷 / 快车 / 旋风、ed2k、种子，
 * 以及配置地址、直播源。文本里夹着别的字也能挑出第一个链接；`url|Referer=…` 的请求头一并拆出来。
 */
object ClipboardLinks {
    private val LINK = Regex(
        "(magnet:\\?[^\\s\"'<>]+|(?:thunder|flashget|qqdl)://[^\\s\"'<>]+|ed2k://\\|file\\|[^\\s\"'<>]+|https?://[^\\s\"'<>]+)",
        RegexOption.IGNORE_CASE,
    )
    private val VIDEO_EXT = setOf("m3u8", "mp4", "mkv", "flv", "ts", "mpd", "avi", "mov", "webm", "m4v", "rmvb", "rm", "wmv", "m2ts", "3gp", "f4v", "mpg", "mpeg")
    private val LIVE_EXT = setOf("m3u", "txt")

    fun classify(text: String?): ClipLink? {
        val raw = text?.trim().orEmpty()
        if (raw.isEmpty() || raw.length > 8_192) return null
        val match = LINK.find(raw)?.value?.trimEnd('.', ',', '，', '。', ')', '）', ']', '】', ';', '；') ?: return null
        val lower = match.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            val (url, headers) = PushUrl.parse(match)
            if (url.length < 12) return null
            return ClipLink(url, kindOfHttp(url), headers)
        }
        // 磁力 / 迅雷 / ed2k：迅雷链接还原后可能是普通 http 地址
        val unwrapped = P2pLinks.unwrap(match)
        return when (P2pLinks.kind(unwrapped)) {
            P2pKind.MAGNET, P2pKind.TORRENT, P2pKind.ED2K -> ClipLink(match, ClipKind.P2p)
            null -> if (unwrapped.startsWith("http", ignoreCase = true) && unwrapped != match) ClipLink(match, ClipKind.P2p) else null
        }
    }

    private fun kindOfHttp(url: String): ClipKind {
        val lower = url.lowercase()
        val path = lower.substringBefore('#').substringBefore('?')
        val ext = path.substringAfterLast('/').substringAfterLast('.', "")
        return when {
            ext == "torrent" -> ClipKind.P2p
            ext in VIDEO_EXT -> ClipKind.Video
            lower.contains(".m3u8") || lower.contains("type=m3u8") || lower.contains("format=m3u8") -> ClipKind.Video
            ext == "json" -> ClipKind.Config
            ext in LIVE_EXT -> ClipKind.Live
            else -> ClipKind.Web
        }
    }
}
