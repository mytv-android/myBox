package com.github.mytv.box.media.emby

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArrayBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * 设备播放能力。app 侧用 `MediaCodecList` / `Display.HdrCapabilities` 填，默认值是 ExoPlayer（Media3）
 * 在一台中端 Android 设备上的保守能力：H.264 / HEVC / VP9 硬解，常见音频软解，不含 DTS / TrueHD 直通。
 */
data class PlaybackCapabilities(
    /** 能直接解码的视频编码（服务端命名：`h264`、`hevc`、`vp9`、`av1`、`mpeg4`、`mpeg2video`、`vc1`）。 */
    val videoCodecs: Set<String> = setOf("h264", "hevc", "vp8", "vp9", "mpeg4", "mpeg2video"),
    /** 能直接解码 / 直通的音频编码（服务端命名：`aac`、`ac3`、`eac3`、`dts`、`truehd`、`flac`……）。 */
    val audioCodecs: Set<String> = setOf("aac", "mp3", "mp2", "ac3", "eac3", "flac", "alac", "opus", "vorbis", "pcm_s16le", "pcm_s24le"),
    /** ExoPlayer 能解封装的容器。 */
    val containers: Set<String> = setOf("mp4", "m4v", "mov", "mkv", "webm", "ts", "mpegts", "m2ts", "avi", "flv", "3gp", "ogg", "ogv"),
    /** 最高码率（bps），默认 120 Mbps（S15「最高码率：自动，不超过 120 Mbps」）。 */
    val maxStreamingBitrate: Long = 120_000_000,
    val maxAudioChannels: Int = 8,
    /** H.264 最高 level（×10，如 5.2 → 52）。 */
    val maxH264Level: Int = 52,
    val maxVideoWidth: Int? = null,
    val supportsHdr10: Boolean = false,
    val supportsHdr10Plus: Boolean = false,
    val supportsHlg: Boolean = false,
    val supportsDolbyVision: Boolean = false,
    /** 转码时优先的视频编码（第一个最优先）；设备支持 HEVC 时可放 `hevc` 省带宽。 */
    val transcodeVideoCodecs: List<String> = listOf("h264"),
    val transcodeAudioCodecs: List<String> = listOf("aac", "mp3", "ac3", "eac3"),
    /** 转码输出的最多声道。 */
    val transcodeMaxAudioChannels: Int = 6,
)

/**
 * 生成 `DeviceProfile`（§10.3.4）。适配 ExoPlayer：
 * - 直接播放：容器 + 视频 / 音频编码白名单；
 * - 转码：HLS（`ts` 分片，6 秒，关键帧对齐不强制），音频最多 [PlaybackCapabilities.transcodeMaxAudioChannels] 声道；
 * - 字幕：文本字幕（srt / ass / vtt）外挂，图形字幕（PGS / VobSub / DVB）留在容器里由 ExoPlayer 解码，转码时 vtt 进 HLS 清单；
 * - Jellyfin 额外用 `VideoRangeType` 条件声明 HDR / 杜比视界能力，避免把 DV 当 SDR 直接播出偏色画面
 *   （Emby 不认这个属性，不发）。
 */
object DeviceProfiles {

    fun exoPlayer(caps: PlaybackCapabilities = PlaybackCapabilities(), kind: ServerKind = ServerKind.Jellyfin, name: String = "myBox"): JsonObject = buildJsonObject {
        put("Name", name)
        put("MaxStreamingBitrate", caps.maxStreamingBitrate)
        put("MaxStaticBitrate", caps.maxStreamingBitrate)
        put("MusicStreamingTranscodingBitrate", 384_000)
        put("MaxStaticMusicBitrate", 384_000)
        putJsonArray("DirectPlayProfiles") {
            addJsonObject {
                put("Container", caps.containers.joinToString(","))
                put("Type", "Video")
                put("VideoCodec", caps.videoCodecs.joinToString(","))
                put("AudioCodec", caps.audioCodecs.joinToString(","))
            }
            addJsonObject {
                put("Container", "mp3,aac,m4a,m4b,flac,alac,ogg,oga,opus,wav,webma,webm")
                put("Type", "Audio")
            }
        }
        putJsonArray("TranscodingProfiles") {
            addJsonObject {
                put("Container", "ts")
                put("Type", "Video")
                put("VideoCodec", caps.transcodeVideoCodecs.filter { it in caps.videoCodecs || it == "h264" }.ifEmpty { listOf("h264") }.joinToString(","))
                put("AudioCodec", caps.transcodeAudioCodecs.filter { it in caps.audioCodecs }.ifEmpty { listOf("aac") }.joinToString(","))
                put("Protocol", "hls")
                put("Context", "Streaming")
                put("MaxAudioChannels", caps.transcodeMaxAudioChannels.toString())
                put("MinSegments", 1)
                put("SegmentLength", 6)
                put("BreakOnNonKeyFrames", true)
                put("CopyTimestamps", false)
                put("EnableSubtitlesInManifest", true)
                put("EnableMpegtsM2TsMode", false)
            }
            addJsonObject {
                put("Container", "mp3")
                put("Type", "Audio")
                put("AudioCodec", "mp3")
                put("Protocol", "http")
                put("Context", "Streaming")
                put("MaxAudioChannels", "2")
            }
        }
        put("ContainerProfiles", JsonArray(emptyList()))
        putJsonArray("CodecProfiles") {
            addJsonObject {
                put("Type", "Video")
                put("Codec", "h264")
                putJsonArray("Conditions") {
                    condition("NotEquals", "IsAnamorphic", "true")
                    condition("LessThanEqual", "VideoLevel", caps.maxH264Level.toString())
                    condition("LessThanEqual", "VideoBitDepth", "8")
                    if (kind == ServerKind.Jellyfin) condition("EqualsAny", "VideoRangeType", "SDR")
                }
            }
            if ("hevc" in caps.videoCodecs) {
                addJsonObject {
                    put("Type", "Video")
                    put("Codec", "hevc")
                    putJsonArray("Conditions") {
                        condition("NotEquals", "IsAnamorphic", "true")
                        condition("LessThanEqual", "VideoBitDepth", "10")
                        if (kind == ServerKind.Jellyfin) condition("EqualsAny", "VideoRangeType", videoRangeTypes(caps).joinToString("|"))
                    }
                }
            }
            if ("av1" in caps.videoCodecs && kind == ServerKind.Jellyfin) {
                addJsonObject {
                    put("Type", "Video")
                    put("Codec", "av1")
                    putJsonArray("Conditions") {
                        condition("EqualsAny", "VideoRangeType", videoRangeTypes(caps).filterNot { it.startsWith("DOVI") }.joinToString("|"))
                    }
                }
            }
            addJsonObject {
                put("Type", "VideoAudio")
                putJsonArray("Conditions") {
                    condition("LessThanEqual", "AudioChannels", caps.maxAudioChannels.toString())
                }
            }
            caps.maxVideoWidth?.let { width ->
                addJsonObject {
                    put("Type", "Video")
                    putJsonArray("Conditions") { condition("LessThanEqual", "Width", width.toString()) }
                }
            }
        }
        putJsonArray("SubtitleProfiles") {
            for (format in listOf("srt", "subrip", "ass", "ssa", "vtt", "webvtt")) subtitle(format, "External")
            for (format in listOf("srt", "subrip", "ass", "ssa", "vtt", "webvtt", "pgssub", "pgs", "dvdsub", "vobsub", "dvbsub", "mov_text", "ttml")) subtitle(format, "Embed")
            subtitle("vtt", "Hls")
        }
        put("ResponseProfiles", JsonArray(emptyList()))
    }

    /** HEVC 能直接播的动态范围（Jellyfin `VideoRangeType`）。 */
    fun videoRangeTypes(caps: PlaybackCapabilities): List<String> = buildList {
        add("SDR")
        if (caps.supportsHdr10) add("HDR10")
        if (caps.supportsHdr10Plus || caps.supportsHdr10) add("HDR10Plus")
        if (caps.supportsHlg) add("HLG")
        if (caps.supportsDolbyVision) {
            add("DOVI")
            add("DOVIWithHDR10")
            add("DOVIWithHLG")
            add("DOVIWithSDR")
            add("DOVIWithHDR10Plus")
        } else {
            // 没有杜比视界解码器时，带兼容层的 DV 片源按兼容层播（ExoPlayer 会回落到 HEVC 解码器）
            if (caps.supportsHdr10) add("DOVIWithHDR10")
            if (caps.supportsHdr10) add("DOVIWithHDR10Plus")
            if (caps.supportsHlg) add("DOVIWithHLG")
            add("DOVIWithSDR")
        }
    }

    private fun JsonArrayBuilder.condition(condition: String, property: String, value: String) = addJsonObject {
        put("Condition", condition)
        put("Property", property)
        put("Value", value)
        put("IsRequired", false)
    }

    private fun JsonArrayBuilder.subtitle(format: String, method: String) = addJsonObject {
        put("Format", format)
        put("Method", method)
    }
}
