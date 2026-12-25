package com.github.mytv.box.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.box.ui.theme.LocalIsTv
import java.util.Locale
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.sp

// ---------------------------------------------------------------------------------------------
// S11「磁力与迅雷链接」：先拿种子信息，再列文件（默认选最大的视频，同名字幕一起加载，非视频灰掉），
// 选中的文件已经在后台开始下载，顶部显示缓冲比例、节点数和速度。画在黑色播放区域上，白字。
// ---------------------------------------------------------------------------------------------

private val Dim = Color.White.copy(alpha = .62f)
private val Faint = Color.White.copy(alpha = .38f)

/** 种子里的一个文件在界面上的样子。 */
data class TorrentFileUi(
    val index: Int,
    val name: String,
    val size: Long,
    val kind: Kind,
) {
    enum class Kind { Video, Subtitle, Other }
}

/** 磁力 / 种子播放的准备状态（[PlayerPhase.Torrent]）。 */
data class TorrentUi(
    val title: String,
    /** 「磁力链接」「种子文件」「迅雷链接」。 */
    val linkLabel: String,
    /** 用户给的原始链接（「复制链接」）。 */
    val link: String,
    /** 迅雷 / 快车 / QQ 旋风链接：先还原成原始地址再处理。 */
    val unwrapped: Boolean = false,
    /** 还在拿种子信息（磁力要从 DHT / tracker 找）。 */
    val fetching: Boolean = true,
    val files: List<TorrentFileUi> = emptyList(),
    val selected: Int = -1,
    /** 跟着选中视频一起加载的字幕文件序号。 */
    val subtitleIndexes: Set<Int> = emptySet(),
    /** 开播前缓冲到的比例（0–100）。 */
    val bufferedPercent: Int = 0,
    val peers: Int = 0,
    val downloadRate: Int = 0,
    /** 缓存目录剩余空间（字节）。 */
    val freeSpace: Long = 0,
) {
    val videoCount: Int get() = files.count { it.kind == TorrentFileUi.Kind.Video }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TorrentChooserView(
    t: TorrentUi,
    onSelect: (Int) -> Unit,
    onPlay: () -> Unit,
    onCopyLink: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tv = LocalIsTv.current
    val playFocus = remember { FocusRequester() }
    if (t.fetching) {
        Column(modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            LoadingIndicator(Modifier.size(64.dp), color = if (tv) MaterialTheme.colorScheme.primary else onVideoAccent())
            Spacer(Modifier.height(12.dp))
            Text("正在获取种子信息", color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                if (t.linkLabel == "磁力链接") "磁力链接要先从 DHT 和 tracker 找到种子信息，通常 5 到 30 秒。" else "正在读取种子文件。",
                color = Dim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp),
            )
            if (t.unwrapped) Hint(Icons.Rounded.Link, "迅雷链接会先还原成原始地址，再按磁力或直链处理", Modifier.padding(top = 12.dp))
            if (tv) {
                TextButton(onCancel, Modifier.padding(top = 12.dp)) { Text("取消", color = Color.White) }
            } else {
                Spacer(Modifier.height(16.dp))
                GlassPillButton("取消", null, onCancel)
            }
        }
        return
    }
    LaunchedEffect(tv) { if (tv) runCatching { playFocus.requestFocus() } }
    val area = if (tv) Modifier.padding(horizontal = 48.dp, vertical = 27.dp)
    else Modifier.safeDrawingPadding().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp)
    Column(modifier.fillMaxSize().then(area)) {
        // 顶部：边下边播状态（手机上左上角是播放器的返回键，让开它）
        Column(Modifier.padding(start = if (tv) 0.dp else 44.dp)) {
            Text("边下边播，已缓冲 ${t.bufferedPercent}%", color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(peerLine(t), color = Dim, style = MaterialTheme.typography.bodySmall)
        }
        LinearWavyProgressIndicator(
            progress = { t.bufferedPercent / 100f },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            color = if (tv) MaterialTheme.colorScheme.primary else onVideoAccent(),
        )
        Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Downloading, null, tint = Color.White, modifier = Modifier.size(20.dp))
            Column(Modifier.padding(start = 8.dp)) {
                // 手机上片名用宋体（设计稿 S11 `.a7-h`）
                Text(
                    t.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = if (tv) MaterialTheme.typography.titleMedium else PlayerTitleStyle.copy(fontSize = 20.sp, lineHeight = 26.sp),
                )
                Text("${t.linkLabel}，种子含 ${t.files.size} 个文件", color = Dim, style = MaterialTheme.typography.bodySmall)
            }
        }
        Text(
            "选择要播放的文件", color = Color.White, style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
        )
        // 手机：文件清单放在一块 thin 玻璃里（设计稿 S11 `.group-card`）
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().then(if (tv) Modifier else Modifier.videoGlass(RoundedCornerShape(28.dp), VideoTint.Thin)),
            contentPadding = if (tv) PaddingValues(0.dp) else PaddingValues(8.dp),
            verticalArrangement = Arrangement.spacedBy(if (tv) 4.dp else 2.dp),
        ) {
            items(t.files, key = { it.index }) { f -> FileRow(f, t, onSelect) }
        }
        Hint(Icons.Rounded.SdCard, "缓存目录剩余 ${formatBytes(t.freeSpace)}，退出播放后 24 小时自动清理", Modifier.padding(top = 8.dp))
        if (t.unwrapped) Hint(Icons.Rounded.Link, "迅雷链接会先还原成原始地址，再按磁力或直链处理", Modifier.padding(top = 4.dp))
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
            if (tv) {
                OutlinedButton(onCopyLink) {
                    Icon(Icons.Rounded.ContentCopy, null, tint = Color.White)
                    Text("复制链接", Modifier.padding(start = 6.dp), color = Color.White)
                }
            } else {
                GlassPillButton("取消", null, onCancel)
                GlassPillButton("复制链接", Icons.Rounded.ContentCopy, onCopyLink)
            }
            Button(onPlay, Modifier.focusRequester(playFocus), enabled = t.selected >= 0) {
                Icon(Icons.Rounded.PlayArrow, null)
                Text("播放所选文件", Modifier.padding(start = 6.dp))
            }
        }
        if (tv) Text("OK 播放　返回 取消播放", color = Dim, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp).align(Alignment.End))
    }
}

/** 节点行：有对等端报节点数；只有 Web 种子（HTTP 源）时报速度；缓冲满了就不用再「找节点」。 */
private fun peerLine(t: TorrentUi): String = when {
    t.peers > 0 -> "已连接 ${t.peers} 个节点，${formatRate(t.downloadRate)}"
    t.downloadRate > 0 -> "正在下载，${formatRate(t.downloadRate)}"
    t.bufferedPercent >= 100 -> "已缓冲好，可以播放"
    else -> "正在寻找节点…"
}

@Composable
private fun FileRow(f: TorrentFileUi, t: TorrentUi, onSelect: (Int) -> Unit) {
    val selected = f.index == t.selected
    val video = f.kind == TorrentFileUi.Kind.Video
    val loadedSub = f.kind == TorrentFileUi.Kind.Subtitle && f.index in t.subtitleIndexes
    val largest = video && t.files.filter { it.kind == TorrentFileUi.Kind.Video }.maxByOrNull { it.size }?.index == f.index
    val note = when {
        video && largest -> "${formatBytes(f.size)}，最大的视频文件" + if (selected) "，已自动选中" else ""
        video -> formatBytes(f.size)
        loadedSub -> "字幕，已一起加载"
        f.kind == TorrentFileUi.Kind.Subtitle -> "字幕，不属于所选视频"
        else -> "不是视频，已忽略"
    }
    val color = if (video || loadedSub) Color.White else Faint
    val tv = LocalIsTv.current
    val rowModifier = Modifier.fillMaxWidth()
        .background(
            if (!selected) Color.Transparent else if (tv) Color.White.copy(alpha = .1f) else onVideoAccent().copy(alpha = .2f),
            RoundedCornerShape(if (tv) 12.dp else 18.dp),
        )
        .let { if (video) it.selectable(selected = selected, role = Role.RadioButton) { onSelect(f.index) } else it }
        .padding(horizontal = 12.dp, vertical = 8.dp)
    Row(rowModifier, verticalAlignment = Alignment.CenterVertically) {
        when (f.kind) {
            TorrentFileUi.Kind.Video -> RadioButton(selected = selected, onClick = null)
            TorrentFileUi.Kind.Subtitle -> Icon(Icons.Rounded.Subtitles, null, tint = color, modifier = Modifier.padding(12.dp).size(24.dp))
            TorrentFileUi.Kind.Other -> Icon(Icons.Rounded.Description, null, tint = color, modifier = Modifier.padding(12.dp).size(24.dp))
        }
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(f.name, color = color, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(note, color = if (video || loadedSub) Dim else Faint, style = MaterialTheme.typography.bodySmall)
        }
        if (video) Icon(Icons.Rounded.Movie, null, tint = Dim, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun Hint(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, modifier: Modifier = Modifier) {
    Row(modifier.widthIn(max = 720.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Dim, modifier = Modifier.size(16.dp))
        Text(text, color = Dim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 6.dp))
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(Locale.ROOT, "%.1f GB", bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> String.format(Locale.ROOT, "%.0f MB", bytes / (1L shl 20).toDouble())
    bytes >= 1L shl 10 -> String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}

private fun formatRate(bytesPerSecond: Int): String = when {
    bytesPerSecond >= 1 shl 20 -> String.format(Locale.ROOT, "%.1f MB/s", bytesPerSecond / (1 shl 20).toDouble())
    else -> String.format(Locale.ROOT, "%.0f KB/s", bytesPerSecond / 1024.0)
}
