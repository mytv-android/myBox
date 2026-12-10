package com.github.mytv.box.ui.remote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Textsms
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.remote.control.PushUrl
import com.github.mytv.box.remote.control.RemoteDevice
import com.github.mytv.box.ui.cast.ClipKind
import com.github.mytv.box.ui.cast.ClipLink
import com.github.mytv.box.ui.cast.ClipboardAccess
import com.github.mytv.box.ui.library.common.LibTextField
import com.github.mytv.box.ui.library.common.phoneDp
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.vod.tvFocus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 手机上能推给电视的东西：当前点播配置、直播源、弹幕源（设计稿 S17 推送页、S19 设备面板）。 */
data class PushSources(
    val vodUrl: String? = null,
    /** 「星河仓 线路一」。 */
    val vodLabel: String? = null,
    val liveUrl: String? = null,
    val liveLabel: String? = null,
    val danmakuUrl: String? = null,
)

/** 读出手机上当前用着的配置、直播源、弹幕源。 */
suspend fun pushSources(container: AppContainer): PushSources {
    val ready = container.sources.state.value as? ConfigState.Ready
    val subs = runCatching { container.sources.subscriptions.first() }.getOrDefault(emptyList())
    val sub = ready?.let { r -> subs.firstOrNull { it.url == r.subscriptionUrl } }
    val line = ready?.lines?.firstOrNull { it.url == ready.url }?.name
    val vodLabel = listOfNotNull(sub?.name ?: ready?.let { com.github.mytv.box.data.SourceRepository.defaultName(it.url) }, line?.takeIf { ready.lines.size > 1 }).joinToString(" ")
    val pushedLive = runCatching { container.liveApi.current() }.getOrNull()
    val live = ready?.config?.lives?.firstOrNull { it.url.isNotBlank() }
    val danmaku = runCatching { container.playerSettings.settings.first().danmaku.api }.getOrNull()?.takeIf { it.isNotBlank() }
        ?: ready?.config?.danmaku?.takeIf { it.isNotBlank() }
    return PushSources(
        vodUrl = ready?.url,
        vodLabel = vodLabel.ifBlank { null },
        liveUrl = pushedLive ?: live?.url,
        liveLabel = if (pushedLive != null) RemoteTargets.titleOf(pushedLive) else live?.name,
        danmakuUrl = danmaku,
    )
}

/** 推送对话框的种类。 */
enum class PushDialog { Search, Api, Live, Danmaku, Link }

/**
 * 推送页（设计稿 S17「推送」）：在电视上搜索、剪贴板链接一键推、推送点播配置 / 直播源 / 弹幕源 / 一个链接、最近推送。
 * 结果用 [onResult] 报给外层（Snackbar）。
 */
@Composable
fun PushPanel(container: AppContainer, device: RemoteDevice, onResult: (String) -> Unit) {
    val hub = container.remote
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var word by rememberSaveable { mutableStateOf("") }
    var clip by remember { mutableStateOf<ClipLink?>(null) }
    var sources by remember { mutableStateOf(PushSources()) }
    var dialog by remember { mutableStateOf<PushDialog?>(null) }
    val sent by hub.settings.sent.collectAsStateWithLifecycle(emptyList())
    // 打开推送页时看一眼剪贴板（这是用户自己打开的页面，读剪贴板是预期内的）
    LaunchedEffect(device.address) {
        clip = ClipboardAccess.link(context)
        sources = pushSources(container)
    }

    fun send(onOk: () -> Unit = {}, block: suspend () -> com.github.mytv.box.remote.control.PushResult) {
        scope.launch {
            val r = block()
            if (r.ok) onOk()
            onResult(r.message())
        }
    }

    /** 发出去的搜索词：成功后清空输入框（发过的在「最近推送」里还能再点）。 */
    fun sendWord() {
        val w = word.trim()
        if (w.isEmpty()) return
        send(onOk = { if (word.trim() == w) word = "" }) { hub.cast.search(device, w) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GroupTitle("在电视上搜索")
        LibTextField(
            word, { word = it }, Modifier.fillMaxWidth(), placeholder = { Text("要搜的片名") }, singleLine = true,
            tvShape = RoundedCornerShape(28.dp),
            trailingIcon = {
                IconButton(::sendWord, enabled = word.isNotBlank()) {
                    Icon(Icons.AutoMirrored.Rounded.Send, "发送")
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { sendWord() }),
        )
        Text(
            "比在电视上用遥控器打字快得多。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = phoneDp(8.dp)),
        )

        clip?.let { c ->
            // 手机（设计稿 `.b7-clip`）：28 dp 圆角
            Card(shape = if (LocalIsTv.current) CardDefaults.shape else RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.ContentPaste, null, Modifier.size(22.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text("剪贴板里有一个${c.label}", style = MaterialTheme.typography.titleSmall)
                        Text(c.url, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Button({
                        clip = null
                        when (c.kind) {
                            ClipKind.Config -> send { hub.cast.pushConfig(device, "api", c.url, RemoteTargets.titleOf(c.url)) }
                            ClipKind.Live -> send { hub.cast.pushConfig(device, "liveApi", c.url, RemoteTargets.titleOf(c.url)) }
                            else -> send { hub.cast.pushUrl(device, c.url, c.headers) }
                        }
                    }, Modifier.tvFocus(RoundedCornerShape(50))) { Text(c.actionLabel()) }
                }
            }
        }

        RemoteCard {
            PushRow(Icons.Rounded.Inventory2, "推送点播配置", sources.vodLabel?.let { "把手机上的「$it」给电视" } ?: "手机上还没有点播配置，可以手动填地址") { dialog = PushDialog.Api }
            PushRow(Icons.Rounded.LiveTv, "推送直播源", "电视上的直播源会被替换") { dialog = PushDialog.Live }
            PushRow(Icons.Rounded.Textsms, "推送弹幕源", "对方是 myBox 或新版 TVBox 才支持") { dialog = PushDialog.Danmaku }
            PushRow(Icons.Rounded.Link, "推送一个链接", "视频地址、磁力，可以附带请求头") { dialog = PushDialog.Link }
        }

        if (sent.isNotEmpty()) {
            GroupTitle("最近推送")
            RemoteCard {
                sent.take(8).forEach { s ->
                    ListItem(
                        headlineContent = { Text(s.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text("${s.kindLabel} · ${shortTime(s.time)}") },
                        trailingContent = {
                            IconButton({ send { hub.cast.resend(device, s) } }, Modifier.tvFocus(CircleShape)) { Icon(Icons.Rounded.Replay, "再推一次") }
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }
        }
    }

    PushDialogs(container, device, dialog, sources, onDismiss = { dialog = null }, onResult = onResult)
}

@Composable
private fun PushRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    InfoRow(title, subtitle, icon, trailing = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) }, onClick = onClick)
}

/** 推送的几个对话框（预填手机上的值，可以改）。对方不是 myBox 时推直播源、弹幕源先提醒（DV 版只认 search / api / push）。 */
@Composable
fun PushDialogs(
    container: AppContainer,
    device: RemoteDevice,
    dialog: PushDialog?,
    sources: PushSources,
    onDismiss: () -> Unit,
    onResult: (String) -> Unit,
) {
    val hub = container.remote
    val scope = rememberCoroutineScope()
    fun send(block: suspend () -> com.github.mytv.box.remote.control.PushResult) {
        onDismiss()
        scope.launch { onResult(block().message()) }
    }
    val unsure = if (device.isMyBox) null else "对方是 TVBox 类应用，可能不支持（有的版本只认搜索、配置和播放链接）。"
    when (dialog) {
        null -> Unit
        PushDialog.Search -> InputDialog("在电视上搜索", "要搜的片名", "", "发送", onDismiss, note = "比在电视上用遥控器打字快得多。") { w, _ ->
            send { hub.cast.search(device, w) }
        }
        PushDialog.Api -> InputDialog(
            "推送点播配置", "配置地址", sources.vodUrl.orEmpty(), "推送", onDismiss,
            note = "电视上会先问一下再换（对方开着「换配置前确认」时）。", singleLine = false,
        ) { url, _ -> send { hub.cast.pushConfig(device, "api", url, sources.vodLabel?.takeIf { url == sources.vodUrl } ?: RemoteTargets.titleOf(url)) } }
        PushDialog.Live -> InputDialog(
            "推送直播源", "直播源地址（m3u / txt / 配置）", sources.liveUrl.orEmpty(), "推送", onDismiss,
            note = "电视上的直播源会被替换。", warning = unsure, singleLine = false,
        ) { url, _ -> send { hub.cast.pushConfig(device, "liveApi", url, sources.liveLabel?.takeIf { url == sources.liveUrl } ?: RemoteTargets.titleOf(url)) } }
        PushDialog.Danmaku -> InputDialog(
            "推送弹幕源", "弹幕接口地址", sources.danmakuUrl.orEmpty(), "推送", onDismiss,
            note = "对方是 myBox 或新版 TVBox 才支持。", warning = unsure, singleLine = false,
        ) { url, _ -> send { hub.cast.pushConfig(device, "danmuApi", url, RemoteTargets.titleOf(url)) } }
        PushDialog.Link -> InputDialog(
            "推送一个链接", "视频地址或磁力链接", "", "推送", onDismiss,
            note = "电视收到后直接播放（对方开着「收到推送时先询问」时会先问一下）。",
            extraLabel = "请求头（可选）", singleLine = false,
        ) { url, headers ->
            val (u, inline) = PushUrl.parse(url)
            val extra = if (headers.isBlank()) emptyMap() else PushUrl.parse("x|$headers").second
            send { hub.cast.pushUrl(device, u, inline + extra) }
        }
    }
}
