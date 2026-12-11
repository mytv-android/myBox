package com.github.mytv.box.ui.player

import android.graphics.Color as AndroidColor
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import com.github.mytv.box.R
import com.github.mytv.box.data.AspectMode
import com.github.mytv.box.data.RenderMode
import kotlinx.coroutines.delay

/**
 * 播放画面：Media3 的 PlayerView 只当画布用（不要它的控制栏），画面比例六种（设计稿 S10）、字幕字号即时生效。
 * [render] 变了要换 SurfaceView / TextureView，只能重建视图（规范 §5.8.0 play_render）。
 * FSPlayer 内核自己渲染画面（Vulkan / GLES3），这里只把 Surface 交给它；但硬解时窗口直出给
 * MediaCodec、渲染器根本不参与，缩放模式无从生效，所以 FSPlayer 的画面框必须自己按视频比例算。
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerSurface(
    player: KernelPlayer,
    fs: FsPlayerEngine?,
    aspect: AspectMode,
    render: RenderMode,
    subtitleScale: Float,
    modifier: Modifier = Modifier,
    capture: PlayerCapture? = null,
) {
    var videoSize by remember(player) { mutableStateOf(player.videoSize) }
    LaunchedEffect(player) {
        while (true) {
            videoSize = player.videoSize
            delay(250)
        }
    }
    BoxWithConstraints(modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val parentRatio = maxWidth / maxHeight
        val ratio = videoRatio(videoSize)
        val frame = when (aspect) {
            AspectMode.Ratio16x9 -> Modifier.aspectRatio(16f / 9f, matchHeightConstraintsFirst = parentRatio > 16f / 9f)
            AspectMode.Ratio4x3 -> Modifier.aspectRatio(4f / 3f, matchHeightConstraintsFirst = parentRatio > 4f / 3f)
            AspectMode.Original -> {
                // 原始大小：按视频像素显示，超出屏幕时等比缩小
                val w = videoSize.width
                val h = (videoSize.height * videoSize.pixelWidthHeightRatio).toInt().takeIf { it > 0 } ?: videoSize.height
                if (w > 0 && h > 0) {
                    with(density) {
                        val scale = minOf(1f, maxWidth.toPx() / w, maxHeight.toPx() / h)
                        Modifier.size((w * scale).toDp(), (h * scale).toDp())
                    }
                } else {
                    Modifier.fillMaxSize()
                }
            }
            // FSPlayer 硬解把窗口直出给 MediaCodec（渲染器让出窗口），内核的缩放模式完全不生效，
            // 画面比例只能由 Surface 自己的尺寸决定：默认按视频真实比例做框，裁剪填充做覆盖框。
            AspectMode.Default -> if (fs != null) {
                ratio?.let { Modifier.aspectRatio(it, matchHeightConstraintsFirst = parentRatio > it) }
                    ?: Modifier.fillMaxSize()
            } else Modifier.fillMaxSize()
            AspectMode.Zoom -> if (fs != null) {
                ratio?.let {
                    if (it >= parentRatio) Modifier.requiredSize(maxWidth, maxWidth / it)
                    else Modifier.requiredSize(maxHeight * it, maxHeight)
                } ?: Modifier.fillMaxSize()
            } else Modifier.fillMaxSize()
            else -> Modifier.fillMaxSize()
        }
        Box(frame) {
            key(render, fs) {
                val exo = player.exoPlayer
                if (fs == null && exo != null) {
                    Media3Surface(exo, render, aspect, subtitleScale, capture)
                } else if (fs != null) {
                    LaunchedEffect(fs, aspect) { fs.setAspectMode(aspect) }
                    FsSurface(fs, render, capture)
                }
            }
        }
    }
}

/** 直播页还直接拿 Media3 Player。 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerSurface(
    player: Player,
    aspect: AspectMode,
    render: RenderMode,
    subtitleScale: Float,
    modifier: Modifier = Modifier,
) = PlayerSurface(remember(player) { Media3KernelPlayer(null, player) }, null, aspect, render, subtitleScale, modifier)

@OptIn(UnstableApi::class)
@Composable
private fun Media3Surface(player: Player, render: RenderMode, aspect: AspectMode, subtitleScale: Float, capture: PlayerCapture?) {
    val resize = when (aspect) {
        AspectMode.Default -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        AspectMode.Zoom -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        else -> AspectRatioFrameLayout.RESIZE_MODE_FILL
    }
    AndroidView(
        factory = { ctx ->
            val layout = if (render == RenderMode.Texture) R.layout.mybox_player_texture else R.layout.mybox_player_surface
            (LayoutInflater.from(ctx).inflate(layout, null, false) as PlayerView).apply {
                this.player = player
                setKeepContentOnPlayerReset(true)
                subtitleView?.apply {
                    setApplyEmbeddedStyles(true)
                    setApplyEmbeddedFontSizes(false)
                    setStyle(
                        CaptionStyleCompat(
                            AndroidColor.WHITE, AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT,
                            CaptionStyleCompat.EDGE_TYPE_OUTLINE, AndroidColor.BLACK, Typeface.DEFAULT_BOLD,
                        ),
                    )
                    setBottomPaddingFraction(0.06f)
                }
                capture?.attach(videoSurfaceView)
            }
        },
        update = { view ->
            if (view.player !== player) view.player = player
            view.resizeMode = resize
            view.subtitleView?.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * subtitleScale)
            capture?.attach(view.videoSurfaceView)
        },
        onRelease = { it.player = null; capture?.detach() },
        modifier = Modifier.fillMaxSize(),
    )
}

/** FSPlayer 直接把画面画到 Surface 上；比例由内核的 scaling mode 处理。 */
@Composable
private fun FsSurface(fs: FsPlayerEngine, render: RenderMode, capture: PlayerCapture?) {
    var textureSurface by remember { mutableStateOf<Surface?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            textureSurface?.release()
            textureSurface = null
            fs.setSurface(null)
            capture?.detach()
        }
    }
    AndroidView(
        factory = { ctx ->
            if (render == RenderMode.Texture) {
                TextureView(ctx).apply {
                    capture?.attach(this)
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                            val surface = Surface(texture)
                            textureSurface = surface
                            fs.setSurface(surface)
                        }

                        override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit

                        override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                            fs.setSurface(null)
                            textureSurface?.release()
                            textureSurface = null
                            return true
                        }

                        override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                    }
                }
            } else {
                SurfaceView(ctx).apply {
                    capture?.attach(this)
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) = fs.setDisplay(holder)

                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

                        override fun surfaceDestroyed(holder: SurfaceHolder) = fs.setDisplay(null)
                    })
                }
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}

/** 竖屏播放页顶部的固定 16:9 画面区域高度（随宽度）。 */
fun portraitVideoHeight(widthDp: Float) = min((widthDp * 9f / 16f).dp, 420.dp)

/** 视频显示宽高比（把像素宽高比算进宽度）；尺寸还没报上来时为 null。 */
private fun videoRatio(size: VideoSize): Float? {
    if (size.width <= 0 || size.height <= 0) return null
    val sar = size.pixelWidthHeightRatio.takeIf { it > 0f && it.isFinite() } ?: 1f
    return size.width * sar / size.height
}
