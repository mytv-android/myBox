package com.github.mytv.box.ui.player

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import com.github.mytv.box.data.VideoTag
import com.github.mytv.box.data.VideoTagSize
import com.github.mytv.box.data.VideoTagStyle
import com.github.mytv.box.ui.theme.FilmTitleFont
import com.github.mytv.box.ui.theme.LocalIsTv
import kotlinx.coroutines.delay

// ---------------------------------------------------------------------------------------------
// 播放器控制层（设计稿 S10）：顶栏、中央按钮、进度条（缓冲 + 片头片尾标记）、功能行、锁、各种提示。
// 只负责画和回调，状态在 PlayerScreen。
// ---------------------------------------------------------------------------------------------

/** 播放器状态的 Compose 镜像：监听器即时更新状态，位置每 250 ms 刷一次。 */
@Stable
class PlaybackState(val player: KernelPlayer) {
    var isPlaying by mutableStateOf(player.isPlaying)
        internal set
    var playWhenReady by mutableStateOf(player.playWhenReady)
        internal set
    var state by mutableIntStateOf(player.playbackState)
        internal set
    var position by mutableLongStateOf(0L)
        internal set
    var duration by mutableLongStateOf(0L)
        internal set
    var buffered by mutableLongStateOf(0L)
        internal set
    var speed by mutableFloatStateOf(1f)
        internal set
    var videoSize: VideoSize by mutableStateOf(VideoSize.UNKNOWN)
        internal set
    var videoFormat: Format? by mutableStateOf(player.videoFormat)
        internal set
    var audioFormat: Format? by mutableStateOf(player.audioFormat)
        internal set
    var tracks: Tracks by mutableStateOf(Tracks.EMPTY)
        internal set
    var trackSelection by mutableStateOf(player.trackSelection)
        internal set
    var isLive by mutableStateOf(false)
        internal set

    val buffering: Boolean get() = state == Player.STATE_BUFFERING && playWhenReady

    /** 视频宽高比（未知时 16:9）。 */
    val aspect: Float
        get() {
            val w = videoSize.width * videoSize.pixelWidthHeightRatio
            val h = videoSize.height
            return if (w > 0 && h > 0) w / h else 16f / 9f
        }

    fun refresh() {
        isPlaying = player.isPlaying
        playWhenReady = player.playWhenReady
        state = player.playbackState
        speed = player.speed
        videoSize = player.videoSize
        videoFormat = player.videoFormat
        audioFormat = player.audioFormat
        tracks = player.tracks
        trackSelection = player.trackSelection
        position = player.currentPosition.coerceAtLeast(0)
        duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
        buffered = player.bufferedPosition.coerceAtLeast(0)
        isLive = player.isLive
    }
}

@Composable
fun rememberPlaybackState(player: KernelPlayer): PlaybackState {
    val s = remember(player) { PlaybackState(player) }
    DisposableEffect(player) {
        val listener = object : KernelListener {
            override fun onPlaybackStateChanged(state: Int) = s.refresh()
            override fun onIsPlayingChanged(isPlaying: Boolean) = s.refresh()
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(player) {
        while (true) {
            s.refresh()
            delay(250)
        }
    }
    return s
}

/** 直播页还直接拿 Media3 Player；包一层复用同一套状态镜像。 */
@Composable
fun rememberPlaybackState(player: Player): PlaybackState =
    rememberPlaybackState(remember(player) { Media3KernelPlayer(null, player) })

val OnVideo = Color.White
val OnVideoDim = Color.White.copy(alpha = .7f)

// ---------------------------------------------------------------------------------------------
// 画面上的「玻璃」（设计稿 S10 `haze-*.haze-tint-black`）。画面由内核画在 SurfaceView / TextureView 里，
// Haze 采不到，所以这里不挂 hazeSource，只用黑色着色层 + 一圈上亮下暗的细高光来表达玻璃；
// 档位对应设计稿 ultrathin 45%、thin 65%、regular 78%，没有模糊垫底时略微加厚。电视上退回原来的不透明深色。
// ---------------------------------------------------------------------------------------------

/** 画面上的着色档位：ultraThin 给按钮与底部控制条，thin 给提示胶囊，regular 给右侧面板。 */
enum class VideoTint(val alpha: Float) { UltraThin(.42f), Thin(.6f), Regular(.82f) }

/** 右侧面板、抽屉的外壳圆角（设计稿 S10 `.pl-panel`：32 dp，四边留出画面）。 */
val VideoPanelShape = RoundedCornerShape(32.dp)

/** 电视上面板与浮层的不透明深色（沿用 v0.6）。 */
val TvOverlayColor = Color(0xF0141518)

/** 玻璃边缘的高光：上沿亮、下沿暗（设计稿 `inset 0 1px 0 rgba(255,255,255,.12)`）。 */
private val VideoGlassEdge = Brush.verticalGradient(listOf(Color.White.copy(alpha = .16f), Color.White.copy(alpha = .04f)))

/** 压在画面上的玻璃：黑色着色 + 细高光描边。电视上 regular 档是原来的不透明深色，其它档只画着色层。 */
@Composable
fun Modifier.videoGlass(shape: Shape, tint: VideoTint = VideoTint.Regular): Modifier {
    if (LocalIsTv.current) {
        return this.clip(shape).background(if (tint == VideoTint.Regular) TvOverlayColor else Color.Black.copy(alpha = tint.alpha), shape)
    }
    return this.clip(shape).background(Color.Black.copy(alpha = tint.alpha), shape).border(BorderStroke(1.dp, VideoGlassEdge), shape)
}

/**
 * 画面上的强调色：播放器永远是黑底白字，深色主题的 primary 本来就亮，浅色主题的 primary 偏深，
 * 换成 inversePrimary（设计稿 S10「主题色」：只有进度条、选中项和开关取主色）。
 */
@Composable
fun onVideoAccent(): Color {
    val c = MaterialTheme.colorScheme
    return if (c.surface.luminance() < .5f) c.primary else c.inversePrimary
}

/** 播放器顶栏的片名（设计稿 S10 `.b7-ttl b`：宋体 900 / 20 sp，白字带柔和投影）。 */
val PlayerTitleStyle = TextStyle(
    fontFamily = FilmTitleFont, fontWeight = FontWeight.Black,
    fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = 0.5.sp,
    shadow = Shadow(color = Color.Black.copy(alpha = .45f), offset = Offset(0f, 2f), blurRadius = 16f),
)

/** 顶部与底部各一层渐变压暗（设计稿 S10 `.b7-shade`：上 46%、下 50%），保证白字可读。 */
@Composable
fun BoxScope.ControlScrims() {
    Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(140.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .46f), Color.Transparent))))
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(200.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .5f)))))
}

/** 顶栏：返回、片名与集数、站点与线路；右侧角标、画中画、更多。 */
@Composable
fun PlayerTopBar(
    title: String,
    subtitle: String,
    source: String,
    onBack: () -> Unit,
    onPip: (() -> Unit)?,
    onMore: () -> Unit,
    onInfo: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    clock: String? = null,
    /** 投屏（设计稿 S17）；电视上在功能行里，不在这里。 */
    onCast: (() -> Unit)? = null,
) {
    if (LocalIsTv.current) {
        Row(modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(
                    listOf(title, subtitle).filter(String::isNotBlank).joinToString(" "), color = OnVideo,
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (source.isNotBlank()) Text(source, color = OnVideoDim, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            clock?.let { Text(it, color = OnVideo, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 12.dp)) }
        }
        return
    }
    // 手机（设计稿 S10 `.b7-top`）：玻璃圆钮返回、宋体大片名、右侧一枚玻璃胶囊收起角标与工具按钮、大号时钟
    Row(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        VideoGlassButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onBack)
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
            Text(title.ifBlank { subtitle }, color = OnVideo, style = PlayerTitleStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val line = listOf(subtitle.takeIf { title.isNotBlank() }.orEmpty(), source).filter(String::isNotBlank).joinToString(" · ")
            if (line.isNotBlank()) {
                Text(
                    line, color = OnVideoDim, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, shadow = PlayerTitleStyle.shadow),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            Modifier.heightIn(min = 48.dp).videoGlass(RoundedCornerShape(24.dp), VideoTint.UltraThin).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            onCast?.let { IconButton(it, Modifier.size(40.dp)) { Icon(Icons.Rounded.Cast, "投屏", Modifier.size(22.dp), tint = OnVideo) } }
            onPip?.let { IconButton(it, Modifier.size(40.dp)) { Icon(Icons.Rounded.PictureInPictureAlt, "画中画", Modifier.size(22.dp), tint = OnVideo) } }
            onInfo?.let { IconButton(it, Modifier.size(40.dp)) { Icon(Icons.Rounded.Info, "播放信息", Modifier.size(22.dp), tint = OnVideo) } }
            IconButton(onMore, Modifier.size(40.dp)) { Icon(Icons.Rounded.MoreVert, "更多", Modifier.size(22.dp), tint = OnVideo) }
        }
        clock?.let {
            Text(
                it, color = OnVideo, modifier = Modifier.padding(start = 14.dp, end = 4.dp),
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 16.sp, shadow = PlayerTitleStyle.shadow), fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** 画面上的玻璃圆钮（设计稿 S10 `.b7-ib`）：ultrathin 着色，白色图标。 */
@Composable
fun VideoGlassButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    iconSize: Dp = 24.dp,
    enabled: Boolean = true,
) {
    IconButton(onClick, modifier.size(size).videoGlass(CircleShape, VideoTint.UltraThin), enabled = enabled) {
        Icon(icon, contentDescription, Modifier.size(iconSize), tint = if (enabled) OnVideo else OnVideo.copy(alpha = .3f))
    }
}

/** 图片徽章的高宽比还没读到时的占位：配置里的图基本都在 1.2–3.7 之间。 */
private const val TAG_IMAGE_FALLBACK_RATIO = 3.2f

/** 一枚视频标签：[VideoTagStyle.Badge] 画配置里的图片（取不到图就退回文字），[VideoTagStyle.Text] 画彩色文字标签。 */
@Composable
fun VideoTagChip(tag: VideoTag, style: VideoTagStyle, size: VideoTagSize, modifier: Modifier = Modifier) {
    val imageUrl = tag.imageUrl
    if (style == VideoTagStyle.Badge && !imageUrl.isNullOrBlank()) {
        val painter = rememberAsyncImagePainter(imageUrl)
        val state by painter.state.collectAsState()
        when (state) {
            is AsyncImagePainter.State.Error -> Unit // 落到下面的文字
            else -> {
                val intrinsic = painter.intrinsicSize
                val ratio = if (intrinsic.height.isFinite() && intrinsic.height > 0f && intrinsic.width.isFinite() && intrinsic.width > 0f) {
                    intrinsic.width / intrinsic.height
                } else {
                    TAG_IMAGE_FALLBACK_RATIO
                }
                Image(
                    painter, contentDescription = tag.label,
                    modifier = modifier.height(size.heightDp.dp).width((size.heightDp * ratio).dp),
                    contentScale = ContentScale.Fit,
                )
                return
            }
        }
    }
    Text(
        tag.label, color = Color(tag.textColor),
        style = MaterialTheme.typography.labelMedium.copy(fontSize = size.textSp.sp),
        fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = modifier
            .background(Color(tag.background), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** 画面上的标签行：横向可滚，点出控制层时出现，随控制层一起淡出。 */
@Composable
fun VideoTagRow(
    tags: List<VideoTag>,
    style: VideoTagStyle,
    size: VideoTagSize,
    modifier: Modifier = Modifier,
) {
    if (tags.isEmpty()) return
    Row(
        modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tags.forEach { VideoTagChip(it, style, size) }
    }
}

/** 中央播放 / 暂停：播放时是圆角方形的「暂停」，暂停时形变成圆形的「播放」，按下有弹簧回弹。 */
@Composable
fun PlayPauseButton(playing: Boolean, onClick: () -> Unit, size: Dp = 72.dp, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val corner by animateDpAsState(if (playing) size * 0.3f else size / 2, spring(dampingRatio = 0.55f, stiffness = 400f), label = "corner")
    val scale by animateFloatAsState(if (pressed) 0.88f else if (focused) 1.08f else 1f, spring(dampingRatio = 0.4f, stiffness = 500f), label = "scale")
    // 手机上是一块亮一些的白玻璃（设计稿 S10 `.b7-pp`）；电视保持主色实心，焦点更好认
    val tv = LocalIsTv.current
    Surface(
        onClick = onClick,
        modifier = modifier.size(size).scale(scale),
        shape = RoundedCornerShape(corner),
        color = if (tv) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = .22f),
        contentColor = if (tv) MaterialTheme.colorScheme.onPrimary else OnVideo,
        border = if (tv) null else BorderStroke(1.dp, VideoGlassEdge),
        interactionSource = interaction,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "暂停" else "播放", Modifier.size(size * 0.5f))
        }
    }
}

@Composable
fun RoundIcon(icon: ImageVector, label: String, onClick: () -> Unit, size: Dp = 52.dp, enabled: Boolean = true) {
    if (!LocalIsTv.current) {
        VideoGlassButton(icon, label, onClick, size = size, iconSize = size * 0.5f, enabled = enabled)
        return
    }
    IconButton(onClick, Modifier.size(size), enabled = enabled) {
        Icon(icon, label, Modifier.size(size * 0.6f), tint = if (enabled) OnVideo else OnVideo.copy(alpha = .3f))
    }
}

/** 中央一排：上一集、快退、播放暂停、快进、下一集。 */
@Composable
fun CenterControls(
    playing: Boolean,
    onToggle: () -> Unit,
    onRewind: () -> Unit,
    onForward: () -> Unit,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
    big: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val unit = if (big) 1.25f else 1f
    // 手机：两侧 56 dp 玻璃圆钮、中间 88 dp 的白玻璃播放键（设计稿 S10 `.b7-mid`）
    val tv = LocalIsTv.current
    val side = if (tv) 52.dp else 56.dp
    val edge = if (tv) 44.dp else 48.dp
    val center = if (tv) 72.dp else 88.dp
    Row(modifier, horizontalArrangement = Arrangement.spacedBy((if (tv) 20.dp else 28.dp) * unit), verticalAlignment = Alignment.CenterVertically) {
        if (onPrevious != null) RoundIcon(Icons.Rounded.SkipPrevious, "上一集", onPrevious, edge * unit)
        RoundIcon(Icons.Rounded.Replay10, "快退", onRewind, side * unit)
        PlayPauseButton(playing, onToggle, center * unit)
        RoundIcon(Icons.Rounded.Forward10, "快进", onForward, side * unit)
        if (onNext != null) RoundIcon(Icons.Rounded.SkipNext, "下一集", onNext, edge * unit)
    }
}

/**
 * 进度条：缓冲段浅一层、片头片尾（[markers]）用第三色标出；可拖动。
 * [livePointMs] 不为 null 时画红色直播点刻度，拖动不能越过它（回看，设计稿 S13）。
 * [focused] 时（电视焦点在进度条上）加粗并放大滑块。
 */
@Composable
fun SeekBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    markers: List<LongRange>,
    onSeekPreview: (Long?) -> Unit,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    focused: Boolean = false,
    livePointMs: Long? = null,
) {
    // 手机上进度取「画面上的强调色」，浅色主题的深 primary 压在黑玻璃上看不清
    val primary = if (LocalIsTv.current) MaterialTheme.colorScheme.primary else onVideoAccent()
    val tertiary = MaterialTheme.colorScheme.tertiary
    var dragging by remember { mutableStateOf(false) }
    val thick = if (focused || dragging) 6.dp else 4.dp
    val limit = livePointMs?.coerceAtMost(durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE) ?: durationMs
    Canvas(
        modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(durationMs, limit) {
                if (durationMs <= 0) return@pointerInput
                detectSeekGestures(
                    onStart = { x -> dragging = true; onSeekPreview(((x / size.width) * durationMs).toLong().coerceIn(0, limit)) },
                    onMove = { x -> onSeekPreview(((x / size.width) * durationMs).toLong().coerceIn(0, limit)) },
                    onEnd = { x ->
                        dragging = false
                        onSeekPreview(null)
                        onSeek(((x / size.width) * durationMs).toLong().coerceIn(0, limit))
                    },
                )
            },
    ) {
        val h = thick.toPx()
        val y = size.height / 2
        val w = size.width
        val r = CornerRadius(h / 2, h / 2)
        drawRoundRect(Color.White.copy(alpha = .24f), Offset(0f, y - h / 2), Size(w, h), r)
        if (durationMs > 0) {
            fun x(ms: Long) = (ms.toFloat() / durationMs).coerceIn(0f, 1f) * w
            drawRoundRect(Color.White.copy(alpha = .45f), Offset(0f, y - h / 2), Size(x(bufferedMs), h), r)
            markers.forEach { m ->
                drawRect(tertiary, Offset(x(m.first), y - h / 2), Size((x(m.last) - x(m.first)).coerceAtLeast(2f), h))
                // 片头 / 片尾 / 分段的分界画成小竖线，拿不到章节数据时当作章节标记（设计稿 S10）
                val tick = 1.dp.toPx()
                drawRect(Color.White.copy(alpha = .9f), Offset(x(m.first) - tick / 2, y - h * 1.5f), Size(tick, h * 3f))
                drawRect(Color.White.copy(alpha = .9f), Offset(x(m.last + 1) - tick / 2, y - h * 1.5f), Size(tick, h * 3f))
            }
            drawRoundRect(primary, Offset(0f, y - h / 2), Size(x(positionMs), h), r)
            livePointMs?.let { lp -> drawRect(Color(0xFFE53935), Offset(x(lp) - 1.5.dp.toPx(), y - h * 1.6f), Size(3.dp.toPx(), h * 3.2f)) }
            val thumb = if (focused || dragging) 9.dp.toPx() else 7.dp.toPx()
            drawCircle(primary, thumb, Offset(x(positionMs), y))
            if (focused) drawCircle(Color.White, thumb, Offset(x(positionMs), y), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
        }
    }
}

private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.detectSeekGestures(
    onStart: (Float) -> Unit,
    onMove: (Float) -> Unit,
    onEnd: (Float) -> Unit,
) {
    awaitPointerEventScope {
        while (true) {
            val down = awaitPointerEvent().changes.firstOrNull { it.pressed } ?: continue
            var x = down.position.x
            onStart(x)
            down.consume()
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                x = change.position.x.coerceIn(0f, size.width.toFloat())
                change.consume()
                if (!change.pressed) break
                onMove(x)
            }
            onEnd(x)
        }
    }
}

/** 时间 + 进度条一行：`18:42 / 45:10`。 */
@Composable
fun TimeLine(positionMs: Long, durationMs: Long, modifier: Modifier = Modifier) {
    Text(
        "${formatTime(positionMs)} / ${formatTime(durationMs)}", modifier, color = OnVideo,
        style = MaterialTheme.typography.labelLarge,
    )
}

/** 手机底部控制条里的时间（设计稿 S10 `.b7-time`：当前 18 sp 粗体，总长 12 sp 半透明）。 */
@Composable
fun DockTime(positionMs: Long, durationMs: Long, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        Text(formatTime(positionMs), color = OnVideo, style = MaterialTheme.typography.headlineSmall.copy(fontSize = 18.sp, lineHeight = 22.sp), fontWeight = FontWeight.Bold)
        Text(" / ${formatTime(durationMs)}", color = OnVideoDim, style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp, lineHeight = 16.sp), modifier = Modifier.padding(bottom = 2.dp))
    }
}

/** 手机底部控制条里「发一条弹幕」的玻璃胶囊（设计稿 S10 `.b7-dm`）。 */
@Composable
fun DanmakuPill(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(onClick = onClick, modifier = modifier.height(40.dp), shape = RoundedCornerShape(20.dp), color = Color.White.copy(alpha = .12f), contentColor = OnVideoDim) {
        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Subtitles, null, Modifier.size(18.dp))
            Text("发一条弹幕", Modifier.padding(start = 8.dp, end = 10.dp), style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp), maxLines = 1)
        }
    }
}

/**
 * 功能行里的一颗按钮：图标 + 文字（或直接显示当前值，如 1.0×）。电视上获得焦点时反白。
 * 手机上是纯文字按钮（设计稿 S10 `.pc-txt`），[selected]（例如弹幕开着）时铺一层白玻璃。
 */
@Composable
fun FunctionButton(label: String, icon: ImageVector?, onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.08f else 1f, label = "fscale")
    if (!LocalIsTv.current) {
        Surface(
            onClick = onClick,
            modifier = modifier.height(40.dp).scale(scale),
            shape = RoundedCornerShape(20.dp),
            color = if (selected || focused) Color.White.copy(alpha = .16f) else Color.Transparent,
            contentColor = OnVideo,
            interactionSource = interaction,
        ) {
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (label.isBlank()) icon?.let { Icon(it, null, Modifier.size(20.dp)) }
                Text(label, style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp), fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        return
    }
    Surface(
        onClick = onClick,
        modifier = modifier.scale(scale).then(if (focused) Modifier.border(2.dp, Color.White, RoundedCornerShape(12.dp)) else Modifier),
        shape = RoundedCornerShape(12.dp),
        color = if (focused) Color.White else Color.White.copy(alpha = .1f),
        contentColor = if (focused) Color.Black else OnVideo,
        interactionSource = interaction,
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            icon?.let { Icon(it, null, Modifier.size(18.dp)) }
            Text(label, Modifier.padding(start = if (icon != null) 6.dp else 0.dp), style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** 锁屏按钮：锁定后只保留它。 */
@Composable
fun LockButton(locked: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    if (!LocalIsTv.current) {
        VideoGlassButton(if (locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen, if (locked) "解锁" else "锁定", onClick, modifier, size = 52.dp)
        return
    }
    Surface(onClick = onClick, modifier = modifier.size(44.dp), shape = CircleShape, color = Color.Black.copy(alpha = .4f), contentColor = OnVideo) {
        Box(contentAlignment = Alignment.Center) { Icon(if (locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen, if (locked) "解锁" else "锁定") }
    }
}

/** 胶囊提示（已跳过片头 1:32 撤销 / 长按 2.0× 快进中 …）。 */
@Composable
fun Pill(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, action: String? = null, onAction: (() -> Unit)? = null) {
    val tv = LocalIsTv.current
    val shape = RoundedCornerShape(50)
    Surface(
        if (tv) modifier else modifier.videoGlass(shape, VideoTint.Thin), shape = shape,
        color = if (tv) Color.Black.copy(alpha = .62f) else Color.Transparent, contentColor = OnVideo,
    ) {
        Row(
            Modifier.padding(start = if (tv) 14.dp else 16.dp, end = if (action != null) 4.dp else if (tv) 14.dp else 18.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            icon?.let { Icon(it, null, Modifier.size(18.dp)); Spacer(Modifier.width(if (tv) 6.dp else 8.dp)) }
            Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = if (tv) null else FontWeight.SemiBold, modifier = Modifier.padding(vertical = if (action == null) 6.dp else 0.dp))
            if (action != null && onAction != null) {
                TextButton(onAction) { Text(action, color = if (tv) MaterialTheme.colorScheme.inversePrimary else onVideoAccent(), fontWeight = FontWeight.Bold) }
            }
        }
    }
}

/** 手势调节的指示（亮度 / 音量）：图标 + 竖向进度。 */
@Composable
fun LevelIndicator(icon: ImageVector, value: Float, modifier: Modifier = Modifier) {
    val tv = LocalIsTv.current
    val shape = RoundedCornerShape(if (tv) 20.dp else 24.dp)
    Surface(
        if (tv) modifier else modifier.videoGlass(shape, VideoTint.Thin), shape = shape,
        color = if (tv) Color.Black.copy(alpha = .6f) else Color.Transparent, contentColor = OnVideo,
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null)
            LinearProgressIndicator(progress = { value.coerceIn(0f, 1f) }, modifier = Modifier.padding(start = 10.dp).width(120.dp), color = if (tv) MaterialTheme.colorScheme.primary else onVideoAccent(), trackColor = Color.White.copy(alpha = .25f))
            Text("${(value * 100).toInt()}", Modifier.padding(start = 10.dp).widthIn(min = 28.dp), style = MaterialTheme.typography.labelLarge)
        }
    }
}

/**
 * 拖动进度时的预览：有缩略图就画在上面，取不到时退回大号时间（设计稿 S10）。
 */
@Composable
fun SeekPreview(targetMs: Long, durationMs: Long, deltaMs: Long, thumbnail: Bitmap? = null, modifier: Modifier = Modifier) {
    val tv = LocalIsTv.current
    val shape = RoundedCornerShape(if (tv) 18.dp else 24.dp)
    Surface(
        if (tv) modifier else modifier.videoGlass(shape, VideoTint.Thin), shape = shape,
        color = if (tv) Color.Black.copy(alpha = .62f) else Color.Transparent, contentColor = OnVideo,
    ) {
        Column(Modifier.padding(horizontal = if (thumbnail != null) 8.dp else 20.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (thumbnail != null) {
                Image(
                    thumbnail.asImageBitmap(), contentDescription = null,
                    modifier = Modifier.width(200.dp).heightIn(max = 120.dp).clip(RoundedCornerShape(10.dp)),
                    contentScale = ContentScale.Fit,
                )
                Spacer(Modifier.height(8.dp))
            }
            Text("${formatTime(targetMs)} / ${formatTime(durationMs)}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text((if (deltaMs >= 0) "+" else "") + formatTime(deltaMs), style = MaterialTheme.typography.labelLarge, color = OnVideoDim)
        }
    }
}

/**
 * 电视进度条上方的预览缩略图（设计稿 S10 电视屏）：白框缩略图 + 时间胶囊，跟着拖动位置走。
 * [fraction] 是目标位置在整条进度上的比例。
 */
@Composable
fun TvSeekPreview(targetMs: Long, durationMs: Long, fraction: Float, thumbnail: Bitmap?, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth().height(124.dp)) {
        val bubble = 160.dp
        val x = (maxWidth - bubble) * fraction.coerceIn(0f, 1f)
        Column(Modifier.offset(x = x).width(bubble), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(bubble, 90.dp).clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = .55f))
                    .border(2.dp, Color.White, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (thumbnail != null) {
                    Image(thumbnail.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    Text(formatTime(targetMs), color = OnVideo, style = MaterialTheme.typography.titleMedium)
                }
            }
            Text(
                "${formatTime(targetMs)} / ${formatTime(durationMs)}",
                Modifier.padding(top = 6.dp).background(Color.White, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
                color = Color(0xFF111111), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** 电视按键提示：控制层出现时常驻底部，与控制层一起淡出。 */
@Composable
fun KeyHints(hints: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
        hints.forEach { (key, what) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    key, color = Color.Black, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                    modifier = Modifier.background(Color.White.copy(alpha = .85f), RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
                )
                Text(what, Modifier.padding(start = 6.dp), color = OnVideoDim, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** 片尾的「接下来」提示：10 秒倒计时后自动播下一集，可取消。 */
@Composable
fun AutoNextCard(nextName: String, secondsLeft: Int, onPlayNow: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val tv = LocalIsTv.current
    val shape = RoundedCornerShape(if (tv) 18.dp else 24.dp)
    Surface(
        if (tv) modifier else modifier.videoGlass(shape, VideoTint.Regular), shape = shape,
        color = if (tv) Color.Black.copy(alpha = .72f) else Color.Transparent, contentColor = OnVideo,
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.widthIn(max = 260.dp)) {
                Text("接下来 $nextName", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("$secondsLeft 秒后播放", style = MaterialTheme.typography.bodySmall, color = OnVideoDim)
            }
            TextButton(onCancel) { Text("取消", color = OnVideo) }
            Surface(
                onClick = onPlayNow, shape = RoundedCornerShape(if (tv) 12.dp else 20.dp),
                color = if (tv) MaterialTheme.colorScheme.primary else onVideoAccent(),
                contentColor = if (tv || MaterialTheme.colorScheme.surface.luminance() < .5f) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.SkipNext, null)
                    Text("立即播放", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/** 淡入淡出的包装（控制层 3 秒无操作淡出）。 */
@Composable
fun Fading(visible: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    AnimatedVisibility(visible, modifier, enter = fadeIn(), exit = fadeOut()) { content() }
}

/** 一个可聚焦但不可见的占位（电视进度条的焦点目标）。 */
@Composable
fun Modifier.tvFocusTarget(interaction: MutableInteractionSource): Modifier = this.focusable(interactionSource = interaction)

/**
 * 播放失败后的自动换源提示（设计稿 S09）：环形 3 秒倒计时 + 不换了 / 重试本线路 / 立即换。
 * 「只提示」档不倒数，等用户点；电视上焦点默认落在「立即换」。
 */
@Composable
fun AutoChangeOverlay(
    prompt: AutoChangePrompt,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tv = LocalIsTv.current
    val primaryFocus = remember { FocusRequester() }
    LaunchedEffect(prompt.nextLabel, prompt.auto) { if (tv) runCatching { primaryFocus.requestFocus() } }
    // 电视上 videoGlass 的 regular 档就是原来的不透明深色；手机是带高光的 regular 玻璃
    val shape = RoundedCornerShape(if (tv) 24.dp else 28.dp)
    Surface(modifier.videoGlass(shape, VideoTint.Regular), shape = shape, color = Color.Transparent, contentColor = Color.White) {
        Column(Modifier.widthIn(max = 460.dp).padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer) {
                    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.SwapHoriz, null) }
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(prompt.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (prompt.auto) "${prompt.secondsLeft} 秒后换到${prompt.nextLabel}" else "可以换到${prompt.nextLabel}",
                        style = MaterialTheme.typography.bodyMedium, color = OnVideoDim,
                    )
                    if (prompt.detail.isNotBlank()) Text(prompt.detail, style = MaterialTheme.typography.bodySmall, color = OnVideoDim)
                }
                if (prompt.auto) {
                    val primary = MaterialTheme.colorScheme.primary
                    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawArc(
                                color = Color.White.copy(alpha = .18f), startAngle = -90f, sweepAngle = 360f, useCenter = false,
                                style = androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx()),
                            )
                            drawArc(
                                color = primary, startAngle = -90f,
                                sweepAngle = 360f * prompt.secondsLeft / PlayerViewModel.AUTO_CHANGE_SECONDS,
                                useCenter = false, style = androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx()),
                            )
                        }
                        Text("${prompt.secondsLeft}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }
            if (prompt.tried.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("已试过", style = MaterialTheme.typography.labelMedium, color = OnVideoDim)
                    prompt.tried.takeLast(4).forEach { label ->
                        Surface(shape = RoundedCornerShape(50), color = Color.White.copy(alpha = .1f)) {
                            Row(Modifier.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Close, null, Modifier.size(12.dp))
                                Text(label, Modifier.padding(start = 3.dp), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                Surface(onClick = onCancel, shape = RoundedCornerShape(12.dp), color = Color.Transparent, contentColor = OnVideo) {
                    Text("不换了", Modifier.padding(horizontal = 12.dp, vertical = 10.dp), style = MaterialTheme.typography.labelLarge)
                }
                Surface(onClick = onRetry, shape = RoundedCornerShape(12.dp), color = Color.White.copy(alpha = .12f), contentColor = OnVideo) {
                    Text("重试本线路", Modifier.padding(horizontal = 12.dp, vertical = 10.dp), style = MaterialTheme.typography.labelLarge)
                }
                Surface(
                    onClick = onNow, shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.focusRequester(primaryFocus),
                ) {
                    Text(if (prompt.nextLine != null) "立即换" else "换过去", Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/** 控制层隐藏时贴在视频底部的细进度条（不可拖动）。 */
@Composable
fun ThinProgress(positionMs: Long, durationMs: Long, modifier: Modifier = Modifier) {
    val p = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    Box(modifier.fillMaxWidth().height(2.dp).background(OnVideo.copy(alpha = .28f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(p).clip(RoundedCornerShape(2.dp)).background(OnVideo))
    }
}

/** 底部细进度条的显隐包装；横竖屏共用，位置与系统栏避让由调用方决定。 */
@Composable
fun BottomProgress(
    visible: Boolean,
    positionMs: Long,
    durationMs: Long,
    modifier: Modifier = Modifier,
) {
    Fading(visible && durationMs > 0, modifier) {
        ThinProgress(positionMs, durationMs)
    }
}
