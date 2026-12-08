package com.mytv.box.ui.player

import android.app.Activity
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.mytv.box.AppContainer
import com.mytv.box.ui.components.BackButton
import com.mytv.box.ui.components.LoadingBox
import com.mytv.box.ui.components.MessageBox
import com.mytv.box.ui.navigation.PlayerRoute

private sealed interface Resolve {
    data object Pending : Resolve
    data class Ready(val url: String, val headers: Map<String, String>) : Resolve
    data class Failed(val message: String) : Resolve
}

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(container: AppContainer, route: PlayerRoute, back: () -> Unit) {
    val context = LocalContext.current
    var lineIndex by remember { mutableIntStateOf(0) }
    var resolve by remember { mutableStateOf<Resolve>(Resolve.Pending) }
    var playError by remember { mutableStateOf<String?>(null) }

    // 点播：站点 play 接口 + 配置解析；直播：地址直接可播，多个地址依次当备用线路
    LaunchedEffect(lineIndex) {
        resolve = Resolve.Pending
        val raw = route.urls.getOrNull(lineIndex) ?: run { resolve = Resolve.Failed("没有可播放的地址"); return@LaunchedEffect }
        resolve = if (route.siteKey == null) {
            Resolve.Ready(raw, route.headers)
        } else {
            runCatching { container.vod.resolve(route.siteKey, route.flag, raw) }.fold(
                onSuccess = { Resolve.Ready(it.url, route.headers + it.headers) },
                onFailure = { Resolve.Failed(it.message ?: "解析失败") },
            )
        }
    }

    val player = remember {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(container.okHttp)))
            .build()
            .apply { playWhenReady = true }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (lineIndex + 1 < route.urls.size) lineIndex++ else playError = "播放失败：${error.errorCodeName}"
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener); player.release() }
    }
    LaunchedEffect(resolve) {
        val r = resolve as? Resolve.Ready ?: return@LaunchedEffect
        playError = null
        val factory = DefaultMediaSourceFactory(
            OkHttpDataSource.Factory(container.okHttp).setDefaultRequestProperties(r.headers),
        )
        val item = MediaItem.Builder().setUri(r.url).apply {
            // 不带扩展名的 m3u8 地址很常见，按内容特征显式告诉播放器
            if (r.url.contains("m3u8", ignoreCase = true)) setMimeType(MimeTypes.APPLICATION_M3U8)
        }.build()
        player.setMediaSource(factory.createMediaSource(item))
        player.prepare()
    }

    ImmersiveMode()

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    this.player = player
                    keepScreenOn = true
                    setShowNextButton(false)
                    setShowPreviousButton(false)
                    // 电视遥控器：焦点直接落在播放器上，方向键和确认键交给控制栏
                    isFocusable = true
                    requestFocus()
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        when (val r = resolve) {
            Resolve.Pending -> LoadingBox(label = "正在获取播放地址")
            is Resolve.Failed -> MessageBox(Icons.Rounded.ErrorOutline, "无法播放", r.message, primary = "返回" to back)
            is Resolve.Ready -> playError?.let { MessageBox(Icons.Rounded.ErrorOutline, "无法播放", it, primary = "返回" to back) }
        }
        Box(Modifier.align(Alignment.TopStart).statusBarsPadding().padding(4.dp)) {
            BackButton(back)
        }
        Text(
            route.title, color = Color.White, style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 14.dp),
        )
    }
}

/** 播放时隐藏状态栏和导航栏，从边缘滑动可临时呼出；离开播放页恢复。 */
@Composable
private fun ImmersiveMode() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }
}
