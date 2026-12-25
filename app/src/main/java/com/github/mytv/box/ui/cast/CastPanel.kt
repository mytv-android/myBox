package com.github.mytv.box.ui.cast

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.ExternalPlayer
import com.github.mytv.box.playback.PlaybackInfo
import com.github.mytv.box.remote.control.PushResult
import com.github.mytv.box.remote.control.RemoteDevice
import com.github.mytv.box.remote.dlna.DlnaDevice
import com.github.mytv.box.ui.components.GlassIconButton
import com.github.mytv.box.ui.library.common.LibTextField
import com.github.mytv.box.ui.library.common.glassAssistChipBorder
import com.github.mytv.box.ui.library.common.glassAssistChipColors
import com.github.mytv.box.ui.library.common.phoneDp
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.glass
import com.github.mytv.box.ui.player.ExternalPlayers
import com.github.mytv.box.ui.player.formatTime
import com.github.mytv.box.ui.remote.RemoteControlRoute
import com.github.mytv.box.ui.remote.message
import com.github.mytv.box.ui.remote.rowFocus
import com.github.mytv.box.ui.vod.tvFocus
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * 投屏面板（设计稿 S17）：「投放到 长夜将尽 第 7 集，18:42」，打开就开始搜。
 * - myBox 与 TVBox：整部片交过去（站点、集、进度），换集和续播都在电视上；第一台 myBox 标「推荐」；
 * - DLNA 投屏：只投当前地址，标出能不能跳到当前进度；
 * - 用其它播放器打开：MX Player、Kodi、Reex、VLC（VLC 带不了请求头）；
 * - 手动输入 IP。
 *
 * 投出去以后：本机暂停；myBox 打开遥控页，DLNA 在播放页上显示迷你控制条。手机上放在底部面板里，电视上放在右侧面板里。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CastPanelContent(
    container: AppContainer,
    /** 播放页每半秒刷新的状态：面板标题跟着走，点设备时取最新的进度投出去（面板可能开了很久）。 */
    playback: StateFlow<PlaybackInfo>,
    /** 投出去了：[message] 给用户看，[next] 要打开的页面（myBox 的遥控页）。 */
    onCasted: (message: String, next: NavKey?) -> Unit,
    onExternal: (ExternalPlayer?) -> Unit,
) {
    val cast = container.remote.cast
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val live by playback.collectAsStateWithLifecycle()
    val info = live.takeIf { it.title.isNotBlank() }
    fun latest(): PlaybackInfo? = playback.value.takeIf { it.title.isNotBlank() }
    var round by remember { mutableIntStateOf(0) }
    // 设计稿 S17：打开面板即开始发现，10 秒后停止转圈（不再无限搜索）
    val flow = remember(round) { cast.discover(boxes = true, dlna = true, timeoutMs = 10_000) }
    val state by flow.collectAsStateWithLifecycle(CastDiscovery())
    var busy by remember { mutableStateOf<String?>(null) }
    var errors by remember { mutableStateOf(mapOf<String, String>()) }
    var manual by rememberSaveable { mutableStateOf("") }
    val dim = LocalContentColor.current.copy(alpha = .7f)
    val installed = remember { ExternalPlayers.installed(context) }
    val position = info?.positionMs?.takeIf { it > 0 && !info.live }?.let(::formatTime)
    val tv = LocalIsTv.current

    // 下拉重新搜索：从标题区向下拖过阈值就重开一轮发现（面板内容在外部滚动容器里，只在标题区接管手势，避免误触发）
    val pullThreshold = with(LocalDensity.current) { 72.dp.toPx() }
    var pulled by remember { mutableFloatStateOf(0f) }

    fun castBox(d: RemoteDevice) {
        val i = latest() ?: return
        busy = d.address
        scope.launch {
            val r = cast.castToBox(d, i)
            busy = null
            if (r.ok) {
                errors = errors - d.address
                container.remote.bridge.call { it.pause(); true }
                val note = if (d.isMyBox || r is PushResult.Accepted) r.message("${d.displayName} 已收到") else "${d.displayName} 已收到（TVBox 类应用会从头播放）"
                onCasted(note, if (d.isMyBox) RemoteControlRoute(d.host, d.port, d.info?.name) else null)
            } else {
                errors = errors + (d.address to r.message())
            }
        }
    }

    fun castDlna(d: DlnaDevice) {
        val i = latest() ?: return
        busy = d.udn
        scope.launch {
            val error = cast.castToDlna(d, i)
            busy = null
            if (error == null) {
                errors = errors - d.udn
                container.remote.bridge.call { it.pause(); true }
                val resumed = cast.dlna.value?.resumed != false
                onCasted(if (resumed) "已投到 ${d.friendlyName}" else "已投到 ${d.friendlyName}，这台设备不支持跳转，从头播放", null)
            } else {
                errors = errors + (d.udn to error)
            }
        }
    }

    fun connect() {
        val input = manual.trim()
        if (input.isEmpty()) return
        busy = "manual"
        scope.launch {
            val result = cast.connect(input)
            busy = null
            result.onSuccess { d ->
                errors = errors - "manual"
                castBox(d)
            }.onFailure { errors = errors + ("manual" to (it.message ?: "连不上 $input")) }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().pointerInput(pullThreshold) {
                detectVerticalDragGestures(
                    onDragStart = { pulled = 0f },
                    onDragCancel = { pulled = 0f },
                    onDragEnd = {
                        // 下拉超过阈值：重新开始一轮发现（10 秒后再次停止）
                        if (pulled >= pullThreshold) round++
                        pulled = 0f
                    },
                ) { change, dragAmount ->
                    if (dragAmount > 0f || pulled > 0f) {
                        pulled = (pulled + dragAmount).coerceIn(0f, pullThreshold * 1.5f)
                        change.consume()
                    }
                }
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                if (tv) {
                    Text("投放到", style = MaterialTheme.typography.labelLarge, color = dim)
                    Text(
                        info?.let { listOfNotNull(it.fullTitle, position).joinToString("，") } ?: "现在没有在播放",
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    // 手机（设计稿 S17 `.sheet-t`）：「投放到」是 24 sp 粗体标题，下面一行写正在放的片名与进度
                    Text("投放到", style = MaterialTheme.typography.titleLarge.copy(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold))
                    Text(
                        info?.let { listOfNotNull(it.fullTitle, position).joinToString(" · ") } ?: "现在没有在播放",
                        style = MaterialTheme.typography.bodyMedium, color = dim, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    if (state.searching) "正在搜索，10 秒后停止" else "下拉或点右上角重新搜索",
                    style = MaterialTheme.typography.bodySmall, color = dim,
                )
            }
            if (state.searching) {
                if (tv) {
                    LoadingIndicator(Modifier.size(28.dp))
                    Text("搜索中", style = MaterialTheme.typography.labelLarge, color = dim, modifier = Modifier.padding(start = 4.dp))
                } else {
                    // 手机：右上角一枚「搜索中」玻璃小胶囊
                    Row(Modifier.glass(RoundedCornerShape(20.dp)).padding(start = 6.dp, end = 12.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        LoadingIndicator(Modifier.size(24.dp))
                        Text("搜索中", style = MaterialTheme.typography.labelLarge, color = dim, modifier = Modifier.padding(start = 2.dp))
                    }
                }
            } else if (tv) {
                IconButton({ round++ }, Modifier.tvFocus(RoundedCornerShape(50))) { Icon(Icons.Rounded.Refresh, "重新搜索") }
            } else {
                GlassIconButton(Icons.Rounded.Refresh, "重新搜索", onClick = { round++ })
            }
        }
        if (state.lanIp == null) {
            Text("手机没有连接 Wi-Fi，找不到电视；可以先用其它播放器打开。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }

        Group("myBox 与 TVBox", "整部片交过去，换集和续播都在电视上", dim)
        GroupCard {
            if (state.boxes.isEmpty()) {
                Text(
                    if (state.searching) "正在扫描局域网（${state.checked}/${state.total.coerceAtLeast(254)}）……" else "没有找到开着的 myBox / TVBox",
                    style = MaterialTheme.typography.bodyMedium, color = dim, modifier = Modifier.padding(horizontal = phoneDp(14.dp), vertical = phoneDp(14.dp)),
                )
            }
            val firstBox = state.boxes.firstOrNull { it.isMyBox }?.address
            state.boxes.forEach { d ->
                TargetRow(
                    Icons.Rounded.Tv,
                    d.displayName + if (d.isMyBox) " myBox" else "",
                    if (d.isMyBox) d.host else "TVBox 类应用，${d.host}，会从头播放",
                    badge = if (d.address == firstBox) "推荐" else null,
                    busy = busy == d.address, error = errors[d.address], enabled = info != null && busy == null,
                ) { castBox(d) }
            }
        }

        Group("DLNA 投屏", "只投当前地址，换集要回手机上操作", dim)
        val dlna = state.dlnaOnly
        GroupCard {
            if (dlna.isEmpty()) {
                Text(
                    if (state.searching) "正在搜索 DLNA 设备……" else "没有找到 DLNA 设备", style = MaterialTheme.typography.bodyMedium, color = dim,
                    modifier = Modifier.padding(horizontal = phoneDp(14.dp), vertical = phoneDp(14.dp)),
                )
            }
            dlna.forEach { d ->
                val seek = state.seek[d.udn]
                TargetRow(
                    Icons.Rounded.Cast, d.friendlyName,
                    when {
                        position == null -> listOfNotNull(d.manufacturer, d.modelName).joinToString(" ").ifBlank { d.host.orEmpty() }
                        seek == false -> "可能不支持跳转，会从头播放"
                        else -> "支持跳到 $position 继续"
                    },
                    busy = busy == d.udn, error = errors[d.udn], enabled = info?.url != null && busy == null,
                ) { castDlna(d) }
            }
        }

        Group("用其它播放器打开", null, dim)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(ExternalPlayer.MX, ExternalPlayer.Kodi, ExternalPlayer.Reex, ExternalPlayer.VLC).forEach { p ->
                val has = p in installed
                // 手机（设计稿 `.chip`）：半透明底、没有描边的胶囊
                AssistChip(
                    onClick = { onExternal(p) },
                    label = { Text(if (has) p.label else "${p.label}（未安装）") },
                    enabled = has && info?.url != null,
                    leadingIcon = if (p == ExternalPlayer.VLC && info?.headers?.isNotEmpty() == true) ({ Icon(Icons.Rounded.WarningAmber, null, Modifier.size(AssistChipDefaults.IconSize)) }) else null,
                    modifier = Modifier.tvFocus(RoundedCornerShape(8.dp)),
                    shape = if (tv) AssistChipDefaults.shape else RoundedCornerShape(20.dp),
                    colors = glassAssistChipColors(), border = glassAssistChipBorder(has && info?.url != null),
                )
            }
            AssistChip(
                onClick = { onExternal(null) }, label = { Text("其它应用…") }, enabled = info?.url != null,
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(AssistChipDefaults.IconSize)) },
                modifier = Modifier.tvFocus(RoundedCornerShape(8.dp)),
                shape = if (tv) AssistChipDefaults.shape else RoundedCornerShape(20.dp),
                colors = glassAssistChipColors(), border = glassAssistChipBorder(info?.url != null),
            )
        }
        Text("VLC 不能带请求头，需要鉴权的线路可能打不开。", style = MaterialTheme.typography.bodySmall, color = dim)

        Group("手动输入 IP", "手机与电视要在同一个 Wi-Fi", dim)
        Row(verticalAlignment = Alignment.CenterVertically) {
            LibTextField(
                manual, { manual = it }, Modifier.weight(1f), placeholder = { Text("例如 192.168.1.8") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { connect() }),
                tvShape = RoundedCornerShape(28.dp),
            )
            Button(::connect, Modifier.padding(start = 8.dp).tvFocus(RoundedCornerShape(50)), enabled = manual.isNotBlank() && busy == null && info != null) {
                if (busy == "manual") LoadingIndicator(Modifier.size(20.dp)) else Text("投放")
            }
        }
        errors["manual"]?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }
}

/**
 * 一组设备（设计稿 `.b7-gcard`）：手机上是 26 dp 圆角、36% 半透明底的卡片，里面的行紧挨着；
 * 电视直接放进外面的 Column，和原来一样。
 */
@Composable
private fun ColumnScope.GroupCard(content: @Composable ColumnScope.() -> Unit) {
    if (LocalIsTv.current) {
        content()
    } else {
        Column(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .36f), RoundedCornerShape(26.dp)).padding(4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            content = content,
        )
    }
}

@Composable
private fun Group(title: String, caption: String?, dim: androidx.compose.ui.graphics.Color) {
    Column(Modifier.padding(top = 8.dp, start = phoneDp(8.dp))) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        caption?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = dim) }
    }
}

@Composable
private fun TargetRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    badge: String? = null,
    busy: Boolean,
    error: String?,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val dim = LocalContentColor.current.copy(alpha = .7f)
    val tv = LocalIsTv.current
    // 手机（设计稿 `.li.b7-dev`）：62 dp 高、22 dp 圆角，推荐的那台用 secondaryContainer 标出来；图标放在 42 dp 的圆底里
    val shape = RoundedCornerShape(if (tv) 14.dp else 22.dp)
    Row(
        Modifier.fillMaxWidth().rowFocus(shape).then(if (tv) Modifier else Modifier.clip(shape)).clickable(enabled = enabled, onClick = onClick)
            .background(
                when {
                    tv -> LocalContentColor.current.copy(alpha = .06f)
                    badge != null -> MaterialTheme.colorScheme.secondaryContainer
                    else -> Color.Transparent
                },
                shape,
            )
            .then(if (tv) Modifier else Modifier.heightIn(min = 62.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (tv) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        } else {
            Box(Modifier.size(42.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .1f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                badge?.let {
                    Text(
                        it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(start = 6.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = dim, maxLines = 2, overflow = TextOverflow.Ellipsis)
            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        }
        if (busy) LoadingIndicator(Modifier.size(24.dp))
    }
}
