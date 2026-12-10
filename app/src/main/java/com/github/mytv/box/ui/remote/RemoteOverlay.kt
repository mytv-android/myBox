package com.github.mytv.box.ui.remote

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.github.mytv.box.AppContainer
import com.github.mytv.box.ui.cast.ClipKind
import com.github.mytv.box.ui.cast.ClipLink
import com.github.mytv.box.ui.cast.ClipboardAccess
import com.github.mytv.box.ui.navigation.HomeRoute
import com.github.mytv.box.ui.navigation.LivePlayerRoute
import com.github.mytv.box.ui.navigation.Navigator
import com.github.mytv.box.ui.navigation.SearchQueryRoute
import com.github.mytv.box.ui.navigation.UrlPlayerRoute
import com.github.mytv.box.ui.navigation.VodPlayerRoute
import com.github.mytv.box.ui.player.findActivity
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.vod.tvFocus
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 盖在所有页面上的一层（设计稿 S17「收到推送」）：
 * - 推送 / 遥控要求的跳转（播放页上收到新的推送时替换当前播放页，不叠一层）；
 * - 电视右上角「××推送了 …」卡片，焦点在「立即播放」，8 秒后自动播放，不打断正在看的；
 * - 换配置的确认框、收到配置文件的卡片；
 * - 手机回到前台时识别剪贴板里的视频链接，问要不要播放或推到电视。
 */
@Composable
fun RemoteOverlay(container: AppContainer, nav: Navigator) {
    val hub = container.remote
    val context = LocalContext.current
    val isTv = LocalIsTv.current

    // 前后台：按键注入只在前台有效；回到前台收起「收到推送」通知
    val owner = LocalLifecycleOwner.current
    val activity = remember(context) { context.findActivity() }
    DisposableEffect(owner, activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (activity == null) return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_START -> hub.onForeground(activity)
                Lifecycle.Event.ON_STOP -> hub.onBackground(activity)
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        if (activity != null && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) hub.onForeground(activity)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            activity?.let(hub::onBackground)
        }
    }

    LaunchedEffect(nav) {
        hub.navigation.collect { request ->
            when (request) {
                is NavRequest.Open -> {
                    val top = nav.backStack.lastOrNull()
                    val replace = top is VodPlayerRoute || top is UrlPlayerRoute || top is LivePlayerRoute ||
                        (top is SearchQueryRoute && request.key is SearchQueryRoute)
                    if (replace) nav.replace(request.key) else nav.open(request.key)
                }
                NavRequest.Home -> nav.switchTo(HomeRoute)
            }
        }
    }

    val pending by hub.pending.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize()) {
        val card = pending.firstOrNull { it is Incoming.Play || it is Incoming.FileReceived }
        AnimatedVisibility(
            card != null,
            modifier = Modifier.align(if (isTv) Alignment.TopEnd else Alignment.TopCenter),
            enter = slideInVertically { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut(),
        ) {
            val shown = remember { mutableStateOf(card) }
            if (card != null) shown.value = card
            when (val c = shown.value) {
                is Incoming.Play -> PushCard(c, onPlay = { hub.accept(c) }, onLater = { hub.dismiss(c) })
                is Incoming.FileReceived -> FileCard(c, onUse = { hub.accept(c) }, onIgnore = { hub.dismiss(c) })
                else -> Unit
            }
        }
        if (!isTv) ClipboardPrompt(container, nav, Modifier.align(Alignment.BottomCenter))
    }
    pending.firstOrNull { it is Incoming.Confirm }?.let { c ->
        ConfirmConfigDialog(c as Incoming.Confirm, onConfirm = { hub.accept(c) }, onDismiss = { hub.dismiss(c) })
    }
}

/** 「林的手机推送了 长夜将尽 第 7 集 光年影视，从 18:42 继续 [▶ 立即播放] [稍后] 8 秒后自动播放」。 */
@Composable
private fun PushCard(card: Incoming.Play, onPlay: () -> Unit, onLater: () -> Unit) {
    val isTv = LocalIsTv.current
    val focus = remember { FocusRequester() }
    var left by remember(card.id) { mutableIntStateOf(AUTO_PLAY_SECONDS) }
    LaunchedEffect(card.id) {
        if (isTv) runCatching { focus.requestFocus() }
        if (!card.autoPlay) return@LaunchedEffect
        while (left > 0) {
            delay(1_000)
            left -= 1
        }
        onPlay()
    }
    BackHandler(onBack = onLater)
    CardShell(Modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            val pic = card.request.pic
            if (!pic.isNullOrBlank()) {
                AsyncImage(
                    pic, null, contentScale = ContentScale.Crop,
                    modifier = Modifier.width(if (isTv) 72.dp else 56.dp).height(if (isTv) 100.dp else 78.dp).clip(RoundedCornerShape(10.dp)),
                )
            } else {
                Icon(Icons.Rounded.Cast, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.PhoneAndroid, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        " ${card.from} 推送了", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(card.request.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                card.request.detail?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onPlay, Modifier.focusRequester(focus).tvFocus(RoundedCornerShape(50))) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                        Text(" 立即播放")
                    }
                    OutlinedButton(onLater, Modifier.tvFocus(RoundedCornerShape(50))) { Text("稍后") }
                }
                if (card.autoPlay) {
                    Text("$left 秒后自动播放", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

/** 管理网页上传了配置 / 直播列表：一键用上。 */
@Composable
private fun FileCard(card: Incoming.FileReceived, onUse: () -> Unit, onIgnore: () -> Unit) {
    val isTv = LocalIsTv.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(card.id) {
        if (isTv) runCatching { focus.requestFocus() }
        delay(30_000)
        onIgnore()
    }
    BackHandler(onBack = onIgnore)
    CardShell(Modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(Icons.Rounded.Description, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${card.from} 发来文件", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(card.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    card.use?.let { use ->
                        Button(onUse, Modifier.focusRequester(focus).tvFocus(RoundedCornerShape(50))) { Text("设为${use.kind.label}") }
                    }
                    OutlinedButton(onIgnore, Modifier.tvFocus(RoundedCornerShape(50))) { Text("忽略") }
                }
            }
        }
    }
}

@Composable
private fun CardShell(modifier: Modifier, content: @Composable () -> Unit) {
    val isTv = LocalIsTv.current
    Surface(
        modifier = modifier
            .then(if (isTv) Modifier.padding(top = 27.dp, end = 48.dp).width(440.dp) else Modifier.statusBarsPadding().padding(12.dp).widthIn(max = 520.dp).fillMaxWidth()),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
        shadowElevation = 12.dp,
    ) {
        Box(Modifier.padding(16.dp)) { content() }
    }
}

/** 换配置前确认（设计稿 S19「防止别人悄悄改掉你的源」）：写清是哪台设备发来的。 */
@Composable
private fun ConfirmConfigDialog(card: Incoming.Confirm, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val change = card.change
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.PhoneAndroid, null) },
        title = { Text("换成这个${change.kind.label}吗？") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("「${card.from}」发来了一个${change.kind.label}：")
                Text(change.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 4, overflow = TextOverflow.Ellipsis)
                Text(
                    when (change.kind) {
                        ConfigKind.Vod -> "换了以后首页、搜索都用这个配置；以前的配置还在「配置管理」里，随时能换回来。"
                        ConfigKind.Live -> "电视上的直播源会被替换，可以在「远程管理」里恢复配置自带的直播源。"
                        ConfigKind.Danmaku -> "以后的弹幕从这个地址加载，可以在播放器的弹幕面板里改回来。"
                    },
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { Button(onConfirm, Modifier.tvFocus(RoundedCornerShape(50))) { Text("换成这个") } },
        dismissButton = { TextButton(onDismiss, Modifier.tvFocus(RoundedCornerShape(50))) { Text("不换") } },
    )
}

/**
 * 手机回到前台时看一眼剪贴板（设计稿 S17「剪贴板识别」）：新复制的视频地址、m3u8、磁力、迅雷、ed2k、种子，
 * 底部浮出「播放 / 推到电视」。同一条只问一次，12 秒后自己收起。
 */
@Composable
private fun ClipboardPrompt(container: AppContainer, nav: Navigator, modifier: Modifier) {
    val context = LocalContext.current
    val hub = container.remote
    val scope = rememberCoroutineScope()
    val focused = LocalWindowInfo.current.isWindowFocused
    var link by remember { mutableStateOf<ClipLink?>(null) }
    LaunchedEffect(focused) {
        if (!focused) return@LaunchedEffect
        delay(400)
        val (seenStamp, seenHash) = hub.settings.clipboardSeen()
        val stamp = ClipboardAccess.stamp(context)
        if (stamp != null && stamp == seenStamp) return@LaunchedEffect
        val clip = ClipboardAccess.link(context)
        val hash = clip?.url?.hashCode()?.toString()
        hub.settings.markClipboardSeen(stamp ?: 0L, hash)
        if (clip == null || !clip.kind.playable || (stamp == null && hash == seenHash)) return@LaunchedEffect
        link = clip
    }
    LaunchedEffect(link) {
        if (link == null) return@LaunchedEffect
        delay(12_000)
        link = null
    }
    AnimatedVisibility(link != null, modifier, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
        val shown = remember { mutableStateOf(link) }
        if (link != null) shown.value = link
        val clip = shown.value ?: return@AnimatedVisibility
        Surface(
            Modifier.navigationBarsPadding().padding(12.dp).widthIn(max = 560.dp).fillMaxWidth(),
            shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            shadowElevation = 8.dp,
        ) {
            Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.ContentPaste, null, Modifier.size(20.dp))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text("剪贴板里有一个${clip.label}", style = MaterialTheme.typography.titleSmall)
                    Text(clip.url, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = {
                    link = null
                    val request = RemoteTargets.forPush(clip.url, clip.headers)
                    nav.open(request.target)
                }) { Text("播放", color = MaterialTheme.colorScheme.inversePrimary) }
                TextButton(onClick = {
                    link = null
                    scope.launch { nav.open(NearbyTvsRoute(pushUrl = clip.pushText)) }
                }) { Text("推到电视", color = MaterialTheme.colorScheme.inversePrimary) }
                IconButton({ link = null }) { Icon(Icons.Rounded.Close, "关闭") }
            }
        }
    }
}

private const val AUTO_PLAY_SECONDS = 8

/** 剪贴板链接的种类说明（推送页卡片用）。 */
internal fun ClipLink.actionLabel(): String = when (kind) {
    ClipKind.Config -> "推过去用"
    ClipKind.Live -> "推过去用"
    else -> "推过去播"
}
