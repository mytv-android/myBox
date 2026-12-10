package com.github.mytv.box.media.emby

import java.util.Locale

/** 播放方式（上报进度时的 `PlayMethod`）。 */
enum class PlayMethod { DirectPlay, DirectStream, Transcode }

/** 一次播放协商的参数。换音轨 / 字幕 / 码率时带上 [playSessionId] 重新协商。 */
data class PlaybackRequest(
    val itemId: String,
    val mediaSourceId: String? = null,
    val audioStreamIndex: Int? = null,
    /** 字幕轨序号；-1 = 关闭字幕。 */
    val subtitleStreamIndex: Int? = null,
    val startPositionMillis: Long = 0,
    /** 用户选的最高码率；null = 按设备能力。 */
    val maxStreamingBitrate: Long? = null,
    val capabilities: PlaybackCapabilities = PlaybackCapabilities(),
    val enableDirectPlay: Boolean = true,
    val enableDirectStream: Boolean = true,
    val enableTranscoding: Boolean = true,
    val playSessionId: String? = null,
    val liveStreamId: String? = null,
)

/** 一个版本（同一集的一个文件）及它在这台设备上会用的播放方式。 */
data class EmbyVersion(
    val source: EmbyMediaSource,
    /** null = 三种方式都不支持。 */
    val playMethod: PlayMethod?,
    /** 「4K HDR10 HEVC Main 10，22 Mbps，MKV，7.6 GB」。 */
    val label: String,
    val width: Int?,
    val height: Int?,
    /** `SDR` / `HDR10` / `DOVI`……（Jellyfin），Emby 为 `SDR` / `HDR`。 */
    val videoRange: String?,
)

data class EmbyPlaybackInfo(
    val itemId: String,
    val playSessionId: String,
    val versions: List<EmbyVersion>,
    val request: PlaybackRequest,
) {
    /** 默认版本：能播的里面播放方式最好、画质最高的（S15「默认选能直接播的最高画质」）。 */
    val preferred: EmbyVersion?
        get() = versions.filter { it.playMethod != null }
            .sortedWith(compareBy<EmbyVersion> { it.playMethod!!.ordinal }.thenByDescending { it.height ?: 0 }.thenByDescending { it.source.bitrate ?: 0 })
            .firstOrNull()
}

/** 音轨。 */
data class EmbyAudioTrack(
    val index: Int,
    val title: String,
    val language: String?,
    val codec: String?,
    val channels: Int?,
    val isDefault: Boolean,
)

/** 字幕轨。 */
data class EmbySubtitle(
    val index: Int,
    val title: String,
    val language: String?,
    val codec: String?,
    val isDefault: Boolean,
    val isForced: Boolean,
    val isExternal: Boolean,
    /** `External`：[url] 是单独的字幕文件；`Embed`：在容器里，由播放器读；`Hls`：在 HLS 清单里；`Encode`：已烧录。 */
    val delivery: String,
    /** 外挂字幕地址（带令牌参数，播放器可直接加载）；容器内 / 清单内为 null。 */
    val url: String?,
    val mimeType: String?,
)

/** 解析完成、可以交给播放器的流。 */
data class EmbyStream(
    val itemId: String,
    val url: String,
    /** 播放器请求时带的头（授权头 + 服务端要求的 `RequiredHttpHeaders`）。URL 里也带了令牌，外部播放器可直接用。 */
    val headers: Map<String, String>,
    val playMethod: PlayMethod,
    val playSessionId: String,
    val mediaSourceId: String,
    val liveStreamId: String?,
    val isHls: Boolean,
    val mimeType: String?,
    val source: EmbyMediaSource,
    val audioTracks: List<EmbyAudioTrack>,
    val subtitles: List<EmbySubtitle>,
    val defaultAudioIndex: Int?,
    val defaultSubtitleIndex: Int?,
    val startPositionMillis: Long,
    val runtimeMillis: Long?,
)

/** 播放地址的拼法（§10.8）。纯函数部分单独放这里，便于测试。 */
object EmbyPlayback {

    fun version(source: EmbyMediaSource): EmbyVersion {
        val video = source.mediaStreams.firstOrNull { it.type == "Video" }
        val method = when {
            source.supportsDirectPlay -> PlayMethod.DirectPlay
            source.supportsDirectStream -> PlayMethod.DirectStream
            source.supportsTranscoding && !source.transcodingUrl.isNullOrBlank() -> PlayMethod.Transcode
            else -> null
        }
        return EmbyVersion(source, method, label(source), video?.width, video?.height, video?.videoRangeType ?: video?.videoRange)
    }

    /** 版本说明：分辨率、动态范围、编码与档次、码率、容器、大小。 */
    fun label(source: EmbyMediaSource): String {
        val video = source.mediaStreams.firstOrNull { it.type == "Video" }
        val parts = mutableListOf<String>()
        val first = buildList {
            resolutionLabel(video?.width, video?.height)?.let(::add)
            rangeLabel(video)?.let(::add)
            video?.codec?.let { add(codecLabel(it)) }
            video?.profile?.takeIf { it.isNotBlank() && video.codec.equals("hevc", true) }?.let(::add)
        }.joinToString(" ")
        if (first.isNotBlank()) parts += first
        (source.bitrate ?: video?.bitRate)?.takeIf { it > 0 }?.let { parts += formatBitrate(it) }
        source.container?.substringBefore(',')?.takeIf(String::isNotBlank)?.let { parts += it.uppercase(Locale.ROOT) }
        source.size?.takeIf { it > 0 }?.let { parts += formatSize(it) }
        return parts.joinToString("，").ifEmpty { source.name ?: "默认版本" }
    }

    fun resolutionLabel(width: Int?, height: Int?): String? {
        val w = width ?: 0
        val h = height ?: 0
        return when {
            w >= 7000 || h >= 4000 -> "8K"
            w >= 3200 || h >= 1800 -> "4K"
            w >= 2400 || h >= 1300 -> "1440P"
            w >= 1800 || h >= 1000 -> "1080P"
            w >= 1200 || h >= 700 -> "720P"
            h > 0 -> "${h}P"
            else -> null
        }
    }

    private fun rangeLabel(video: EmbyMediaStream?): String? {
        val type = video?.videoRangeType ?: video?.extendedVideoType ?: video?.videoRange ?: return null
        return when {
            type.equals("SDR", true) || type.equals("Unknown", true) || type.isBlank() -> null
            type.startsWith("DOVI", true) || type.contains("DolbyVision", true) -> "杜比视界"
            type.equals("HDR10Plus", true) -> "HDR10+"
            else -> type.uppercase(Locale.ROOT)
        }
    }

    private fun codecLabel(codec: String): String = when (codec.lowercase(Locale.ROOT)) {
        "h264", "avc" -> "H.264"
        "hevc", "h265" -> "HEVC"
        "av1" -> "AV1"
        "vp9" -> "VP9"
        "mpeg2video" -> "MPEG-2"
        "vc1" -> "VC-1"
        else -> codec.uppercase(Locale.ROOT)
    }

    fun formatBitrate(bps: Long): String = if (bps >= 1_000_000) "${(bps + 500_000) / 1_000_000} Mbps" else "${bps / 1000} kbps"

    fun formatSize(bytes: Long): String = when {
        bytes >= 1L shl 30 -> String.format(Locale.ROOT, "%.1f GB", bytes / (1024.0 * 1024 * 1024))
        bytes >= 1L shl 20 -> String.format(Locale.ROOT, "%.0f MB", bytes / (1024.0 * 1024))
        else -> String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0)
    }

    /** 直接播放用的容器扩展名：`mov,mp4,m4a` 这类列表取 mp4，否则取第一个。 */
    fun containerExtension(container: String?): String? {
        val parts = container?.split(',')?.map { it.trim().lowercase(Locale.ROOT) }?.filter(String::isNotEmpty).orEmpty()
        if (parts.isEmpty()) return null
        return if ("mp4" in parts) "mp4" else parts.first()
    }

    internal fun resolve(client: EmbyClient, info: EmbyPlaybackInfo, source: EmbyMediaSource): EmbyStream {
        val http = client.http
        val server = client.server
        val token = client.session.accessToken
        val tokenName = server.tokenQueryName
        val method = version(source).playMethod ?: throw com.github.mytv.box.media.MediaException(
            "这个版本无法在本设备播放",
            com.github.mytv.box.media.MediaErrorKind.Unsupported,
        )
        val isAudio = source.mediaStreams.none { it.type == "Video" } && source.mediaStreams.any { it.type == "Audio" }
        val remoteHttp = source.isRemote && source.protocol.equals("Http", true) && source.path?.startsWith("http") == true
        val url: String
        val headers: Map<String, String>
        when {
            method == PlayMethod.DirectPlay && remoteHttp -> {
                // .strm 等远程地址：直接播源地址，只带服务端要求的头
                url = source.path!!
                headers = source.requiredHttpHeaders
            }

            method == PlayMethod.DirectPlay || (method == PlayMethod.DirectStream && source.directStreamUrl.isNullOrBlank() && source.transcodingUrl.isNullOrBlank()) -> {
                val ext = containerExtension(source.container)
                val path = (if (isAudio) "Audio/" else "Videos/") + info.itemId + "/stream" + (ext?.let { ".$it" } ?: "")
                url = http.url(
                    path,
                    mapOf(
                        "static" to "true",
                        "mediaSourceId" to source.id,
                        "playSessionId" to info.playSessionId,
                        "deviceId" to client.session.deviceId,
                        "tag" to source.eTag,
                        "liveStreamId" to source.liveStreamId,
                        tokenName to token,
                    ),
                ).toString()
                headers = client.authHeaders() + source.requiredHttpHeaders
            }

            method == PlayMethod.DirectStream && !source.directStreamUrl.isNullOrBlank() -> {
                url = withToken(http.absolute(source.directStreamUrl!!), tokenName, token)
                headers = client.authHeaders() + source.requiredHttpHeaders
            }

            else -> {
                url = withToken(http.absolute(source.transcodingUrl!!), tokenName, token)
                headers = client.authHeaders() + source.requiredHttpHeaders
            }
        }
        val isHls = url.substringBefore('?').endsWith(".m3u8", true) || source.transcodingSubProtocol.equals("hls", true) && method != PlayMethod.DirectPlay
        val mime = when {
            isHls -> "application/x-mpegURL"
            else -> containerExtension(if (method == PlayMethod.Transcode) source.transcodingContainer ?: source.container else source.container)
                ?.let { com.github.mytv.box.media.MediaFiles.mimeType("x.$it") }
        }
        val audio = source.mediaStreams.filter { it.type == "Audio" }.map {
            EmbyAudioTrack(it.index, it.displayTitle ?: it.title ?: it.language ?: "音轨 ${it.index}", it.language, it.codec, it.channels, it.isDefault)
        }
        val subtitles = source.mediaStreams.filter { it.type == "Subtitle" }.map { subtitle(client, info, source, it) }
        return EmbyStream(
            itemId = info.itemId,
            url = url,
            headers = headers,
            playMethod = method,
            playSessionId = info.playSessionId,
            mediaSourceId = source.id,
            liveStreamId = source.liveStreamId,
            isHls = isHls,
            mimeType = mime,
            source = source,
            audioTracks = audio,
            subtitles = subtitles,
            defaultAudioIndex = info.request.audioStreamIndex ?: source.defaultAudioStreamIndex ?: audio.firstOrNull { it.isDefault }?.index,
            defaultSubtitleIndex = info.request.subtitleStreamIndex ?: source.defaultSubtitleStreamIndex?.takeIf { it >= 0 },
            startPositionMillis = info.request.startPositionMillis,
            runtimeMillis = source.runTimeTicks?.let(EmbyTicks::toMillis),
        )
    }

    private fun subtitle(client: EmbyClient, info: EmbyPlaybackInfo, source: EmbyMediaSource, s: EmbyMediaStream): EmbySubtitle {
        val http = client.http
        val tokenName = client.server.tokenQueryName
        val token = client.session.accessToken
        val format = subtitleFormat(s.codec)
        val delivery = s.deliveryMethod ?: when {
            s.isExternal -> "External"
            else -> "Embed"
        }
        val url = when {
            delivery.equals("External", true) && !s.deliveryUrl.isNullOrBlank() ->
                if (s.isExternalUrl == true) s.deliveryUrl else withToken(http.absolute(s.deliveryUrl), tokenName, token)
            delivery.equals("External", true) || (s.deliveryMethod == null && s.isTextSubtitleStream && s.supportsExternalStream) ->
                http.url("Videos/${info.itemId}/${source.id}/Subtitles/${s.index}/Stream.$format", mapOf(tokenName to token)).toString()
            else -> null
        }
        val effectiveDelivery = if (url != null && s.deliveryMethod == null) "External" else delivery
        return EmbySubtitle(
            index = s.index,
            title = s.displayTitle ?: s.title ?: s.language ?: "字幕 ${s.index}",
            language = s.language,
            codec = s.codec,
            isDefault = s.isDefault,
            isForced = s.isForced,
            isExternal = s.isExternal,
            delivery = effectiveDelivery,
            url = url,
            mimeType = when (format) {
                "srt" -> "application/x-subrip"
                "ass", "ssa" -> "text/x-ssa"
                "vtt" -> "text/vtt"
                else -> null
            },
        )
    }

    /** 服务端编码名 → 字幕文件格式：`subrip` → srt，`webvtt` → vtt，`ass` / `ssa` 原样，其它文本字幕转 srt。 */
    fun subtitleFormat(codec: String?): String = when (codec?.lowercase(Locale.ROOT)) {
        "ass" -> "ass"
        "ssa" -> "ssa"
        "webvtt", "vtt" -> "vtt"
        else -> "srt"
    }

    /** 地址里没有令牌参数时补上（服务端给的转码地址有的带、有的不带）。 */
    fun withToken(url: String, name: String, token: String): String {
        val query = url.substringAfter('?', "")
        // 只认同名参数：新版 Jellyfin 不接受 api_key，转码地址里带的是旧名字时照样补 ApiKey
        val has = query.split('&').any { it.substringBefore('=').equals(name, true) }
        if (has) return url
        val sep = if (url.contains('?')) "&" else "?"
        return "$url$sep$name=${EmbyAuthorization.encode(token)}"
    }
}
