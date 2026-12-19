package com.github.mytv.box.ui.remote

import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import com.github.mytv.box.ui.components.AmbientScaffold
import com.github.mytv.box.ui.components.PageAction
import com.github.mytv.box.ui.library.common.LibGroupItem
import com.github.mytv.box.ui.library.common.pageInset
import com.github.mytv.box.ui.library.common.pagePadding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Numbers
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.ui.components.BackButton
import com.github.mytv.box.ui.player.copyText
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.vod.QrCode
import com.github.mytv.box.ui.vod.WidthClass
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.ui.vod.widthClass
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 远程管理（设计稿 S19 电视页 + S17「手机遥控与推送」）：运行状态、本机名称、端口、管理网页地址与二维码、
 * 局域网开关、换配置前确认、收到推送先询问、DLNA 渲染器；右侧「最近收到」。手机上同一页单列显示。
 */
@Composable
fun RemoteManageScreen(container: AppContainer, open: (NavKey) -> Unit, back: () -> Unit) {
    val hub = container.remote
    val isTv = LocalIsTv.current
    val received by hub.settings.received.collectAsStateWithLifecycle(emptyList())
    val wide = isTv || widthClass() == WidthClass.Expanded
    val body: @Composable (PaddingValues) -> Unit = { padding ->
        val outer = Modifier.fillMaxSize().padding(padding).then(if (isTv) Modifier.padding(horizontal = 48.dp, vertical = 12.dp) else Modifier)
        if (wide) {
            Row(outer, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column(Modifier.weight(1.1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ManagePanel(container, open)
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                    ReceivedPanel(received, onAll = { open(ReceivedLogRoute) }, onReplay = hub::replay)
                }
            }
        } else {
            // 手机单栏：内容从大标题下面穿过
            LazyColumn(Modifier.fillMaxSize().pageInset(padding), contentPadding = pagePadding(padding, PaddingValues(16.dp)), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { ManagePanel(container, open) }
                item { ReceivedPanel(received, onAll = { open(ReceivedLogRoute) }, onReplay = hub::replay) }
            }
        }
    }
    if (isTv) {
        Scaffold(topBar = { TopAppBar(title = { Text("远程管理") }, navigationIcon = { if (!isTv) BackButton(back) }) }, content = body)
    } else {
        // 手机（设计稿 v0.7）：氛围底 + 大标题
        AmbientScaffold(title = "远程管理", back = back, content = body)
    }
}

@Composable
private fun ManagePanel(container: AppContainer, open: (NavKey) -> Unit) {
    val hub = container.remote
    val isTv = LocalIsTv.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val config by hub.config.collectAsStateWithLifecycle()
    val address by hub.address.collectAsStateWithLifecycle(null)
    val port by hub.port.collectAsStateWithLifecycle()
    val pushedLive by container.liveApi.url.collectAsStateWithLifecycle(null)
    val dlnaCast by hub.cast.dlna.collectAsStateWithLifecycle()
    val dlnaRunning by produceState(false) {
        while (true) {
            value = hub.dlna.isRunning
            delay(1_000)
        }
    }
    var editName by remember { mutableStateOf(false) }
    var allFiles by remember { mutableStateOf(RemoteStorage.hasAllFilesAccess()) }
    val fileRoot = remember(allFiles) { hub.fileRoot.path }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) allFiles = RemoteStorage.hasAllFilesAccess()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Text(
        "手机连同一个 Wi-Fi，扫码或输入下面的地址。", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = if (isTv) Modifier else Modifier.padding(horizontal = 8.dp),
    )

    // 状态 + 二维码
    RemoteCard {
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
            val off = address == null || !config.lanAccess
            Box(Modifier.size(if (isTv) 180.dp else 140.dp), contentAlignment = Alignment.Center) {
                QrCode(address ?: "http://0.0.0.0/", Modifier.fillMaxSize().alpha(if (off) 0.15f else 1f))
                if (off) Text(if (address == null) "没有网络" else "已关闭", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusChip(
                    when {
                        address == null -> "没有连接 Wi-Fi"
                        !config.lanAccess -> "局域网访问已关闭"
                        else -> "运行中"
                    },
                    ok = address != null && config.lanAccess,
                )
                Text(
                    address ?: "连上 Wi-Fi 或有线网络后显示地址",
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                    color = if (address != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = if (address != null && !isTv) Modifier.clickable { copyText(context, "myBox 管理地址", address!!) } else Modifier,
                )
                Text("手机扫码，在浏览器里推送配置、直播源和搜索文字，也能管理这台设备上的文件。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    RemoteCard {
        InfoRow("本机名称", config.deviceName, Icons.Rounded.Badge, trailing = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) }) { editName = true }
        InfoRow("端口", "$port", Icons.Rounded.Numbers)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            InfoRow(
                "共享存储权限",
                (if (allFiles) "已授权" else "未授权，点击打开系统授权") + " · $fileRoot",
                Icons.Rounded.FolderOpen,
                trailing = if (allFiles) null else ({ Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) }),
                onClick = if (allFiles) null else ({
                    runCatching { context.startActivity(RemoteStorage.accessIntent(context)) }
                        .onFailure { Toast.makeText(context, "设备没有“所有文件访问”设置页", Toast.LENGTH_LONG).show() }
                }),
            )
        }
        SwitchRow(
            "允许局域网设备管理", "关掉后附近的手机找不到这台设备，管理网页和推送都用不了；本机播放不受影响",
            config.lanAccess, icon = Icons.Rounded.Lan,
        ) { v -> scope.launch { hub.settings.setLanAccess(v) } }
        SwitchRow(
            if (isTv) "换配置前在电视上确认" else "换配置前先确认", "防止别人悄悄改掉你的源（点播配置、直播源、弹幕源）",
            config.confirmConfig, icon = Icons.Rounded.Shield,
        ) { v -> scope.launch { hub.settings.setConfirmConfig(v) } }
        SwitchRow(
            "收到推送时先询问", if (isTv) "右上角提示，8 秒后自动播放；关掉后直接播放" else "关掉后直接播放",
            config.askBeforePlay, icon = Icons.Rounded.NotificationsActive,
        ) { v -> scope.launch { hub.settings.setAskBeforePlay(v) } }
        SwitchRow(
            "作为 DLNA 渲染器",
            when {
                !config.lanAccess -> "需要先允许局域网设备管理"
                config.dlnaRenderer && dlnaRunning -> "让其它应用也能投屏到这里 · 正在等待投屏"
                else -> "让其它应用也能投屏到这里"
            },
            config.dlnaRenderer, enabled = config.lanAccess, icon = Icons.Rounded.Cast,
        ) { v -> scope.launch { hub.settings.setDlnaRenderer(v) } }
        pushedLive?.let { url ->
            InfoRow(
                "推送的直播源", url, Icons.Rounded.LiveTv,
                trailing = { TextButton({ scope.launch { container.liveApi.clear() } }, Modifier.tvFocus(RoundedCornerShape(50))) { Text("恢复配置里的") } },
            )
        }
    }

    if (!isTv) {
        RemoteCard {
            InfoRow("附近的电视", "找到同一 Wi-Fi 里的 myBox / TVBox，遥控和推送", Icons.Rounded.Devices, trailing = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) }) {
                open(NearbyTvsRoute())
            }
            dlnaCast?.let { c ->
                InfoRow("正在投屏", "${c.title} · ${c.device.friendlyName}", Icons.Rounded.CastConnected, trailing = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) }) {
                    open(com.github.mytv.box.ui.remote.CastControlRoute)
                }
            }
        }
    }

    if (editName) {
        InputDialog(
            title = "本机名称", label = "名称", initial = config.deviceName, confirm = "保存",
            note = "其它手机扫描、投屏时看到的名字，比如「客厅电视」。", onDismiss = { editName = false },
        ) { name, _ ->
            editName = false
            scope.launch { hub.settings.setDeviceName(name) }
        }
    }
}

@Composable
private fun StatusChip(text: String, ok: Boolean) {
    val color = if (ok) Color(0xFF2E9D5B) else MaterialTheme.colorScheme.error
    Row(
        Modifier.background(color.copy(alpha = .14f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = color)
    }
}

@Composable
private fun ReceivedPanel(received: List<ReceivedEntry>, onAll: () -> Unit, onReplay: (ReceivedEntry) -> Unit) {
    GroupTitle("最近收到", trailing = if (received.size > RECENT) ({ TextButton(onAll, Modifier.tvFocus(RoundedCornerShape(50))) { Text("全部 ${received.size} 条") } }) else null)
    RemoteCard(Modifier.padding(top = 8.dp)) {
        if (received.isEmpty()) {
            Text(
                "还没有收到过推送。手机上打开 myBox 的「附近的电视」，或者用浏览器打开左边的地址。",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp),
            )
        }
        received.take(RECENT).forEach { e -> ReceivedRow(e, if (MyBoxReceiver.canReplay(e)) ({ onReplay(e) }) else null) }
    }
}

private const val RECENT = 8

/** 「最近收到」全部（设计稿 S19）：点一条播放 / 搜索再来一次，配置再用一次。 */
@Composable
fun ReceivedLogScreen(container: AppContainer, back: () -> Unit) {
    val hub = container.remote
    val isTv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    val received by hub.settings.received.collectAsStateWithLifecycle(emptyList())
    if (isTv) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("最近收到") },
                    navigationIcon = { if (!isTv) BackButton(back) },
                    actions = {
                        if (received.isNotEmpty()) IconButton({ scope.launch { hub.settings.clearReceived() } }, Modifier.tvFocus(CircleShape)) {
                            Icon(Icons.Rounded.DeleteSweep, "清空")
                        }
                    },
                )
            },
        ) { padding ->
            LazyColumn(
                Modifier.fillMaxSize().padding(padding),
                contentPadding = if (isTv) PaddingValues(horizontal = 48.dp, vertical = 12.dp) else PaddingValues(vertical = 8.dp),
            ) {
                if (received.isEmpty()) item {
                    Text("还没有收到过推送。", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(received, key = { it.id }) { e ->
                    ReceivedRow(e, if (MyBoxReceiver.canReplay(e)) ({ hub.replay(e) }) else null)
                }
            }
        }
    } else {
        // 手机（设计稿 v0.7）：氛围底 + 大标题，记录拼成一张玻璃面板
        AmbientScaffold(
            title = "最近收到", back = back,
            actions = { if (received.isNotEmpty()) PageAction(Icons.Rounded.DeleteSweep, "清空", onClick = { scope.launch { hub.settings.clearReceived() } }) },
        ) { padding ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = pagePadding(padding, PaddingValues(vertical = 8.dp))) {
                if (received.isEmpty()) item {
                    Text("还没有收到过推送。", Modifier.padding(horizontal = 8.dp, vertical = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                itemsIndexed(received, key = { _, e -> e.id }) { i, e ->
                    LibGroupItem(i, received.size) {
                        ReceivedRow(e, if (MyBoxReceiver.canReplay(e)) ({ hub.replay(e) }) else null)
                    }
                }
            }
        }
    }
}
