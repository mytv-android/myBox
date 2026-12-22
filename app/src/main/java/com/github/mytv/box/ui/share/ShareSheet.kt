package com.github.mytv.box.ui.share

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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.UserLiveSources
import com.github.mytv.box.diag.AppLog
import com.github.mytv.box.share.Incoming
import com.github.mytv.box.share.ShareAction
import com.github.mytv.box.share.ShareInspector
import com.github.mytv.box.share.ShareKind
import com.github.mytv.box.share.SharedSubtitle
import com.github.mytv.box.ui.components.GlassAlertDialog
import com.github.mytv.box.ui.components.GlassBottomSheet
import com.github.mytv.box.ui.navigation.AddSourceRoute
import com.github.mytv.box.ui.navigation.LiveRoute
import com.github.mytv.box.ui.navigation.UrlPlayerRoute
import com.github.mytv.box.ui.remote.NearbyTvsRoute
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.vod.LocalPathStatus
import com.github.mytv.box.ui.vod.tvFocus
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

    // 「收到一个链接」是导航栈上的一页，去系统设置授权再回来它还在：回到前台时重看一眼
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val resumed by lifecycle.currentStateAsState()
    LaunchedEffect(item, resumed) {
        if (resumed != Lifecycle.State.RESUMED) return@LaunchedEffect
        // 只有「原文件缺读取授权」的本机文件需要在回到前台时重看：用户刚去系统设置打开了「所有文件访问」
        val current = state
        if (item !is Incoming.File || current is SheetState.Ready && !current.inspection.needsAccess) return@LaunchedEffect
        state = runCatching { SheetState.Ready(inspector.inspect(item)) }
            .getOrElse { SheetState.Failed(it.message ?: "读不了这个内容") }
    }

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    fun run(action: ShareAction, ins: ShareInspector.Inspection) {
        when (action) {
            ShareAction.AddConfig -> { dismiss(); open(AddSourceRoute(ins.address)) }
            ShareAction.AddLive -> scope.launch {
                runCatching { container.userLives.add(ins.title.substringBeforeLast('.'), ins.address) }
                    .onSuccess { position ->
                        container.live.rememberLiveIndex(UserLiveSources.INDEX_BASE + position)
                        toast("已添加直播源「${ins.title.substringBeforeLast('.')}」")
                        dismiss()
                        switchTo(LiveRoute)
                    }
                    .onFailure { toast("添加失败：${it.message}") }
            }
            // 磁力、种子、迅雷链接由播放页自己拿种子信息、选文件、边下边播（S11「磁力与迅雷」）
            ShareAction.Play -> {
                AppLog.i("Share", "播放分享进来的${ins.verdict.summary}")
                dismiss()
                open(UrlPlayerRoute(ins.title, listOf(ins.address)))
            }
            ShareAction.LoadSubtitle -> scope.launch {
                val uri = ins.uri
                busy = "正在读取字幕…"
                runCatching {
                    val bytes = if (uri != null) inspector.readBytes(uri) else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        container.okHttp.newCall(okhttp3.Request.Builder().url(ins.address).build()).execute().use { r ->
                            if (!r.isSuccessful) error("HTTP ${r.code}")
                            r.body.bytes()
                        }
                    }
                    container.subtitleInbox.tryEmit(SharedSubtitle(bytes, ins.title))
                }.onSuccess { busy = null; toast("字幕已加到正在播放的视频"); dismiss() }
                    .onFailure { busy = null; toast("读不了字幕：${it.message}") }
            }
            // 交给电视：远程管理的「附近的电视」扫描并推过去，电视上同样问一遍要做什么（S19）
            ShareAction.SendToTv -> { dismiss(); open(NearbyTvsRoute(pushUrl = ins.address)) }
            ShareAction.Search -> dismiss()
        }
    }

    // 存一份副本进 myBox：不用授权，但以后读的是副本，原文件改动后不会同步
    fun useCopy(ins: ShareInspector.Inspection) {
        val copy = ins.copyAddress?.let { ins.copy(address = it) } ?: return
        if (copy.verdict.kind == ShareKind.LiveList) run(ShareAction.AddLive, copy) else run(ShareAction.AddConfig, copy)
    }

    val content: @Composable () -> Unit = {
        ShareContent(
            item, state, busy, playerOpen,
            onAction = { action -> (state as? SheetState.Ready)?.let { run(action, it.inspection) } },
            onUseCopy = { useCopy(it) },
        )
    }
    if (LocalIsTv.current) {
        GlassAlertDialog(
            onDismissRequest = dismiss,
            confirmButton = { TextButton(onClick = dismiss, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("取消") } },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { content() } },
        )
    } else {
        GlassBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) { content() }
        }
    }
}

@Composable
private fun ShareContent(
    item: Incoming,
    state: SheetState,
    busy: String?,
    playerOpen: Boolean,
    onAction: (ShareAction) -> Unit,
    onUseCopy: (ShareInspector.Inspection) -> Unit,
) {
    val first = remember { FocusRequester() }
    Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Link, null, tint = MaterialTheme.colorScheme.primary)
            Text(
                when (item) {
                    is Incoming.File -> "收到一个文件"
                    else -> "收到一个链接"
                },
                style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 10.dp),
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
                Text("正在看一眼内容…", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 10.dp))
            }
            is SheetState.Failed -> Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
                Text(state.message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 10.dp))
            }
            is SheetState.Ready -> {
                val ins = state.inspection
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (ins.verdict.kind == ShareKind.Unknown) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle, null,
                        tint = if (ins.verdict.kind == ShareKind.Unknown) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                    )
                    Text("看了一下内容：${ins.verdict.summary}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 10.dp))
                }
                // 原文件现在按路径读不了：把原因和授权入口摆在动作前面，去系统设置授权回来会自动重新识别
                if (ins.needsAccess) {
                    LocalPathStatus(ins.address, Modifier.padding(horizontal = 8.dp), afterGrant = "自动重新识别")
                    if (ins.copyAddress != null) {
                        TextButton(onClick = { onUseCopy(ins) }, modifier = Modifier.padding(start = 6.dp).tvFocus(RoundedCornerShape(50))) { Text("存一份副本进 myBox") }
                        Text(
                            "不用授权；以后读的是副本，原文件改动后不会同步。",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }
                busy?.let {
                    Text(it, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
                }
                // 电视上收到的链接不再「交给电视」（附近的电视是手机上的功能）
                val tv = LocalIsTv.current
                ins.actions.filter { !tv || it != ShareAction.SendToTv }.forEachIndexed { i, action ->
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
    ShareAction.AddConfig -> addActionText(ins, config = true)
    ShareAction.AddLive -> addActionText(ins, config = false)
    ShareAction.Play -> ActionText(Icons.Rounded.PlayCircle, "直接播放", "链接本身是视频、m3u8、磁力或种子时可用")
    ShareAction.LoadSubtitle -> ActionText(
        Icons.Rounded.Subtitles, "加到正在播放的视频",
        if (playerOpen) "字幕「${ins.title}」立即生效" else "先打开要看的视频，再把字幕分享过来",
    )
    ShareAction.SendToTv -> ActionText(Icons.Rounded.Cast, "交给电视", "电视上同样问一遍要做什么")
    ShareAction.Search -> ActionText(Icons.Rounded.Search, "搜索", "")
}

/** 「添加为点播配置」「添加为直播源」的说明：原文件读不了时先说清楚要授权。 */
private fun addActionText(ins: ShareInspector.Inspection, config: Boolean): ActionText = if (ins.needsAccess) {
    ActionText(
        if (config) Icons.Rounded.AddLink else Icons.Rounded.LiveTv,
        if (config) "添加为点播配置" else "添加为直播源",
        "用原文件的路径，需要先打开「所有文件访问」",
    )
} else if (config) {
    ActionText(Icons.Rounded.AddLink, "添加为点播配置", "加入配置列表并切换过去")
} else {
    ActionText(Icons.Rounded.LiveTv, "添加为直播源", "内容是频道列表时用这个")
}
