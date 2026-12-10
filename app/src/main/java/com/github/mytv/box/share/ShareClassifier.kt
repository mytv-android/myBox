package com.github.mytv.box.share

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray

// ---------------------------------------------------------------------------------------------
// 别的应用分享进来、文件管理器「用 myBox 打开」的东西（设计稿 S23「从别的应用分享进来」）：
// 先看名字和类型猜一个，再发一个小请求读前 64 KB 看内容——JSON 里有 sites 是点播配置，
// #EXTM3U 或「频道名,地址」是直播源，视频类型或 m3u8 是可播放的链接。识别出来的那一项排第一。
// 纯 Kotlin，单元测试直接用。
// ---------------------------------------------------------------------------------------------

/** 内容是什么。 */
enum class ShareKind { VodConfig, LiveList, Playable, Subtitle, Unknown }

/** 可以对它做的事，按推荐顺序排。 */
enum class ShareAction { AddConfig, AddLive, Play, LoadSubtitle, SendToTv, Search }

/** 看过内容后的结论：[summary] 是给人看的一句话（「TVBox 点播配置，12 个站点，2 个解析」）。 */
data class ShareVerdict(val kind: ShareKind, val summary: String)

object ShareClassifier {
    /** 识别请求只读这么多（设计稿：识别请求只读前 64 KB）。 */
    const val HEAD_BYTES = 64 * 1024

    private val LINK = Regex("""(?i)\b(?:https?://|magnet:\?|thunder://|ed2k://)[^\s<>"'，。！？、）)\]】]+""")
    private val VIDEO_EXT = setOf("mp4", "mkv", "avi", "mov", "flv", "ts", "m2ts", "wmv", "webm", "rmvb", "rm", "3gp", "mpg", "mpeg", "m4v", "iso", "m3u8", "mpd", "torrent")
    private val SUBTITLE_EXT = setOf("srt", "ass", "ssa", "vtt", "sub", "sup")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** 分享的文字里找第一个链接（「看看这个 https://… 」）。没有链接返回 null。 */
    fun extractLink(text: String?): String? = text?.let { LINK.find(it)?.value?.trimEnd('.', ',', ';', '：', ':') }

    /** 地址或文件名的扩展名（去掉参数和片段，小写）。 */
    fun extension(nameOrUrl: String): String =
        nameOrUrl.substringBefore('#').substringBefore('?').substringAfterLast('/').substringAfterLast('.', "").lowercase()

    /** 只看地址、文件名和 MIME 能猜出来的；猜不出返回 null。 */
    fun guess(nameOrUrl: String, mime: String? = null): ShareKind? {
        val lower = nameOrUrl.lowercase()
        val m = mime?.lowercase().orEmpty()
        val ext = extension(nameOrUrl)
        return when {
            lower.startsWith("magnet:") || lower.startsWith("thunder://") || lower.startsWith("ed2k://") -> ShareKind.Playable
            // audio/x-mpegurl 是 .m3u 的标准类型：频道列表和 HLS 都用它，只看类型分不出来，要看内容
            m.contains("mpegurl") -> if (ext == "m3u8") ShareKind.Playable else null
            m.startsWith("video/") || m.startsWith("audio/") -> ShareKind.Playable
            m == "application/x-bittorrent" -> ShareKind.Playable
            ext in SUBTITLE_EXT || m.startsWith("text/x-ssa") || m == "application/x-subrip" || m == "text/vtt" -> ShareKind.Subtitle
            ext in VIDEO_EXT -> ShareKind.Playable
            else -> null
        }
    }

    /**
     * 看内容：[head] 是前 64 KB 的文本，[contentType] 是服务器给的类型。
     * HLS 播放列表（有 `#EXT-X-` 标签）是可播放的视频，不是频道列表。
     */
    fun classify(head: String, contentType: String? = null, nameOrUrl: String = ""): ShareVerdict {
        val type = contentType?.lowercase().orEmpty()
        val text = head.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        guess(nameOrUrl, contentType)?.let { g ->
            if (g == ShareKind.Subtitle) return ShareVerdict(g, "字幕文件")
            if (g == ShareKind.Playable && !text.startsWith("#EXTM3U")) return ShareVerdict(g, playableSummary(nameOrUrl, type))
        }
        val m3u = text.startsWith("#EXTM3U") || text.startsWith("#EXTINF")
        if (!m3u && (type.startsWith("video/") || type.startsWith("audio/"))) return ShareVerdict(ShareKind.Playable, playableSummary(nameOrUrl, type))
        if (m3u) {
            return if (text.contains("#EXT-X-")) {
                ShareVerdict(ShareKind.Playable, "HLS 视频（m3u8）")
            } else {
                ShareVerdict(ShareKind.LiveList, "m3u 频道列表，${text.lines().count { it.startsWith("#EXTINF") }} 个频道")
            }
        }
        if (text.startsWith("{") || text.startsWith("[")) {
            configSummary(text)?.let { return ShareVerdict(ShareKind.VodConfig, it) }
        }
        val channels = channelLines(text)
        if (channels >= 2 || text.contains(",#genre#")) return ShareVerdict(ShareKind.LiveList, "txt 频道列表，$channels 个频道")
        // TVBox 配置常见的「加密」写法：前面一段图片或 base64，后面才是 JSON；交给添加配置时的完整解析
        if (text.contains("\"sites\"") || text.contains("\"spider\"")) return ShareVerdict(ShareKind.VodConfig, "看起来是 TVBox 点播配置")
        if (nameOrUrl.isNotEmpty() && extension(nameOrUrl) == "json") return ShareVerdict(ShareKind.VodConfig, "JSON 文件，可能是点播配置")
        if (extension(nameOrUrl) == "m3u" || extension(nameOrUrl) == "txt") return ShareVerdict(ShareKind.LiveList, "可能是频道列表")
        if (type.contains("html")) return ShareVerdict(ShareKind.Unknown, "一个网页")
        return ShareVerdict(ShareKind.Unknown, "没认出内容")
    }

    /** JSON：有 sites 的是点播配置；多仓（urls / storeHouse）也算。 */
    private fun configSummary(text: String): String? {
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
        val sites = (root["sites"] as? JsonArray)?.size
        val parses = (root["parses"] as? JsonArray)?.size ?: 0
        val lives = (root["lives"] as? JsonArray)?.size ?: 0
        val depots = (root["urls"] as? JsonArray ?: root["storeHouse"] as? JsonArray)?.size
        return when {
            sites != null -> buildString {
                append("TVBox 点播配置，$sites 个站点")
                if (parses > 0) append("，$parses 个解析")
                if (lives > 0) append("，$lives 个直播源")
            }
            depots != null -> "多仓订阅，$depots 条线路"
            root["lives"] != null -> runCatching { "TVBox 配置，${root["lives"]!!.jsonArray.size} 个直播源" }.getOrNull()
            else -> null
        }
    }

    /** 「频道名,地址」的行数。 */
    private fun channelLines(text: String): Int = text.lineSequence().take(2000).count { line ->
        val i = line.indexOf(',')
        i > 0 && line.substring(i + 1).trim().let { it.contains("://") }
    }

    private fun playableSummary(nameOrUrl: String, type: String): String = when {
        nameOrUrl.startsWith("magnet:", true) -> "磁力链接"
        nameOrUrl.startsWith("thunder://", true) -> "迅雷链接"
        nameOrUrl.startsWith("ed2k://", true) -> "电驴链接"
        extension(nameOrUrl) == "torrent" || type == "application/x-bittorrent" -> "种子文件"
        extension(nameOrUrl) == "m3u8" || type.contains("mpegurl") -> "HLS 视频（m3u8）"
        else -> "视频" + extension(nameOrUrl).takeIf { it.isNotEmpty() }?.let { "（$it）" }.orEmpty()
    }

    /** 推荐顺序：识别出来的排第一，其余照常列出（设计稿：把最可能的用法排在第一个）。 */
    fun actions(kind: ShareKind): List<ShareAction> = when (kind) {
        ShareKind.VodConfig -> listOf(ShareAction.AddConfig, ShareAction.AddLive, ShareAction.Play, ShareAction.SendToTv)
        ShareKind.LiveList -> listOf(ShareAction.AddLive, ShareAction.AddConfig, ShareAction.Play, ShareAction.SendToTv)
        ShareKind.Playable -> listOf(ShareAction.Play, ShareAction.SendToTv, ShareAction.AddLive, ShareAction.AddConfig)
        ShareKind.Subtitle -> listOf(ShareAction.LoadSubtitle)
        ShareKind.Unknown -> listOf(ShareAction.Play, ShareAction.AddConfig, ShareAction.AddLive, ShareAction.SendToTv)
    }
}
