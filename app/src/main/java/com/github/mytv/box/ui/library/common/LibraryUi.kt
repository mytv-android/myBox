package com.github.mytv.box.ui.library.common

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ChipColors
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.mytv.box.AppContainer
import com.github.mytv.box.media.MediaFileRef
import com.github.mytv.box.ui.components.AmbientScaffold
import com.github.mytv.box.ui.components.GlassFieldShape
import com.github.mytv.box.ui.components.GlassPanel
import com.github.mytv.box.ui.components.glassFieldColors
import com.github.mytv.box.ui.theme.AmbientShade
import com.github.mytv.box.ui.theme.FilmTitleXlStyle
import com.github.mytv.box.ui.theme.GlassLevel
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.PanelShape
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.theme.glass
import com.github.mytv.box.ui.theme.glassSegment
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// ---------------------------------------------------------------------------------------------
// 媒体库各页面共用的小组件：焦点样式（电视三件套）、卡片、列表行、标签、格式化、双栏。
// ---------------------------------------------------------------------------------------------

/** 电视安全区（设计稿 5：四周 48 × 27 dp）。手机上只留常规边距。 */
@Composable
fun screenPadding(): PaddingValues = if (LocalIsTv.current) PaddingValues(horizontal = 48.dp, vertical = 27.dp) else PaddingValues(16.dp)

@Composable
fun horizontalGutter(): Dp = if (LocalIsTv.current) 48.dp else 16.dp

/**
 * 焦点样式：电视上放大 1.08 倍 + 3 dp 白色描边 + 主色外发光（三件套，不只靠颜色）；
 * 手机 / 平板（键盘或方向键导航时）只加主色描边。
 */
@Composable
fun Modifier.focusRing(interaction: MutableInteractionSource, shape: Shape = RoundedCornerShape(12.dp)): Modifier {
    val focused by interaction.collectIsFocusedAsState()
    val tv = LocalIsTv.current
    val scale by animateFloatAsState(if (focused && tv) 1.08f else 1f, label = "focusScale")
    val glow = MaterialTheme.colorScheme.primary
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .then(if (focused && tv) Modifier.shadow(16.dp, shape, ambientColor = glow, spotColor = glow) else Modifier)
        .then(if (focused) Modifier.border(3.dp, if (tv) Color.White else glow, shape) else Modifier)
}

/** 可点击、可长按、带焦点样式的容器。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FocusBox(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    shape: Shape = RoundedCornerShape(12.dp),
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .focusRing(interaction, shape)
            .clip(shape)
            .combinedClickable(interactionSource = interaction, indication = androidx.compose.foundation.LocalIndication.current, onClick = onClick, onLongClick = onLongClick),
    ) { content() }
}

/** 海报卡片（2:3）：角标、进度条、新标记、副标题。 */
@Composable
fun MediaPosterCard(
    title: String,
    image: Any?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    badge: String? = null,
    topBadge: String? = null,
    progress: Float? = null,
    played: Boolean = false,
    aspect: Float = 2f / 3f,
    placeholder: ImageVector = Icons.Rounded.Movie,
    onLongClick: (() -> Unit)? = null,
) {
    val tv = LocalIsTv.current
    Column(modifier) {
        // 手机（设计稿 `.c7-wall .card`）：海报 16 dp 圆角，片名 500 / 14 sp；电视保持 12 dp
        FocusBox(onClick = onClick, onLongClick = onLongClick, shape = RoundedCornerShape(if (tv) 12.dp else 16.dp), modifier = Modifier.fillMaxWidth().aspectRatio(aspect)) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                Icon(placeholder, null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .4f), modifier = Modifier.align(Alignment.Center).size(36.dp))
                if (image != null) AsyncImage(model = image, contentDescription = title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                if (badge != null) CornerBadge(badge, Modifier.align(Alignment.TopEnd))
                if (topBadge != null) CornerBadge(topBadge, Modifier.align(Alignment.TopStart), container = MaterialTheme.colorScheme.primary, content = MaterialTheme.colorScheme.onPrimary)
                if (played) CornerBadge("已看", Modifier.align(Alignment.BottomEnd))
                if (progress != null && progress > 0f) {
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp),
                        drawStopIndicator = {},
                        gapSize = 0.dp,
                    )
                }
            }
        }
        Text(
            title, maxLines = if (subtitle == null) 2 else 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = if (tv) 6.dp else 8.dp, start = 2.dp, end = 2.dp),
            style = if (tv) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
        )
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
        }
    }
}

@Composable
fun CornerBadge(
    text: String,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = .92f),
    content: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    Surface(color = container, contentColor = content, shape = RoundedCornerShape(6.dp), modifier = modifier.padding(6.dp)) {
        Text(text, style = MaterialTheme.typography.labelSmall, maxLines = 1, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

/**
 * 列表行：电视上获得焦点时反色（浅底深字，设计稿 5「反色」）；[dimmed] 用于不能播的文件。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FocusListRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    selected: Boolean = false,
    dimmed: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val tv = LocalIsTv.current
    val inverted = focused && tv
    val container = when {
        inverted -> MaterialTheme.colorScheme.onSurface
        selected -> MaterialTheme.colorScheme.secondaryContainer
        else -> Color.Transparent
    }
    val contentColor = when {
        inverted -> MaterialTheme.colorScheme.surface
        selected -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    // 手机（设计稿 v0.7 `.li`）：行高 60 dp 起，放在玻璃面板里，左右 20 dp；电视保持原来的反色行
    val shape = RoundedCornerShape(if (tv) 14.dp else 20.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .then(if (focused && !tv) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .background(container)
            .combinedClickable(interactionSource = interaction, indication = androidx.compose.foundation.LocalIndication.current, onClick = onClick, onLongClick = onLongClick)
            .then(if (tv) Modifier else Modifier.heightIn(min = Space.RowMin))
            .padding(horizontal = if (tv) 12.dp else 18.dp, vertical = if (tv) 14.dp else 10.dp)
            .graphicsLayer { alpha = if (dimmed && !focused) .55f else 1f },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (tv) 14.dp else 16.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            if (leading != null) Box(Modifier.size(if (tv) 40.dp else 44.dp), contentAlignment = Alignment.Center) { leading() }
            Column(Modifier.weight(1f)) {
                Text(
                    title, maxLines = 2, overflow = TextOverflow.Ellipsis, color = contentColor,
                    style = if (tv) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
                )
                if (subtitle != null) {
                    Text(
                        subtitle, maxLines = 2, overflow = TextOverflow.Ellipsis, color = contentColor.copy(alpha = .72f),
                        style = if (tv) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    )
                }
            }
            if (trailing != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { trailing() }
        }
    }
}

/**
 * 分组标题。手机是设计稿 v0.7 的 `.c7-h`（600 / 15 sp，上方留 22 dp），压在氛围底上、玻璃面板之前；
 * 电视保持原来的 titleMedium。
 */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    val tv = LocalIsTv.current
    Row(
        modifier.fillMaxWidth().padding(top = if (tv) 12.dp else 22.dp, bottom = if (tv) 6.dp else 10.dp, start = if (tv) 0.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = if (tv) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, lineHeight = 22.sp, letterSpacing = .1.sp),
            fontWeight = FontWeight.SemiBold,
        )
        action?.invoke()
    }
}

/** 注脚（设计稿 `.c7-note`：13 / 19 sp，onSurfaceVariant）。 */
@Composable
fun Note(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 19.sp), color = color, modifier = modifier)
}

/** 字段来源小标签：颜色固定，不随封面变（S21：NFO 灰、TMDB 青、豆瓣绿、Bangumi 粉）。 */
@Composable
fun SourceTag(text: String, modifier: Modifier = Modifier) {
    val color = when (text.uppercase()) {
        "NFO" -> Color(0xFF757575)
        "TMDB" -> Color(0xFF00838F)
        "豆瓣" -> Color(0xFF2E7D32)
        "BANGUMI" -> Color(0xFFD81B60)
        "IMDB" -> Color(0xFFB28704)
        else -> MaterialTheme.colorScheme.primary
    }
    Surface(color = color.copy(alpha = .14f), contentColor = color, shape = RoundedCornerShape(6.dp), border = BorderStroke(1.dp, color.copy(alpha = .4f)), modifier = modifier) {
        Text(text, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp))
    }
}

@Composable
fun LockMark(modifier: Modifier = Modifier) {
    Icon(Icons.Rounded.Lock, "已锁定", tint = MaterialTheme.colorScheme.tertiary, modifier = modifier.size(16.dp))
}

/**
 * 字母头像（服务器、站点首字）。手机上可以传 Material 形状（设计稿 2.3：Emby 四叶、位置拱形，
 * 见 [com.github.mytv.box.ui.vod.SiteAvatarShapes]）；电视保持圆形。
 */
@Composable
fun LetterAvatar(
    text: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    container: Color = MaterialTheme.colorScheme.primaryContainer,
    image: Any? = null,
    shape: Shape = CircleShape,
    contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
) {
    val clip = if (LocalIsTv.current) CircleShape else shape
    Box(modifier.size(size).clip(clip).background(container), contentAlignment = Alignment.Center) {
        Text(
            text.take(2), color = contentColor, fontWeight = if (size >= 56.dp) FontWeight.Bold else FontWeight.SemiBold,
            style = when {
                size >= 80.dp -> MaterialTheme.typography.headlineMedium
                size >= 56.dp -> MaterialTheme.typography.titleLarge
                else -> MaterialTheme.typography.titleSmall
            },
        )
        if (image != null) AsyncImage(model = image, contentDescription = text, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/**
 * 页面骨架（设计稿 v0.7 2.6「大标题与玻璃面板」）：手机上背后铺氛围底（[ambient] 是封面地址，空的时候是品牌色网格），
 * 34 sp 大标题随滚动折叠，操作按钮用 [PageAction]；电视保持原来的不透明小标题栏（标题下带副标题）。
 * 内容拿到的 padding 已含顶栏高度，列表用 contentPadding 接上，滚动时内容从大标题下面穿过。
 */
@Composable
fun LibraryPage(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    ambient: String? = null,
    shade: AmbientShade = AmbientShade.Normal,
    actions: @Composable RowScope.() -> Unit = {},
    topBar: (@Composable () -> Unit)? = null,
    bottomBar: @Composable () -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    if (!LocalIsTv.current) {
        AmbientScaffold(
            title = title,
            modifier = modifier,
            subtitle = subtitle,
            back = onBack,
            ambient = ambient,
            shade = shade,
            actions = {
                actions()
                Spacer(Modifier.width(8.dp))
            },
            topBar = topBar,
            bottomBar = bottomBar,
            snackbarHost = snackbarHost,
            floatingActionButton = floatingActionButton,
            content = content,
        )
        return
    }
    Scaffold(
        modifier = modifier,
        topBar = topBar ?: {
            TopAppBar(
                title = {
                    Column {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = { if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回") } },
                actions = actions,
            )
        },
        bottomBar = bottomBar,
        snackbarHost = snackbarHost,
        floatingActionButton = floatingActionButton,
    ) { padding -> content(padding) }
}

/** 页面内容的列表边距：手机左右 16 dp、底部多留一段，电视沿用安全区。 */
@Composable
fun pageListPadding(padding: PaddingValues, extraTop: Dp = 8.dp): PaddingValues {
    val tv = LocalIsTv.current
    return PaddingValues(
        start = if (tv) 48.dp else 16.dp,
        end = if (tv) 48.dp else 16.dp,
        top = padding.calculateTopPadding() + (if (tv) 16.dp else extraTop),
        bottom = padding.calculateBottomPadding() + (if (tv) 27.dp else Space.Section + 8.dp),
    )
}

// ------------------------------------------------------------------------- v0.7 手机上的玻璃件
// 下面这些只改手机：电视上全部退回原来的样子（透明列、描边输入框、默认的 chip 颜色）。

/** 玻璃分组面板（设计稿 `.group-card.glass`，28 dp 圆角）；电视上是原来的透明列。 */
@Composable
fun LibPanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    if (LocalIsTv.current) Column(modifier.fillMaxWidth(), content = content) else GlassPanel(modifier, content = content)
}

/**
 * 列表里连续的几行拼成一张玻璃面板（[com.github.mytv.box.ui.components.GlassGroupItem] 的媒体库版）：
 * 分隔线从 [FocusListRow] 的文字起头处开始（[dividerStart]，有图标时 78 dp）；电视上不加面板也不画线。
 */
@Composable
fun LibGroupItem(index: Int, count: Int, modifier: Modifier = Modifier, dividerStart: Dp = 78.dp, content: @Composable ColumnScope.() -> Unit) {
    val tv = LocalIsTv.current
    Column(modifier.fillMaxWidth().then(if (tv) Modifier else Modifier.glassSegment(index, count))) {
        if (!tv && index > 0) LibDivider(dividerStart)
        content()
    }
}

/** 玻璃面板里两行之间的细线（35% 透明）；电视上不画。 */
@Composable
fun LibDivider(start: Dp = 78.dp) {
    if (LocalIsTv.current) return
    HorizontalDivider(Modifier.padding(start = start, end = 20.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .35f))
}

/** 手机上取 [dp]，电视上是 0：只在手机上多出来的边距。 */
@Composable
fun phoneDp(dp: Dp): Dp = if (LocalIsTv.current) 0.dp else dp

/**
 * 列表行左边的图标：手机上放进 44 dp 的圆角方块（设计稿 `.f-ic`，14 dp 圆角、着色底），电视保持裸图标。
 * [container] / [content] 为空时用 10% 的前景色作底。
 */
@Composable
fun ListIcon(icon: ImageVector, container: Color? = null, content: Color? = null, contentDescription: String? = null) {
    if (LocalIsTv.current) {
        Icon(icon, contentDescription)
        return
    }
    val fg = content ?: LocalContentColor.current
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(container ?: fg.copy(alpha = .1f)),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription, tint = fg, modifier = Modifier.size(24.dp)) }
}

/**
 * 页面列表的外边距：手机上 [padding] 放进 contentPadding，内容从大标题下面穿过，底部多留一段；
 * 电视返回 [tv]（列表自己先用 [pageInset] 让出顶栏，保持原来的样子）。
 */
@Composable
fun pagePadding(padding: PaddingValues, tv: PaddingValues, phoneHorizontal: Dp = 16.dp): PaddingValues =
    if (LocalIsTv.current) tv else PaddingValues(
        start = phoneHorizontal, end = phoneHorizontal,
        top = padding.calculateTopPadding() + 8.dp,
        bottom = padding.calculateBottomPadding() + Space.Section + 8.dp,
    )

/** 配合 [pagePadding]：电视上先让出顶栏（原来的 `padding(padding)`），手机上不让，交给 contentPadding。 */
@Composable
fun Modifier.pageInset(padding: PaddingValues): Modifier = if (LocalIsTv.current) this.padding(padding) else this

/** 大图遮罩（设计稿 `.hero-bd` 的 mask-image）：上半不透明，往下渐隐，底边全透明。 */
private val HeroFadeMask = Brush.verticalGradient(0f to Color.Black, .5f to Color.Black, .78f to Color.Black.copy(alpha = .5f), 1f to Color.Transparent)

/** 大图顶上护住状态栏的一层黑（设计稿 `.hero-bd::after`）。 */
private val HeroTopShade = Brush.verticalGradient(0f to Color.Black.copy(alpha = .32f), .22f to Color.Transparent)

/**
 * 详情页的清晰大图（设计稿 `.hero-bd`）：压在氛围底上，下缘用 alpha 遮罩融进去，没有硬边。
 * 浅色主题在下半段垫一层表面色，压在上面的深色字才看得清。只在手机上用。
 */
@Composable
fun HeroImage(image: Any?, modifier: Modifier = Modifier) {
    val surface = MaterialTheme.colorScheme.surface
    val light = surface.luminance() >= .5f
    Box(
        modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(HeroFadeMask, blendMode = BlendMode.DstIn)
            },
    ) {
        if (image != null) AsyncImage(image, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(HeroTopShade))
        if (light) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.3f to Color.Transparent, 1f to surface.copy(alpha = .72f))))
    }
}

/**
 * 压在大图上的片名（设计稿 `.film-xl`，宋体 900，这里缩到 34 sp）：深色主题白字带柔和投影，
 * 浅色主题换成 onSurface、去掉投影。
 */
@Composable
fun heroTitleStyle(): TextStyle {
    val c = MaterialTheme.colorScheme
    val base = FilmTitleXlStyle.copy(fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = .4.sp)
    return if (c.surface.luminance() >= .5f) base.copy(color = c.onSurface, shadow = null) else base
}

/** 手机上铺一层玻璃（[shape] 圆角）；电视上原样不变。 */
@Composable
fun Modifier.phoneGlass(shape: Shape = PanelShape, level: GlassLevel = GlassLevel.Regular): Modifier =
    if (LocalIsTv.current) this else this.glass(shape, level)

/** 手机上换成透明（让外层的玻璃透出来），电视上用原来的颜色。 */
@Composable
fun tvOr(color: Color): Color = if (LocalIsTv.current) color else Color.Transparent

/**
 * 输入框：手机是玻璃填充式（设计稿 `.app.v7 .field`：标签放在框内、22 dp 圆角、没有下划线），
 * 电视保持原来的描边输入框（[tvShape] 为空时是默认圆角）。
 */
@Composable
fun LibTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    tvShape: Shape? = null,
) {
    if (LocalIsTv.current) {
        OutlinedTextField(
            value = value, onValueChange = onValueChange, modifier = modifier, enabled = enabled, readOnly = readOnly,
            label = label, placeholder = placeholder, leadingIcon = leadingIcon, trailingIcon = trailingIcon,
            supportingText = supportingText, isError = isError, visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions, keyboardActions = keyboardActions, singleLine = singleLine,
            maxLines = maxLines, minLines = minLines, shape = tvShape ?: OutlinedTextFieldDefaults.shape,
        )
    } else {
        TextField(
            value = value, onValueChange = onValueChange, modifier = modifier, enabled = enabled, readOnly = readOnly,
            label = label, placeholder = placeholder, leadingIcon = leadingIcon, trailingIcon = trailingIcon,
            supportingText = supportingText, isError = isError, visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions, keyboardActions = keyboardActions, singleLine = singleLine,
            maxLines = maxLines, minLines = minLines, shape = GlassFieldShape, colors = glassFieldColors(),
        )
    }
}

/**
 * 分段选择（设计稿 `.b7-seg`）：44 dp 的玻璃胶囊，选中项是反色块（onSurface 底、surface 字）。
 * 只在手机上用，电视保持 M3 的分段按钮。[fill] 为真时各段平分宽度。
 */
@Composable
fun GlassSegmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    icons: List<ImageVector?>? = null,
    fill: Boolean = false,
) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier.height(44.dp).glass(RoundedCornerShape(22.dp)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            val shape = RoundedCornerShape(18.dp)
            val color = if (on) c.surface else c.onSurface
            Row(
                (if (fill) Modifier.weight(1f) else Modifier).fillMaxHeight().clip(shape)
                    .background(if (on) c.onSurface else Color.Transparent)
                    .selectable(selected = on, role = Role.Tab, onClick = { onSelect(i) })
                    .padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                icons?.getOrNull(i)?.let { Icon(it, null, Modifier.size(18.dp), tint = color) }
                Text(
                    label, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                )
            }
        }
    }
}

/**
 * 页签胶囊（设计稿 `.tabs.pills.a7-pills`）：一行可横向滑动的胶囊，未选中是 42% 的半透明底，选中项反色。
 * 只在手机上用，电视保持 M3 页签。
 */
@Composable
fun GlassPills(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = Space.Page),
) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            val shape = RoundedCornerShape(20.dp)
            Text(
                label, maxLines = 1,
                color = if (on) c.surface else c.onSurface,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, lineHeight = 20.sp),
                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                modifier = Modifier.clip(shape)
                    .background(if (on) c.onSurface else c.surfaceContainerHighest.copy(alpha = .42f))
                    .selectable(selected = on, role = Role.Tab, onClick = { onSelect(i) })
                    .padding(horizontal = 18.dp, vertical = 9.dp),
            )
        }
    }
}

/** 筛选 chip 的颜色（设计稿 `.app.v7 .chip`：未选中是 45% 的半透明底、没有描边，选中 secondaryContainer）。 */
@Composable
fun glassChipColors(): SelectableChipColors {
    if (LocalIsTv.current) return FilterChipDefaults.filterChipColors()
    val c = MaterialTheme.colorScheme
    return FilterChipDefaults.filterChipColors(containerColor = c.surfaceContainerHighest.copy(alpha = .45f), selectedContainerColor = c.secondaryContainer)
}

/** 筛选 chip 的描边：手机上去掉，电视保持默认。 */
@Composable
fun glassChipBorder(selected: Boolean, enabled: Boolean = true): BorderStroke? =
    if (LocalIsTv.current) FilterChipDefaults.filterChipBorder(enabled = enabled, selected = selected) else null

/** 动作 chip 的颜色：手机上是 45% 的半透明底。 */
@Composable
fun glassAssistChipColors(): ChipColors {
    if (LocalIsTv.current) return AssistChipDefaults.assistChipColors()
    return AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .45f))
}

/** 动作 chip 的描边：手机上去掉，电视保持默认。 */
@Composable
fun glassAssistChipBorder(enabled: Boolean = true): BorderStroke? =
    if (LocalIsTv.current) AssistChipDefaults.assistChipBorder(enabled = enabled) else null

/**
 * 列表 + 详情双栏（adaptive 规范）：宽度 ≥ 840 dp 时左右分栏；折叠屏书本姿态时分栏线对齐铰链；
 * 窄屏只显示一栏（[showDetail] 为真时显示详情）。
 */
@Composable
fun ListDetailPanes(
    showDetail: Boolean,
    modifier: Modifier = Modifier,
    listFraction: Float = .5f,
    list: @Composable () -> Unit,
    detail: @Composable () -> Unit,
) {
    val info = currentWindowAdaptiveInfo()
    val hinge = info.windowPosture.hingeList.firstOrNull { it.isVertical && it.isSeparating }
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp || hinge != null
        if (!wide) {
            if (showDetail) detail() else list()
            return@BoxWithConstraints
        }
        val total = with(density) { maxWidth.toPx() }
        val split = hinge?.let { (it.bounds.left / total).coerceIn(.25f, .75f) } ?: listFraction
        val hingeWidth = hinge?.let { with(density) { (it.bounds.right - it.bounds.left).toDp() } } ?: 0.dp
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxHeight().weight(split)) { list() }
            if (hingeWidth > 0.dp) Spacer(Modifier.width(hingeWidth)) else Box(Modifier.fillMaxHeight().width(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
            Box(Modifier.fillMaxHeight().weight(1f - split)) { detail() }
        }
    }
}

/** 窗口够宽（≥ 840 dp）或折叠屏书本姿态时为真：列表 + 详情双栏。 */
@Composable
fun isTwoPane(): Boolean {
    val info = currentWindowAdaptiveInfo()
    if (info.windowPosture.hingeList.any { it.isVertical && it.isSeparating }) return true
    val size = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    return with(density) { size.width.toDp() } >= 840.dp
}

/** 网格列宽：电视、平板、手机。 */
@Composable
fun posterMinWidth(): Dp = if (LocalIsTv.current) 150.dp else 112.dp

/** 读位置里的图片（poster.jpg）：先换成本地服务能打开的地址再交给 Coil。 */
@Composable
fun rememberRefImage(container: AppContainer, ref: MediaFileRef?, url: String? = null): Any? {
    val resolved by produceState<Any?>(url, ref, url) {
        value = if (ref != null) container.media.drives.imageUrl(ref) ?: url else url
    }
    return resolved
}

@Composable
fun EmptyHint(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 480.dp))
    }
}

// ------------------------------------------------------------------------------------ 格式化

object Fmt {
    /** 1:12:40 / 21:05。 */
    fun clock(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = total % 3600 / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    /** 「剩 34 分」「剩 1 小时 05 分」。 */
    fun remaining(ms: Long): String {
        val min = (ms / 60_000).coerceAtLeast(1)
        return if (min >= 60) "剩 ${min / 60} 小时 %02d 分".format(min % 60) else "剩 $min 分"
    }

    /** 「2 小时 16 分」「48 分钟」。 */
    fun runtime(minutes: Int): String = if (minutes >= 60) "${minutes / 60} 小时 ${minutes % 60} 分" else "$minutes 分钟"

    fun size(bytes: Long): String = when {
        bytes < 0 -> ""
        bytes >= 1L shl 40 -> "%.1f TB".format(bytes / (1L shl 40).toDouble())
        bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
        bytes >= 1L shl 20 -> "%.1f MB".format(bytes / (1L shl 20).toDouble())
        bytes >= 1L shl 10 -> "%d KB".format(bytes / (1L shl 10))
        else -> "$bytes B"
    }

    fun dateTime(ms: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ms))

    /** 「刚刚」「今天 18:20」「昨天 18:20」「11 月 12 日」。 */
    fun relative(ms: Long, now: Long = System.currentTimeMillis()): String {
        if (ms <= 0) return "从未"
        if (now - ms < 60_000) return "刚刚"
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        val today = Calendar.getInstance().apply { timeInMillis = now }
        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))
        val dayDiff = (today.get(Calendar.YEAR) - c.get(Calendar.YEAR)) * 366 + today.get(Calendar.DAY_OF_YEAR) - c.get(Calendar.DAY_OF_YEAR)
        return when (dayDiff) {
            0 -> "今天 $time"
            1 -> "昨天 $time"
            else -> SimpleDateFormat("M 月 d 日", Locale.getDefault()).format(Date(ms))
        }
    }
}
