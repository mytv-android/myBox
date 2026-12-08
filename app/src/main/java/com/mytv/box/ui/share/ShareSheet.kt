package com.mytv.box.ui.share

import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import com.mytv.box.AppContainer
import com.mytv.box.diag.AppLog
import com.mytv.box.remote.control.RemoteClient
import com.mytv.box.remote.control.RemoteDevice
import com.mytv.box.share.Incoming
import com.mytv.box.share.ShareAction
import com.mytv.box.share.ShareInspector
import com.mytv.box.share.ShareKind
import com.mytv.box.share.SharedSubtitle
import com.mytv.box.tvbox.LocalEndpoint
import com.mytv.box.ui.navigation.AddSourceRoute
import com.mytv.box.ui.navigation.LiveRoute
import com.mytv.box.ui.navigation.SubtitleRef
import com.mytv.box.ui.navigation.UrlPlayerRoute
import com.mytv.box.ui.theme.LocalIsTv
import com.mytv.box.ui.vod.tvFocus
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

private sealed interface SheetState {
    data object Inspecting : SheetState
    data class Ready(val inspection: ShareInspector.Inspection) : SheetState
    data class Failed(val message: String) : SheetState
}

/**
 * 「收到一个链接」（设计稿 S23「从别的应用分享进来」）：先看一眼内容，把最可能的用法排第一；手机是底部面板，电视是对话框。
 * [playerOpen] 时分享进来的字幕直接加到正在播放的视频上。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareSheet(
    container: AppContainer,
    item: Incoming,
    playerOpen: Boolean,
    open: (NavKey) -> Unit,
    switchTo: (NavKey) -> Unit,
    dismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val inspector = remember { ShareInspector(context.applicationContext, container.okHttp) }
    var state by remember(item) { mutableStateOf<SheetState>(SheetState.Inspecting) }
    var busy by remember { mutableStateOf<String?>(null) }
    var pickTv by remember { mutableStateOf(false) }

    LaunchedEffect(item) {
        state = runCatching { SheetState.Ready(inspector.inspect(item)) }
            .getOrElse { SheetState.Failed(it.message ?: "读不了这个内容") }
    }

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    fun run(action: ShareAction, ins: ShareInspector.Inspection) {
        when (action) {
            ShareAction.AddConfig -> { dismiss(); open(AddSourceRoute(ins.address)) }
            ShareAction.AddLive -> scope.launch {
                runCatching { container.userLives.add(ins.title.substringBeforeLast('.'), ins.address) }
                    .onSuccess { toast("已添加直播源「${ins.title.substringBeforeLast('.')}」"); dismiss(); switchTo(LiveRoute) }
                    .onFailure { toast("添加失败：${it.message}") }
            }
            ShareAction.Play -> scope.launch {
                val p2p = ins.address.startsWith("magnet:", true) || ins.address.startsWith("thunder://", true) ||
                    ins.address.startsWith("ed2k://", true) || ins.address.substringBefore('?').endsWith(".torrent", true)
                if (!p2p) {
                    dismiss(); open(UrlPlayerRoute(ins.title, listOf(ins.address)))
                    return@launch
                }
                busy = "正在解析链接，磁力最多等 90 秒…"
                runCatching {
                    val meta = container.torrent.open(ins.address)
                    val playable = container.torrent.play(meta)
                    UrlPlayerRoute(
                        title = meta.name.ifBlank { ins.title },
                        urls = listOf(playable.url),
                        subtitles = playable.subtitles.map { (f, url) -> SubtitleRef(url, f.name) },
                    )
                }.onSuccess { route -> busy = null; dismiss(); open(route) }
                    .onFailure { busy = null; AppLog.w("Share", "解析分享的链接失败", it); toast("没能打开：${it.message?.take(60)}") }
            }
            ShareAction.LoadSubtitle -> scope.launch {
                val uri = ins.uri
                runCatching {
                    val bytes = if (uri != null) inspector.readBytes(uri) else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        container.okHttp.newCall(okhttp3.Request.Builder().url(ins.address).build()).execute().use { r ->
                            if (!r.isSuccessful) error("HTTP ${r.code}")
                            r.body.bytes()
                        }
                    }
                    container.subtitleInbox.tryEmit(SharedSubtitle(bytes, ins.title))
                }.onSuccess { toast("字幕已加到正在播放的视频"); dismiss() }
                    .onFailure { toast("读不了字幕：${it.message}") }
            }
            ShareAction.SendToTv -> pickTv = true
            ShareAction.Search -> dismiss()
        }
    }

    val content: @Composable () -> Unit = {
        ShareContent(item, state, busy, playerOpen) { action -> (state as? SheetState.Ready)?.let { run(action, it.inspection) } }
    }
    if (LocalIsTv.current) {
        AlertDialog(
            onDismissRequest = dismiss,
            confirmButton = { TextButton(onClick = dismiss, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("取消") } },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { content() } },
        )
    } else {
        ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) { content() }
        }
    }
    val ready = state as? SheetState.Ready
    if (pickTv && ready != null) {
        TvPicker(container, ready.inspection, onDone = { ok -> pickTv = false; if (ok) dismiss() })
    }
}

@Composable
private fun ShareContent(item: Incoming, state: SheetState, busy: String?, playerOpen: Boolean, onAction: (ShareAction) -> Unit) {
    val first = remember { FocusRequester() }
    Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Link, null, tint = MaterialTheme.colorScheme.primary)
            Text(
                when (item) {
                    is Incoming.File -> "  收到一个文件"
                    else -> "  收到一个链接"
                },
                style = MaterialTheme.typography.titleLarge,
            )
        }
        Text(
            when (item) {
                is Incoming.Link -> item.url
                is Incoming.File -> item.name
                else -> ""
            },
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(4.dp))
        when (state) {
            SheetState.Inspecting -> Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("  正在看一眼内容…", style = MaterialTheme.typography.bodyMedium)
            }
            is SheetState.Failed -> Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
                Text("  ${state.message}", style = MaterialTheme.typography.bodyMedium)
            }
            is SheetState.Ready -> {
                val ins = state.inspection
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (ins.verdict.kind == ShareKind.Unknown) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle, null,
                        tint = if (ins.verdict.kind == ShareKind.Unknown) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                    )
                    Text("  看了一下内容：${ins.verdict.summary}", style = MaterialTheme.typography.bodyMedium)
                }
                busy?.let {
                    Text(it, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
                }
                ins.actions.forEachIndexed { i, action ->
                    val (icon, title, desc) = describe(action, ins, playerOpen)
                    val enabled = busy == null && (action != ShareAction.LoadSubtitle || playerOpen)
                    ListItem(
                        leadingContent = { Icon(icon, null, tint = if (i == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) },
                        headlineContent = { Text(title, style = if (i == 0) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge) },
                        supportingContent = { Text(desc) },
                        colors = ListItemDefaults.colors(
                            containerColor = if (i == 0) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f) else Color.Transparent,
                        ),
                        modifier = Modifier
                            .then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                            .tvFocus(RoundedCornerShape(16.dp), 1.02f)
                            .clickable(enabled = enabled) { onAction(action) },
                    )
                }
                LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
                if (!ins.isFile) {
                    Text(
                        "也可以在文件管理器里点视频、字幕、.m3u 和 .json 文件，选「用 myBox 打开」。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

private data class ActionText(val icon: androidx.compose.ui.graphics.vector.ImageVector, val title: String, val description: String)

private fun describe(action: ShareAction, ins: ShareInspector.Inspection, playerOpen: Boolean): ActionText = when (action) {
    ShareAction.AddConfig -> ActionText(Icons.Rounded.AddLink, "添加为点播配置", "加入配置列表并切换过去")
    ShareAction.AddLive -> ActionText(Icons.Rounded.LiveTv, "添加为直播源", "内容是频道列表时用这个")
    ShareAction.Play -> ActionText(Icons.Rounded.PlayCircle, "直接播放", "链接本身是视频、m3u8、磁力或种子时可用")
    ShareAction.LoadSubtitle -> ActionText(
        Icons.Rounded.Subtitles, "加到正在播放的视频",
        if (playerOpen) "字幕「${ins.title}」立即生效" else "先打开要看的视频，再把字幕分享过来",
    )
    ShareAction.SendToTv -> ActionText(Icons.Rounded.Cast, "交给电视", "电视上同样问一遍要做什么")
    ShareAction.Search -> ActionText(Icons.Rounded.Search, "搜索", "")
}

/** 交给电视：扫描同一个 Wi-Fi 下的 myBox / TVBox，选一台推过去（S19 的推送）。 */
@Composable
private fun TvPicker(container: AppContainer, ins: ShareInspector.Inspection, onDone: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val devices = remember { mutableStateListOf<RemoteDevice>() }
    var progress by remember { mutableStateOf(0f) }
    var sending by remember { mutableStateOf<String?>(null) }
    val client = remember {
        val id = runCatching { Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) }.getOrNull() ?: "mybox"
        RemoteClient(container.okHttp, selfName = { Build.MODEL ?: "手机" }, selfId = { id })
    }
    LaunchedEffect(Unit) {
        val ip = LocalEndpoint.lanHost
        if (ip.isNullOrBlank()) { progress = 1f; return@LaunchedEffect }
        client.scan(ip).catch { progress = 1f }.collect { e ->
            when (e) {
                is RemoteClient.ScanEvent.Found -> devices += e.device
                is RemoteClient.ScanEvent.Progress -> progress = if (e.total > 0) e.checked.toFloat() / e.total else 1f
            }
        }
        progress = 1f
    }
    AlertDialog(
        onDismissRequest = { onDone(false) },
        title = { Text("交给哪台电视？") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.widthIn(min = 280.dp)) {
                if (progress < 1f) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                if (devices.isEmpty()) {
                    Text(
                        if (progress < 1f) "正在找同一个 Wi-Fi 下的电视…" else "没找到。电视上打开 myBox（或其它 TVBox），和手机连同一个 Wi-Fi。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                devices.forEach { d ->
                    ListItem(
                        leadingContent = { Icon(Icons.Rounded.Tv, null) },
                        headlineContent = { Text(d.displayName) },
                        supportingContent = { Text(d.address + if (d.isMyBox) " · myBox" else "") },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable(enabled = sending == null) {
                            sending = d.displayName
                            scope.launch {
                                val result = runCatching {
                                    when (ShareKindOf(ins)) {
                                        ShareKind.VodConfig -> client.api(d, ins.address)
                                        ShareKind.LiveList -> client.liveApi(d, ins.address)
                                        else -> client.push(d, ins.address)
                                    }
                                }.getOrNull()
                                sending = null
                                if (result?.ok == true) {
                                    Toast.makeText(context, "已交给「${d.displayName}」", Toast.LENGTH_SHORT).show()
                                    onDone(true)
                                } else {
                                    Toast.makeText(context, "发送失败", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                    )
                }
                sending?.let { Text("正在发给「$it」…", style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(false) }) { Text("取消") } },
    )
}

private fun ShareKindOf(ins: ShareInspector.Inspection): ShareKind = ins.verdict.kind
