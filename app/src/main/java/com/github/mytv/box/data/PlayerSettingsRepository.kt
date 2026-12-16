package com.github.mytv.box.data

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.github.mytv.box.tvbox.danmaku.DanmakuSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.MessageDigest

// ---------------------------------------------------------------------------------------------
// 播放器设置（设计稿 S10 更多面板 / S12 直播设置，规范 §5.8.0 / §5.12.2.5）。
// 键名尽量沿用 TVBox 的 HawkConfig（play_time_step、danmu_alpha …），方便以后导入旧配置；
// 语义与原版不同的键在字段注释里写明。设置页（另一个功能）直接用 [PlayerSettingsRepository] 的读写函数。
// ---------------------------------------------------------------------------------------------

/** 画面比例（`play_scale`，按序号存）。 */
enum class AspectMode(val label: String) {
    Default("默认"), Ratio16x9("16:9"), Ratio4x3("4:3"), Fill("铺满"), Original("原始大小"), Zoom("裁剪填充"),
}

/** 渲染方式（`play_render`：0 Texture / 1 Surface，与 M3 的 `pr` 一致）。默认 Surface：可走硬件直通（规范 §5.8.1 第 5 条）。 */
enum class RenderMode(val code: Int, val label: String) { Texture(0, "Texture"), Surface(1, "Surface") }

/** 解码偏好（`play_decode`）：Media3 没有 IJK 的两组参数，这里换成「优先硬件 / 优先软件 MediaCodec」。 */
enum class DecoderMode(val label: String) { Hardware("硬解"), Software("软解") }

/**
 * 点播播放内核（`play_kernel`）：Media3 ExoPlayer、FSPlayer（原生库走运行组件在线下发）或「系统」。
 *
 * - [System]：Media3 的平台解码路径（不加载 FFmpeg 扩展渲染器，只用系统 MediaCodec / MediaPlayer 能力）；
 * - [Ijk]：设计稿 S10 的第三个选项，但项目没有 ijkplayer 依赖，界面显示为不可用（不伪造可用状态）。
 */
enum class PlaybackKernel(val label: String, val available: Boolean = true) {
    Exo("Media3"),
    FsPlayer("FSPlayer"),
    System("系统"),
    Ijk("IJK", available = false),
    ;

    /** 「系统」= Media3 平台解码：不启用 FFmpeg 扩展渲染器。 */
    val platformOnly: Boolean get() = this == System
}

/** 出错时自动换源的档位（设计稿 S09：关 / 只提示 / 自动）。 */
enum class AutoChangeMode(val label: String) {
    Off("关"),
    Prompt("只提示"),
    Auto("自动换源"),
}

/** 直播播放内核（`live_play_type`）：跟随点播 / 固定 Media3 / 固定 FSPlayer。 */
enum class LiveKernel(val label: String) {
    FollowVod("跟随点播"),
    Media3("Media3"),
    FsPlayer("FSPlayer"),
}

/** 弹幕显示区域（`danmu_area`，myBox 新增）：按 [DanmakuPrefs.maxLine] 行数 / 上半屏 / 满屏。 */
enum class DanmakuArea(val label: String) { Lines("3 行"), Half("半屏"), Full("满屏") }

/** 外部播放器（规范 §5.8.3 的 `pl` 编码）。VLC 不传请求头。 */
enum class ExternalPlayer(val code: Int, val label: String, val packages: List<String>) {
    MX(10, "MX Player", listOf("com.mxtech.videoplayer.pro", "com.mxtech.videoplayer.ad")),
    Reex(11, "Reex", listOf("xyz.re.player.ex")),
    Kodi(12, "Kodi", listOf("org.xbmc.kodi")),
    VLC(14, "VLC", listOf("org.videolan.vlc")),
    ;

    companion object {
        fun of(code: Int): ExternalPlayer? = entries.firstOrNull { it.code == code }
    }
}

/** 弹幕设置（键名与 [DanmakuSettings] 一致）。 */
data class DanmakuPrefs(
    val open: Boolean = DanmakuSettings.DEFAULT_OPEN,
    val maxLine: Int = DanmakuSettings.DEFAULT_MAX_LINE,
    /** 滚动速度倍率，越大越慢（DanmakuFlameMaster 语义）。 */
    val speed: Float = DanmakuSettings.DEFAULT_SPEED,
    val alpha: Float = DanmakuSettings.DEFAULT_ALPHA,
    val sizeScale: Float = DanmakuSettings.DEFAULT_SIZE_SCALE,
    val randomColor: Boolean = DanmakuSettings.DEFAULT_RANDOM_COLOR,
    val area: DanmakuArea = DanmakuArea.Lines,
    /** 用户设置的弹幕源；空 = 用配置的 `danmaku`，再空用内置默认源。 */
    val api: String = "",
)

/** 视频标签样式：徽章 = 配置里的图片，文字 = 彩色小标签。 */
enum class VideoTagStyle(val label: String) { Badge("徽章"), Text("文字") }

/** 视频标签大小；[heightDp] 是徽章高度，[textSp] 是文字档的字号。 */
enum class VideoTagSize(val label: String, val heightDp: Int, val textSp: Int) {
    Small("小", 14, 10),
    Medium("中", 18, 11),
    Large("大", 24, 13),
}

/** 视频标签（设计稿「视频标签样式」）：开关、样式、大小、关掉的分组和配置地址。 */
data class VideoTagPrefs(
    val enabled: Boolean = true,
    val style: VideoTagStyle = VideoTagStyle.Badge,
    val size: VideoTagSize = VideoTagSize.Large,
    /** 用户关掉的分组 id；默认全开。 */
    val disabledGroups: Set<String> = emptySet(),
    /** 标签目录地址；空 = 用内置地址。 */
    val configUrl: String = "",
) {
    fun isGroupEnabled(id: String): Boolean = id !in disabledGroups
}

/** 直播设置（规范 §5.8.0 的 live_* 键，设计稿 S12）。 */
data class LivePrefs(
    /** 上下键换台方向反转（`live_channel_reverse`）。 */
    val reverse: Boolean = false,
    /** 到组尾继续进入下一组（`live_cross_group`）。 */
    val crossGroup: Boolean = true,
    /** 单条线路多少秒没出画面就换下一条（`live_connect_timeout`）。 */
    val connectTimeoutSec: Int = 10,
    val showNetSpeed: Boolean = true,
    val showTime: Boolean = true,
    /** 直播画面比例（`live_scale`）。 */
    val aspect: AspectMode = AspectMode.Default,
    /** 用户指定的节目单地址（`epg_url`）；空 = 跟随直播源（`lives[].epg` → 配置 `epg`）。 */
    val epgUrl: String = "",
    /** 直播内核（`live_play_type`），和点播分开设置（设计稿 S12）。 */
    val kernel: LiveKernel = LiveKernel.FollowVod,
)

data class PlayerSettings(
    /** 默认倍速（`play_speed`）。 */
    val speed: Float = 1f,
    /** 长按倍速（`play_long_press_speed`）。 */
    val longPressSpeed: Float = 2f,
    /** 快进快退步长，秒（`play_time_step`）。 */
    val timeStepSec: Int = 10,
    val aspect: AspectMode = AspectMode.Default,
    val render: RenderMode = RenderMode.Surface,
    val kernel: PlaybackKernel = PlaybackKernel.Exo,
    val decoder: DecoderMode = DecoderMode.Hardware,
    /** 音频直通（`player_audio_passthrough`）：关闭时强制解码成 PCM。 */
    val audioPassthrough: Boolean = false,
    /** 自动连播下一集（`play_auto_next`）。 */
    val autoNext: Boolean = true,
    /** 自动跳过片头片尾（`play_auto_skip`）。 */
    val autoSkip: Boolean = true,
    /** 手机上横向视频自动转横屏（`play_auto_rotate`）。 */
    val autoRotate: Boolean = true,
    /** 离开应用时进入画中画（`play_pip`）。 */
    val pip: Boolean = true,
    /** 控制层隐藏时在视频底部显示细进度条（`player_progress_bar`）。 */
    val showBottomProgress: Boolean = false,
    /** 后台听（`player_background_listen`）：离开应用或熄屏时只输出音频，与画中画二选一。 */
    val backgroundListen: Boolean = false,
    /** 字幕字号，百分比 50–200（`subtitle_text_size`；M3 存 sp，这里存相对默认字号的百分比）。 */
    val subtitleSize: Int = 100,
    /** 字幕时间偏移，毫秒，正数 = 字幕推后（`subtitle_time_delay`）。 */
    val subtitleDelayMs: Long = 0,
    val danmaku: DanmakuPrefs = DanmakuPrefs(),
    val live: LivePrefs = LivePrefs(),
    /** 「用其它播放器打开」默认用哪个（`play_external`，`pl` 编码；0 = 每次询问）。 */
    val externalPlayer: Int = 0,
    /** 出错时自动换源（设计稿 S09 / S18）：关 / 只提示 / 3 秒后自动换。 */
    val autoChangeMode: AutoChangeMode = AutoChangeMode.Auto,
    /** 默认解析器（`parse_default`）：配置 `parses[]` 里的名字；空 = 自动。 */
    val parseDefault: String = "",
    /** 播放时点出控制层显示的技术标签（分辨率、编码、HDR、声道…）。 */
    val videoTags: VideoTagPrefs = VideoTagPrefs(),
) {
    /** 旧字段的只读视图：仍按「是否自动换源」判断（设置页以前用 Boolean）。 */
    val autoChangeSource: Boolean get() = autoChangeMode != AutoChangeMode.Off
}

/** 用户为某部剧设的片头 / 片尾（毫秒）：[openingEndMs] 片头到这里结束，[endingLengthMs] 片尾的长度（最后 N 毫秒）。 */
data class SkipTimes(val openingEndMs: Long = 0, val endingLengthMs: Long = 0) {
    val isEmpty: Boolean get() = openingEndMs <= 0 && endingLengthMs <= 0
}

private val Context.playerStore by preferencesDataStore(name = "player_settings")

class PlayerSettingsRepository(private val context: Context) {
    private object Keys {
        val speed = floatPreferencesKey("play_speed")
        val longPressSpeed = floatPreferencesKey("play_long_press_speed")
        val timeStep = intPreferencesKey("play_time_step")
        val scale = intPreferencesKey("play_scale")
        val render = intPreferencesKey("play_render")
        val kernel = intPreferencesKey("play_kernel")
        val decode = intPreferencesKey("play_decode")
        val passthrough = booleanPreferencesKey("player_audio_passthrough")
        val autoNext = booleanPreferencesKey("play_auto_next")
        val autoSkip = booleanPreferencesKey("play_auto_skip")
        val autoRotate = booleanPreferencesKey("play_auto_rotate")
        val pip = booleanPreferencesKey("play_pip")
        val bottomProgress = booleanPreferencesKey("player_progress_bar")
        val backgroundListen = booleanPreferencesKey("player_background_listen")
        val subtitleSize = intPreferencesKey("subtitle_text_size")
        val subtitleDelay = longPreferencesKey("subtitle_time_delay")
        val external = intPreferencesKey("play_external")

        val danmuOpen = booleanPreferencesKey(DanmakuSettings.KEY_OPEN)
        val danmuMaxLine = intPreferencesKey(DanmakuSettings.KEY_MAX_LINE)
        val danmuSpeed = floatPreferencesKey(DanmakuSettings.KEY_SPEED)
        val danmuAlpha = floatPreferencesKey(DanmakuSettings.KEY_ALPHA)
        val danmuSize = floatPreferencesKey(DanmakuSettings.KEY_SIZE_SCALE)
        val danmuRandom = booleanPreferencesKey(DanmakuSettings.KEY_RANDOM_COLOR)
        val danmuArea = intPreferencesKey("danmu_area")
        val danmuApi = stringPreferencesKey(DanmakuSettings.KEY_API)

        val liveReverse = booleanPreferencesKey("live_channel_reverse")
        val liveCrossGroup = booleanPreferencesKey("live_cross_group")
        val liveTimeout = intPreferencesKey("live_connect_timeout")
        val liveNetSpeed = booleanPreferencesKey("live_show_net_speed")
        val liveTime = booleanPreferencesKey("live_show_time")
        val liveScale = intPreferencesKey("live_scale")
        val liveKernel = intPreferencesKey("live_play_type")
        val epgUrl = stringPreferencesKey("epg_url")
        /** 旧键：只存开关；新版本用 [autoChangeMode]，读不到新模式时按它回退。 */
        val autoChangeSource = booleanPreferencesKey("auto_change_source")
        val autoChangeMode = intPreferencesKey("auto_change_mode")
        val parseDefault = stringPreferencesKey("parse_default")

        val tagOpen = booleanPreferencesKey("video_tags_open")
        val tagStyle = intPreferencesKey("video_tags_style")
        val tagSize = intPreferencesKey("video_tags_size")
        val tagDisabled = stringPreferencesKey("video_tags_disabled")
        val tagUrl = stringPreferencesKey("video_tags_url")
    }

    val settings: Flow<PlayerSettings> = context.playerStore.data.map { it.toSettings() }.distinctUntilChanged()

    /** 一次改多项：`edit { it.copy(speed = 1.5f) }`。 */
    suspend fun edit(transform: (PlayerSettings) -> PlayerSettings) {
        context.playerStore.edit { prefs -> prefs.write(transform(prefs.toSettings())) }
    }

    suspend fun setSpeed(value: Float) = edit { it.copy(speed = value.coerceIn(0.25f, 4f)) }
    suspend fun setLongPressSpeed(value: Float) = edit { it.copy(longPressSpeed = value.coerceIn(1.25f, 4f)) }
    suspend fun setTimeStep(seconds: Int) = edit { it.copy(timeStepSec = seconds.coerceIn(5, 120)) }
    suspend fun setAspect(mode: AspectMode) = edit { it.copy(aspect = mode) }
    suspend fun setRender(mode: RenderMode) = edit { it.copy(render = mode) }
    suspend fun setKernel(kernel: PlaybackKernel) = edit { it.copy(kernel = kernel) }
    suspend fun setDecoder(mode: DecoderMode) = edit { it.copy(decoder = mode) }
    suspend fun setAudioPassthrough(enabled: Boolean) = edit { it.copy(audioPassthrough = enabled) }
    suspend fun setAutoNext(enabled: Boolean) = edit { it.copy(autoNext = enabled) }
    suspend fun setAutoSkip(enabled: Boolean) = edit { it.copy(autoSkip = enabled) }
    suspend fun setAutoRotate(enabled: Boolean) = edit { it.copy(autoRotate = enabled) }
    suspend fun setPip(enabled: Boolean) = edit { it.copy(pip = enabled) }
    suspend fun setShowBottomProgress(enabled: Boolean) = edit { it.copy(showBottomProgress = enabled) }
    suspend fun setBackgroundListen(enabled: Boolean) = edit { it.copy(backgroundListen = enabled) }
    suspend fun setSubtitleSize(percent: Int) = edit { it.copy(subtitleSize = percent.coerceIn(50, 200)) }
    suspend fun setSubtitleDelay(ms: Long) = edit { it.copy(subtitleDelayMs = ms.coerceIn(-30_000, 30_000)) }
    suspend fun setExternalPlayer(code: Int) = edit { it.copy(externalPlayer = code) }
    suspend fun setDanmaku(transform: (DanmakuPrefs) -> DanmakuPrefs) = edit { it.copy(danmaku = transform(it.danmaku)) }
    suspend fun setLive(transform: (LivePrefs) -> LivePrefs) = edit { it.copy(live = transform(it.live)) }
    suspend fun setAutoChangeMode(mode: AutoChangeMode) = edit { it.copy(autoChangeMode = mode) }
    suspend fun setVideoTags(transform: (VideoTagPrefs) -> VideoTagPrefs) = edit { it.copy(videoTags = transform(it.videoTags)) }

    /** 兼容旧调用：true = 自动换源，false = 关。 */
    suspend fun setAutoChangeSource(enabled: Boolean) = setAutoChangeMode(if (enabled) AutoChangeMode.Auto else AutoChangeMode.Off)
    suspend fun setParseDefault(name: String) = edit { it.copy(parseDefault = name) }

    // ---- 恢复本组默认（设计稿 S18）----

    /** 播放组：倍速、步长、画面、解码、渲染、直通、连播、跳过、旋转、画中画、底部进度条、后台听、外部播放器、自动换源。 */
    suspend fun resetPlayback() = edit { d ->
        val def = PlayerSettings()
        d.copy(
            speed = def.speed, longPressSpeed = def.longPressSpeed, timeStepSec = def.timeStepSec, aspect = def.aspect,
            render = def.render, kernel = def.kernel, decoder = def.decoder, audioPassthrough = def.audioPassthrough, autoNext = def.autoNext,
            autoSkip = def.autoSkip, autoRotate = def.autoRotate, pip = def.pip, externalPlayer = def.externalPlayer,
            showBottomProgress = def.showBottomProgress, backgroundListen = def.backgroundListen, autoChangeMode = def.autoChangeMode,
        )
    }

    suspend fun resetParse() = edit { it.copy(parseDefault = "") }

    suspend fun resetLive() = edit { it.copy(live = LivePrefs()) }

    suspend fun resetSubtitleDanmaku() = edit { d ->
        val def = PlayerSettings()
        d.copy(subtitleSize = def.subtitleSize, subtitleDelayMs = def.subtitleDelayMs, danmaku = DanmakuPrefs())
    }

    suspend fun resetVideoTags() = edit { it.copy(videoTags = VideoTagPrefs()) }

    // ---- 同步（S23）：播放器内核、解码、渲染、外部播放器跟设备有关，不同步 ----

    suspend fun syncable(): Map<String, String> {
        val s = context.playerStore.data.map { it.toSettings() }.first()
        return buildMap {
            put("play_speed", s.speed.toString())
            put("play_long_press_speed", s.longPressSpeed.toString())
            put("play_time_step", s.timeStepSec.toString())
            put("play_scale", s.aspect.name)
            put("play_auto_next", s.autoNext.toString())
            put("play_auto_skip", s.autoSkip.toString())
            put("player_progress_bar", s.showBottomProgress.toString())
            put("player_background_listen", s.backgroundListen.toString())
            put("auto_change_source", s.autoChangeSource.toString())
            put("auto_change_mode", s.autoChangeMode.name)
            put("parse_default", s.parseDefault)
            put("subtitle_text_size", s.subtitleSize.toString())
            put("subtitle_time_delay", s.subtitleDelayMs.toString())
            put("danmu_open", s.danmaku.open.toString())
            put("danmu_max_line", s.danmaku.maxLine.toString())
            put("danmu_speed", s.danmaku.speed.toString())
            put("danmu_alpha", s.danmaku.alpha.toString())
            put("danmu_size_scale", s.danmaku.sizeScale.toString())
            put("danmu_random_color", s.danmaku.randomColor.toString())
            put("danmu_area", s.danmaku.area.name)
            put("danmu_api", s.danmaku.api)
            put("live_channel_reverse", s.live.reverse.toString())
            put("live_cross_group", s.live.crossGroup.toString())
            put("live_connect_timeout", s.live.connectTimeoutSec.toString())
            put("live_show_net_speed", s.live.showNetSpeed.toString())
            put("live_show_time", s.live.showTime.toString())
            put("live_play_type", s.live.kernel.name)
            put("epg_url", s.live.epgUrl)
            put("video_tags_open", s.videoTags.enabled.toString())
            put("video_tags_style", s.videoTags.style.name)
            put("video_tags_size", s.videoTags.size.name)
            put("video_tags_disabled", s.videoTags.disabledGroups.joinToString(","))
            put("video_tags_url", s.videoTags.configUrl)
        }
    }

    suspend fun applySyncable(v: Map<String, String>) = edit { s ->
        fun b(k: String) = v[k]?.toBooleanStrictOrNull()
        fun i(k: String) = v[k]?.toIntOrNull()
        fun f(k: String) = v[k]?.toFloatOrNull()
        s.copy(
            speed = f("play_speed") ?: s.speed,
            longPressSpeed = f("play_long_press_speed") ?: s.longPressSpeed,
            timeStepSec = i("play_time_step") ?: s.timeStepSec,
            aspect = v["play_scale"]?.let { n -> AspectMode.entries.firstOrNull { it.name == n } } ?: s.aspect,
            autoNext = b("play_auto_next") ?: s.autoNext,
            autoSkip = b("play_auto_skip") ?: s.autoSkip,
            showBottomProgress = b("player_progress_bar") ?: s.showBottomProgress,
            backgroundListen = b("player_background_listen") ?: s.backgroundListen,
            autoChangeMode = v["auto_change_mode"]?.let { n -> AutoChangeMode.entries.firstOrNull { it.name == n } }
                ?: b("auto_change_source")?.let { if (it) AutoChangeMode.Auto else AutoChangeMode.Off }
                ?: s.autoChangeMode,
            parseDefault = v["parse_default"] ?: s.parseDefault,
            subtitleSize = i("subtitle_text_size") ?: s.subtitleSize,
            subtitleDelayMs = v["subtitle_time_delay"]?.toLongOrNull() ?: s.subtitleDelayMs,
            danmaku = s.danmaku.copy(
                open = b("danmu_open") ?: s.danmaku.open,
                maxLine = i("danmu_max_line") ?: s.danmaku.maxLine,
                speed = f("danmu_speed") ?: s.danmaku.speed,
                alpha = f("danmu_alpha") ?: s.danmaku.alpha,
                sizeScale = f("danmu_size_scale") ?: s.danmaku.sizeScale,
                randomColor = b("danmu_random_color") ?: s.danmaku.randomColor,
                area = v["danmu_area"]?.let { n -> DanmakuArea.entries.firstOrNull { it.name == n } } ?: s.danmaku.area,
                api = v["danmu_api"] ?: s.danmaku.api,
            ),
            live = s.live.copy(
                reverse = b("live_channel_reverse") ?: s.live.reverse,
                crossGroup = b("live_cross_group") ?: s.live.crossGroup,
                connectTimeoutSec = i("live_connect_timeout") ?: s.live.connectTimeoutSec,
                showNetSpeed = b("live_show_net_speed") ?: s.live.showNetSpeed,
                showTime = b("live_show_time") ?: s.live.showTime,
                kernel = v["live_play_type"]?.let { n -> LiveKernel.entries.firstOrNull { it.name == n } } ?: s.live.kernel,
                epgUrl = v["epg_url"] ?: s.live.epgUrl,
            ),
            videoTags = s.videoTags.copy(
                enabled = b("video_tags_open") ?: s.videoTags.enabled,
                style = v["video_tags_style"]?.let { n -> VideoTagStyle.entries.firstOrNull { it.name == n } } ?: s.videoTags.style,
                size = v["video_tags_size"]?.let { n -> VideoTagSize.entries.firstOrNull { it.name == n } } ?: s.videoTags.size,
                disabledGroups = v["video_tags_disabled"]?.split(',')?.filter { it.isNotBlank() }?.toSet() ?: s.videoTags.disabledGroups,
                configUrl = v["video_tags_url"] ?: s.videoTags.configUrl,
            ),
        )
    }

    /** 某部剧的片头片尾（[seriesKey] 见 [seriesKey]）。 */
    fun skipTimes(seriesKey: String): Flow<SkipTimes> {
        val key = skipKey(seriesKey)
        return context.playerStore.data.map { prefs -> parseSkip(prefs[key]) }.distinctUntilChanged()
    }

    suspend fun setSkipTimes(seriesKey: String, times: SkipTimes) {
        val key = skipKey(seriesKey)
        context.playerStore.edit { prefs ->
            if (times.isEmpty) prefs.remove(key) else prefs[key] = "${times.openingEndMs.coerceAtLeast(0)},${times.endingLengthMs.coerceAtLeast(0)}"
        }
    }

    private fun MutablePreferences.write(s: PlayerSettings) {
        this[Keys.speed] = s.speed
        this[Keys.longPressSpeed] = s.longPressSpeed
        this[Keys.timeStep] = s.timeStepSec
        this[Keys.scale] = s.aspect.ordinal
        this[Keys.render] = s.render.code
        this[Keys.kernel] = s.kernel.ordinal
        this[Keys.decode] = s.decoder.ordinal
        this[Keys.passthrough] = s.audioPassthrough
        this[Keys.autoNext] = s.autoNext
        this[Keys.autoSkip] = s.autoSkip
        this[Keys.autoRotate] = s.autoRotate
        this[Keys.pip] = s.pip
        this[Keys.bottomProgress] = s.showBottomProgress
        this[Keys.backgroundListen] = s.backgroundListen
        this[Keys.subtitleSize] = s.subtitleSize
        this[Keys.subtitleDelay] = s.subtitleDelayMs
        this[Keys.external] = s.externalPlayer
        this[Keys.danmuOpen] = s.danmaku.open
        this[Keys.danmuMaxLine] = DanmakuSettings.clampMaxLine(s.danmaku.maxLine)
        this[Keys.danmuSpeed] = s.danmaku.speed.coerceIn(0.5f, 4f)
        this[Keys.danmuAlpha] = DanmakuSettings.clampAlpha(s.danmaku.alpha)
        this[Keys.danmuSize] = DanmakuSettings.clampSizeScale(s.danmaku.sizeScale)
        this[Keys.danmuRandom] = s.danmaku.randomColor
        this[Keys.danmuArea] = s.danmaku.area.ordinal
        this[Keys.danmuApi] = s.danmaku.api.trim()
        this[Keys.liveReverse] = s.live.reverse
        this[Keys.liveCrossGroup] = s.live.crossGroup
        this[Keys.liveTimeout] = s.live.connectTimeoutSec.coerceIn(3, 60)
        this[Keys.liveNetSpeed] = s.live.showNetSpeed
        this[Keys.liveTime] = s.live.showTime
        this[Keys.liveScale] = s.live.aspect.ordinal
        this[Keys.liveKernel] = s.live.kernel.ordinal
        this[Keys.epgUrl] = s.live.epgUrl.trim()
        this[Keys.autoChangeSource] = s.autoChangeSource
        this[Keys.autoChangeMode] = s.autoChangeMode.ordinal
        this[Keys.parseDefault] = s.parseDefault
        this[Keys.tagOpen] = s.videoTags.enabled
        this[Keys.tagStyle] = s.videoTags.style.ordinal
        this[Keys.tagSize] = s.videoTags.size.ordinal
        this[Keys.tagDisabled] = s.videoTags.disabledGroups.sorted().joinToString(",")
        this[Keys.tagUrl] = s.videoTags.configUrl.trim()
    }

    private fun Preferences.toSettings() = PlayerSettings(
        speed = this[Keys.speed] ?: 1f,
        longPressSpeed = this[Keys.longPressSpeed] ?: 2f,
        timeStepSec = this[Keys.timeStep] ?: 10,
        aspect = AspectMode.entries.getOrElse(this[Keys.scale] ?: 0) { AspectMode.Default },
        render = RenderMode.entries.firstOrNull { it.code == this[Keys.render] } ?: RenderMode.Surface,
        kernel = PlaybackKernel.entries.getOrElse(this[Keys.kernel] ?: 0) { PlaybackKernel.Exo },
        decoder = DecoderMode.entries.getOrElse(this[Keys.decode] ?: 0) { DecoderMode.Hardware },
        audioPassthrough = this[Keys.passthrough] ?: false,
        autoNext = this[Keys.autoNext] ?: true,
        autoSkip = this[Keys.autoSkip] ?: true,
        autoRotate = this[Keys.autoRotate] ?: true,
        pip = this[Keys.pip] ?: true,
        showBottomProgress = this[Keys.bottomProgress] ?: false,
        backgroundListen = this[Keys.backgroundListen] ?: false,
        subtitleSize = this[Keys.subtitleSize] ?: 100,
        subtitleDelayMs = this[Keys.subtitleDelay] ?: 0L,
        externalPlayer = this[Keys.external] ?: 0,
        danmaku = DanmakuPrefs(
            open = this[Keys.danmuOpen] ?: DanmakuSettings.DEFAULT_OPEN,
            maxLine = DanmakuSettings.clampMaxLine(this[Keys.danmuMaxLine] ?: DanmakuSettings.DEFAULT_MAX_LINE),
            speed = this[Keys.danmuSpeed] ?: DanmakuSettings.DEFAULT_SPEED,
            alpha = DanmakuSettings.clampAlpha(this[Keys.danmuAlpha] ?: DanmakuSettings.DEFAULT_ALPHA),
            sizeScale = DanmakuSettings.clampSizeScale(this[Keys.danmuSize] ?: DanmakuSettings.DEFAULT_SIZE_SCALE),
            randomColor = this[Keys.danmuRandom] ?: DanmakuSettings.DEFAULT_RANDOM_COLOR,
            area = DanmakuArea.entries.getOrElse(this[Keys.danmuArea] ?: 0) { DanmakuArea.Lines },
            api = this[Keys.danmuApi].orEmpty(),
        ),
        live = LivePrefs(
            reverse = this[Keys.liveReverse] ?: false,
            crossGroup = this[Keys.liveCrossGroup] ?: true,
            connectTimeoutSec = this[Keys.liveTimeout] ?: 10,
            showNetSpeed = this[Keys.liveNetSpeed] ?: true,
            showTime = this[Keys.liveTime] ?: true,
            aspect = AspectMode.entries.getOrElse(this[Keys.liveScale] ?: 0) { AspectMode.Default },
            epgUrl = this[Keys.epgUrl].orEmpty(),
            kernel = LiveKernel.entries.getOrElse(this[Keys.liveKernel] ?: 0) { LiveKernel.FollowVod },
        ),
        // 新键优先；旧版本只存了开关（false = 关，true = 自动）
        autoChangeMode = this[Keys.autoChangeMode]?.let { AutoChangeMode.entries.getOrNull(it) }
            ?: if (this[Keys.autoChangeSource] == false) AutoChangeMode.Off else AutoChangeMode.Auto,
        parseDefault = this[Keys.parseDefault].orEmpty(),
        videoTags = VideoTagPrefs(
            enabled = this[Keys.tagOpen] ?: true,
            style = this[Keys.tagStyle]?.let { VideoTagStyle.entries.getOrNull(it) } ?: VideoTagStyle.Badge,
            size = this[Keys.tagSize]?.let { VideoTagSize.entries.getOrNull(it) } ?: VideoTagSize.Large,
            disabledGroups = this[Keys.tagDisabled]?.split(',')?.filter { it.isNotBlank() }?.toSet().orEmpty(),
            configUrl = this[Keys.tagUrl].orEmpty(),
        ),
    )

    companion object {
        /** 片头片尾按「站点 + 影片」记：同一部剧所有集共用。 */
        fun seriesKey(sourceKey: String, vodId: String): String = "$sourceKey|$vodId"

        private fun skipKey(seriesKey: String) = stringPreferencesKey("skip_" + md5(seriesKey))

        private fun parseSkip(raw: String?): SkipTimes {
            val parts = raw?.split(',') ?: return SkipTimes()
            return SkipTimes(parts.getOrNull(0)?.toLongOrNull() ?: 0, parts.getOrNull(1)?.toLongOrNull() ?: 0)
        }

        private fun md5(s: String): String =
            MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
