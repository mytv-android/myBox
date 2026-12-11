package com.github.mytv.box.ui.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import com.github.mytv.box.ui.theme.LocalIsTv
import java.util.Locale

internal data class MediaInfoField(val label: String, val value: String)

/** 当前实际选用的轨道；还没有选中轨时不拿第一条冒充。 */
internal fun selectedTrackFormat(tracks: Tracks, type: Int): Format? {
    var only: Format? = null
    var count = 0
    for (group in tracks.groups) {
        if (group.type != type || !group.isSupported) continue
        for (i in 0 until group.length) {
            if (!group.isTrackSupported(i)) continue
            val format = group.getTrackFormat(i)
            if (group.isTrackSelected(i)) return format
            only = format
            count++
        }
    }
    return only.takeIf { count == 1 }
}

private fun firstPositive(vararg values: Int): Int? = values.firstOrNull { it > 0 }

private fun formatBitrate(vararg formats: Format?): String? {
    val bps = formats.firstNotNullOfOrNull { f ->
        f ?: return@firstNotNullOfOrNull null
        firstPositive(f.averageBitrate, f.bitrate, f.peakBitrate)
    }
    return bps?.let { com.github.mytv.box.ui.feedback.formatBitrate(it.toLong()) }?.takeIf { it != "—" }
}

private fun formatFrameRate(value: Float): String =
    String.format(Locale.ROOT, "%.2f", value).trimEnd('0').trimEnd('.') + " fps"

private fun formatSampleRate(value: Int): String =
    (String.format(Locale.ROOT, "%.1f", value / 1000.0).trimEnd('0').trimEnd('.')) + " kHz"

internal fun videoInfoFields(actual: Format?, selected: Format?, size: VideoSize): List<MediaInfoField> {
    if (actual == null && selected == null && size.width <= 0) return emptyList()
    val codec = listOfNotNull(actual, selected).firstNotNullOfOrNull { codecName(it) }
    val width = firstPositive(size.width, actual?.width ?: 0, selected?.width ?: 0)
    val height = firstPositive(size.height, actual?.height ?: 0, selected?.height ?: 0)
    val frameRate = listOfNotNull(actual, selected).firstOrNull { it.frameRate > 0 }?.frameRate
    val hdr = listOfNotNull(actual, selected).firstNotNullOfOrNull { hdrName(it) }
    val sdr = listOfNotNull(actual, selected).any { it.colorInfo?.colorTransfer == C.COLOR_TRANSFER_SDR }
    val codecs = listOfNotNull(actual, selected).firstOrNull { !it.codecs.isNullOrBlank() }?.codecs
    return buildList {
        add(MediaInfoField("编码", codec ?: "未知"))
        if (width != null && height != null) {
            val resolution = resolutionName(width, height)
            add(MediaInfoField("分辨率", "$width × $height" + resolution?.let { " · $it" }.orEmpty()))
        }
        frameRate?.let { add(MediaInfoField("帧率", formatFrameRate(it))) }
        formatBitrate(actual, selected)?.let { add(MediaInfoField("码率", it)) }
        if (hdr != null || sdr) add(MediaInfoField("动态范围", hdr ?: "SDR"))
        codecs?.let { add(MediaInfoField("编码标识", it)) }
    }
}

internal fun audioInfoFields(actual: Format?, selected: Format?): List<MediaInfoField> {
    if (actual == null && selected == null) return emptyList()
    val formats = listOfNotNull(actual, selected)
    val codec = formats.firstNotNullOfOrNull { codecName(it) }
    val channels = formats.firstNotNullOfOrNull { channelsName(it.channelCount) }
    val sampleRate = formats.firstNotNullOfOrNull { it.sampleRate.takeIf { rate -> rate > 0 } }
    val language = formats.firstNotNullOfOrNull { languageName(it.language) }
    val label = formats.firstOrNull { !it.label.isNullOrBlank() }?.label
    return buildList {
        add(MediaInfoField("编码", codec ?: "未知"))
        channels?.let { add(MediaInfoField("声道", it)) }
        sampleRate?.let { add(MediaInfoField("采样率", formatSampleRate(it))) }
        formatBitrate(actual, selected)?.let { add(MediaInfoField("码率", it)) }
        language?.let { add(MediaInfoField("语言", it)) }
        label?.let { add(MediaInfoField("轨道", it)) }
    }
}

/** 当前流的音视频参数；数据来自内核实际格式与当前选中轨道，不在起播前编造。 */
@Composable
fun ColumnScope.MediaInfoContent(
    tracks: Tracks,
    videoFormat: Format?,
    audioFormat: Format?,
    videoSize: VideoSize,
) {
    val selectedVideo = selectedTrackFormat(tracks, C.TRACK_TYPE_VIDEO)
    val selectedAudio = selectedTrackFormat(tracks, C.TRACK_TYPE_AUDIO)
    val video = videoInfoFields(videoFormat, selectedVideo, videoSize)
    val audio = audioInfoFields(audioFormat, selectedAudio)
    if (video.isEmpty() && audio.isEmpty()) {
        Text(
            "开始播放后，这里会显示视频编码、分辨率、帧率，以及音频编码、声道和采样率。",
            style = MaterialTheme.typography.bodyMedium, color = panelInk().dim,
        )
        return
    }
    if (video.isNotEmpty()) {
        SectionTitle("视频")
        MediaInfoCard(video)
    }
    SectionTitle("音频")
    if (audio.isEmpty()) {
        Text("暂未读取到音频信息", style = MaterialTheme.typography.bodyMedium, color = panelInk().dim)
    } else {
        MediaInfoCard(audio)
    }
    Text(
        "显示当前实际播放的轨道；自适应流媒体切换清晰度后会自动更新。",
        style = MaterialTheme.typography.bodySmall, color = panelInk().dim,
    )
}

@Composable
private fun MediaInfoCard(fields: List<MediaInfoField>) {
    val ink = panelInk()
    Surface(
        shape = RoundedCornerShape(if (LocalIsTv.current) 14.dp else 16.dp),
        color = ink.row, contentColor = ink.fg, modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
            fields.forEach { field ->
                Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                    Text(field.label, Modifier.width(76.dp), style = MaterialTheme.typography.bodySmall, color = ink.dim)
                    Text(
                        field.value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}
