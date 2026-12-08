package com.mytv.box.data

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
import com.mytv.box.tvbox.danmaku.DanmakuSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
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
    /** 字幕字号，百分比 50–200（`subtitle_text_size`；M3 存 sp，这里存相对默认字号的百分比）。 */
    val subtitleSize: Int = 100,
    /** 字幕时间偏移，毫秒，正数 = 字幕推后（`subtitle_time_delay`）。 */
    val subtitleDelayMs: Long = 0,
    val danmaku: DanmakuPrefs = DanmakuPrefs(),
    val live: LivePrefs = LivePrefs(),
    /** 「用其它播放器打开」默认用哪个（`play_external`，`pl` 编码；0 = 每次询问）。 */
    val externalPlayer: Int = 0,
)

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
        val decode = intPreferencesKey("play_decode")
        val passthrough = booleanPreferencesKey("player_audio_passthrough")
        val autoNext = booleanPreferencesKey("play_auto_next")
        val autoSkip = booleanPreferencesKey("play_auto_skip")
        val autoRotate = booleanPreferencesKey("play_auto_rotate")
        val pip = booleanPreferencesKey("play_pip")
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
    suspend fun setDecoder(mode: DecoderMode) = edit { it.copy(decoder = mode) }
    suspend fun setAudioPassthrough(enabled: Boolean) = edit { it.copy(audioPassthrough = enabled) }
    suspend fun setAutoNext(enabled: Boolean) = edit { it.copy(autoNext = enabled) }
    suspend fun setAutoSkip(enabled: Boolean) = edit { it.copy(autoSkip = enabled) }
    suspend fun setAutoRotate(enabled: Boolean) = edit { it.copy(autoRotate = enabled) }
    suspend fun setPip(enabled: Boolean) = edit { it.copy(pip = enabled) }
    suspend fun setSubtitleSize(percent: Int) = edit { it.copy(subtitleSize = percent.coerceIn(50, 200)) }
    suspend fun setSubtitleDelay(ms: Long) = edit { it.copy(subtitleDelayMs = ms.coerceIn(-30_000, 30_000)) }
    suspend fun setExternalPlayer(code: Int) = edit { it.copy(externalPlayer = code) }
    suspend fun setDanmaku(transform: (DanmakuPrefs) -> DanmakuPrefs) = edit { it.copy(danmaku = transform(it.danmaku)) }
    suspend fun setLive(transform: (LivePrefs) -> LivePrefs) = edit { it.copy(live = transform(it.live)) }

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
        this[Keys.decode] = s.decoder.ordinal
        this[Keys.passthrough] = s.audioPassthrough
        this[Keys.autoNext] = s.autoNext
        this[Keys.autoSkip] = s.autoSkip
        this[Keys.autoRotate] = s.autoRotate
        this[Keys.pip] = s.pip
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
    }

    private fun Preferences.toSettings() = PlayerSettings(
        speed = this[Keys.speed] ?: 1f,
        longPressSpeed = this[Keys.longPressSpeed] ?: 2f,
        timeStepSec = this[Keys.timeStep] ?: 10,
        aspect = AspectMode.entries.getOrElse(this[Keys.scale] ?: 0) { AspectMode.Default },
        render = RenderMode.entries.firstOrNull { it.code == this[Keys.render] } ?: RenderMode.Surface,
        decoder = DecoderMode.entries.getOrElse(this[Keys.decode] ?: 0) { DecoderMode.Hardware },
        audioPassthrough = this[Keys.passthrough] ?: false,
        autoNext = this[Keys.autoNext] ?: true,
        autoSkip = this[Keys.autoSkip] ?: true,
        autoRotate = this[Keys.autoRotate] ?: true,
        pip = this[Keys.pip] ?: true,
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
