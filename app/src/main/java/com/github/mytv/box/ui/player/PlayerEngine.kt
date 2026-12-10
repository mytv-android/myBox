package com.github.mytv.box.ui.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.DefaultDrmSessionManagerProvider
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.LocalMediaDrmCallback
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.text.TextOutput
import com.github.mytv.box.data.DecoderMode
import com.github.mytv.box.data.PreparedSubtitle
import com.github.mytv.box.tvbox.Drm
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.atomic.AtomicLong

// ---------------------------------------------------------------------------------------------
// 播放内核（规范 §5.8 / §5.8.1）：只有 Media3 ExoPlayer。这里负责创建播放器（解码偏好、音频直通、字幕延迟）
// 和把 [PlayableMedia] 变成 MediaItem（请求头、格式提示、外挂字幕、DRM、内联 DASH）。
// ---------------------------------------------------------------------------------------------

/** 交给播放器的一路媒体。[title] / [artwork] 进系统媒体会话（画中画、通知）。 */
data class PlayableMedia(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<PreparedSubtitle> = emptyList(),
    val startPositionMs: Long = 0,
    val format: String? = null,
    val drm: Drm? = null,
    val title: String = "",
    val artwork: String? = null,
    /** 直播（无进度、不记历史）。 */
    val live: Boolean = false,
)

/** 字幕时间偏移（微秒），播放线程读、界面线程写。正数 = 字幕推后。 */
class SubtitleDelay {
    private val value = AtomicLong(0)
    var delayMs: Long
        get() = value.get() / 1000
        set(ms) = value.set(ms * 1000)
    val delayUs: Long get() = value.get()
}

/** 最近一秒的下载速度（直播信息条的网速，设计稿 S12）。 */
@OptIn(UnstableApi::class)
class TrafficMeter : TransferListener {
    private val bytes = AtomicLong(0)
    private var lastBytes = 0L
    private var lastAt = 0L

    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
    override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
        if (isNetwork) bytes.addAndGet(bytesTransferred.toLong())
    }
    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

    /** 自上次调用以来的平均速度（字节 / 秒）。 */
    fun sample(nowMs: Long = System.currentTimeMillis()): Long {
        val total = bytes.get()
        val elapsed = nowMs - lastAt
        val speed = if (lastAt == 0L || elapsed <= 0) 0 else (total - lastBytes) * 1000 / elapsed
        lastBytes = total
        lastAt = nowMs
        return speed
    }
}

/** 文字字幕渲染器套一层：把播放位置减去字幕延迟再交给它（规范 §5.8.3：EXO 的字幕延迟拦截 render(positionUs)）。 */
@OptIn(UnstableApi::class)
private class DelayedTextRenderer(renderer: Renderer, private val delay: SubtitleDelay) : ForwardingRenderer(renderer) {
    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        super.render(positionUs - delay.delayUs, elapsedRealtimeUs)
    }
}

@OptIn(UnstableApi::class)
private class MyBoxRenderersFactory(
    context: Context,
    private val delay: SubtitleDelay,
    private val passthrough: Boolean,
) : DefaultRenderersFactory(context) {
    override fun buildTextRenderers(context: Context, output: TextOutput, outputLooper: Looper, extensionRendererMode: Int, out: ArrayList<Renderer>) {
        val start = out.size
        super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, out)
        for (i in start until out.size) out[i] = DelayedTextRenderer(out[i], delay)
    }

    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParameters: Boolean): AudioSink? {
        if (passthrough) return super.buildAudioSink(context, enableFloatOutput, enableAudioOutputPlaybackParameters)
        // 关掉直通：只报告 PCM 能力，杜比 / DTS 一律解码后输出
        return DefaultAudioSink.Builder(context)
            .setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParameters)
            .build()
    }
}

/** 「软解」：同一格式里软件解码器排在前面（硬件解码器仍作兜底）。 */
@OptIn(UnstableApi::class)
private val SoftwareFirstSelector = MediaCodecSelector { mimeType, secure, tunneling ->
    MediaCodecUtil.getDecoderInfos(mimeType, secure, tunneling).sortedBy { if (it.softwareOnly) 0 else 1 }
}

/** 播放器的创建参数（变了就要重建播放器）。[platformOnly] = 「系统」内核：只用平台解码，不加载 FFmpeg 扩展渲染器。 */
data class EngineOptions(
    val decoder: DecoderMode = DecoderMode.Hardware,
    val audioPassthrough: Boolean = false,
    val platformOnly: Boolean = false,
)

@OptIn(UnstableApi::class)
class PlayerEngine(
    private val context: Context,
    private val client: OkHttpClient,
    options: EngineOptions,
) {
    val subtitleDelay = SubtitleDelay()
    val traffic = TrafficMeter()

    /** 给界面用的内核视图（切换 FSPlayer 时换掉的就是它）。 */
    val kernel: KernelPlayer by lazy { Media3KernelPlayer(this, player) }

    val player: ExoPlayer = ExoPlayer.Builder(context)
        .setRenderersFactory(
            MyBoxRenderersFactory(context, subtitleDelay, options.audioPassthrough)
                .setEnableDecoderFallback(true)
                .setExtensionRendererMode(
                    when {
                        // 「系统」内核：只用平台解码器，不加载 FFmpeg 扩展
                        options.platformOnly -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF
                        // 软解时让 FFmpeg 音频渲染器优先（设备硬解器能打开却解不出声时也能兜住）；
                        // 直通时不能抢在直通前面，否则杜比 / DTS 又会被解成 PCM 输出
                        options.decoder == DecoderMode.Software && !options.audioPassthrough ->
                            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                        else -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                    },
                )
                .setMediaCodecSelector(if (options.decoder == DecoderMode.Software) SoftwareFirstSelector else MediaCodecSelector.DEFAULT),
        )
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        .setHandleAudioBecomingNoisy(true)
        // 规范 §5.8.1 第 6 条：释放要设超时，停滞的电视硬解不至于拖住界面线程
        .setReleaseTimeoutMs(500)
        .setDetachSurfaceTimeoutMs(500)
        .setSeekBackIncrementMs(10_000)
        .setSeekForwardIncrementMs(10_000)
        .build()
        .apply {
            // 字幕、音轨按中文优先自动选（设计稿 S10：内嵌轨优先国语）
            trackSelectionParameters = TrackSelectionParameters.Builder()
                .setPreferredAudioLanguages("zh", "cmn", "chi", "zho")
                .setPreferredTextLanguages("zh", "chi", "zho", "chs", "cht")
                .build()
            playWhenReady = true
        }

    /**
     * 打开 [media]；[keepPosition] 时从当前位置继续（换画质、加字幕）。
     *
     * 这是唯一把已经解析好的播放地址交给内置播放器的地方（点播、直播、回看都走这里，MediaItem 在 [mediaItem] 里拼）；
     * 播放前要再处理一次地址（例如磁力 / BT 先起本地流）就加在这里之前。外部播放器走 `ExternalPlayers.open`。
     */
    fun open(media: PlayableMedia, keepPosition: Boolean = false) {
        val position = if (keepPosition) player.currentPosition else media.startPositionMs
        val factory = mediaSourceFactory(media)
        player.setMediaSource(factory.createMediaSource(mediaItem(media)), false)
        if (position > 0) player.seekTo(position) else player.seekToDefaultPosition()
        player.prepare()
        player.playWhenReady = true
    }

    fun release() {
        player.release()
    }

    private fun mediaSourceFactory(media: PlayableMedia): DefaultMediaSourceFactory {
        val headers = LinkedHashMap(media.headers)
        val ua = headers.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.also { headers.remove(it.key) }?.value
        val http = OkHttpDataSource.Factory(client)
            .setDefaultRequestProperties(headers)
            .setTransferListener(traffic)
            .apply { if (ua != null) setUserAgent(ua) }
        val dataSource = DefaultDataSource.Factory(context, http)
        // TS 没有容器级时长，media3 靠读文件头尾的 PCR 算，默认只在结尾 112800 字节里找；
        // 4K 码率下几十毫秒的 PCR 间隔就超过这个窗口，找不到就没有总时长、也拖不了进度
        val extractors = DefaultExtractorsFactory().setTsExtractorTimestampSearchBytes(TS_DURATION_SEARCH_BYTES)
        val factory = DefaultMediaSourceFactory(dataSource, extractors)
        localClearKey(media.drm)?.let { license ->
            val provider = DrmSessionManagerProvider {
                DefaultDrmSessionManager.Builder()
                    .setUuidAndExoMediaDrmProvider(C.CLEARKEY_UUID, FrameworkMediaDrm.DEFAULT_PROVIDER)
                    .build(LocalMediaDrmCallback(license))
            }
            factory.setDrmSessionManagerProvider(provider)
        } ?: factory.setDrmSessionManagerProvider(DefaultDrmSessionManagerProvider().apply { setDrmHttpDataSourceFactory(http) })
        return factory
    }

    private fun mediaItem(media: PlayableMedia): MediaItem {
        var uri = media.url
        var mime = mimeOf(media.format, media.url)
        // 规范 §5.10.1：内联 DASH（data:application/dash+xml;base64,…）写成临时文件再播
        if (uri.startsWith(INLINE_DASH, ignoreCase = true)) {
            val file = File(context.cacheDir, "inline.mpd")
            runCatching { file.writeBytes(Base64.decode(uri.substring(INLINE_DASH.length), Base64.DEFAULT)) }
            uri = Uri.fromFile(file).toString()
            mime = MimeTypes.APPLICATION_MPD
        }
        return MediaItem.Builder()
            .setUri(uri)
            .apply { if (mime != null) setMimeType(mime) }
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(media.title)
                    .apply { media.artwork?.let { setArtworkUri(Uri.parse(it)) } }
                    .build(),
            )
            .setSubtitleConfigurations(
                media.subtitles.map { s ->
                    MediaItem.SubtitleConfiguration.Builder(Uri.parse(s.uri))
                        .setMimeType(s.mimeType)
                        .setLanguage(s.lang)
                        .setLabel(s.name)
                        .setSelectionFlags(
                            when (s.flag) {
                                1 -> C.SELECTION_FLAG_DEFAULT
                                2 -> C.SELECTION_FLAG_FORCED or C.SELECTION_FLAG_DEFAULT
                                else -> 0
                            },
                        )
                        .build()
                },
            )
            .apply { drmConfiguration(media.drm)?.let(::setDrmConfiguration) }
            .apply { if (media.live) setLiveConfiguration(MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(C.TIME_UNSET).build()) }
            .build()
    }

    private fun drmConfiguration(drm: Drm?): MediaItem.DrmConfiguration? {
        if (drm == null || drm.key.isBlank()) return null
        val uuid = when (drm.type.trim().lowercase()) {
            "widevine" -> C.WIDEVINE_UUID
            "playready" -> C.PLAYREADY_UUID
            "clearkey" -> C.CLEARKEY_UUID
            else -> return null
        }
        val builder = MediaItem.DrmConfiguration.Builder(uuid)
        if (localClearKey(drm) == null) {
            builder.setLicenseUri(drm.key.trim())
                .setForceDefaultLicenseUri(drm.forceKey)
                .setLicenseRequestHeaders(drm.headers)
        }
        return builder.build()
    }

    companion object {
        private const val INLINE_DASH = "data:application/dash+xml;base64,"

        /** 找 TS 首尾 PCR 的窗口（4 MiB）：按 100 ms 一个 PCR 算，够到约 335 Mbps 的片子。 */
        private const val TS_DURATION_SEARCH_BYTES = 4 shl 20

        /** 格式提示（`format` 或地址特征）→ Media3 MIME；认不出返回 null 交给 Media3 自己推断。 */
        fun mimeOf(format: String?, url: String): String? {
            val f = format?.trim()?.lowercase().orEmpty()
            val u = url.lowercase().substringBefore('#')
            return when {
                f.contains("mpegurl") || f.contains("m3u8") || f == "hls" -> MimeTypes.APPLICATION_M3U8
                f.contains("dash") || f.contains("mpd") -> MimeTypes.APPLICATION_MPD
                f.contains("rtsp") || u.startsWith("rtsp://") -> MimeTypes.APPLICATION_RTSP
                u.contains(".m3u8") || u.contains("m3u8?") || u.contains("type=m3u8") -> MimeTypes.APPLICATION_M3U8
                u.substringBefore('?').endsWith(".mpd") -> MimeTypes.APPLICATION_MPD
                else -> null
            }
        }

        /**
         * 本地 ClearKey 密钥（不是许可证地址时）：`kid:key` 十六进制（多对用逗号分隔），或已经是 ClearKey JSON。
         * 返回 ClearKey 许可证 JSON（`{"keys":[{"kty":"oct","k","kid"}],"type":"temporary"}`）。
         */
        fun localClearKey(drm: Drm?): ByteArray? {
            if (drm == null || !drm.type.equals("clearkey", ignoreCase = true)) return null
            val key = drm.key.trim()
            if (key.startsWith("http://", true) || key.startsWith("https://", true)) return null
            if (key.startsWith("{")) return key.toByteArray()
            val pairs = key.split(',', ';', ' ').map(String::trim).filter { it.contains(':') }
            if (pairs.isEmpty()) return null
            val keys = pairs.joinToString(",") { pair ->
                val (kid, k) = pair.split(':', limit = 2)
                """{"kty":"oct","k":"${b64(hex(k))}","kid":"${b64(hex(kid))}"}"""
            }
            return """{"keys":[$keys],"type":"temporary"}""".toByteArray()
        }

        private fun hex(text: String): ByteArray {
            val clean = text.trim().removePrefix("0x")
            return ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        }

        private fun b64(bytes: ByteArray): String =
            Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }
}

/** 在主线程上延迟执行（播放器回调里用）。 */
internal val mainHandler = Handler(Looper.getMainLooper())
