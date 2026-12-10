package com.github.mytv.box.tvbox

/**
 * 「这是不是一个能直接交给播放器的媒体地址」（规范 §5.7，对应 FongMi `Sniffer.isVideoFormat` 的通用后缀规则）。
 * 只看 URL，不发请求。网页（`.html`、`?url=http…` 这类解析页）判为否。
 */
object MediaUrls {
    private const val EXT =
        "m3u8|mp4|mkv|flv|ts|m4v|mov|avi|wmv|webm|mpd|f4v|3gp|rmvb|rm|mpg|mpeg|m2ts|mts|vob|ogv|" +
            "mp3|m4a|aac|flac|wav|ogg|opus|torrent"

    /** `.m3u8`、`.mp4?sign=…`、`/a.m3u8/xx`：扩展名后面是结尾或 `? & # / ;`。 */
    private val EXT_IN_URL = Regex("\\.($EXT)(?=$|[?&#/;])", RegexOption.IGNORE_CASE)

    /** `?type=m3u8`、`&format=mp4`、`ext=.m3u8` 这类查询参数里的格式提示。 */
    private val EXT_IN_QUERY = Regex("[?&](?:type|format|fmt|ext|mime)=\\.?($EXT)(?=$|&)", RegexOption.IGNORE_CASE)

    /** 抖音/头条系 CDN（FongMi 内置规则）。 */
    private val CDN_HINT = Regex("video/tos|obj/tos", RegexOption.IGNORE_CASE)

    private val STREAM_SCHEMES = listOf("rtmp://", "rtmps://", "rtsp://", "rtp://", "udp://", "mms://", "mmsh://", "srt://")

    /**
     * 磁力、迅雷 / 快车 / QQ 旋风、电驴（规范 §5.10）：起播前就认出来，交给 BT 引擎直接播，不走解析和嗅探；
     * `.torrent` 种子文件地址按扩展名在下面判断。
     */
    private val P2P_SCHEMES = listOf("magnet:", "thunder://", "flashget://", "qqdl://", "ed2k://")

    fun isMediaUrl(url: String?): Boolean {
        val u = url?.trim().orEmpty()
        if (u.isEmpty()) return false
        val lower = u.lowercase()
        if (STREAM_SCHEMES.any(lower::startsWith) || P2P_SCHEMES.any(lower::startsWith)) return true
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        // 解析页/网页：?url=http…、?v=http…、.html（FongMi 同样先排除这几种）
        if (lower.contains("url=http") || lower.contains("v=http") || lower.contains(".html") || lower.contains(".htm?")) {
            return false
        }
        // 只看主机名之后的部分，免得 `xx.mov` 这类域名被误判
        val afterHost = lower.indexOfAny(charArrayOf('/', '?', '#'), lower.indexOf("://") + 3)
            .let { if (it < 0) "" else lower.substring(it) }
        return EXT_IN_URL.containsMatchIn(afterHost) || EXT_IN_QUERY.containsMatchIn(afterHost) ||
            CDN_HINT.containsMatchIn(afterHost)
    }
}
