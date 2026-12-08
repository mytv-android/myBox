package com.mytv.box.ui.player

import android.app.Activity
import android.net.Uri
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.navigation3.runtime.NavKey
import com.mytv.box.AppContainer
import com.mytv.box.ui.components.BackButton
import com.mytv.box.ui.components.LoadingBox
import com.mytv.box.ui.components.MessageBox
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 播放页（设计稿 S10）。[route] 是 [com.mytv.box.ui.navigation.VodPlayerRoute] /
 * [com.mytv.box.ui.navigation.UrlPlayerRoute] / [com.mytv.box.ui.navigation.LivePlayerRoute] 之一。
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(container: AppContainer, route: NavKey, back: () -> Unit) {
    val context = LocalContext.current
    val vm: PlayerViewModel = viewModel { PlayerViewModel(container, route) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val player = remember {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(container.okHttp)))
            .build()
            .apply { playWhenReady = true }
    }
    val isLive = route is com.mytv.box.ui.navigation.LivePlayerRoute

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                vm.onError("播放失败：${error.errorCodeName}")
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED && !isLive) vm.onEnded()
            }
        }
        player.addListener(listener)
        onDispose {
            // 离开播放页时记下最后的位置（用进程级作用域：界面作用域此时已取消）
            val pos = player.currentPosition
            val dur = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
            if (!isLive && pos > 0) container.appScope.launch { vm.saveProgress(pos, dur) }
            player.removeListener(listener)
            player.release()
        }
    }

    // 切到新的媒体
    val media = (ui.phase as? PlayerPhase.Ready)?.media
    LaunchedEffect(media) {
        val m = media ?: return@LaunchedEffect
        val factory = DefaultMediaSourceFactory(OkHttpDataSource.Factory(container.okHttp).setDefaultRequestProperties(m.headers))
        val item = MediaItem.Builder().setUri(m.url).apply {
            // 不带扩展名的 m3u8 地址很常见，按内容特征显式告诉播放器
            val mime = m.target?.format ?: if (m.url.contains("m3u8", ignoreCase = true)) MimeTypes.APPLICATION_M3U8 else null
            if (mime != null) setMimeType(mime)
            if (m.subtitles.isNotEmpty()) {
                setSubtitleConfigurations(
                    m.subtitles.map { s ->
                        MediaItem.SubtitleConfiguration.Builder(Uri.parse(s.url))
                            .setMimeType(s.mimeType ?: MimeTypes.APPLICATION_SUBRIP)
                            .setLanguage(s.lang).setLabel(s.name)
                            .build()
                    },
                )
            }
        }.build()
        player.setMediaSource(factory.createMediaSource(item))
        if (m.startPositionMs > 0) player.seekTo(m.startPositionMs)
        player.prepare()
    }

    // 每 5 秒记一次进度
    LaunchedEffect(player, isLive) {
        if (isLive) return@LaunchedEffect
        while (true) {
            delay(5_000)
            if (player.isPlaying) {
                val dur = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
                scope.launch { vm.saveProgress(player.currentPosition, dur) }
            }
        }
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
        when (val p = ui.phase) {
            is PlayerPhase.Loading -> LoadingBox(label = p.label)
            is PlayerPhase.Failed -> MessageBox(Icons.Rounded.ErrorOutline, "无法播放", p.message, primary = "重试" to vm::retry, secondary = "返回" to back)
            is PlayerPhase.NeedsSniff -> MessageBox(
                Icons.Rounded.ErrorOutline, "需要网页嗅探",
                "这条线路只给了网页地址（${p.pages.size} 个解析页面）。", primary = "返回" to back,
            )
            is PlayerPhase.Ready -> Unit
        }
        Box(Modifier.align(Alignment.TopStart).statusBarsPadding().padding(4.dp)) {
            BackButton(back)
        }
        Column(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(ui.title, color = Color.White, style = MaterialTheme.typography.titleMedium)
            if (ui.subtitle.isNotEmpty()) Text(ui.subtitle, color = Color.White.copy(alpha = .7f), style = MaterialTheme.typography.bodySmall)
        }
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
