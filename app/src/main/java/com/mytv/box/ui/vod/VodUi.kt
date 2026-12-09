package com.mytv.box.ui.vod

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.window.core.layout.WindowSizeClass
import coil3.compose.AsyncImage
import com.mytv.box.tvbox.VodItem
import com.mytv.box.tvbox.VodStyle
import com.mytv.box.ui.theme.LocalIsTv
import com.mytv.box.vod.SiteKind
import java.text.BreakIterator
import kotlin.math.abs

/** 窗口宽度档位（设计稿 adaptive.html）：紧凑 < 600 dp，中等 600–839，展开 ≥ 840。 */
enum class WidthClass { Compact, Medium, Expanded }

@Composable
fun widthClass(): WidthClass {
    val wsc = currentWindowAdaptiveInfo().windowSizeClass
    return when {
        wsc.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND) -> WidthClass.Expanded
        wsc.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND) -> WidthClass.Medium
        else -> WidthClass.Compact
    }
}

/**
 * 电视焦点三件套（设计稿 tv.html）：放大 1.08 倍、3 dp 白色描边、主色外发光；手机上获得焦点（键盘）时只加描边。
 * 放在可点击元素的外层：先 `tvFocus`，再 clickable / Card。
 *
 * 电视上外发光下面再垫一层同形状的底色：透明的列表行、文字按钮如果不垫，阴影的本影会从内容底下透出来，
 * 成了焦点框里一块发暗的矩形。海报卡片这类不透明的内容盖住底色，看不出差别。
 */
@Composable
fun Modifier.tvFocus(shape: Shape = RoundedCornerShape(12.dp), scale: Float = 1.08f): Modifier {
    val tv = LocalIsTv.current
    var focused by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (focused && tv) scale else 1f, label = "focusScale")
    val primary = MaterialTheme.colorScheme.primary
    val fill = MaterialTheme.colorScheme.surfaceContainerHighest
    return this
        .onFocusChanged { focused = it.hasFocus }
        .graphicsLayer { scaleX = s; scaleY = s }
        .then(
            if (focused) {
                Modifier
                    .shadow(if (tv) 18.dp else 0.dp, shape, ambientColor = primary, spotColor = primary)
                    .then(if (tv) Modifier.background(fill, shape) else Modifier)
                    .border(BorderStroke(3.dp, if (tv) Color.White else primary), shape)
            } else {
                Modifier
            },
        )
}

/** 站点首字头像（设计稿 S04）：曲奇形，颜色由 key 决定；[health] 右下角的测速圆点。 */
@Composable
fun SiteAvatar(name: String, key: String, size: Dp = 40.dp, health: Boolean? = null, modifier: Modifier = Modifier, image: String? = null) {
    val palette = avatarColors()
    val (bg, fg) = palette[abs(key.hashCode()) % palette.size]
    Box(modifier.size(size)) {
        Box(
            Modifier.fillMaxSize().clip(MaterialShapes.Cookie4Sided.toShape()).background(bg),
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
    if (style.isList) {
        val shape = RoundedCornerShape(12.dp)
        Row(
            modifier.fillMaxWidth().tvFocus(shape).clip(shape)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Poster(item, Modifier.width(120.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)), showRemarks = false)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.vodName, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val sub = subtitle ?: listOfNotNull(item.vodRemarks, item.vodYear).filter(String::isNotBlank).joinToString(" · ")
                if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        return
    }
    val shape: Shape = if (style.isOval) CircleShape else RoundedCornerShape(12.dp)
    Column(modifier, horizontalAlignment = if (style.isOval) Alignment.CenterHorizontally else Alignment.Start) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(style.ratio).tvFocus(shape).clip(shape)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        ) {
            Poster(item, Modifier.fillMaxSize(), showRemarks = !style.isOval, oval = style.isOval)
            if (badge != null) {
                Surface(color = MaterialTheme.colorScheme.error, shape = RoundedCornerShape(bottomEnd = 8.dp), modifier = Modifier.align(Alignment.TopStart)) {
                    Text(badge, color = MaterialTheme.colorScheme.onError, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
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
            val remarks = item.vodRemarks?.takeIf(String::isNotBlank)
            val score = scoreOf(remarks)
            if (score != null) {
                Surface(color = Color.Black.copy(alpha = .55f), shape = RoundedCornerShape(bottomStart = 8.dp), modifier = Modifier.align(Alignment.TopEnd)) {
                    Text(score, color = Color(0xFFFFC857), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
            val label = remarksLabel(remarks)
            if (label != null) {
                Box(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .62f)))),
                ) {
                    Text(
                        label, color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 14.dp, bottom = 5.dp).widthIn(max = 160.dp),
                    )
                }
            }
        }
    }
}

/** 一组横排卡片之间的间距。 */
val CardSpacing = Arrangement.spacedBy(12.dp)
