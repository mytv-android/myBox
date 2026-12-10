package com.github.mytv.box.ui.cast

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.github.mytv.box.AppContainer
import com.github.mytv.box.ui.components.AmbientScaffold
import com.github.mytv.box.ui.components.BackButton
import com.github.mytv.box.ui.components.GlassPanel
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.theme.glass
import com.github.mytv.box.ui.player.formatTime
import com.github.mytv.box.ui.theme.LocalIsTv
import kotlinx.coroutines.launch

private fun DlnaCast.stateLabel(): String = when {
    error != null -> error
    state == "PLAYING" -> "播放中"
    state == "PAUSED_PLAYBACK" -> "已暂停"
    state == "TRANSITIONING" -> "缓冲中"
    stopped -> "电视上已停止"
    else -> "已连接"
}

/**
 * DLNA 投放后的迷你控制条（设计稿 S17「投出去以后」）：在播放页底部，播放 / 暂停、停止投放、展开到控制页。
 */
@Composable
fun CastMiniBar(cast: DlnaCast, onToggle: () -> Unit, onStop: () -> Unit, onExpand: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onExpand,
        modifier = modifier.padding(12.dp).widthIn(max = 560.dp).fillMaxWidth(),
        shape = RoundedCornerShape(20.dp), color = Color(0xF0202226), contentColor = Color.White, shadowElevation = 8.dp,
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CastConnected, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text("正在 ${cast.device.friendlyName} 上播放", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(
                        cast.stateLabel(),
                        cast.durationMs.takeIf { it > 0 }?.let { "${formatTime(cast.positionMs)} / ${formatTime(it)}" },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = .7f),
                )
            }
            IconButton(onToggle) { Icon(if (cast.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (cast.playing) "暂停" else "播放") }
            IconButton(onStop) { Icon(Icons.Rounded.Stop, "停止投放") }
            IconButton(onExpand) { Icon(Icons.Rounded.OpenInFull, "展开") }
        }
    }
}

/** DLNA 投放控制页：拖进度（设备支持时）、播放暂停、前后 10 秒、音量、停止投放（手机接着播）或只断开。 */
@Composable
fun CastControlScreen(container: AppContainer, back: () -> Unit) {
    val cast = container.remote.cast
    val state by cast.dlna.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val isTv = LocalIsTv.current
    var dragging by remember { mutableStateOf<Float?>(null) }
    var volumeDrag by remember { mutableStateOf<Float?>(null) }
    val body: @Composable (PaddingValues) -> Unit = { padding ->
        val c = state
        Column(
            if (isTv) {
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp)
            } else {
                // 手机：内容从大标题下面穿过，左右对齐 24 dp 页边距
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding())
                    .padding(horizontal = Space.Page, vertical = 12.dp)
            },
            verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (c == null) {
                Text("现在没有在投屏", style = MaterialTheme.typography.titleMedium)
                Text("在播放页右上角点投屏图标，选一台电视。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(back) { Text("返回") }
                return@Column
            }
            if (isTv) {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    NowCasting(c)
                }
            } else {
                // 手机（设计稿 S17 v0.7）：正在播放的卡片是一张玻璃面板
                GlassPanel { NowCasting(c) }
            }

            if (c.durationMs > 0) {
                Column(Modifier.fillMaxWidth()) {
                    Slider(
                        value = dragging ?: (c.positionMs.toFloat() / c.durationMs).coerceIn(0f, 1f),
                        onValueChange = { dragging = it },
                        onValueChangeFinished = {
                            val target = ((dragging ?: 0f) * c.durationMs).toLong()
                            dragging = null
                            scope.launch { cast.dlnaSeek(target) }
                        },
                        enabled = c.canSeek,
                    )
                    Row {
                        Text(formatTime(dragging?.let { (it * c.durationMs).toLong() } ?: c.positionMs), style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.weight(1f))
                        Text(formatTime(c.durationMs), style = MaterialTheme.typography.labelMedium)
                    }
                    if (!c.canSeek) Text("这台设备不支持拖进度。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ scope.launch { cast.dlnaSeek(c.positionMs - 10_000) } }, enabled = c.canSeek) { Icon(Icons.Rounded.Replay10, "后退 10 秒") }
                FilledIconButton({ scope.launch { cast.dlnaToggle() } }, Modifier.size(72.dp), shape = if (c.playing) RoundedCornerShape(22.dp) else CircleShape) {
                    Icon(if (c.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (c.playing) "暂停" else "播放", Modifier.size(36.dp))
                }
                IconButton({ scope.launch { cast.dlnaSeek(c.positionMs + 10_000) } }, enabled = c.canSeek) { Icon(Icons.Rounded.Forward10, "前进 10 秒") }
            }

            c.volume?.let { v ->
                Row(
                    Modifier.fillMaxWidth().then(if (isTv) Modifier else Modifier.glass(RoundedCornerShape(28.dp)).padding(horizontal = 16.dp, vertical = 4.dp)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.AutoMirrored.Rounded.VolumeDown, null)
                    Slider(
                        value = volumeDrag ?: (v / 100f), onValueChange = { volumeDrag = it },
                        onValueChangeFinished = {
                            val target = ((volumeDrag ?: 0f) * 100).toInt()
                            volumeDrag = null
                            scope.launch { cast.dlnaVolume(target) }
                        },
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    )
                    Icon(Icons.AutoMirrored.Rounded.VolumeUp, null)
                }
            }

            Button(
                {
                    scope.launch {
                        cast.dlnaStop()
                        back()
                    }
                },
                Modifier.fillMaxWidth().then(if (isTv) Modifier else Modifier.height(56.dp)),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
            ) { Text("停止投放，回到手机上接着看") }
            TextButton({ cast.dlnaDetach(); back() }) { Text("断开（电视继续播放）") }
        }
    }
    if (isTv) {
        Scaffold(topBar = { TopAppBar(title = { Text("投屏") }, navigationIcon = { if (!isTv) BackButton(back) }) }, content = body)
    } else {
        // 手机：氛围底取这部的封面，大标题「投屏」
        AmbientScaffold(title = "投屏", back = back, ambient = state?.pic, content = body)
    }
}

/** 控制页顶上的「正在 xx 上播放」：封面、片名、状态。 */
@Composable
private fun NowCasting(c: DlnaCast) {
    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!c.pic.isNullOrBlank()) {
            AsyncImage(c.pic, null, Modifier.width(64.dp).height(90.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("正在 ${c.device.friendlyName} 上播放", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(c.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(c.stateLabel(), style = MaterialTheme.typography.bodyMedium, color = if (c.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            if (!c.resumed) Text("这台设备没有跳到续播位置，是从头播放的。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
