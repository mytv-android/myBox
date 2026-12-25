package com.github.mytv.box.ui.player

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.github.mytv.box.ui.theme.GlassLevel
import com.github.mytv.box.ui.theme.glassColor
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import com.github.mytv.box.data.AspectMode
import com.github.mytv.box.data.DanmakuArea
import com.github.mytv.box.data.DanmakuPrefs
import com.github.mytv.box.data.DecoderMode
import com.github.mytv.box.data.ExternalPlayer
import com.github.mytv.box.data.ParseStat
import com.github.mytv.box.data.PlaybackKernel
import com.github.mytv.box.data.RenderMode
import com.github.mytv.box.tvbox.Episode
import com.github.mytv.box.tvbox.Parse
import com.github.mytv.box.tvbox.ParseResolver
import com.github.mytv.box.tvbox.PlayLine
import com.github.mytv.box.tvbox.Quality
import com.github.mytv.box.tvbox.danmaku.DanmakuMatch
import com.github.mytv.box.ui.theme.LocalIsTv
import java.util.Locale
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------------------------
// 右侧面板（设计稿 S10）：选集、线路与解析、画质倍速画面、字幕音轨与画面轨、弹幕、更多。
// 压暗的 thick 材质，画面在后面继续播放；电视上同一套内容改成焦点操作。竖屏播放页把同样的内容放在画面下方。
// ---------------------------------------------------------------------------------------------

enum class PlayerPanel { Episodes, Lines, Quality, Subtitle, Danmaku, Info, More, Cast }

/**
 * 面板内容的配色。默认是压在画面上的白字（右侧面板、直播设置，设计稿 S10 `.pl-panel`）；
 * 竖屏播放页把同样的内容放在氛围底上（[ambientPanelInk]），换成主题前景色与玻璃色。电视上保持原来的取值。
 */
@Immutable
data class PanelInk(
    val fg: Color,
    val dim: Color,
    /** Chip、小按钮的底色。 */
    val chip: Color,
    /** 开关行、轨道行、线路行的底色。 */
    val row: Color,
    /** 集数格子的底色。 */
    val cell: Color,
    val selected: Color,
    val onSelected: Color,
    /** 文字按钮（发送、换一个）的强调色。 */
    val accent: Color,
    val error: Color,
)

val LocalPanelInk = staticCompositionLocalOf<PanelInk?> { null }

@Composable
fun panelInk(): PanelInk {
    LocalPanelInk.current?.let { return it }
    val c = MaterialTheme.colorScheme
    if (LocalIsTv.current) {
        return PanelInk(
            fg = Color.White, dim = OnVideoDim, chip = Color.White.copy(alpha = .06f), row = Color.White.copy(alpha = .05f),
            cell = Color.White.copy(alpha = .08f), selected = c.primaryContainer, onSelected = c.onPrimaryContainer,
            accent = c.inversePrimary, error = Color(0xFFF28B82),
        )
    }
    val dark = c.surface.luminance() < .5f
    val accent = onVideoAccent()
    return PanelInk(
        fg = Color.White, dim = OnVideoDim, chip = Color.White.copy(alpha = .12f), row = Color.White.copy(alpha = .08f),
        cell = Color.White.copy(alpha = .1f), selected = accent, onSelected = if (dark) c.onPrimary else c.onPrimaryContainer,
        accent = accent, error = Color(0xFFF28B82),
    )
}

/** 氛围底上的面板配色（竖屏播放页画面下方）：主题前景色 + 玻璃底，选中取主色。 */
@Composable
fun ambientPanelInk(): PanelInk {
    val c = MaterialTheme.colorScheme
    return PanelInk(
        fg = c.onSurface, dim = c.onSurfaceVariant, chip = glassColor(GlassLevel.Regular), row = glassColor(GlassLevel.Thin),
        cell = glassColor(GlassLevel.Regular), selected = c.primary, onSelected = c.onPrimary, accent = c.primary, error = c.error,
    )
}

/** 选项行的形状：手机上 16 dp，选中后变成更圆的 25 dp（设计稿 2.3 形变）；电视保持 14 dp。 */
@Composable
private fun rowShape(selected: Boolean): RoundedCornerShape =
    if (LocalIsTv.current) RoundedCornerShape(14.dp) else RoundedCornerShape(if (selected) 25.dp else 16.dp)

/** 面板外壳：标题、副标题（片名，第 N 集）、关闭；内容可滚动，超出时底部渐隐。 */
@Composable
fun SidePanel(
    title: String,
    subtitle: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tv = LocalIsTv.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (tv) runCatching { focus.requestFocus() } }
    if (tv) {
        Surface(modifier.fillMaxHeight().width(440.dp), color = Color(0xF0141518), contentColor = Color.White) {
            Column(Modifier.fillMaxSize().padding(top = 27.dp)) {
                Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = OnVideoDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Box(Modifier.weight(1f)) {
                    Column(
                        Modifier.fillMaxSize().focusRequester(focus).focusGroup().verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        content = content,
                    )
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(28.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF0141518)))))
                }
            }
        }
        return
    }
    // 手机：四边留出 12 dp 画面的 regular 玻璃抽屉（设计稿 S10 `.pl-panel`：圆角 32、标题 22 sp）
    Box(modifier.fillMaxHeight().padding(12.dp).width(404.dp).videoGlass(VideoPanelShape, VideoTint.Regular)) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Column(Modifier.fillMaxSize().padding(top = 18.dp)) {
                Row(Modifier.padding(start = 22.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp), fontWeight = FontWeight.Bold)
                        if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = OnVideoDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClose, Modifier.size(40.dp).background(Color.White.copy(alpha = .12f), CircleShape)) {
                        Icon(Icons.Rounded.Close, "关闭", Modifier.size(20.dp))
                    }
                }
                Column(
                    Modifier.weight(1f).fillMaxWidth().fadingBottom(48.dp)
                        .focusRequester(focus).focusGroup().verticalScroll(rememberScrollState())
                        .padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 36.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    content = content,
                )
            }
        }
    }
}

/** 内容在底部 [height]（和顶部 [top]）内渐隐（只改透明度，不在玻璃上叠色块）。 */
fun Modifier.fadingBottom(height: Dp, top: Dp = 0.dp): Modifier = this
    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    .drawWithContent {
        drawContent()
        val h = height.toPx().coerceAtMost(size.height)
        drawRect(
            Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - h, endY = size.height),
            topLeft = Offset(0f, size.height - h), size = Size(size.width, h), blendMode = BlendMode.DstIn,
        )
        val t = top.toPx().coerceAtMost(size.height)
        if (t > 0f) {
            drawRect(
                Brush.verticalGradient(listOf(Color.Transparent, Color.Black), startY = 0f, endY = t),
                size = Size(size.width, t), blendMode = BlendMode.DstIn,
            )
        }
    }

@Composable
fun SectionTitle(text: String, trailing: (@Composable () -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = panelInk().dim)
        trailing?.invoke()
    }
}

/** 一排可选项（FilterChip，电视上可聚焦）。手机上 36 dp 圆角方块，选中后变成主色胶囊（设计稿 S10 `.pl-chip`）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChoiceChips(options: List<T>, selected: T?, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier, error: (T) -> Boolean = { false }) {
    val ink = panelInk()
    val tv = LocalIsTv.current
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            val isSelected = o == selected
            val colors = FilterChipDefaults.filterChipColors(
                labelColor = if (error(o)) ink.error else ink.fg,
                containerColor = ink.chip,
                selectedContainerColor = ink.selected,
                selectedLabelColor = ink.onSelected,
                selectedLeadingIconColor = ink.onSelected,
            )
            if (tv) {
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelect(o) },
                    label = { Text(label(o)) },
                    leadingIcon = if (isSelected) ({ Icon(Icons.Rounded.Check, null, Modifier.size(16.dp)) }) else null,
                    colors = colors,
                )
            } else {
                val corner by animateDpAsState(if (isSelected) 18.dp else 12.dp, label = "chip")
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelect(o) },
                    label = { Text(label(o), fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium) },
                    modifier = Modifier.height(36.dp),
                    shape = RoundedCornerShape(corner),
                    colors = colors,
                    border = null,
                )
            }
        }
    }
}

@Composable
fun SwitchRow(title: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val ink = panelInk()
    Surface(onClick = { onChange(!checked) }, shape = rowShape(false), color = ink.row, contentColor = ink.fg) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = ink.dim) }
            }
            Switch(checked, onCheckedChange = null)
        }
    }
}

/** 「− 值 +」步进器（字幕偏移、快进步长、弹幕行数）。 */
@Composable
fun StepperRow(title: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit, detail: String? = null) {
    val ink = panelInk()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = ink.fg)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = ink.dim) }
        }
        IconButton(onMinus) { Icon(Icons.Rounded.Remove, "减少", tint = ink.fg) }
        Text(value, Modifier.width(76.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall, color = ink.fg)
        IconButton(onPlus) { Icon(Icons.Rounded.Add, "增加", tint = ink.fg) }
    }
}

@Composable
fun ActionRow(title: String, detail: String?, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    val ink = panelInk()
    Surface(onClick = onClick, shape = rowShape(false), color = ink.row, contentColor = ink.fg) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = ink.dim) }
            }
            Icon(Icons.Rounded.ChevronRight, null)
        }
    }
}

// ------------------------------------------------------------------------------------ 选集

/** 选集：线路 Chip 在上，集数网格在下（已看的变暗，当前高亮），片头片尾与自动连播也在这里。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColumnScope.EpisodesContent(
    lines: List<PlayLine>,
    lineFlag: String,
    episodes: List<Episode>,
    current: Int,
    onEpisode: (Int) -> Unit,
    onLine: (String) -> Unit,
    skipInfo: String,
    autoSkip: Boolean,
    onAutoSkip: (Boolean) -> Unit,
    autoNext: Boolean,
    onAutoNext: (Boolean) -> Unit,
    onSetOpening: (() -> Unit)?,
    onSetEnding: (() -> Unit)?,
    onClearSkips: (() -> Unit)?,
) {
    var reversed by remember { mutableStateOf(false) }
    if (lines.size > 1) ChoiceChips(lines.map { it.flag }, lineFlag, { it }, onLine)
    SectionTitle("全 ${episodes.size} 集") {
        TextButton({ reversed = !reversed }) {
            Icon(Icons.Rounded.SwapVert, null, tint = panelInk().fg)
            Text(if (reversed) "倒序" else "正序", color = panelInk().fg)
        }
    }
    val wide = episodes.any { it.name.length > 5 }
    val order = if (reversed) episodes.indices.reversed() else episodes.indices
    val focusCurrent = remember { FocusRequester() }
    val tv = LocalIsTv.current
    val ink = panelInk()
    LaunchedEffect(current) { if (tv) runCatching { focusCurrent.requestFocus() } }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        order.forEach { i ->
            val ep = episodes[i]
            val isCurrent = i == current
            Surface(
                onClick = { onEpisode(i) },
                modifier = Modifier.width(if (wide) 160.dp else 60.dp).height(44.dp)
                    .then(if (isCurrent) Modifier.focusRequester(focusCurrent) else Modifier)
                    .alpha(if (i < current) 0.55f else 1f),
                shape = if (tv) RoundedCornerShape(12.dp) else RoundedCornerShape(if (isCurrent) 22.dp else 14.dp),
                color = if (isCurrent) ink.selected else ink.cell,
                contentColor = if (isCurrent) ink.onSelected else ink.fg,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        ep.name.ifBlank { "${i + 1}" }, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 6.dp),
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(4.dp))
    SectionTitle("片头片尾")
    SwitchRow("跳过片头片尾", skipInfo, autoSkip, onAutoSkip)
    if (onSetOpening != null || onSetEnding != null) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            onSetOpening?.let { TextButtonChip("当前位置设为片头结束", it) }
            onSetEnding?.let { TextButtonChip("当前位置设为片尾开始", it) }
            onClearSkips?.let { TextButtonChip("清除这部剧的设置", it) }
        }
    }
    SwitchRow("自动连播下一集", "片尾开始时提示，10 秒后播下一集", autoNext, onAutoNext)
}

@Composable
fun TextButtonChip(text: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(if (LocalIsTv.current) 10.dp else 18.dp), color = panelInk().chip, contentColor = panelInk().fg) {
        Text(text, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge)
    }
}

// ------------------------------------------------------------------------------------ 线路与解析

@Composable
fun ColumnScope.LinesContent(
    lines: List<PlayLine>,
    lineFlag: String,
    onLine: (String) -> Unit,
    urlIndex: Int,
    urlCount: Int,
    onUrl: ((Int) -> Unit)?,
    parseReason: String?,
    parses: List<Parse>,
    chosenParse: String?,
    stats: Map<String, ParseStat>,
    onParse: (String?) -> Unit,
) {
    if (lines.isNotEmpty()) {
        SectionTitle("线路")
        lines.forEach { line ->
            val current = line.flag == lineFlag
            Surface(
                onClick = { onLine(line.flag) }, shape = rowShape(current),
                color = if (current) panelInk().selected else panelInk().row,
                contentColor = if (current) panelInk().onSelected else panelInk().fg,
            ) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(line.flag, style = MaterialTheme.typography.bodyLarge)
                        val detail = if (current) parseReason?.let { "需要解析，$it" } ?: "直连播放" else "${line.episodes.size} 集"
                        Text(detail, style = MaterialTheme.typography.bodySmall)
                    }
                    if (current) Icon(Icons.Rounded.Check, null)
                }
            }
        }
    }
    if (urlCount > 1 && onUrl != null) {
        SectionTitle("地址")
        ChoiceChips((0 until urlCount).toList(), urlIndex, { "地址 ${it + 1}" }, onUrl)
    }
    if (parseReason != null && parses.isNotEmpty()) {
        SectionTitle("解析（只对需要解析的线路生效）")
        val selected = chosenParse ?: ParseResolver.GOD_NAME
        ChoiceChips(
            parses.map { it.name }, selected, { it }, { onParse(if (it == ParseResolver.GOD_NAME) null else it) },
            error = { (stats[it]?.failureStreak ?: 0) >= ParseStat.FAILING_STREAK },
        )
        Row(verticalAlignment = Alignment.Top) {
            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp), tint = panelInk().dim)
            Text(
                "「自动」按顺序逐个尝试，先拿到地址的就用；标红的解析器最近连续失败，排到最后。",
                Modifier.padding(start = 6.dp), style = MaterialTheme.typography.bodySmall, color = panelInk().dim,
            )
        }
    }
}

// ------------------------------------------------------------------------------------ 画质、倍速与画面

val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 2.5f, 3f)

/** 长按快进的可选倍率（设计稿 S10）。 */
val LONG_PRESS_SPEEDS = listOf(1.5f, 2f, 3f, 4f)

@Composable
fun ColumnScope.QualityContent(
    qualities: List<Quality>,
    qualityIndex: Int,
    onQuality: (Int) -> Unit,
    speed: Float,
    onSpeed: (Float) -> Unit,
    longPressSpeed: Float,
    onLongPressSpeed: (Float) -> Unit,
    aspect: AspectMode,
    onAspect: (AspectMode) -> Unit,
    showSpeed: Boolean = true,
) {
    if (qualities.size > 1) {
        SectionTitle("画质")
        ChoiceChips(qualities.indices.toList(), qualityIndex, { qualities[it].name }, onQuality)
    }
    if (showSpeed) {
        SectionTitle("倍速")
        ChoiceChips(SPEEDS, SPEEDS.minByOrNull { kotlin.math.abs(it - speed) }, { formatSpeed(it).removeSuffix("×") }, onSpeed)
        // 设计稿 S10「长按倍速」：长按快进的倍率本身也可选
        SectionTitle("长按倍速") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.TouchApp, null, Modifier.size(14.dp), tint = panelInk().dim)
                Text("长按画面时暂时加速", style = MaterialTheme.typography.labelMedium, color = panelInk().dim)
            }
        }
        ChoiceChips(LONG_PRESS_SPEEDS, LONG_PRESS_SPEEDS.minByOrNull { kotlin.math.abs(it - longPressSpeed) }, { formatSpeed(it) }, onLongPressSpeed)
    }
    SectionTitle("画面比例")
    ChoiceChips(AspectMode.entries, aspect, { it.label }, onAspect)
}

// ------------------------------------------------------------------------------------ 字幕与音轨

/** 一个可选的轨道。 */
data class TrackOption(val group: Tracks.Group, val index: Int, val label: String, val detail: String, val selected: Boolean)

internal fun languageName(lang: String?): String? {
    val l = lang?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() && it != "und" } ?: return null
    return when {
        l.startsWith("yue") || l == "zh-hk" || l.contains("cantonese") -> "粤语"
        l.startsWith("zh") || l.startsWith("chi") || l.startsWith("zho") || l.startsWith("cmn") || l == "chs" || l == "cht" -> "国语"
        l.startsWith("en") -> "英语"
        l.startsWith("ja") || l.startsWith("jpn") -> "日语"
        l.startsWith("ko") -> "韩语"
        l.startsWith("th") -> "泰语"
        else -> Locale.forLanguageTag(l).getDisplayLanguage(Locale.CHINA).ifBlank { l }
    }
}

internal fun codecName(f: Format): String? {
    val mime = f.sampleMimeType ?: return f.codecs?.takeIf { it.isNotBlank() }?.uppercase(Locale.ROOT)
    return when (mime) {
        MimeTypes.VIDEO_H264 -> "H.264"
        MimeTypes.VIDEO_H265 -> "H.265"
        MimeTypes.VIDEO_H266 -> "H.266"
        MimeTypes.VIDEO_AV1 -> "AV1"
        MimeTypes.VIDEO_VP8 -> "VP8"
        MimeTypes.VIDEO_VP9 -> "VP9"
        MimeTypes.VIDEO_MP4V -> "MPEG-4"
        MimeTypes.VIDEO_MPEG2 -> "MPEG-2"
        MimeTypes.VIDEO_VC1 -> "VC-1"
        MimeTypes.VIDEO_MJPEG -> "MJPEG"
        MimeTypes.VIDEO_DOLBY_VISION -> "杜比视界"
        MimeTypes.AUDIO_AAC -> "AAC"
        MimeTypes.AUDIO_AC3 -> "AC3"
        MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "E-AC3"
        MimeTypes.AUDIO_AC4 -> "AC4"
        MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD -> "DTS"
        MimeTypes.AUDIO_TRUEHD -> "TrueHD"
        MimeTypes.AUDIO_MPEG -> "MP3"
        MimeTypes.AUDIO_MPEG_L2 -> "MP2"
        MimeTypes.AUDIO_OPUS -> "Opus"
        MimeTypes.AUDIO_FLAC -> "FLAC"
        MimeTypes.AUDIO_VORBIS -> "Vorbis"
        MimeTypes.AUDIO_ALAC -> "ALAC"
        MimeTypes.AUDIO_AMR_NB, MimeTypes.AUDIO_AMR_WB -> "AMR"
        MimeTypes.AUDIO_RAW -> "PCM"
        "audio/x-ms-wma" -> "WMA"
        MimeTypes.TEXT_SSA -> "ASS"
        MimeTypes.APPLICATION_SUBRIP -> "SRT"
        MimeTypes.TEXT_VTT -> "VTT"
        MimeTypes.APPLICATION_TTML -> "TTML"
        MimeTypes.APPLICATION_TX3G -> "MOV 文本"
        MimeTypes.APPLICATION_PGS -> "PGS"
        MimeTypes.APPLICATION_VOBSUB -> "VobSub"
        MimeTypes.APPLICATION_DVBSUBS -> "DVB"
        MimeTypes.APPLICATION_CEA608, MimeTypes.APPLICATION_CEA708 -> "CC"
        // FSPlayer 这类内核只给 FFmpeg 的编码名，映射不到时直接显示它，别再显示 X-UNKNOWN
        MimeTypes.VIDEO_UNKNOWN, MimeTypes.AUDIO_UNKNOWN, MimeTypes.TEXT_UNKNOWN ->
            f.codecs?.takeIf { it.isNotBlank() }?.uppercase(Locale.ROOT)
        else -> mime.substringAfter('/').uppercase(Locale.ROOT)
    }
}

internal fun channelsName(c: Int) = when (c) {
    1 -> "单声道"; 2 -> "2.0"; 6 -> "5.1"; 8 -> "7.1"; else -> if (c > 0) "$c 声道" else null
}

/** 视频轨的清晰度标签（按短边判断，竖屏视频也对）。 */
internal fun resolutionName(f: Format): String? = resolutionName(f.width, f.height)

internal fun resolutionName(width: Int, height: Int): String? {
    val h = minOf(width, height)
    if (h <= 0) return null
    return when {
        h >= 2000 -> "4K"
        h >= 1000 -> "1080P"
        h >= 700 -> "720P"
        else -> "${h}P"
    }
}

internal fun hdrName(f: Format): String? = when {
    f.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION -> "杜比视界"
    f.colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084 -> "HDR10"
    f.colorInfo?.colorTransfer == C.COLOR_TRANSFER_HLG -> "HLG"
    else -> null
}

private val BITMAP_SUBTITLES = setOf(MimeTypes.APPLICATION_PGS, MimeTypes.APPLICATION_VOBSUB, MimeTypes.APPLICATION_DVBSUBS)

/** 视频轨、音轨与文字字幕轨的选项（位图字幕跳过，规范 §5.8.3）。 */
fun trackOptions(tracks: Tracks, type: Int): List<TrackOption> = buildList {
    for (group in tracks.groups) {
        if (group.type != type || !group.isSupported) continue
        for (i in 0 until group.length) {
            if (!group.isTrackSupported(i)) continue
            val f = group.getTrackFormat(i)
            if (type == C.TRACK_TYPE_TEXT && f.sampleMimeType in BITMAP_SUBTITLES) continue
            val lang = languageName(f.language)
            val resolution = if (type == C.TRACK_TYPE_VIDEO) resolutionName(f) else null
            val label = f.label?.takeIf(String::isNotBlank) ?: resolution ?: lang ?: when (type) {
                C.TRACK_TYPE_VIDEO -> "画面 ${size + 1}"
                C.TRACK_TYPE_AUDIO -> "音轨 ${size + 1}"
                else -> "字幕 ${size + 1}"
            }
            val external = f.id?.contains(":") == true || f.label != null && f.containerMimeType == null
            val detail = when (type) {
                C.TRACK_TYPE_VIDEO -> listOfNotNull(
                    resolution?.takeIf { it != label },
                    codecName(f),
                    hdrName(f),
                    f.frameRate.takeIf { it > 0 }?.let { "${it.roundToInt()} fps" },
                )
                C.TRACK_TYPE_AUDIO -> listOfNotNull(
                    lang?.takeIf { it != label },
                    codecName(f),
                    channelsName(f.channelCount),
                )
                else -> listOfNotNull(
                    lang?.takeIf { it != label },
                    codecName(f),
                    if ((f.selectionFlags and C.SELECTION_FLAG_DEFAULT) != 0) "默认" else null,
                    if (!external) "内嵌" else null,
                )
            }.joinToString(" ")
            add(TrackOption(group, i, label, detail, group.isTrackSelected(i)))
        }
    }
}

/** 功能按钮上显示的当前值（设计稿 S10：按钮直接显示当前值，如字幕选的是「国语」）。 */
fun currentTrackLabel(tracks: Tracks, type: Int, fallback: String): String =
    trackOptions(tracks, type).firstOrNull { it.selected }?.label?.take(12)?.takeIf { it.isNotBlank() } ?: fallback

fun selectTrack(player: KernelPlayer, option: TrackOption) = player.selectTrack(option)

/** 清掉手动指定，交回给「自动」（自适应 / 语言偏好）。 */
fun selectAutomatic(player: KernelPlayer, type: Int) = player.selectAutomatic(type)

fun disableText(player: KernelPlayer) = player.disableText()

/** 这类轨道是否被手动指定过（否则就是「自动」）。 */
private fun overridden(tracks: Tracks, selection: TrackSelectionParameters, type: Int): Boolean =
    tracks.groups.any { it.type == type && selection.overrides.containsKey(it.mediaTrackGroup) }

/** 可切换的轨道数；用于决定要不要显示切换入口。 */
fun Tracks.trackCount(type: Int): Int = groups.sumOf { g ->
    if (g.type != type || !g.isSupported) 0 else (0 until g.length).count { i ->
        g.isTrackSupported(i) && (type != C.TRACK_TYPE_TEXT || g.getTrackFormat(i).sampleMimeType !in BITMAP_SUBTITLES)
    }
}

val SUBTITLE_SIZES = listOf(75, 100, 125, 150, 200)

/**
 * 视频轨、音轨与字幕轨的切换列表：同一类有多条时才出现（自动 + 逐条），
 * [subtitleAction] 放在字幕列表后面（VOD 的「本地文件」）。
 */
@Composable
fun ColumnScope.TrackSwitchers(
    tracks: Tracks,
    selection: TrackSelectionParameters,
    player: KernelPlayer,
    showEmptySubtitle: Boolean = true,
    subtitleAction: (@Composable () -> Unit)? = null,
) {
    val video = trackOptions(tracks, C.TRACK_TYPE_VIDEO)
    if (video.size > 1) {
        SectionTitle("视频轨")
        val auto = !overridden(tracks, selection, C.TRACK_TYPE_VIDEO)
        TrackRow("自动", "跟随网络自动选择清晰度", auto) { selectAutomatic(player, C.TRACK_TYPE_VIDEO) }
        video.forEach { t -> TrackRow(t.label, t.detail, !auto && t.selected) { selectTrack(player, t) } }
    }
    val audio = trackOptions(tracks, C.TRACK_TYPE_AUDIO)
    if (audio.size > 1) {
        SectionTitle("音轨")
        val auto = !overridden(tracks, selection, C.TRACK_TYPE_AUDIO)
        TrackRow("自动", "按语言偏好自动选择", auto) { selectAutomatic(player, C.TRACK_TYPE_AUDIO) }
        audio.forEach { t -> TrackRow(t.label, t.detail, !auto && t.selected) { selectTrack(player, t) } }
    }
    val text = trackOptions(tracks, C.TRACK_TYPE_TEXT)
    if (text.isNotEmpty() || showEmptySubtitle) {
        SectionTitle("字幕")
        val textDisabled = selection.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        if (text.isEmpty()) {
            Text("没有可选的文字字幕", style = MaterialTheme.typography.bodySmall, color = panelInk().dim)
        } else {
            TrackRow("关闭字幕", "", textDisabled) { disableText(player) }
            text.forEach { t -> TrackRow(t.label, t.detail, t.selected && !textDisabled) { selectTrack(player, t) } }
        }
    }
    subtitleAction?.let { action -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { action() } }
}

/** 直播页直接用 Media3 Player；包一层复用同一套轨道列表。 */
@Composable
fun ColumnScope.TrackSwitchers(
    tracks: Tracks,
    selection: TrackSelectionParameters,
    player: Player,
    showEmptySubtitle: Boolean = true,
    subtitleAction: (@Composable () -> Unit)? = null,
) = TrackSwitchers(
    tracks, selection, remember(player) { Media3KernelPlayer(null, player) }, showEmptySubtitle, subtitleAction,
)

@Composable
fun ColumnScope.SubtitleContent(
    tracks: Tracks,
    selection: TrackSelectionParameters,
    player: KernelPlayer,
    onLocalFile: () -> Unit,
    sizePercent: Int,
    onSize: (Int) -> Unit,
    delayMs: Long,
    onDelay: (Long) -> Unit,
    searchState: SubtitleSearchState = SubtitleSearchState(),
    onSearch: () -> Unit = {},
    onChooseSubtitle: (SubtitleHit) -> Unit = {},
    onCloseSearch: () -> Unit = {},
) {
    TrackSwitchers(
        tracks, selection, player,
        subtitleAction = {
            TextButtonIcon("本地文件", Icons.Rounded.FolderOpen, onLocalFile)
            TextButtonIcon("在线搜索", Icons.Rounded.Search, onSearch)
        },
    )
    if (searchState.searching || searchState.results.isNotEmpty() || searchState.message != null) {
        Surface(shape = rowShape(false), color = panelInk().row, contentColor = panelInk().fg) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("在线搜索", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    if (searchState.searching) LoadingIndicator(Modifier.size(20.dp))
                    else TextButton(onCloseSearch) { Text("收起", color = panelInk().dim) }
                }
                searchState.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = panelInk().dim) }
                searchState.results.forEach { hit ->
                    TrackRow(
                        hit.title,
                        listOfNotNull(hit.lang, hit.format, if (hit.url == null) "没有直链，不能直接加载" else null).joinToString(" "),
                        false,
                    ) { if (hit.url != null) onChooseSubtitle(hit) }
                }
            }
        }
    }
    SectionTitle("字号")
    ChoiceChips(SUBTITLE_SIZES, SUBTITLE_SIZES.minByOrNull { kotlin.math.abs(it - sizePercent) }, { "$it%" }, onSize)
    StepperRow(
        "时间偏移", String.format(Locale.ROOT, "%+.1f 秒", delayMs / 1000f),
        onMinus = { onDelay(delayMs - 500) }, onPlus = { onDelay(delayMs + 500) }, detail = "字幕比声音早时往后调",
    )
}

@Composable
fun TrackRow(label: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick, shape = rowShape(selected),
        color = if (selected) panelInk().selected else panelInk().row,
        contentColor = if (selected) panelInk().onSelected else panelInk().fg,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyLarge)
                if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall)
            }
            if (selected) Icon(Icons.Rounded.Check, null)
        }
    }
}

@Composable
fun TextButtonIcon(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(if (LocalIsTv.current) 12.dp else 18.dp), color = panelInk().chip, contentColor = panelInk().fg) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(18.dp))
            Text(text, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelLarge)
        }
    }
}

// ------------------------------------------------------------------------------------ 弹幕

private val ALPHAS = listOf(0.3f, 0.5f, 0.7f, 0.85f, 1f)
private val SIZES = listOf(0.7f, 0.85f, 1f, 1.2f, 1.5f)
private val DANMAKU_SPEEDS = listOf(1.6f to "慢", 1.2f to "较慢", 1f to "正常", 0.8f to "较快", 0.6f to "快")

@Composable
fun ColumnScope.DanmakuContent(
    state: DanmakuState,
    prefs: DanmakuPrefs,
    onPrefs: ((DanmakuPrefs) -> DanmakuPrefs) -> Unit,
    onSearch: () -> Unit,
    onChoose: (DanmakuMatch) -> Unit,
    onSend: (String) -> Unit = {},
) {
    // 发一条弹幕（设计稿 S10）：输入框 + 实时发送；当前没有 emit 接口时本机显示并说明原因
    var draft by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (LocalIsTv.current) {
            OutlinedTextField(
                draft, { draft = it.take(60) }, Modifier.weight(1f), singleLine = true,
                placeholder = { Text("发一条弹幕", style = MaterialTheme.typography.bodySmall) },
                textStyle = MaterialTheme.typography.bodyMedium,
            )
        } else {
            // 手机：胶囊输入框（设计稿 S10 `.b7-dm`），底色跟面板的 chip 一致
            val ink = panelInk()
            OutlinedTextField(
                draft, { draft = it.take(60) }, Modifier.weight(1f), singleLine = true,
                placeholder = { Text("发一条弹幕", style = MaterialTheme.typography.bodySmall) },
                textStyle = MaterialTheme.typography.bodyMedium,
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = ink.fg, unfocusedTextColor = ink.fg,
                    focusedContainerColor = ink.chip, unfocusedContainerColor = ink.chip,
                    focusedBorderColor = ink.accent, unfocusedBorderColor = Color.Transparent,
                    cursorColor = ink.accent, focusedPlaceholderColor = ink.dim, unfocusedPlaceholderColor = ink.dim,
                ),
            )
        }
        TextButton(enabled = draft.isNotBlank(), onClick = { onSend(draft); draft = "" }) { Text("发送", color = panelInk().accent) }
    }
    Surface(shape = rowShape(false), color = panelInk().row, contentColor = panelInk().fg) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Verified, null, tint = if (state.items.isNotEmpty()) panelInk().accent else panelInk().dim)
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(
                    when {
                        state.loading -> "正在加载弹幕…"
                        state.items.isNotEmpty() -> "已匹配 ${state.items.size} 条弹幕"
                        else -> state.message ?: "没有弹幕"
                    },
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (state.source.isNotBlank()) Text(state.source, style = MaterialTheme.typography.bodySmall, color = panelInk().dim)
            }
            TextButton(onSearch) { Text("换一个", color = panelInk().accent) }
        }
    }
    if (state.searching) Text("正在搜索候选…", style = MaterialTheme.typography.bodySmall, color = panelInk().dim)
    state.matches.forEach { m -> TrackRow(m.title, m.animeTitle?.takeIf { it != m.title }.orEmpty(), false) { onChoose(m) } }
    SwitchRow("显示弹幕", null, prefs.open) { v -> onPrefs { it.copy(open = v) } }
    SectionTitle("透明度")
    ChoiceChips(ALPHAS, ALPHAS.minByOrNull { kotlin.math.abs(it - prefs.alpha) }, { "${(it * 100).toInt()}%" }, { v -> onPrefs { it.copy(alpha = v) } })
    SectionTitle("字号")
    ChoiceChips(SIZES, SIZES.minByOrNull { kotlin.math.abs(it - prefs.sizeScale) }, { "${(it * 100).toInt()}%" }, { v -> onPrefs { it.copy(sizeScale = v) } })
    SectionTitle("速度")
    ChoiceChips(DANMAKU_SPEEDS.map { it.first }, DANMAKU_SPEEDS.map { it.first }.minByOrNull { kotlin.math.abs(it - prefs.speed) }, { v -> DANMAKU_SPEEDS.first { it.first == v }.second }, { v -> onPrefs { it.copy(speed = v) } })
    SectionTitle("显示区域")
    ChoiceChips(DanmakuArea.entries, prefs.area, { if (it == DanmakuArea.Lines) "${prefs.maxLine} 行" else it.label }, { v -> onPrefs { it.copy(area = v) } })
    if (prefs.area == DanmakuArea.Lines) {
        StepperRow("行数", "${prefs.maxLine}", { onPrefs { it.copy(maxLine = (it.maxLine - 1).coerceAtLeast(1)) } }, { onPrefs { it.copy(maxLine = (it.maxLine + 1).coerceAtMost(15)) } })
    }
    SwitchRow("随机颜色", null, prefs.randomColor) { v -> onPrefs { it.copy(randomColor = v) } }
}

// ------------------------------------------------------------------------------------ 更多

/** 定时关闭的选项：null = 关，0 = 本集结束，其它 = 分钟。 */
val SLEEP_OPTIONS = listOf<Int?>(null, 0, 30, 60, 90)

@Composable
fun ColumnScope.MoreContent(
    kernel: PlaybackKernel,
    onKernel: (PlaybackKernel) -> Unit,
    decoder: DecoderMode,
    onDecoder: (DecoderMode) -> Unit,
    render: RenderMode,
    onRender: (RenderMode) -> Unit,
    timeStepSec: Int,
    onTimeStep: (Int) -> Unit,
    passthrough: Boolean,
    onPassthrough: (Boolean) -> Unit,
    sleep: Int?,
    onSleep: (Int?) -> Unit,
    externalPlayers: List<ExternalPlayer>,
    onExternal: (ExternalPlayer?) -> Unit,
) {
    SectionTitle("播放内核")
    // 按设计稿顺序「系统 / IJK / Exo」，再补上项目已有的 FSPlayer；IJK 没有依赖，只显示为不可用
    val available = listOf(PlaybackKernel.System, PlaybackKernel.Exo, PlaybackKernel.FsPlayer)
    ChoiceChips(available, kernel.takeIf { it in available }, { it.label }, onKernel)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(shape = RoundedCornerShape(50), color = panelInk().chip.copy(alpha = panelInk().chip.alpha / 2), contentColor = panelInk().fg.copy(alpha = .4f)) {
            Text("IJK（不可用）", Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium)
        }
        Text(
            "项目没有 ijkplayer 依赖，不做伪造；需要时用「系统」或 FSPlayer 代替。",
            style = MaterialTheme.typography.bodySmall, color = panelInk().dim,
        )
    }
    Text(
        "「系统」= Media3 平台解码（只用系统 MediaCodec）；切换后从当前位置继续播放。FSPlayer 第一次用会在线下载内核组件；解码和渲染只影响这一部片。",
        style = MaterialTheme.typography.bodySmall, color = panelInk().dim,
    )
    SectionTitle("解码")
    ChoiceChips(DecoderMode.entries, decoder, { it.label }, onDecoder)
    SectionTitle("渲染")
    ChoiceChips(RenderMode.entries, render, { it.label }, onRender)
    StepperRow("快进步长", "$timeStepSec 秒", { onTimeStep(timeStepSec - 5) }, { onTimeStep(timeStepSec + 5) })
    SwitchRow("音频直通", "把杜比音频原样交给功放", passthrough, onPassthrough)
    SectionTitle("定时关闭")
    ChoiceChips(SLEEP_OPTIONS, sleep, { if (it == null) "关" else if (it == 0) "本集结束" else "$it 分" }, onSleep)
    SectionTitle("用其它播放器打开")
    val names = externalPlayers.joinToString("、") { it.label }
    externalPlayers.forEach { p -> ActionRow(p.label, null, Icons.Rounded.OpenInNew) { onExternal(p) } }
    ActionRow("选择应用…", if (names.isBlank()) "MX Player、Kodi、VLC、Reex 都没装时，交给系统挑选" else null, Icons.Rounded.OpenInNew) { onExternal(null) }
}
