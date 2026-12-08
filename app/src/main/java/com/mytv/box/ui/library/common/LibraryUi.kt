package com.mytv.box.ui.library.common

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mytv.box.AppContainer
import com.mytv.box.media.MediaFileRef
import com.mytv.box.ui.theme.LocalIsTv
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
    Column(modifier) {
        FocusBox(onClick = onClick, onLongClick = onLongClick, modifier = Modifier.fillMaxWidth().aspectRatio(aspect)) {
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
        Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = if (subtitle == null) 2 else 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp))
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
    val shape = RoundedCornerShape(if (tv) 14.dp else 12.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .then(if (focused && !tv) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .background(container)
            .combinedClickable(interactionSource = interaction, indication = androidx.compose.foundation.LocalIndication.current, onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 12.dp, vertical = if (tv) 14.dp else 10.dp)
            .graphicsLayer { alpha = if (dimmed && !focused) .55f else 1f },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            if (leading != null) Box(Modifier.size(if (tv) 40.dp else 36.dp), contentAlignment = Alignment.Center) { leading() }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, color = contentColor)
                if (subtitle != null) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, color = contentColor.copy(alpha = .72f))
                }
            }
            if (trailing != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { trailing() }
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        action?.invoke()
    }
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

/** 圆形字母头像（服务器、站点首字）。 */
@Composable
fun LetterAvatar(text: String, modifier: Modifier = Modifier, size: Dp = 40.dp, container: Color = MaterialTheme.colorScheme.primaryContainer, image: Any? = null) {
    Box(modifier.size(size).clip(CircleShape).background(container), contentAlignment = Alignment.Center) {
        Text(text.take(2), style = if (size >= 56.dp) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
        if (image != null) AsyncImage(model = image, contentDescription = text, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** 页面骨架：顶栏 + 返回（电视上返回键即可，不画返回按钮也能用）。 */
@Composable
fun LibraryPage(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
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
    ) { padding -> content(padding) }
}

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
