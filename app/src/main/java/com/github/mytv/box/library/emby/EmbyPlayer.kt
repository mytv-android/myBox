package com.github.mytv.box.library.emby

import android.content.Context
import android.media.MediaCodecList
import android.os.Build
import android.view.Display
import android.hardware.display.DisplayManager
import com.github.mytv.box.library.net.LanProxySelector
import com.github.mytv.box.media.emby.EmbyClient
import com.github.mytv.box.media.emby.EmbyImageType
import com.github.mytv.box.media.emby.EmbyItem
import com.github.mytv.box.media.emby.EmbyItemTypes
import com.github.mytv.box.media.emby.EmbyMediaSource
import com.github.mytv.box.media.emby.EmbyPlaybackInfo
import com.github.mytv.box.media.emby.EmbyStream
import com.github.mytv.box.media.emby.EmbyVersion
import com.github.mytv.box.media.emby.PlayMethod
import com.github.mytv.box.media.emby.PlaybackCapabilities
import com.github.mytv.box.media.emby.PlaybackRequest
import com.github.mytv.box.ui.navigation.SubtitleRef
import com.github.mytv.box.ui.navigation.UrlPlayerRoute
import java.util.concurrent.ConcurrentHashMap

/** 播放前用户在「版本、音轨与字幕」里选的东西（都可以不选，用服务器默认）。 */
data class EmbyPlayChoice(
    val mediaSourceId: String? = null,
    val audioStreamIndex: Int? = null,
    /** -1 = 不加载字幕。 */
    val subtitleStreamIndex: Int? = null,
    val maxBitrate: Long? = null,
    /** null = 从服务器记录的位置继续；0 = 从头。 */
    val startPositionMs: Long? = null,
)

/**
 * 起播（S15「版本与播放方式」）：`PlaybackInfo` → 选版本 → 播放地址 + 外挂字幕 → [UrlPlayerRoute]。
 * 播放页不知道 Emby：进度由 [EmbyProgressReporter] 观察历史表回写，这里把会话信息登记给它。
 */
class EmbyPlayer(
    private val repo: EmbyRepository,
    capabilitiesProvider: () -> PlaybackCapabilities,
    /**
     * 本地转发（url, 文件名, 请求头 → 127.0.0.1 地址）。家里的服务器被 Wi-Fi 代理拦着时，直接播放 / 直接串流和
     * 外挂字幕改走它；HLS 转码的分片是相对地址，转发不了，照旧直连。
     */
    private val relay: ((String, String, Map<String, String>) -> String)? = null,
) {

    /** 解码能力第一次起播时才检测（枚举解码器要几十到几百毫秒，不放在启动路径上）。 */
    private val capabilities by lazy(capabilitiesProvider)

    /** 正在播放的会话：(sourceKey, itemId) → 流（上报时要 playSessionId、mediaSourceId、播放方式）。 */
    private val sessions = ConcurrentHashMap<Pair<String, String>, EmbyStream>()

    fun session(sourceKey: String, itemId: String): EmbyStream? = sessions[sourceKey to itemId]

    fun forget(sourceKey: String, itemId: String) {
        sessions.remove(sourceKey to itemId)
    }

    suspend fun playbackInfo(account: EmbyAccount, item: EmbyItem, choice: EmbyPlayChoice = EmbyPlayChoice()): EmbyPlaybackInfo {
        val client = repo.client(account.id)
        return client.playbackInfo(request(item, choice))
    }

    /** 准备好播放页路由；失败抛 [com.github.mytv.box.media.MediaException]（文案可以直接给用户看）。 */
    suspend fun prepare(account: EmbyAccount, item: EmbyItem, choice: EmbyPlayChoice = EmbyPlayChoice()): UrlPlayerRoute {
        val client = repo.client(account.id)
        val request = request(item, choice)
        val info = client.playbackInfo(request)
        val version = choice.mediaSourceId?.let { id -> info.versions.firstOrNull { it.source.id == id } } ?: info.preferred
        val stream = client.resolve(info, version)
        repo.markOk(account.id)
        sessions[account.sourceKey to item.id] = stream
        val subtitles = (if (choice.subtitleStreamIndex == -1) emptyList() else subtitlesOf(stream, choice.subtitleStreamIndex))
            .map { if (relay != null && LanProxySelector.isProxiedLan(it.url)) it.copy(url = relay(it.url, "subtitle", emptyMap())) else it }
        val relayed = relay != null && !stream.isHls && LanProxySelector.isProxiedLan(stream.url)
        return UrlPlayerRoute(
            title = titleOf(item),
            urls = listOf(if (relayed) relay(stream.url, titleOf(item), stream.headers) else stream.url),
            headers = if (relayed) emptyMap() else stream.headers,
            subtitles = subtitles,
            sourceKey = account.sourceKey,
            itemId = item.id,
            pic = posterOf(client, item),
            startPositionMs = request.startPositionMillis,
        )
    }

    private fun request(item: EmbyItem, choice: EmbyPlayChoice): PlaybackRequest {
        val resume = item.userData?.positionMillis?.takeIf { item.isResumable } ?: 0L
        return PlaybackRequest(
            itemId = item.id,
            mediaSourceId = choice.mediaSourceId,
            audioStreamIndex = choice.audioStreamIndex,
            subtitleStreamIndex = choice.subtitleStreamIndex?.takeIf { it >= 0 },
            startPositionMillis = choice.startPositionMs ?: resume,
            maxStreamingBitrate = choice.maxBitrate,
            capabilities = capabilities,
        )
    }

    companion object {
        /** 外挂字幕：所选的排第一（播放器默认选第一条），其余文本字幕跟在后面。 */
        fun subtitlesOf(stream: EmbyStream, preferredIndex: Int?): List<SubtitleRef> {
            val external = stream.subtitles.filter { it.url != null && it.delivery.equals("External", true) }
            val first = preferredIndex ?: stream.defaultSubtitleIndex
            return external.sortedByDescending { it.index == first }.map {
                SubtitleRef(url = it.url!!, name = it.title, mimeType = it.mimeType, lang = it.language)
            }
        }

        fun titleOf(item: EmbyItem): String = when {
            item.type == EmbyItemTypes.EPISODE && item.seriesName != null ->
                listOfNotNull(item.seriesName, item.episodeLabel, item.name.takeIf(String::isNotBlank)).joinToString(" ")
            else -> item.name
        }

        fun posterOf(client: EmbyClient, item: EmbyItem): String? =
            client.imageFor(item, EmbyImageType.Primary, maxWidth = 400, withToken = true)

        /** 版本行的说明（S15：编码、码率、容器、大小 + 播放方式）。 */
        fun describe(version: EmbyVersion): String {
            val s: EmbyMediaSource = version.source
            val video = s.mediaStreams.firstOrNull { it.type == "Video" }
            val audio = s.mediaStreams.firstOrNull { it.type == "Audio" && it.isDefault } ?: s.mediaStreams.firstOrNull { it.type == "Audio" }
            return listOfNotNull(
                video?.codec?.uppercase(),
                audio?.displayTitle ?: audio?.codec?.uppercase(),
                s.bitrate?.let(com.github.mytv.box.media.emby.EmbyPlayback::formatBitrate),
                s.container?.substringBefore(',')?.uppercase(),
                s.size?.let(com.github.mytv.box.media.emby.EmbyPlayback::formatSize),
            ).joinToString("，")
        }

        fun methodLabel(method: PlayMethod?): String = when (method) {
            PlayMethod.DirectPlay -> "直接播放"
            PlayMethod.DirectStream -> "直接串流"
            PlayMethod.Transcode -> "转码"
            null -> "不能播放"
        }
    }
}

/** 按这台设备实际有的解码器声明能力：服务器据此决定直接播放还是转码。 */
object DeviceCapabilities {
    fun detect(context: Context): PlaybackCapabilities {
        val decoders = runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder }.flatMap { it.supportedTypes.asList() }
                .map { it.lowercase() }.toSet()
        }.getOrDefault(emptySet())
        fun has(mime: String) = mime in decoders
        val base = PlaybackCapabilities()
        val video = buildSet {
            add("h264")
            if (has("video/hevc")) add("hevc")
            if (has("video/x-vnd.on2.vp8")) add("vp8")
            if (has("video/x-vnd.on2.vp9")) add("vp9")
            if (has("video/av01")) add("av1")
            if (has("video/mp4v-es")) add("mpeg4")
            if (has("video/mpeg2")) add("mpeg2video")
        }
        val audio = base.audioCodecs.filterNot { it == "ac3" || it == "eac3" }.toMutableSet().apply {
            if (has("audio/ac3")) add("ac3")
            if (has("audio/eac3")) add("eac3")
            if (has("audio/vnd.dts")) add("dts")
            if (has("audio/true-hd")) add("truehd")
        }
        val hdrTypes = runCatching {
            val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
            @Suppress("DEPRECATION")
            display?.hdrCapabilities?.supportedHdrTypes?.toSet().orEmpty()
        }.getOrDefault(emptySet())
        return base.copy(
            videoCodecs = video,
            audioCodecs = audio,
            supportsHdr10 = Display.HdrCapabilities.HDR_TYPE_HDR10 in hdrTypes,
            supportsHlg = Display.HdrCapabilities.HDR_TYPE_HLG in hdrTypes,
            supportsHdr10Plus = Build.VERSION.SDK_INT >= 29 && Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS in hdrTypes,
            supportsDolbyVision = Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION in hdrTypes && has("video/dolby-vision"),
            transcodeVideoCodecs = if ("hevc" in video) listOf("h264", "hevc") else listOf("h264"),
        )
    }
}
