package com.mytv.box.ui.remote

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.Textsms
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.TvOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.mytv.box.AppContainer
import com.mytv.box.remote.control.PushUrl
import com.mytv.box.remote.control.RemoteDevice
import com.mytv.box.ui.cast.CastDiscovery
import com.mytv.box.ui.components.BackButton
import com.mytv.box.ui.player.formatTime
import com.mytv.box.ui.vod.tvFocus
import kotlinx.coroutines.launch

/**
 * 附近的电视（设计稿 S19 手机页）：扫描本机所在网段的 9978，先试以前连过的；找到的设备、以前连过（没有响应）、手动输入 IP。
 * 点一台打开设备面板（推送正在看的、搜索词、配置、直播源、弹幕源、遥控器、浏览器管理文件）。
 */
@Composable
fun NearbyTvsScreen(container: AppContainer, route: NearbyTvsRoute, open: (NavKey) -> Unit, back: () -> Unit) {
    val hub = container.remote
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var round by remember { mutableIntStateOf(0) }
    val flow = remember(round) { hub.cast.discover(boxes = true, dlna = false) }
    val state by flow.collectAsStateWithLifecycle(CastDiscovery())
    var selected by remember { mutableStateOf<RemoteDevice?>(null) }
    var manual by rememberSaveable { mutableStateOf("") }
    var connecting by remember { mutableStateOf<String?>(null) }
    var pushUrl by rememberSaveable { mutableStateOf(route.pushUrl) }

    fun message(text: String) {
        scope.launch { snackbar.showSnackbar(text) }
    }

    fun pick(device: RemoteDevice) {
        val url = pushUrl
        if (url == null) {
            selected = device
            return
        }
        connecting = device.address
        scope.launch {
            val (u, h) = PushUrl.parse(url)
            val result = hub.cast.pushUrl(device, u, h)
            connecting = null
            message(result.message("${device.displayName} 已收到"))
            if (result.ok) pushUrl = null
        }
    }

    fun connect(input: String) {
        if (input.isBlank()) return
        connecting = input
        scope.launch {
            val device = hub.cast.connect(input.trim())
            connecting = null
            if (device == null) message("连不上 ${input.trim()}：确认电视上的 myBox / TVBox 开着，并且和手机在同一个 Wi-Fi")
            else {
                manual = ""
                pick(device)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("附近的电视") },
                navigationIcon = { BackButton(back) },
                actions = { IconButton({ round++ }, enabled = !state.searching) { Icon(Icons.Rounded.Refresh, "重新扫描") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { ScanStatus(state) }
            pushUrl?.let { url ->
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Link, null)
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text("点一台电视，把这个链接推过去", style = MaterialTheme.typography.titleSmall)
                                Text(PushUrl.parse(url).first, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton({ pushUrl = null }) { Icon(Icons.Rounded.Close, "不推了") }
                        }
                    }
                }
            }
            item { GroupTitle("找到的设备") }
            if (state.boxes.isEmpty()) {
                item {
                    Text(
                        if (state.searching) "正在找……" else "没有找到。确认电视上的 myBox / TVBox 开着，并且和手机连的是同一个 Wi-Fi。",
                        Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(state.boxes, key = { it.address }) { d ->
                DeviceRow(Icons.Rounded.Tv, d.displayName, KnownDevices.describe(d), busy = connecting == d.address) { pick(d) }
            }
            if (state.missing.isNotEmpty()) {
                item { GroupTitle("以前连过") }
                items(state.missing, key = { "k" + it.address }) { k ->
                    DeviceRow(
                        Icons.Rounded.TvOff, k.displayName,
                        "${k.host}，" + (if (state.searching) "正在试" else "没有响应") + (if (k.lastSeen > 0) " ${shortDate(k.lastSeen)}" else ""),
                        busy = connecting == k.address,
                        trailing = { IconButton({ scope.launch { hub.settings.forget(k) } }) { Icon(Icons.Rounded.Close, "忘掉这台") } },
                    ) { connect(k.address) }
                }
            }
            item {
                GroupTitle("手动输入 IP")
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        manual, { manual = it }, Modifier.weight(1f), placeholder = { Text("例如 192.168.1.8") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { connect(manual) }),
                        shape = RoundedCornerShape(28.dp),
                    )
                    FilledIconButton({ connect(manual) }, Modifier.padding(start = 8.dp), enabled = manual.isNotBlank() && connecting == null) {
                        Icon(Icons.Rounded.Add, "连接")
                    }
                }
            }
            item {
                Text(
                    "这里找的是开着管理服务的 TVBox 类应用，和 DLNA 投屏不是一回事；DLNA 设备在播放页的「投屏」里。",
                    Modifier.padding(4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    selected?.let { d ->
        DeviceSheet(container, d, onDismiss = { selected = null }, open = { selected = null; open(it) }, onMessage = ::message)
    }
}

@Composable
private fun ScanStatus(state: CastDiscovery) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val lan = state.lanIp
            val prefix = lan?.substringBeforeLast('.')
            when {
                lan == null -> {
                    Text("手机没有连接 Wi-Fi", style = MaterialTheme.typography.titleMedium)
                    Text("连上和电视同一个 Wi-Fi 再试。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                state.searching -> {
                    Text("正在扫描 $prefix.1 到 254", style = MaterialTheme.typography.titleMedium)
                    Text("已检查 ${state.checked} 台，找到 ${state.boxes.size} 台", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val total = state.total.coerceAtLeast(1)
                    LinearWavyProgressIndicator(progress = { state.checked.toFloat() / total }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                }
                else -> {
                    Text("扫描完成，找到 ${state.boxes.size} 台", style = MaterialTheme.typography.titleMedium)
                    Text("检查了 $prefix.1 到 254 的 ${state.total} 个地址；没找到可以点右上角重新扫描。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun DeviceRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    busy: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        ListItem(
            leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
            headlineContent = { Text(title, fontWeight = FontWeight.Medium) },
            supportingContent = { Text(subtitle) },
            trailingContent = {
                if (busy) LoadingIndicator(Modifier.size(28.dp))
                else trailing?.invoke() ?: Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.tvFocus(RoundedCornerShape(12.dp)).clickable(enabled = !busy, onClick = onClick),
        )
    }
}

/**
 * 选中一台电视后的面板（设计稿 S19）：推送正在看的这一集、发送搜索词、把点播配置 / 直播源发过去、设置弹幕源、
 * 打开遥控器、在浏览器里管理文件。
 */
@Composable
fun DeviceSheet(container: AppContainer, device: RemoteDevice, onDismiss: () -> Unit, open: (NavKey) -> Unit, onMessage: (String) -> Unit) {
    val hub = container.remote
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val current by hub.bridge.info.collectAsStateWithLifecycle(null)
    val last by hub.bridge.last.collectAsStateWithLifecycle()
    val watching = current ?: last
    var sources by remember { mutableStateOf(PushSources()) }
    var dialog by remember { mutableStateOf<PushDialog?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(device.address) { sources = pushSources(container) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp)) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Tv, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.padding(start = 14.dp)) {
                    Text(device.displayName, style = MaterialTheme.typography.titleLarge)
                    Text(KnownDevices.describe(device), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(8.dp))
            watching?.takeIf { it.title.isNotBlank() && !it.url.isNullOrBlank() }?.let { info ->
                ListItem(
                    headlineContent = { Text("推送正在看的这一集") },
                    supportingContent = {
                        Text(listOfNotNull(info.fullTitle, info.positionMs.takeIf { it > 0 && !info.live }?.let(::formatTime)).joinToString("，"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    trailingContent = {
                        Button({
                            busy = true
                            scope.launch {
                                val result = hub.cast.castToBox(device, info)
                                busy = false
                                onMessage(result.message("${device.displayName} 已收到"))
                                if (result.ok) {
                                    hub.bridge.call { it.pause(); true }
                                    if (device.isMyBox) open(RemoteControlRoute(device.host, device.port, device.info?.name))
                                }
                            }
                        }, enabled = !busy) { Text("推送") }
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
            InfoRow("发送搜索词", "比在电视上用遥控器打字快得多", Icons.Rounded.Search) { dialog = PushDialog.Search }
            InfoRow("把我的点播配置发过去", sources.vodLabel ?: "手机上还没有点播配置", Icons.Rounded.Inventory2) { dialog = PushDialog.Api }
            InfoRow("把我的直播源发过去", sources.liveLabel ?: "手机上没有直播源，可以手动填地址", Icons.Rounded.LiveTv) { dialog = PushDialog.Live }
            InfoRow("设置弹幕源", if (device.isMyBox) "推一个弹幕接口地址" else "对方可能不支持", Icons.Rounded.Textsms) { dialog = PushDialog.Danmaku }
            InfoRow(
                "打开遥控器", if (device.isMyBox) "方向键、播放控制、选集换源" else "TVBox 类应用只能推送，不能遥控", Icons.Rounded.SettingsRemote,
                trailing = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) },
            ) { open(RemoteControlRoute(device.host, device.port, device.info?.name, tab = if (device.isMyBox) 0 else 1)) }
            InfoRow("在浏览器里管理文件", "上传字幕、配置，整理下载的文件", Icons.AutoMirrored.Rounded.OpenInNew) {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("http://${device.address}/")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { onMessage("没有可用的浏览器") }
            }
        }
    }
    PushDialogs(container, device, dialog, sources, onDismiss = { dialog = null }, onResult = onMessage)
}
