package com.github.mytv.box.ui.vod

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.PanelShape
import com.github.mytv.box.ui.theme.glass

/** 空状态 / 错误状态的配色（设计稿 S20：搜索用主色容器，错误用错误容器，媒体库与记录用第三色容器）。 */
enum class Tone { Primary, Error, Tertiary, Neutral }

/**
 * 设计稿 S20 的空状态：140 dp 的 Expressive 形状托住图标，一句标题、一句说明、最多两个操作。
 * 内容超出时可以滚动（横屏手机高度不够）。
 */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String? = null,
    modifier: Modifier = Modifier,
    tone: Tone = Tone.Primary,
    shape: RoundedPolygon = MaterialShapes.Cookie9Sided,
    primary: Pair<String, () -> Unit>? = null,
    secondary: Pair<String, () -> Unit>? = null,
    extra: (@Composable () -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    val tv = LocalIsTv.current
    val (bg, fg) = when (tone) {
        Tone.Primary -> c.primaryContainer to c.onPrimaryContainer
        Tone.Error -> c.errorContainer to c.onErrorContainer
        Tone.Tertiary -> c.tertiaryContainer to c.onTertiaryContainer
        Tone.Neutral -> c.surfaceContainerHighest to c.onSurfaceVariant
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val compactHeight = maxHeight < 420.dp
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 24.dp)
                .then(if (compactHeight || maxHeight == androidx.compose.ui.unit.Dp.Infinity) Modifier else Modifier.height(maxHeight - 48.dp)),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 手机上形状放大到 160 dp、标题 22 sp 粗体（设计稿 S20 v0.7）；电视保持 140 dp
            Box(
                Modifier.size(if (compactHeight) 96.dp else if (tv) 140.dp else 160.dp).clip(shape.toShape()).background(bg),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = fg, modifier = Modifier.size(if (compactHeight) 40.dp else if (tv) 56.dp else 64.dp)) }
            Spacer(Modifier.height(if (tv) 20.dp else 24.dp))
            Text(
                title, textAlign = TextAlign.Center,
                style = if (tv) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp, lineHeight = 28.sp),
                fontWeight = if (tv) null else FontWeight.Bold,
            )
            if (message != null) {
                Spacer(Modifier.height(8.dp))
                Text(message, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = c.onSurfaceVariant, modifier = Modifier.widthIn(max = 440.dp))
            }
            if (primary != null) {
                Spacer(Modifier.height(20.dp))
                Button(onClick = primary.second, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text(primary.first) }
            }
            if (secondary != null) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = secondary.second, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text(secondary.first) }
            }
            if (extra != null) {
                Spacer(Modifier.height(16.dp))
                extra()
            }
        }
    }
}

/** 列表末尾的行内错误（设计稿 S20「翻页失败」）：已加载的内容保留，错误只占一行。 */
@Composable
fun InlineError(title: String, detail: String?, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    // 手机：玻璃面板 + 错误色小圆标（设计稿 S20 v0.7）；电视保持错误容器色
    val tv = LocalIsTv.current
    val shape = RoundedCornerShape(if (tv) 16.dp else 24.dp)
    Surface(
        color = if (tv) MaterialTheme.colorScheme.errorContainer.copy(alpha = .6f) else Color.Transparent, shape = shape,
        modifier = modifier.fillMaxWidth().then(if (tv) Modifier else Modifier.glass(shape)),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (tv) {
                Icon(Icons.Rounded.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
            } else {
                Box(Modifier.size(36.dp).background(MaterialTheme.colorScheme.errorContainer, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FilledTonalButton(onClick = onRetry, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("重试")
            }
        }
    }
}

/** 断网横幅（设计稿 S20）：顶部一条，说明现在看的是缓存；网络恢复后自动消失。 */
@Composable
fun OfflineBanner(offline: Boolean, modifier: Modifier = Modifier, text: String = "网络已断开，下面是缓存的内容") {
    AnimatedVisibility(offline, enter = expandVertically(), exit = shrinkVertically(), modifier = modifier) {
        // 手机：错误容器色 70% 的玻璃胶囊条（设计稿 S20 v0.7）；电视保持反色横幅
        val tv = LocalIsTv.current
        Surface(
            color = if (tv) MaterialTheme.colorScheme.inverseSurface else MaterialTheme.colorScheme.errorContainer.copy(alpha = .7f),
            contentColor = if (tv) MaterialTheme.colorScheme.inverseOnSurface else MaterialTheme.colorScheme.onErrorContainer,
            shape = if (tv) RectangleShape else RoundedCornerShape(20.dp),
            modifier = if (tv) Modifier else Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (tv) 8.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.WifiOff, null, Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(text, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/**
 * 配置公告卡片（设计稿 S20）：次要容器色，「不再显示」与「知道了」。
 * 多条公告在卡片里左右滑动切换，右上角是分页点。
 */
@Composable
fun NoticeCard(title: String, notices: List<String>, onNever: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    if (notices.isEmpty()) return
    var index by remember(notices) { mutableIntStateOf(0) }
    var drag by remember { mutableFloatStateOf(0f) }
    val threshold = with(LocalDensity.current) { 40.dp.toPx() }
    // 手机：玻璃面板，图标与分页点取 secondary（设计稿 S20 v0.7）；电视保持次要容器色卡片
    val tv = LocalIsTv.current
    val color = if (tv) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.secondary
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (tv) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
            contentColor = if (tv) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
        ),
        shape = if (tv) CardDefaults.shape else PanelShape,
        modifier = modifier.fillMaxWidth().then(if (tv) Modifier else Modifier.glass(PanelShape)).pointerInput(notices) {
            detectHorizontalDragGestures(
                onDragStart = { drag = 0f },
                onDragEnd = {
                    if (drag <= -threshold) index = (index + 1) % notices.size
                    else if (drag >= threshold) index = (index - 1 + notices.size) % notices.size
                    drag = 0f
                },
            ) { _, amount -> drag += amount }
        },
    ) {
        Column(Modifier.padding(start = if (tv) 16.dp else 20.dp, end = 8.dp, top = if (tv) 14.dp else 18.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Campaign, null, tint = color)
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (notices.size > 1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        notices.indices.forEach { i ->
                            Box(
                                Modifier
                                    .size(width = 20.dp, height = 20.dp)
                                    .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { index = i },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    Modifier
                                        .width(if (i == index) 14.dp else 4.dp)
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(color.copy(alpha = if (i == index) 1f else .4f)),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
            AnimatedContent(index, label = "notice") { i ->
                Text(notices.getOrElse(i) { notices.first() }, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 8.dp))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onNever) { Text("不再显示") }
                TextButton(onClick = onClose) { Text("知道了") }
            }
        }
    }
}

/** 诊断信息（设计稿 S20）：请求地址、状态码、耗时……一键复制发给配置作者。 */
@Composable
fun DiagnosticsCard(lines: List<String>, modifier: Modifier = Modifier) {
    val clipboard = LocalClipboardManager.current
    val tv = LocalIsTv.current
    Card(
        colors = CardDefaults.cardColors(containerColor = if (tv) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent),
        shape = if (tv) CardDefaults.shape else PanelShape,
        modifier = modifier.fillMaxWidth().then(if (tv) Modifier else Modifier.glass(PanelShape)),
    ) {
        Column(Modifier.padding(start = if (tv) 16.dp else 20.dp, end = 4.dp, top = 8.dp, bottom = if (tv) 12.dp else 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("诊断信息", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { clipboard.setText(AnnotatedString(lines.joinToString("\n"))) }) {
                    Icon(Icons.Rounded.ContentCopy, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("复制")
                }
            }
            lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

// ------------------------------------------------------------------------------------- 骨架屏

/**
 * 骨架屏的流光：一条斜向高光从左往右扫过（设计稿 S20「加载中」）。同一屏的骨架块共用一个，一起扫。
 * 动画值只在绘制时读：读在组合里的话，加载期间每一帧都要把整个骨架重组一遍。
 */
class Shimmer internal constructor(base: Color, light: Color, private val progress: State<Float>) {
    private val brush = Brush.linearGradient(listOf(base, light, base), start = Offset.Zero, end = Offset(600f, 300f))

    internal fun draw(scope: DrawScope, corner: Dp) = with(scope) {
        val x = -600f + 1800f * progress.value
        translate(left = x) { drawRoundRect(brush, Offset(-x, 0f), size, CornerRadius(corner.toPx())) }
    }
}

@Composable
fun rememberShimmer(): Shimmer {
    // 手机上骨架也是半透明的玻璃色，透出后面的氛围底；电视保持实心
    val tv = LocalIsTv.current
    val base = MaterialTheme.colorScheme.surfaceContainerHigh.let { if (tv) it else it.copy(alpha = .5f) }
    val light = MaterialTheme.colorScheme.surfaceContainerHighest.let { if (tv) it else it.copy(alpha = .75f) }
    val progress = rememberInfiniteTransition(label = "shimmer")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart), label = "x")
    return remember(base, light, progress) { Shimmer(base, light, progress) }
}

@Composable
fun SkeletonBox(modifier: Modifier, shimmer: Shimmer = rememberShimmer(), corner: Int = 12) {
    Spacer(modifier.drawBehind { shimmer.draw(this, corner.dp) })
}

/** 海报网格的骨架。 */
@Composable
fun PosterGridSkeleton(modifier: Modifier = Modifier, columns: Int = 3, rows: Int = 3) {
    val shimmer = rememberShimmer()
    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        repeat(rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(columns) {
                    Column(Modifier.weight(1f)) {
                        SkeletonBox(Modifier.fillMaxWidth().aspectRatio(2f / 3f), shimmer)
                        Spacer(Modifier.height(8.dp))
                        SkeletonBox(Modifier.fillMaxWidth(0.7f).height(12.dp), shimmer, 6)
                    }
                }
            }
        }
    }
}

/** 首页骨架：Hero + 一行继续观看 + 一行推荐。 */
@Composable
fun HomeSkeleton(modifier: Modifier = Modifier, heroHeight: Int = 360) {
    val shimmer = rememberShimmer()
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SkeletonBox(Modifier.fillMaxWidth().height(heroHeight.dp), shimmer, 0)
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SkeletonBox(Modifier.width(96.dp).height(16.dp), shimmer, 6)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(2) { SkeletonBox(Modifier.weight(1f).aspectRatio(16f / 9f), shimmer) }
            }
            SkeletonBox(Modifier.width(120.dp).height(16.dp), shimmer, 6)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(3) { SkeletonBox(Modifier.weight(1f).aspectRatio(2f / 3f), shimmer) }
            }
        }
    }
}

/** 详情页骨架：海报 + 标题 + 按钮 + 选集。 */
@Composable
fun DetailSkeleton(modifier: Modifier = Modifier) {
    val shimmer = rememberShimmer()
    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row {
            SkeletonBox(Modifier.width(120.dp).aspectRatio(2f / 3f), shimmer)
            Spacer(Modifier.width(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SkeletonBox(Modifier.width(180.dp).height(24.dp), shimmer, 6)
                SkeletonBox(Modifier.width(140.dp).height(14.dp), shimmer, 6)
                SkeletonBox(Modifier.width(100.dp).height(14.dp), shimmer, 6)
                SkeletonBox(Modifier.width(150.dp).height(44.dp), shimmer, 22)
            }
        }
        SkeletonBox(Modifier.fillMaxWidth().height(14.dp), shimmer, 6)
        SkeletonBox(Modifier.fillMaxWidth(0.8f).height(14.dp), shimmer, 6)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { repeat(3) { SkeletonBox(Modifier.width(90.dp).height(32.dp), shimmer, 16) } }
        repeat(3) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { repeat(5) { SkeletonBox(Modifier.weight(1f).height(40.dp), shimmer, 10) } }
        }
    }
}

/** 列表骨架（历史、源中心）。 */
@Composable
fun ListSkeleton(modifier: Modifier = Modifier, rows: Int = 6) {
    val shimmer = rememberShimmer()
    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        repeat(rows) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SkeletonBox(Modifier.size(48.dp), shimmer, 24)
                Spacer(Modifier.width(14.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SkeletonBox(Modifier.width(180.dp).height(14.dp), shimmer, 6)
                    SkeletonBox(Modifier.width(120.dp).height(12.dp), shimmer, 6)
                }
            }
        }
    }
}

/** 品牌闪屏（设计稿 S01）：曲奇 4 形的「盒子」+ myBox 字标。冷启动读缓存的那一瞬显示。 */
@Composable
fun BrandMark(subtitle: String? = null, modifier: Modifier = Modifier, size: Int = 112) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(size.dp).clip(MaterialShapes.Cookie4Sided.toShape()).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.PlayArrow, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size((size * 0.5f).dp))
        }
        Spacer(Modifier.height(14.dp))
        Text("myBox", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onSurface)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
