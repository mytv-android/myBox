package com.github.mytv.box.ui.remote

import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.playback.PlaybackInfo
import com.github.mytv.box.remote.control.NowPlaying
import com.github.mytv.box.remote.control.VodPush
import com.github.mytv.box.remote.dlna.DidlItem
import com.github.mytv.box.torrent.P2pLinks
import com.github.mytv.box.ui.navigation.SearchQueryRoute
import com.github.mytv.box.ui.navigation.UrlPlayerRoute
import com.github.mytv.box.ui.navigation.VodPlayerRoute
import com.github.mytv.box.ui.player.formatTime
import java.net.URI
import java.net.URLDecoder

/** 收到的「播放」：卡片上的片名、说明、封面，以及点「立即播放」后打开的页面。 */
data class PlayRequest(
    val title: String,
    /** 「光年影视，从 18:42 继续」「电视上没有这个站点，按片名搜索」。 */
    val detail: String?,
    val pic: String?,
    val target: NavKey,
)

/** 推送 → 打开哪个页面（设计稿 S17「收到推送」；规范 §8.8 的四种回调）。纯逻辑，单元测试覆盖。 */
object RemoteTargets {

    /** 从地址猜一个能看的名字：磁力的 dn、文件名（去扩展名）、域名。 */
    fun titleOf(url: String): String {
        val u = P2pLinks.unwrap(url.trim())
        if (u.startsWith("magnet:", ignoreCase = true)) return P2pLinks.displayName(u)?.takeIf { it.isNotBlank() } ?: "磁力链接"
        if (u.startsWith("ed2k://", ignoreCase = true)) {
            return u.split('|').getOrNull(2)?.let { decode(it) }?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "ed2k 链接"
        }
        val path = u.substringBefore('?').substringBefore('#')
        val afterHost = path.substringAfter("://", path).substringAfter('/', "")
        val last = decode(afterHost.trimEnd('/').substringAfterLast('/'))
        val name = last.substringBeforeLast('.').takeIf { it.isNotBlank() && it.length <= 80 && last.contains('.') }
        // index.m3u8、playlist.m3u8、video.mp4 这种名字没意义，换成上一级目录名或域名
        val generic = name?.lowercase() in setOf("index", "playlist", "master", "video", "play", "stream", "live", "media", "1")
        if (name != null && !generic) return name
        val parent = afterHost.trimEnd('/').substringBeforeLast('/', "").substringAfterLast('/').let(::decode)
        if (generic && parent.isNotBlank() && parent.length <= 40 && !parent.all { it.isDigit() }) return parent
        return runCatching { URI(u).host }.getOrNull()?.removePrefix("www.")?.takeIf { it.isNotBlank() } ?: "推送的视频"
    }

    /** 配置、直播源的显示名：文件名（去扩展名），没有文件名时用域名。和片名不同，`live.m3u` 就叫「live」。 */
    fun configName(url: String): String {
        val u = url.trim()
        val path = u.substringBefore('?').substringBefore('#').trimEnd('/')
        val last = decode(path.substringAfter("://", path).substringAfter('/', "").substringAfterLast('/'))
        last.substringBeforeLast('.').takeIf { it.isNotBlank() && it.length <= 60 }?.let { return it }
        return runCatching { URI(u).host }.getOrNull()?.removePrefix("www.")?.takeIf { it.isNotBlank() } ?: u.take(40)
    }

    /** `push`：地址 + 请求头，打开直链播放页。 */
    fun forPush(url: String, headers: Map<String, String>): PlayRequest {
        val title = titleOf(url)
        val detail = when {
            P2pLinks.isP2p(url) -> if (url.startsWith("magnet:", true)) "磁力链接，边下边播" else "下载链接，边下边播"
            else -> runCatching { URI(url).host }.getOrNull()?.removePrefix("www.")
        }
        return PlayRequest(title, detail, null, UrlPlayerRoute(title = title, urls = listOf(url), headers = headers))
    }

    /**
     * `vod`（myBox 之间，整部片）：本机有这个站点 → 点播播放页（换集、续播都在电视上）；
     * 没带站点（对方在播直链）→ 直链播放页；本机没有这个站点 → 按片名搜索。
     */
    fun forVod(push: VodPush, siteExists: Boolean): PlayRequest {
        val episode = push.episodeName?.takeIf { it.isNotBlank() }
        val title = listOfNotNull(push.vodName.ifBlank { null } ?: push.url?.let(::titleOf), episode).joinToString(" ").ifBlank { "推送的视频" }
        val resume = push.positionMs.takeIf { it > 0 }?.let { "从 ${formatTime(it)} 继续" }
        return when {
            push.siteKey.isNotBlank() && push.vodId.isNotBlank() && siteExists -> PlayRequest(
                title, listOfNotNull(push.siteName?.takeIf { it.isNotBlank() }, resume).joinToString("，").ifBlank { null }, push.vodPic,
                VodPlayerRoute(
                    siteKey = push.siteKey, vodId = push.vodId, vodName = push.vodName, vodPic = push.vodPic,
                    flag = push.flag.orEmpty(), episodeIndex = push.episodeIndex.coerceAtLeast(0),
                    startPositionMs = push.positionMs.takeIf { it > 0 },
                ),
            )
            push.siteKey.isBlank() && !push.url.isNullOrBlank() -> PlayRequest(
                title, resume, push.vodPic,
                UrlPlayerRoute(
                    title = title, urls = listOf(push.url.orEmpty()), headers = push.headers, pic = push.vodPic,
                    startPositionMs = push.positionMs.takeIf { it > 0 },
                ),
            )
            push.vodName.isNotBlank() -> PlayRequest(
                title, "电视上没有「${push.siteName ?: push.siteKey}」这个站点，按片名搜索", push.vodPic, SearchQueryRoute(push.vodName),
            )
            else -> forPush(push.url.orEmpty(), push.headers)
        }
    }

    /** 其它应用投屏过来（DLNA SetAVTransportURI）。 */
    fun forDlna(item: DidlItem): PlayRequest {
        // 没带元数据的控制端会把地址当标题
        val title = item.title.trim().takeIf { it.isNotBlank() && !it.contains("://") } ?: titleOf(item.url)
        return PlayRequest(title, null, item.albumArt, UrlPlayerRoute(title = title, urls = listOf(item.url), headers = item.headers, pic = item.albumArt))
    }

    /** 电视上正在播的（回给手机的 `do=status`）。 */
    fun nowPlaying(info: PlaybackInfo): NowPlaying = NowPlaying(
        title = info.title,
        subtitle = listOfNotNull(info.episodeName?.takeIf { it.isNotBlank() && info.episodeCount > 1 }, info.siteName?.takeIf { it.isNotBlank() })
            .joinToString("，").ifBlank { null },
        pic = info.pic,
        positionMs = info.positionMs,
        durationMs = info.durationMs,
        playing = info.playing,
        siteKey = info.siteKey,
        vodId = info.vodId,
        episodeIndex = info.episodeIndex.takeIf { info.episodeCount > 0 },
        episodeCount = info.episodeCount.takeIf { it > 0 },
    )

    /**
     * 手机把正在看的交给电视（`do=vod`）：点播带站点、影片、线路、集数、进度和当前配置地址；
     * 直链只带地址（[lanUrl] 已换成局域网能打开的地址，磁力原样给）。
     */
    fun vodPush(info: PlaybackInfo, lanUrl: String?, configUrl: String?): VodPush {
        val vod = !info.siteKey.isNullOrBlank() && !info.vodId.isNullOrBlank()
        return VodPush(
            siteKey = if (vod) info.siteKey.orEmpty() else "",
            vodId = if (vod) info.vodId.orEmpty() else "",
            vodName = info.title,
            vodPic = info.pic,
            flag = info.flag,
            episodeIndex = info.episodeIndex,
            episodeName = info.episodeName?.takeIf { it.isNotBlank() && info.episodeCount > 1 },
            positionMs = if (info.live) 0 else info.positionMs,
            configUrl = if (vod) configUrl else null,
            url = lanUrl,
            headers = info.headers,
            siteName = info.siteName,
        )
    }

    /** 管理网页上传的文件能不能直接用上：`.json` 当点播配置，`.m3u` / `.m3u8` / `.txt` 当直播源。 */
    fun fileUse(fileName: String, url: String): ConfigChange? = when (fileName.substringAfterLast('.', "").lowercase()) {
        "json" -> ConfigChange(ConfigKind.Vod, url)
        "m3u", "m3u8", "txt" -> ConfigChange(ConfigKind.Live, url)
        else -> null
    }

    /** 推给电视的地址：磁力 / 种子 / 迅雷给原始链接（电视自己下），其它给转换后的局域网地址。 */
    fun shareableSource(info: PlaybackInfo): String? = info.sourceUrl?.takeIf { P2pLinks.isP2p(it) }

    private fun decode(s: String): String = runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)
}
