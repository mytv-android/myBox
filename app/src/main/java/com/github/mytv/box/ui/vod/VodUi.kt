package com.github.mytv.box.ui.vod

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositeKeyHashCode
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.currentCompositeKeyHashCode
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.window.core.layout.WindowSizeClass
import coil3.compose.AsyncImage
import com.github.mytv.box.tvbox.VodItem
import com.github.mytv.box.tvbox.VodStyle
import com.github.mytv.box.ui.components.WarmTexts
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.LocalReduceMotion
import com.github.mytv.box.vod.SiteKind
import java.text.BreakIterator
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** 窗口宽度档位（设计稿 adaptive.html）：紧凑 < 600 dp，中等 600–839，展开 ≥ 840。 */
enum class WidthClass { Compact, Medium, Expanded }

@Composable
fun widthClass(): WidthClass {
    // 只要宽度，不用 currentWindowAdaptiveInfo()：它每调用一次都要另外订阅折叠屏的铰链信息
    val width = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    return when {
        width >= WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND.dp -> WidthClass.Expanded
        width >= WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND.dp -> WidthClass.Medium
        else -> WidthClass.Compact
    }
}

/** [SiteKind] 不覆盖的媒体服务器、媒体库与直播源：按设计稿 2.3 固定头像形状，调用方直接传给 [SiteAvatar] 的 [shape]。 */
object SiteAvatarShapes {
    // toShape() 是 @Composable（内部用 remember 生成形变形状），所以这里用组合取值器。
    /** Emby / Jellyfin：四叶。 */
    val Emby: Shape
        @Composable get() = MaterialShapes.Clover4Leaf.toShape()

    /** SMB / WebDAV / AList / 本地：拱形（像文件夹）。 */
    val Drive: Shape
        @Composable get() = MaterialShapes.Arch.toShape()

    /** 直播源：胶囊。 */
    val Live: Shape
        @Composable get() = MaterialShapes.Pill.toShape()
}

/**
 * 站点首字头像（设计稿 S04 / 2.3）：底座形状按站点类型分配，颜色由 key 决定；
 * [health] 右下角的测速圆点。
 *
 * [kind] 映射：采集站（XML / JSON）曲奇 4，爬虫站（JAR / JS / drpy / Python）曲奇 9，
 * HTTP API 宝石，网盘 / SMB / WebDAV / AList / 本地拱形，其余曲奇 4。
 * Emby / Jellyfin、媒体库与直播源不在 [SiteKind] 里，调用方传 [SiteAvatarShapes] 里的四叶 / 拱形 / 胶囊。
 * 不传 [kind] 时保持原来的曲奇 4，旧调用无需改动。
 */
@Composable
fun SiteAvatar(
    name: String,
    key: String,
    size: Dp = 40.dp,
    health: Boolean? = null,
    modifier: Modifier = Modifier,
    image: String? = null,
    kind: SiteKind? = null,
    shape: Shape? = null,
) {
    val palette = avatarColors()
    val (bg, fg) = palette[abs(key.hashCode()) % palette.size]
    val base = shape ?: when (kind) {
        SiteKind.Xml, SiteKind.Json -> MaterialShapes.Cookie4Sided
        SiteKind.Jar, SiteKind.Js, SiteKind.Drpy, SiteKind.Python -> MaterialShapes.Cookie9Sided
        SiteKind.Api -> MaterialShapes.Gem
        SiteKind.Pan -> MaterialShapes.Arch
        else -> MaterialShapes.Cookie4Sided
    }.toShape()
    Box(modifier.size(size)) {
        Box(
            Modifier.fillMaxSize().clip(base).background(bg),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                avatarInitial(name),
                color = fg, fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.42f).sp,
            )
            if (!image.isNullOrBlank()) {
                AsyncImage(
                    model = image, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        if (health != null) {
            Box(
                Modifier.align(Alignment.BottomEnd).size(size * 0.28f).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface).padding(2.dp).clip(CircleShape)
                    .background(if (health) Color(0xFF3FB26B) else MaterialTheme.colorScheme.error),
            )
        }
    }
}

/**
 * 按下时圆角收缩的可复用效果（设计稿 2.3：按钮圆角从全圆收到 8 dp，松手弹回）。
 * 用 pointerInput 在 Initial pass 观察按压、不消费事件，所以可以直接接在 `clickable` 前面：
 * `Modifier.pressShapeMorph(RoundedCornerShape(28.dp)).clickable { ... }`。
 * 减少动效时改为 150 ms 淡变；非圆角形状（MaterialShapes 多边形）直接切到按压形状。
 */
@Composable
fun Modifier.pressShapeMorph(shape: Shape, pressedShape: Shape = RoundedCornerShape(8.dp)): Modifier {
    var pressed by remember { mutableStateOf(false) }
    val fraction = pressMorphFraction(pressed)
    return this
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    pressed = event.changes.any { it.pressed }
                }
            }
        }
        .clip(lerpShape(shape, pressedShape, fraction))
}

/** 同上，但按压状态来自调用方 `clickable` / `Button` 用的同一个 [interactionSource]。 */
@Composable
fun Modifier.pressShapeMorph(
    shape: Shape,
    interactionSource: MutableInteractionSource,
    pressedShape: Shape = RoundedCornerShape(8.dp),
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    return this.clip(lerpShape(shape, pressedShape, pressMorphFraction(pressed)))
}

@Composable
private fun pressMorphFraction(pressed: Boolean): Float {
    val spec: AnimationSpec<Float> = if (LocalReduceMotion.current) {
        tween(durationMillis = 150)
    } else {
        // 阻尼比 0.9：轻微过冲的「弹性回弹」，和 M3 spatial fast 的手感一致（设计稿 2.5）。
        spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.001f)
    }
    return animateFloatAsState(if (pressed) 1f else 0f, spec, label = "pressShapeMorph").value
}

/** 两个圆角形状之间的逐角插值；其它形状（多边形）不做形变，直接切换到目标形状。 */
private fun lerpShape(from: Shape, to: Shape, fraction: Float): Shape {
    if (from !is RoundedCornerShape || to !is RoundedCornerShape) return if (fraction >= 1f) to else from
    return RoundedCornerShape(
        topStart = LerpCornerSize(from.topStart, to.topStart, fraction),
        topEnd = LerpCornerSize(from.topEnd, to.topEnd, fraction),
        bottomEnd = LerpCornerSize(from.bottomEnd, to.bottomEnd, fraction),
        bottomStart = LerpCornerSize(from.bottomStart, to.bottomStart, fraction),
    )
}

private class LerpCornerSize(
    private val from: CornerSize,
    private val to: CornerSize,
    private val fraction: Float,
) : CornerSize {
    override fun toPx(shapeSize: Size, density: Density): Float =
        from.toPx(shapeSize, density) * (1f - fraction) + to.toPx(shapeSize, density) * fraction
}

/** 首字按字素簇取：以 emoji 开头的名字（🐮、👨‍👩‍👧）不会被拆成半个代理项渲染成「?」。 */
private fun avatarInitial(name: String): String {
    val text = name.trim()
    if (text.isEmpty()) return "?"
    val it = BreakIterator.getCharacterInstance()
    it.setText(text)
    return text.substring(it.first(), it.next())
}

@Composable
private fun avatarColors(): List<Pair<Color, Color>> {
    val c = MaterialTheme.colorScheme
    return listOf(
        c.primaryContainer to c.onPrimaryContainer,
        c.secondaryContainer to c.onSecondaryContainer,
        c.tertiaryContainer to c.onTertiaryContainer,
        c.surfaceContainerHighest to c.onSurface,
    )
}

/** 站点类型徽章。 */
@Composable
fun KindBadge(kind: SiteKind, supported: Boolean = true) {
    Surface(
        color = if (supported) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(6.dp),
    ) {
        Text(
            if (supported) kind.label else "${kind.label} 不支持",
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
        )
    }
}

/** 延迟文字：64 ms / 1.2 s / 超时。 */
fun latencyText(ms: Long?, failed: Boolean): String = when {
    failed -> "超时"
    ms == null -> ""
    ms < 1000 -> "$ms ms"
    else -> "%.1f s".format(ms / 1000.0)
}

/** 卡片形态（规范 §4.3.5 style）：rect 海报（默认 2:3）、oval 圆形、list 横排列表；[ratio] = 宽 / 高。 */
data class CardStyle(val type: String = "rect", val ratio: Float = 2f / 3f) {
    val isList: Boolean get() = type == "list"
    val isOval: Boolean get() = type == "oval"

    companion object {
        val Default = CardStyle()

        fun of(style: VodStyle?): CardStyle {
            if (style == null) return Default
            return when (style.type.lowercase()) {
                "oval", "circle" -> CardStyle("oval", 1f)
                "list" -> CardStyle("list", style.ratio?.coerceIn(0.25f, 4f) ?: (16f / 9f))
                else -> CardStyle("rect", style.ratio?.coerceIn(0.25f, 4f) ?: (2f / 3f))
            }
        }
    }
}

/**
 * Navigation 3 的共享元素作用域（设计稿 2.5）：MyBoxApp 用 SharedTransitionLayout 提供，
 * 同时把同一个实例交给 NavDisplay；不在导航容器里时为 null，卡片退回普通渲染。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalVodSharedTransitionScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

/** 卡片与详情封面共用的 key。只用 vod_id：卡片拿不到站点 key，详情里的片名也可能和列表略有差异。 */
fun vodPosterSharedKey(vodId: String): String = "vod-poster:$vodId"

/** 海报共享元素；减少动效或不在导航容器里时原样返回。 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.vodPosterSharedElement(vodId: String): Modifier {
    val scope = LocalVodSharedTransitionScope.current ?: return this
    if (LocalReduceMotion.current) return this
    val animated = LocalNavAnimatedContentScope.current
    return with(scope) {
        this@vodPosterSharedElement.sharedElement(
            sharedContentState = rememberSharedContentState(vodPosterSharedKey(vodId)),
            animatedVisibilityScope = animated,
        )
    }
}

/** 最近一次从卡片点开的片子。只在点击与卡片首次组合时读，不需要是可观察状态。 */
private var openedPosterId: String? = null

/** 屏幕上的详情页数，正在淡出的也算。只在主线程、页面首次组合时读。 */
private var detailsOnScreen = 0

/** 详情页自己登记，见 [returningFromDetail]。 */
@Composable
internal fun RegisterDetailOnScreen() {
    DisposableEffect(Unit) {
        detailsOnScreen++
        onDispose { detailsOnScreen-- }
    }
}

/** 是不是正从详情返回：这时点开的那张卡片第一帧就得在，海报才飞得回去，页面不能分几帧搭。 */
internal fun returningFromDetail(): Boolean = detailsOnScreen > 0

/** 是不是最近点开的那张卡片：返回时海报要飞回它的位置，第一帧就得在（[Reveal]）。 */
internal fun isOpenedPoster(vodId: String): Boolean = vodId == openedPosterId

/**
 * 卡片一侧的海报共享元素，只挂在点开的那一张上：`sharedElement` 要为每个元素建过渡状态、登记覆盖层，
 * 一屏几十张卡片都挂着，滚动时每组合一张新卡片都要多付一份。
 */
private class PosterShare(vodId: String) {
    /** 从详情返回时列表重新组合，刚才点开的那张一出现就要挂上，返回的过渡才对得上。 */
    var attached by mutableStateOf(vodId == openedPosterId)
}

/** 给点击包一层：先挂上共享元素并等它布局好（两帧，约 30 ms），再真的跳转。 */
@Composable
private fun PosterShare.onOpen(vodId: String, onClick: () -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val enabled = LocalVodSharedTransitionScope.current != null && !LocalReduceMotion.current
    return {
        openedPosterId = vodId
        if (attached || !enabled) {
            onClick()
        } else {
            attached = true
            scope.launch {
                repeat(2) { withFrameNanos {} }
                onClick()
            }
        }
    }
}

/**
 * 电视：从详情、搜索返回时把焦点还给刚才点开的那张（[opened]），否则焦点落在侧边导航上，得重新走一遍。
 * 只看这一页是不是正在进场：滚动、换频道时又组合到同一部片子，不能把焦点抢过来。
 */
@Composable
private fun returnFocus(opened: Boolean): Modifier {
    if (!opened || !LocalIsTv.current || LocalVodSharedTransitionScope.current == null) return Modifier
    val page = LocalNavAnimatedContentScope.current.transition
    val back = remember { if (page.currentState == EnterExitState.PreEnter) FocusRequester() else null } ?: return Modifier
    LaunchedEffect(back) { runCatching { back.requestFocus() } }
    return Modifier.focusRequester(back)
}

/** 最近一次点开的目录、继续观看卡片在界面里的位置。同一部片子会同时出现在几行里，光看片子认不出是哪一张。 */
private var openedSpot: CompositeKeyHashCode? = null

/** 点开会离开这一页的卡片（目录、继续观看）用它代替 clickable：返回时焦点还给它，见 [returnFocus]。[VodCard] 自己有一套，按片子认。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.openable(onLongClick: (() -> Unit)? = null, onClick: () -> Unit): Modifier {
    val spot = currentCompositeKeyHashCode
    return this.then(returnFocus(spot == openedSpot)).combinedClickable(
        onLongClick = onLongClick?.let { { openedSpot = spot; it() } },
        onClick = { openedSpot = spot; onClick() },
    )
}

/**
 * 片子卡片：按 [style] 画海报 / 圆形 / 横排列表。角标 `vod_remarks` 放左下，评分（remarks 里的 x.x 分）放右上。
 * 文件夹条目画文件夹图标。电视上获得焦点放大并描边。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VodCard(
    item: VodItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: CardStyle = CardStyle.of(item.style),
    subtitle: String? = null,
    onLongClick: (() -> Unit)? = null,
    badge: String? = null,
) {
    val share = remember(item.vodId) { PosterShare(item.vodId) }
    val open = share.onOpen(item.vodId, onClick)
    val returned = returnFocus(share.attached)
    if (style.isList) {
        val shape = CardShape
        Row(
            modifier.fillMaxWidth().tvFocus(shape).clip(shape).then(returned)
                .combinedClickable(onClick = open, onLongClick = onLongClick).padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Poster(
                item,
                Modifier.width(120.dp).aspectRatio(16f / 9f)
                    .then(if (share.attached) Modifier.vodPosterSharedElement(item.vodId) else Modifier)
                    .clip(RoundedCornerShape(10.dp)),
                showRemarks = false,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.vodName, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val sub = subtitle ?: listOfNotNull(item.vodRemarks, item.vodYear).filter(String::isNotBlank).joinToString(" · ")
                if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        return
    }
    val shape: Shape = if (style.isOval) CircleShape else CardShape
    Column(modifier, horizontalAlignment = if (style.isOval) Alignment.CenterHorizontally else Alignment.Start) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(style.ratio).tvFocus(shape).clip(shape).then(returned)
                .combinedClickable(onClick = open, onLongClick = onLongClick),
        ) {
            Poster(
                item,
                Modifier.fillMaxSize().then(if (share.attached) Modifier.vodPosterSharedElement(item.vodId) else Modifier),
                showRemarks = !style.isOval,
                oval = style.isOval,
            )
            if (badge != null) {
                CornerBadge(badge, MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError, BadgeTopStart, Modifier.align(Alignment.TopStart))
            }
        }
        Text(
            item.vodName, style = MaterialTheme.typography.bodyMedium, maxLines = if (style.isOval) 1 else 2,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
        )
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
        }
    }
}

/**
 * [VodCard] 还没轮到组合时先占住的位置（[Reveal]）。片名按两行算：只能偏高不能偏矮，矮了一屏放不满，列表会自己往回滚。
 */
@Composable
internal fun VodCardPlaceholder(style: CardStyle, subtitle: Boolean = false) {
    if (style.isList) {
        Spacer(Modifier.fillMaxWidth().height(76.dp))
        return
    }
    Spacer(
        Modifier.fillMaxWidth().layout { _, constraints ->
            val text = (if (subtitle) 58.sp else 42.sp).roundToPx() + 6.dp.roundToPx()
            layout(constraints.maxWidth, (constraints.maxWidth / style.ratio).roundToInt() + text) {}
        },
    )
}

/** 一组 [VodCard] 上的文字先在后台排好，见 [WarmTexts]。 */
@Composable
internal fun WarmVodTexts(items: List<VodItem>) {
    val type = MaterialTheme.typography
    WarmTexts(items) { item, add ->
        add(item.vodName, type.bodyMedium)
        add(remarksLabel(item.vodRemarks), type.labelSmall)
        add(scoreOf(item.vodRemarks), type.labelMedium.copy(fontWeight = FontWeight.Bold))
    }
}

private val CardShape = RoundedCornerShape(12.dp)
private val BadgeTopStart = RoundedCornerShape(bottomEnd = 8.dp)
private val BadgeTopEnd = RoundedCornerShape(bottomStart = 8.dp)

/** 海报底部压暗，托住更新状态那行小字。 */
private val LabelScrim = Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .62f)))

/**
 * 卡片角上的小标签。每张海报都有，所以直接在文字上画底色，不用 Surface
 * （Surface 每个都要多套一层布局、内容色 CompositionLocal 和触摸拦截）。
 */
@Composable
internal fun CornerBadge(
    text: String,
    color: Color,
    contentColor: Color,
    shape: Shape,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.labelSmall,
) {
    Text(text, modifier.background(color, shape).padding(horizontal = 6.dp, vertical = 2.dp), color = contentColor, style = style)
}

private val SCORE = Regex("(?<![\\d.])(\\d\\.\\d)(?:分)?(?![\\d.])")

/** 角标里的评分（采集站常把评分带在 remarks 里）。 */
fun scoreOf(remarks: String?): String? = remarks?.let { SCORE.find(it)?.groupValues?.get(1) }?.takeIf { (it.toFloatOrNull() ?: 0f) in 1f..10f }

/** remarks 去掉评分后的文字（「更新至 12 集」之类），评分单独展示时用。 */
fun remarksLabel(remarks: String?): String? = remarks?.replace(SCORE, "")?.replace("分", "")?.trim()?.takeIf(String::isNotEmpty)

@Composable
fun Poster(item: VodItem, modifier: Modifier, showRemarks: Boolean = true, oval: Boolean = false) {
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        if (item.vodPic.isNullOrBlank()) {
            if (oval) {
                Box(
                    Modifier.fillMaxSize().background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.tertiaryContainer))),
                    contentAlignment = Alignment.Center,
                ) { Text(item.vodName.take(1), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onPrimaryContainer) }
            } else {
                Icon(
                    if (item.isFolder) Icons.Rounded.Folder else Icons.Rounded.Movie, null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .45f),
                    modifier = Modifier.align(Alignment.Center).size(36.dp),
                )
            }
        } else {
            AsyncImage(model = item.vodPic, contentDescription = item.vodName, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        if (item.isFolder && !item.vodPic.isNullOrBlank()) {
            Icon(Icons.Rounded.Folder, null, tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp))
        }
        if (showRemarks) {
            val score = remember(item.vodRemarks) { scoreOf(item.vodRemarks) }
            if (score != null) {
                CornerBadge(
                    score, Color.Black.copy(alpha = .55f), Color(0xFFFFC857), BadgeTopEnd, Modifier.align(Alignment.TopEnd),
                    MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                )
            }
            val label = remember(item.vodRemarks) { remarksLabel(item.vodRemarks) }
            if (label != null) {
                Text(
                    label, color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().background(LabelScrim)
                        .padding(start = 8.dp, end = 8.dp, top = 14.dp, bottom = 5.dp).wrapContentWidth(Alignment.Start).widthIn(max = 160.dp),
                )
            }
        }
    }
}

/** 一组横排卡片之间的间距。 */
val CardSpacing = Arrangement.spacedBy(12.dp)
