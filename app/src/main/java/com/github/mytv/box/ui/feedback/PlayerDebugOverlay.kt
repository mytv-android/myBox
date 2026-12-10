package com.github.mytv.box.ui.feedback

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaLibraryInfo
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.AppSettings
import com.github.mytv.box.ui.theme.LocalIsTv
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.util.Locale

/** 一次采样（每秒一次）。 */
private data class DebugSample(val lines: List<Pair<String, String>>)

/** 分析监听里拿到、播放器接口上读不到的东西：解码器名字、网速估计、累计丢帧。 */
@OptIn(UnstableApi::class)
private class DebugListener : AnalyticsListener {
    @Volatile var videoDecoder: String? = null
    @Volatile var audioDecoder: String? = null
    @Volatile var bandwidth: Long = 0
    @Volatile var dropped: Long = 0

    override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
        videoDecoder = decoderName
    }

    override fun onAudioDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
        audioDecoder = decoderName
    }

    override fun onBandwidthEstimate(eventTime: AnalyticsListener.EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) {
        bandwidth = bitrateEstimate
    }

    override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
        dropped += droppedFrames
    }

    override fun onVideoEnabled(eventTime: AnalyticsListener.EventTime, decoderCounters: DecoderCounters) {
        dropped = 0
    }
}

/**
 * 播放器调试信息（设计稿 S23，设置项 `debug_open`）：在画面左上角叠一块半透明的小字，
 * 每秒刷新一次：内核、视频尺寸与编码、解码器（软解 / 硬解）、音频、码率、网速估计、丢帧、缓冲。
 * 设置关着时什么都不画，也不挂监听。
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerDebugOverlay(container: AppContainer, player: ExoPlayer, modifier: Modifier = Modifier) {
    val flow = remember { container.settings.settings.map { it.debugOpen }.distinctUntilChanged() }
    val on by flow.collectAsStateWithLifecycle(AppSettings().debugOpen)
    if (!on) return
    val tv = LocalIsTv.current
    val listener = remember(player) { DebugListener() }
    DisposableEffect(player, listener) {
        player.addAnalyticsListener(listener)
        onDispose { player.removeAnalyticsListener(listener) }
    }
    var sample by remember { mutableStateOf(DebugSample(emptyList())) }
    LaunchedEffect(player, listener) {
        while (true) {
            sample = sampleOf(player, listener)
            delay(1_000)
        }
    }
    val style = TextStyle(
        fontFamily = FontFamily.Monospace, fontSize = if (tv) 13.sp else 10.5.sp, lineHeight = if (tv) 18.sp else 14.sp,
        color = Color.White,
    )
    Column(
        modifier
            .padding(8.dp)
            .widthIn(max = if (tv) 520.dp else 320.dp)
            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        sample.lines.forEach { (k, v) ->
            Text("$k  $v", style = style, maxLines = 2)
        }
    }
}

@OptIn(UnstableApi::class)
private fun sampleOf(player: ExoPlayer, l: DebugListener): DebugSample {
    val lines = ArrayList<Pair<String, String>>()
    lines += "内核" to "Media3 ExoPlayer ${MediaLibraryInfo.VERSION}"

    val v = player.videoFormat
    val size = player.videoSize
    val w = if (size.width > 0) size.width else v?.width ?: 0
    val h = if (size.height > 0) size.height else v?.height ?: 0
    if (v != null || w > 0) {
        val fps = v?.frameRate?.takeIf { it > 0 }?.let { String.format(Locale.ROOT, " · %.0f fps", it) }.orEmpty()
        val codecs = v?.codecs?.takeIf(String::isNotBlank)?.let { " ($it)" }.orEmpty()
        lines += "视频" to "${if (w > 0) "$w×$h" else "—"} · ${codecLabel(v?.sampleMimeType)}$codecs$fps"
    } else {
        lines += "视频" to "—"
    }
    l.videoDecoder?.let { lines += "解码" to "$it（${decoderKind(it)}）" }
    player.audioFormat?.let { a ->
        val ch = a.channelCount.takeIf { it > 0 }?.let { " · $it 声道" }.orEmpty()
        val rate = a.sampleRate.takeIf { it > 0 }?.let { String.format(Locale.ROOT, " · %.1f kHz", it / 1000.0) }.orEmpty()
        lines += "音频" to "${codecLabel(a.sampleMimeType)}$ch$rate" + (l.audioDecoder?.let { " · $it" } ?: "")
    }
    val streamBitrate = listOfNotNull(v?.bitrate, v?.averageBitrate, v?.peakBitrate).firstOrNull { it > 0 }?.toLong() ?: 0L
    lines += "码率" to "流 ${formatBitrate(streamBitrate)} · 网速估计 ${formatBitrate(l.bandwidth)}"

    val counters = player.videoDecoderCounters
    counters?.ensureUpdated()
    val dropped = counters?.droppedBufferCount?.toLong() ?: l.dropped
    val rendered = counters?.renderedOutputBufferCount ?: 0
    lines += "丢帧" to "$dropped" + (if (rendered > 0) " / 已显示 $rendered" else "")

    val buffered = player.totalBufferedDuration.coerceAtLeast(0)
    lines += "缓冲" to String.format(Locale.ROOT, "%.1f 秒", buffered / 1000.0) + " · " + stateLabel(player)
    if (player.isCurrentMediaItemLive) {
        val offset = player.currentLiveOffset.takeIf { it != C.TIME_UNSET }
        lines += "直播" to (offset?.let { String.format(Locale.ROOT, "距直播点 %.1f 秒", it / 1000.0) } ?: "直播流")
    }
    return DebugSample(lines)
}

private fun stateLabel(player: Player): String {
    val state = when (player.playbackState) {
        Player.STATE_IDLE -> "空闲"
        Player.STATE_BUFFERING -> "缓冲中"
        Player.STATE_READY -> if (player.isPlaying) "播放中" else "已暂停"
        Player.STATE_ENDED -> "已结束"
        else -> "—"
    }
    val speed = player.playbackParameters.speed
    return if (speed != 1f) String.format(Locale.ROOT, "%s · %.2g×", state, speed) else state
}
