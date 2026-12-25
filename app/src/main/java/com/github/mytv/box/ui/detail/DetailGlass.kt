package com.github.mytv.box.ui.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.mytv.box.data.db.VodCollect
import com.github.mytv.box.data.db.VodRecord
import com.github.mytv.box.tvbox.PlayLine
import com.github.mytv.box.tvbox.VodDetail
import com.github.mytv.box.tvbox.VodItem
import com.github.mytv.box.ui.components.GlassAction
import com.github.mytv.box.ui.components.GlassActionRow
import com.github.mytv.box.ui.components.GlassPanel
import com.github.mytv.box.ui.components.SectionTitle
import com.github.mytv.box.ui.components.rememberStage
import com.github.mytv.box.ui.navigation.DetailRoute
import com.github.mytv.box.ui.theme.AmbientBackdrop
import com.github.mytv.box.ui.theme.AmbientShade
import com.github.mytv.box.ui.theme.AppSansFont
import com.github.mytv.box.ui.theme.FilmTitleFont
import com.github.mytv.box.ui.theme.FilmTitleXlStyle
import com.github.mytv.box.ui.theme.FrostLevel
import com.github.mytv.box.ui.theme.GlassLevel
import com.github.mytv.box.ui.theme.PanelShape
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.theme.blurSource
import com.github.mytv.box.ui.theme.frosted
import com.github.mytv.box.ui.theme.glass
import com.github.mytv.box.ui.theme.glassOver
import com.github.mytv.box.ui.theme.glassPrimary
import com.github.mytv.box.ui.vod.SkeletonBox
import com.github.mytv.box.ui.vod.VodCard
import com.github.mytv.box.ui.vod.latencyText
import com.github.mytv.box.ui.vod.remarksLabel
import com.github.mytv.box.ui.vod.scoreOf
import com.github.mytv.box.ui.vod.rememberShimmer
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.ui.vod.vodPosterSharedElement
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * v0.7 详情（设计稿 S08 手机首屏 / 下滑后、平板横屏，adaptive.html 折叠屏与双屏）。
 * 三层：最底下是这部片封面的氛围底（deep 压暗）；上面压一张清晰的大图，下缘用 alpha 遮罩融进氛围底，
 * 不融进纯表面色；内容分组在玻璃面板上，只有压在清晰大图上的按钮挂真正的 Haze（glassOver）。
 * 电视不走这里，版式在 DetailScreen.kt 的 TvDetailContent。
 */

/** 手机首屏大图的高度（设计稿 S08 `.hero-bd` 560 dp）。 */
private val HeroHeight = 560.dp

/** 选集面板（设计稿 S08：32 dp 圆角，比内容分组再大一号）。 */
private val EpisodePanelShape = RoundedCornerShape(32.dp)

/** 片名上方的小字（设计稿 `.eyebrow`：600 / 12 sp，字距 1.6）。 */
private val EyebrowStyle = TextStyle(fontFamily = AppSansFont, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 1.6.sp)

/** 年份 / 地区 / 类型一行（设计稿 `.app.v7 .meta-line`：14 sp）。 */
private val MetaStyle = TextStyle(fontFamily = AppSansFont, fontSize = 14.sp, lineHeight = 20.sp)

/** 简介正文（设计稿 `.a7-body`：15 / 23 sp）。 */
private val BodyStyle = TextStyle(fontFamily = AppSansFont, fontSize = 15.sp, lineHeight = 23.sp)

/** 注脚（设计稿 `.a7-note`：13 / 19 sp）。 */
private val NoteStyle = TextStyle(fontFamily = AppSansFont, fontSize = 13.sp, lineHeight = 19.sp)

/** 平板选集面板的标题（设计稿 `.a7-t2`：700 / 26 sp）。 */
private val PanelTitleStyle = TextStyle(fontFamily = AppSansFont, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.3).sp)

/** 吸顶顶栏里的片名（设计稿 `.t-film`：宋体）。 */
private val StickyTitleStyle = TextStyle(fontFamily = FilmTitleFont, fontWeight = FontWeight.Black, fontSize = 18.sp, lineHeight = 24.sp)

/** 线路 Tab（设计稿 `.app.v7 .tab`：15 sp）。 */
private val TabStyle = TextStyle(fontFamily = AppSansFont, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp)

/** 大图遮罩（设计稿 `.hero-bd` 的 mask-image）：0–46% 不透明，72% 处剩 55%，底边全透明。 */
private val HeroMask = Brush.verticalGradient(
    0f to Color.Black, .46f to Color.Black, .72f to Color.Black.copy(alpha = .55f), 1f to Color.Transparent,
)

/** 大图顶上护住状态栏的一层黑（设计稿 `.hero-bd::after`：32% 到 18% 处透明）。 */
private val HeroTopShade = Brush.verticalGradient(0f to Color.Black.copy(alpha = .32f), .18f to Color.Transparent)

/**
 * 压在大图上的文字配色。深色主题照设计稿用白字加柔和投影；浅色主题的氛围底是浅色，
 * 白字看不清，改用 onSurface，并在大图下半段垫一层表面色（见 [HeroBackdrop]）。
 */
@Immutable
private class HeroInk(val title: TextStyle, val text: Color, val dim: Color, val eyebrow: Color, val light: Boolean)

@Composable
private fun rememberHeroInk(): HeroInk {
    val c = MaterialTheme.colorScheme
    val light = c.surface.luminance() >= .5f
    return remember(c, light) {
        if (light) {
            HeroInk(FilmTitleXlStyle.copy(color = c.onSurface, shadow = null), c.onSurface, c.onSurfaceVariant, c.primary, true)
        } else {
            HeroInk(FilmTitleXlStyle, Color.White, Color.White.copy(alpha = .82f), Color.White.copy(alpha = .85f), false)
        }
    }
}

/** 片名按宽度缩字号：46 sp 一行放 7 个汉字左右，再长缩到 38 / 30 sp，最多两行。拉丁字母按半个汉字算。 */
private fun filmTitleStyle(base: TextStyle, name: String): TextStyle {
    val width = name.sumOf { if (it.code < 0x2E80) 0.55 else 1.0 }
    return when {
        width <= 7.0 -> base
        width <= 10.0 -> base.copy(fontSize = 38.sp, lineHeight = 44.sp)
        else -> base.copy(fontSize = 30.sp, lineHeight = 36.sp)
    }
}

/** 大图下缘融进氛围底：离屏合成后用 DstIn 乘上纵向 alpha 遮罩，没有硬边。 */
private fun Modifier.heroFade(): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(HeroMask, blendMode = BlendMode.DstIn)
    }

// ------------------------------------------------------------------------------------- 手机

/**
 * 手机详情（设计稿 S08 手机首屏与下滑后）。[d] 为空时是加载中：大图、片名先画出来，按钮与选集是骨架，
 * 海报共享元素从第一帧就落在大图上。下滑越过播放按钮后顶栏吸附为 thin 磨砂，带片名与「继续」。
 */
@Composable
internal fun PhoneDetail(
    d: VodDetail?,
    ui: DetailUiState,
    route: DetailRoute,
    record: VodRecord?,
    collect: VodCollect?,
    grid: Boolean,
    vm: DetailViewModel,
    a: DetailActions,
) {
    val pic = d?.vodPic ?: route.pic
    val name = d?.vodName ?: route.name
    val vodId = d?.vodId ?: route.vodId
    val pageHaze = rememberHazeState()
    val heroHaze = rememberHazeState()
    val list = rememberLazyListState()
    val stage = rememberStage(ready = d != null, whole = { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0 })
    val density = LocalDensity.current
    val topBarPx = WindowInsets.statusBars.getTop(density) + with(density) { 64.dp.roundToPx() }
    // 播放按钮下沿在首项里的位置：滚过它（被顶栏盖住）才吸顶
    var playBottom by remember { mutableIntStateOf(Int.MAX_VALUE) }
    val stuck by remember(topBarPx) {
        derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > playBottom - topBarPx }
    }
    val line = d?.lines?.getOrNull(ui.line)
    // 卡片与大图的 sharedElement 在 NavDisplay 层完成；这里补身份区淡入
    val appear = rememberDetailAppear(vodId)
    val ink = rememberHeroInk()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().blurSource(pageHaze)) {
            AmbientBackdrop(pic, Modifier.fillMaxSize(), AmbientShade.Deep)
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 48.dp + navBottom)) {
                item(key = "hero", contentType = "hero") {
                    Box(Modifier.fillMaxWidth()) {
                        HeroBackdrop(pic, vodId, heroHaze, ink.light, Modifier.fillMaxWidth().height(HeroHeight))
                        Column(Modifier.fillMaxWidth()) {
                            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                            // 吸顶后三个圆钮已滚出屏幕，退回着色层，同屏的 Haze 区域不超过 3 块
                            HeroTopBar(a, collect, if (stuck) null else heroHaze)
                            // 身份区压在大图与氛围底的交界处，按底边对齐：片名两行时向上长，播放按钮位置不动
                            Box(Modifier.fillMaxWidth().heightIn(min = 318.dp).padding(horizontal = Space.Page), contentAlignment = Alignment.BottomStart) {
                                HeroIdentity(name, d, ui, collect, ink, appear)
                            }
                            Spacer(Modifier.height(36.dp))
                            if (d != null) {
                                PlayButton(
                                    d, line, record, a,
                                    Modifier.padding(horizontal = Space.Page)
                                        .onPlaced { playBottom = (it.positionInParent().y + it.size.height).roundToInt() },
                                )
                                Spacer(Modifier.height(16.dp))
                                DetailActionRow(collect, a, Modifier.padding(horizontal = Space.Page))
                            } else {
                                HeroActionsSkeleton(Modifier.padding(horizontal = Space.Page))
                            }
                            Spacer(Modifier.height(22.dp))
                        }
                    }
                }
                val stage = stage.intValue
                if (d == null || stage < 2) {
                    item(key = "loading") { EpisodePanelSkeleton(Modifier.padding(horizontal = 12.dp)) }
                } else {
                    item(key = "episodes") { EpisodePanel(d, ui, line, record, grid, vm, a, Modifier.padding(horizontal = 12.dp)) }
                    if (stage >= 3) item(key = "desc") { DescriptionSection(d, ui) }
                    if (stage >= 3) item(key = "people") { PeopleSection(d, a.person) }
                    if (stage >= 4) item(key = "alt") { AlternativesCard(ui, a.change, Modifier.padding(start = 16.dp, end = 16.dp, top = Space.Section)) }
                    if (stage >= 4 && ui.recommend.isNotEmpty()) item(key = "recommend") { RecommendSection(ui.recommendTitle, ui.recommend, a.openItem) }
                }
            }
        }
        // 吸顶顶栏（设计稿 S08 标注 7）：thin 磨砂，保留片名、当前集与「继续」
        AnimatedVisibility(visible = stuck && d != null, enter = fadeIn(), exit = fadeOut()) {
            if (d != null) StickyBar(d, record, line, pageHaze, a)
        }
    }
}

/**
 * 清晰的大图（设计稿 `.hero-bd`）：[haze] 是它自己的 hazeSource，压在上面的玻璃按钮用它做真正的模糊；
 * [sharedId] 不为空时挂海报共享元素，卡片的封面直接展开成大图。
 */
@Composable
private fun HeroBackdrop(pic: String?, sharedId: String?, haze: HazeState?, light: Boolean, modifier: Modifier) {
    val surface = MaterialTheme.colorScheme.surface
    Box(
        modifier
            .then(if (haze != null) Modifier.blurSource(haze) else Modifier)
            .then(if (sharedId != null) Modifier.vodPosterSharedElement(sharedId) else Modifier)
            .heroFade(),
    ) {
        if (!pic.isNullOrBlank()) AsyncImage(pic, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(HeroTopShade))
        if (light) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.3f to Color.Transparent, 1f to surface.copy(alpha = .72f))))
    }
}

/** 大图上的圆钮（设计稿 `.icon-btn.gl`，44 dp）：[haze] 不为空时挂真正的模糊，否则只画着色层。 */
@Composable
private fun HeroButton(icon: ImageVector, desc: String, haze: HazeState?, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
        modifier = Modifier.tvFocus(CircleShape).size(44.dp)
            .then(if (haze != null) Modifier.glassOver(haze, CircleShape, GlassLevel.Regular) else Modifier.glass(CircleShape)),
    ) { Icon(icon, desc) }
}

/** 返回、分享、更多（刷新详情 / 换源 / 追更）。 */
@Composable
private fun HeroTopBar(a: DetailActions, collect: VodCollect?, haze: HazeState?, modifier: Modifier = Modifier) {
    var menu by remember { mutableStateOf(false) }
    Row(modifier.fillMaxWidth().height(64.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        HeroButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", haze, a.back)
        Spacer(Modifier.weight(1f))
        HeroButton(Icons.Rounded.Share, "分享", haze, a.share)
        Spacer(Modifier.width(8.dp))
        Box {
            HeroButton(Icons.Rounded.MoreVert, "更多", haze) { menu = true }
            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("刷新详情") }, leadingIcon = { Icon(Icons.Rounded.Refresh, null) }, onClick = { menu = false; a.refresh() })
                DropdownMenuItem(text = { Text("换源") }, leadingIcon = { Icon(Icons.Rounded.SwapHoriz, null) }, onClick = { menu = false; a.change() })
                DropdownMenuItem(
                    text = { Text(if (collect?.follow == true) "取消追更" else "追更") },
                    leadingIcon = { Icon(Icons.Rounded.NotificationsActive, null) },
                    onClick = { menu = false; a.follow() },
                )
            }
        }
    }
}

/** 身份区（设计稿 S08 标注 1）：站点 · 更新角标、宋体大片名、评分 / 年份 / 地区 / 类型。 */
@Composable
private fun HeroIdentity(name: String, d: VodDetail?, ui: DetailUiState, collect: VodCollect?, ink: HeroInk, appear: () -> Float) {
    Column(
        Modifier.fillMaxWidth().graphicsLayer {
            val p = appear()
            alpha = .35f + .65f * p
            translationY = 12.dp.toPx() * (1f - p)
        },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Eyebrow(ui, d, collect, ink)
        Text(name, style = filmTitleStyle(ink.title, name), maxLines = 2, overflow = TextOverflow.Ellipsis)
        MetaLine(d, ink.dim)
    }
}

/** 「光年影视 · 更新至 12 集」，追更中的片子后面挂一个铃铛。 */
@Composable
private fun Eyebrow(ui: DetailUiState, d: VodDetail?, collect: VodCollect?, ink: HeroInk) {
    val text = listOfNotNull(ui.siteName.takeIf(String::isNotBlank), remarksLabel(d?.vodRemarks)?.take(16)).joinToString(" · ")
    val following = collect?.follow == true
    if (text.isEmpty() && !following) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (text.isNotEmpty()) {
            Text(text, style = EyebrowStyle, color = ink.eyebrow, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        }
        if (following) Icon(Icons.Rounded.NotificationsActive, "追更中", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
    }
}

/** 评分（第三色粗体）· 年份 · 地区 · 类型（设计稿 `.meta-line`）。 */
@Composable
private fun MetaLine(d: VodDetail?, color: Color, modifier: Modifier = Modifier) {
    if (d == null) return
    val score = scoreOf(d.vodRemarks)
    val parts = listOfNotNull(d.vodYear, d.vodArea, d.typeName).map(String::trim).filter(String::isNotEmpty)
    if (score == null && parts.isEmpty()) return
    val tertiary = MaterialTheme.colorScheme.tertiary
    val text = buildAnnotatedString {
        if (score != null) withStyle(SpanStyle(color = tertiary, fontWeight = FontWeight.Bold)) { append("$score 分") }
        parts.forEachIndexed { i, p ->
            if (i > 0 || score != null) append("  ·  ")
            append(p)
        }
    }
    Text(text, style = MetaStyle, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = modifier)
}

/**
 * 分体播放按钮（设计稿 S08 标注 2）：56 dp，「继续 第 7 集 · 18:42」，右侧展开从头播放 / 下一集 / 选择线路。
 * 菜单与「选择线路」对话框和电视共用 [PlayMenu]。
 */
@Composable
private fun PlayButton(d: VodDetail, line: PlayLine?, record: VodRecord?, a: DetailActions, modifier: Modifier = Modifier) {
    var menu by remember { mutableStateOf(false) }
    val h = SplitButtonDefaults.MediumContainerHeight
    Box(modifier) {
        Row(Modifier.fillMaxWidth().height(h), horizontalArrangement = Arrangement.spacedBy(SplitButtonDefaults.Spacing)) {
            SplitButtonDefaults.LeadingButton(
                onClick = { if (record != null) a.resume(record) else line?.let { a.play(it, 0, null) } },
                enabled = line != null || record != null,
                shapes = SplitButtonDefaults.leadingButtonShapesFor(h),
                contentPadding = SplitButtonDefaults.leadingButtonContentPaddingFor(h),
                modifier = Modifier.weight(1f).fillMaxHeight().tvFocus(RoundedCornerShape(50)),
            ) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(SplitButtonDefaults.leadingButtonIconSizeFor(h)))
                Spacer(Modifier.width(8.dp))
                Text(
                    playLabel(record, line, " · "),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
            }
            SplitButtonDefaults.TrailingButton(
                checked = menu,
                onCheckedChange = { menu = it },
                shapes = SplitButtonDefaults.trailingButtonShapesFor(h),
                contentPadding = SplitButtonDefaults.trailingButtonContentPaddingFor(h),
                modifier = Modifier.fillMaxHeight().tvFocus(RoundedCornerShape(50)),
            ) {
                Icon(Icons.Rounded.ExpandMore, "更多播放方式", Modifier.size(SplitButtonDefaults.trailingButtonIconSizeFor(h)))
            }
        }
        PlayMenu(menu, onDismiss = { menu = false }, d, line, record, a)
    }
}

/** 四个次要操作（设计稿 S08 标注 3）：玻璃按钮组，已收藏时换成 secondaryContainer 实心、图标填充。 */
@Composable
private fun DetailActionRow(collect: VodCollect?, a: DetailActions, modifier: Modifier = Modifier) {
    GlassActionRow(modifier) {
        GlassAction(
            if (collect != null) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkAdd,
            if (collect != null) "已收藏" else "收藏",
            onClick = a.favorite, selected = collect != null,
        )
        GlassAction(Icons.Rounded.SwapHoriz, "换源", onClick = a.change)
        GlassAction(Icons.Rounded.Download, "缓存", onClick = a.download)
        GlassAction(Icons.Rounded.Cast, "投屏", onClick = a.cast)
    }
}

/**
 * 选集面板（设计稿 S08 标注 4–6）：一整块 32 dp 圆角的玻璃，线路 Tab（不带分隔线）与正倒序、网格切换同一行，
 * 下面是「12 集，已看到第 7 集」和选集网格。
 */
@Composable
private fun EpisodePanel(
    d: VodDetail,
    ui: DetailUiState,
    line: PlayLine?,
    record: VodRecord?,
    grid: Boolean,
    vm: DetailViewModel,
    a: DetailActions,
    modifier: Modifier = Modifier,
) {
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Column(modifier.fillMaxWidth().glass(EpisodePanelShape).padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 18.dp)) {
            if (d.lines.isEmpty() || line == null) {
                NoEpisodes(ui.spiderSite, a.refresh, Modifier.padding(horizontal = 6.dp, vertical = 16.dp))
                return@Column
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                LineTabs(d, ui.line, counts = false, onSelect = vm::selectLine, modifier = Modifier.weight(1f))
                SortToggle(ui.reverse, vm::toggleReverse)
                GridToggle(grid) { vm.setGrid(!grid) }
            }
            EpisodeStatus(line, record, Modifier.padding(start = 4.dp, top = 2.dp, bottom = 12.dp))
            EpisodeGrid(line, ui.reverse, grid, record?.takeIf { it.flag == line.flag }, serial = isSerial(d), tv = false, v7 = true) { index -> a.play(line, index, null) }
        }
    }
}

/** 线路 Tab（设计稿 S08 标注 4）：M3 Tab，不带分隔线，名字照站点给的原样显示。 */
@Composable
private fun LineTabs(d: VodDetail, selected: Int, counts: Boolean, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    PrimaryScrollableTabRow(
        selectedTabIndex = selected.coerceIn(0, (d.lines.size - 1).coerceAtLeast(0)),
        modifier = modifier,
        containerColor = Color.Transparent,
        contentColor = c.onSurface,
        edgePadding = 0.dp,
        divider = {},
        minTabWidth = 0.dp,
    ) {
        d.lines.forEachIndexed { i, l ->
            val name = l.flag.ifBlank { "线路 ${i + 1}" }
            Tab(
                selected = i == selected,
                onClick = { onSelect(i) },
                selectedContentColor = c.primary,
                unselectedContentColor = c.onSurfaceVariant,
                modifier = Modifier.tvFocus(RoundedCornerShape(12.dp)),
                text = { Text(if (counts) "$name（${l.episodes.size}）" else name, style = TabStyle, maxLines = 1) },
            )
        }
    }
}

/** 正序 / 倒序（设计稿 S08 标注 5）：倒序时图标变主色。 */
@Composable
private fun SortToggle(reverse: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.tvFocus(CircleShape)) {
        Icon(
            Icons.Rounded.SwapVert, if (reverse) "倒序，点按改为正序" else "正序，点按改为倒序",
            tint = if (reverse) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun GridToggle(grid: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.tvFocus(CircleShape)) {
        Icon(if (grid) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView, if (grid) "列表" else "网格", tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun EpisodeStatus(line: PlayLine, record: VodRecord?, modifier: Modifier = Modifier) {
    val watchedTo = record?.takeIf { it.flag == line.flag }?.episodeIndex
    Text(
        "${line.episodes.size} 集" + (watchedTo?.let { "，已看到第 ${it + 1} 集" } ?: ""),
        style = NoteStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier,
    )
}

/**
 * 简介（设计稿 S08 下滑后，标注 8）：默认站点 vod_content（先去 HTML 标签），右上角分段按钮切到豆瓣简介；
 * 豆瓣对不上时只留站点简介。导演与「类型 / 地区 / 年份」放在下面的玻璃卡片里。
 */
@Composable
private fun DescriptionSection(d: VodDetail, ui: DetailUiState) {
    val c = MaterialTheme.colorScheme
    val site = cleanContent(d.vodContent)
    val douban = ui.doubanIntro
    if (site.isEmpty() && douban == null) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    var showDouban by rememberSaveable { mutableStateOf(false) }
    // 豆瓣简介晚到或没匹配上时退回站点简介；站点没有简介时直接用豆瓣的
    val fromDouban = douban != null && (showDouban || site.isEmpty())
    val text = if (fromDouban) douban.orEmpty() else site.ifEmpty { douban.orEmpty() }
    if (text.isEmpty()) return
    Column(Modifier.fillMaxWidth()) {
        SectionTitle(
            "简介",
            trailing = if (douban != null && site.isNotEmpty()) {
                {
                    SingleChoiceSegmentedButtonRow(Modifier.padding(end = 12.dp)) {
                        SegmentedButton(
                            selected = !fromDouban, onClick = { showDouban = false }, shape = SegmentedButtonDefaults.itemShape(0, 2),
                            modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                        ) { Text("站点") }
                        SegmentedButton(
                            selected = fromDouban, onClick = { showDouban = true }, shape = SegmentedButtonDefaults.itemShape(1, 2),
                            modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                        ) { Text("豆瓣") }
                    }
                }
            } else {
                null
            },
        )
        Column(Modifier.padding(horizontal = Space.Page)) {
            Text(
                text, style = BodyStyle, color = c.onSurfaceVariant,
                maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { expanded = !expanded },
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (fromDouban) "来源 豆瓣条目" else "来源 vod_content", style = NoteStyle, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
                TextButton(onClick = { expanded = !expanded }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text(if (expanded) "收起" else "展开") }
            }
            val director = d.vodDirector?.trim()?.takeIf(String::isNotEmpty)
            val kind = listOfNotNull(d.typeName, d.vodArea, d.vodYear).filter(String::isNotBlank).joinToString(" / ")
            if (director != null || kind.isNotEmpty()) {
                GlassPanel(Modifier.padding(top = 6.dp)) {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (director != null) InfoCell("导演", director)
                        if (kind.isNotEmpty()) InfoCell("类型 / 地区 / 年份", kind)
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoCell(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = NoteStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, lineHeight = 22.sp), fontWeight = FontWeight.Medium)
    }
}

/** 人名首字头像的五种形状（设计稿 S08 演职员：四叶、曲奇 9、太阳、曲奇 6、曲奇 12），按人名固定。 */
private val PersonShapes = listOf(
    MaterialShapes.Clover4Leaf, MaterialShapes.Cookie9Sided, MaterialShapes.Sunny, MaterialShapes.Cookie6Sided, MaterialShapes.Cookie12Sided,
)

/** 演职员（设计稿 S08 标注 9）：来自 vod_director 与 vod_actor；站点不给头像，用人名首字配固定形状。点人名去搜索。 */
@Composable
private fun PeopleSection(d: VodDetail, onPerson: (String) -> Unit) {
    val directors = splitPeople(d.vodDirector).map { it to "导演" }
    val actors = splitPeople(d.vodActor).filter { a -> directors.none { it.first == a } }.map { it to "主演" }
    val people = (directors + actors).take(20)
    if (people.isEmpty()) return
    Column(Modifier.fillMaxWidth()) {
        SectionTitle("演职员")
        LazyRow(contentPadding = PaddingValues(horizontal = Space.Page - 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(people, key = { "${it.second}:${it.first}" }) { (name, role) -> Person(name, role) { onPerson(name) } }
        }
    }
}

@Composable
private fun Person(name: String, role: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.width(76.dp).tvFocus(shape).clip(shape).clickable(onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(62.dp).clip(PersonShapes[abs(name.hashCode()) % PersonShapes.size].toShape())
                .background(c.surfaceContainerHighest.copy(alpha = .55f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(name.trim().take(1).uppercase(), fontSize = 21.sp, fontWeight = FontWeight.Bold, color = c.onSurface)
        }
        Spacer(Modifier.height(6.dp))
        Text(name, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(role, style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, lineHeight = 16.sp), color = c.onSurfaceVariant)
    }
}

/** 同名影片入口（设计稿 S08 标注 10）：主色玻璃，「另有 N 个站点有这部」，最快的那个写在副标题里。 */
@Composable
private fun AlternativesCard(ui: DetailUiState, onClick: () -> Unit, modifier: Modifier = Modifier) {
    if (ui.alternatives <= 0) return
    val c = MaterialTheme.colorScheme
    val f = ui.fastest
    CompositionLocalProvider(LocalContentColor provides c.onPrimaryContainer) {
        Row(
            modifier.fillMaxWidth().tvFocus(PanelShape, 1.02f).glassPrimary(PanelShape).clickable(onClick = onClick)
                .heightIn(min = 76.dp).padding(start = 16.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.size(48.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(c.primary), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.TravelExplore, null, tint = c.onPrimary)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("另有 ${ui.alternatives} 个站点有这部", style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp), fontWeight = FontWeight.SemiBold)
                if (f != null) {
                    Text(
                        "${f.site.name}最快，${latencyText(f.latencyMs, false)}" + if (f.episodes > 0) "，同为 ${f.episodes} 集" else "",
                        style = NoteStyle,
                    )
                }
            }
            Icon(Icons.Rounded.ChevronRight, null)
        }
    }
}

/** 同类推荐（设计稿 S08）：本站同分类的在播内容，横向海报架。 */
@Composable
private fun RecommendSection(title: String, items: List<VodItem>, onItem: (VodItem) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        SectionTitle(title)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = Space.Page)) {
            items(items, key = { it.vodId }) { item ->
                VodCard(item, onClick = { onItem(item) }, modifier = Modifier.width(112.dp))
            }
        }
    }
}

/** 吸顶顶栏（设计稿 S08 手机下滑后）：thin 磨砂，片名用宋体，下面一行是当前集与线路，右边一个「继续」。 */
@Composable
private fun StickyBar(d: VodDetail, record: VodRecord?, line: PlayLine?, haze: HazeState, a: DetailActions) {
    val c = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalContentColor provides c.onSurface) {
        Column(Modifier.fillMaxWidth().frosted(haze, FrostLevel.Thin)) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = a.back, modifier = Modifier.tvFocus(CircleShape)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回") }
                Column(Modifier.weight(1f).padding(start = 4.dp, end = 12.dp)) {
                    Text(d.vodName, style = StickyTitleStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val sub = listOfNotNull(
                        record?.let { it.episodeName.ifBlank { "第 ${it.episodeIndex + 1} 集" } },
                        (record?.flag ?: line?.flag)?.takeIf(String::isNotBlank),
                    ).joinToString(" · ")
                    if (sub.isNotEmpty()) Text(sub, style = NoteStyle, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = { if (record != null) a.resume(record) else line?.let { a.play(it, 0, null) } },
                    enabled = record != null || line != null,
                    contentPadding = PaddingValues(start = 12.dp, end = 16.dp),
                    modifier = Modifier.height(40.dp).tvFocus(RoundedCornerShape(50)),
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (record != null) "继续" else "播放")
                }
            }
        }
    }
}

/** 加载中：播放按钮与四个次要操作的骨架。 */
@Composable
private fun HeroActionsSkeleton(modifier: Modifier = Modifier) {
    val shimmer = rememberShimmer()
    Column(modifier) {
        SkeletonBox(Modifier.fillMaxWidth().height(56.dp), shimmer, 28)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(4) { SkeletonBox(Modifier.weight(1f).height(64.dp), shimmer, 20) }
        }
    }
}

/** 加载中：选集面板的骨架。 */
@Composable
private fun EpisodePanelSkeleton(modifier: Modifier = Modifier) {
    val shimmer = rememberShimmer()
    Column(modifier.fillMaxWidth().glass(EpisodePanelShape).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            repeat(3) { SkeletonBox(Modifier.width(84.dp).height(20.dp), shimmer, 10) }
        }
        Spacer(Modifier.height(4.dp))
        repeat(3) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(5) { SkeletonBox(Modifier.weight(1f).height(50.dp), shimmer, 16) }
            }
        }
    }
}

// ------------------------------------------------------------------------------------- 平板 / 折叠屏

/**
 * 平板横屏、折叠屏展开与双屏（设计稿 S08 平板、adaptive.html）：氛围底 even 压暗，清晰大图铺在背后；
 * 左边身份区、播放与次要操作、简介、演职员，信息直接压在大图上；右边是常驻的选集面板，
 * 压在清晰大图上，所以用真正的 Haze（regular），透出封面色。同类推荐收在选集面板下面。
 */
@Composable
internal fun WideDetail(
    d: VodDetail?,
    ui: DetailUiState,
    route: DetailRoute,
    record: VodRecord?,
    collect: VodCollect?,
    grid: Boolean,
    vm: DetailViewModel,
    a: DetailActions,
) {
    val pic = d?.vodPic ?: route.pic
    val name = d?.vodName ?: route.name
    val vodId = d?.vodId ?: route.vodId
    val heroHaze = rememberHazeState()
    val ink = rememberHeroInk()
    val appear = rememberDetailAppear(vodId)
    val line = d?.lines?.getOrNull(ui.line)
    val list = rememberLazyListState()
    val stage = rememberStage(ready = d != null, whole = { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0 })
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        AmbientBackdrop(pic, Modifier.fillMaxSize(), AmbientShade.Even)
        HeroBackdrop(pic, sharedId = null, haze = heroHaze, light = ink.light, modifier = Modifier.fillMaxWidth().height(maxHeight * .82f))
        val panelWidth = if (maxWidth >= 1100.dp) 460.dp else 400.dp
        Row(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.weight(1f).fillMaxHeight(), list, contentPadding = PaddingValues(bottom = 32.dp + navBottom)) {
                item(key = "top") {
                    Column {
                        Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                        HeroTopBar(a, collect, haze = null, modifier = Modifier.padding(start = 8.dp))
                    }
                }
                item(key = "identity") {
                    WideIdentity(name, pic, vodId, d, ui, collect, ink, appear, Modifier.padding(start = Space.Page, end = Space.Page, top = 32.dp))
                }
                if (d == null) {
                    item(key = "loading") {
                        Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                    }
                } else {
                    item(key = "play") {
                        Column(Modifier.padding(start = Space.Page, end = Space.Page, top = 28.dp).widthIn(max = 560.dp)) {
                            PlayButton(d, line, record, a)
                            Spacer(Modifier.height(16.dp))
                            DetailActionRow(collect, a)
                        }
                    }
                    val stage = stage.intValue
                    if (stage >= 3) item(key = "desc") { DescriptionSection(d, ui) }
                    if (stage >= 3) item(key = "people") { PeopleSection(d, a.person) }
                    if (stage >= 4) item(key = "alt") { AlternativesCard(ui, a.change, Modifier.padding(start = 16.dp, end = 16.dp, top = Space.Section)) }
                }
            }
            if (d != null && stage.intValue < 2) {
                Spacer(Modifier.width(panelWidth)) // 位置先占住，左边不用重排
            } else if (d != null) {
                WideEpisodePanel(
                    d, ui, line, record, grid, vm, a, heroHaze,
                    Modifier.width(panelWidth).fillMaxHeight().statusBarsPadding().navigationBarsPadding()
                        .padding(top = 12.dp, bottom = 16.dp, end = 16.dp),
                )
            }
        }
    }
}

/** 平板身份区（设计稿 S08 平板）：海报（共享元素落点）+ 宋体大片名 + 角标与年份地区类型。 */
@Composable
private fun WideIdentity(
    name: String,
    pic: String?,
    vodId: String,
    d: VodDetail?,
    ui: DetailUiState,
    collect: VodCollect?,
    ink: HeroInk,
    appear: () -> Float,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Box(
            Modifier.width(148.dp).aspectRatio(2f / 3f)
                .vodPosterSharedElement(vodId)
                .graphicsLayer {
                    val p = appear()
                    val s = .86f + .14f * p
                    scaleX = s
                    scaleY = s
                    alpha = p
                    translationY = -18.dp.toPx() * (1f - p)
                }
                .clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (!pic.isNullOrBlank()) AsyncImage(pic, name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(Icons.Rounded.Movie, null, tint = c.onSurfaceVariant)
        }
        Spacer(Modifier.width(20.dp))
        Column(
            Modifier.weight(1f).graphicsLayer { alpha = .35f + .65f * appear() },
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Eyebrow(ui, d, collect, ink)
            Text(name, style = filmTitleStyle(ink.title, name), maxLines = 2, overflow = TextOverflow.Ellipsis)
            MetaLine(d, ink.dim)
        }
    }
}

/**
 * 平板选集面板（设计稿 S08 标注 11）：「选集」标题、倒序与网格切换、带集数的线路 Tab、分段与选集，
 * 下面是同类推荐。面板常驻右侧，左侧信息不随选集滚动。
 */
@Composable
private fun WideEpisodePanel(
    d: VodDetail,
    ui: DetailUiState,
    line: PlayLine?,
    record: VodRecord?,
    grid: Boolean,
    vm: DetailViewModel,
    a: DetailActions,
    haze: HazeState,
    modifier: Modifier = Modifier,
) {
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Column(modifier.glassOver(haze, EpisodePanelShape, GlassLevel.Regular)) {
            Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("选集", style = PanelTitleStyle, modifier = Modifier.weight(1f))
                if (line != null) {
                    TextButton(onClick = vm::toggleReverse, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                        Icon(Icons.Rounded.SwapVert, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (ui.reverse) "倒序" else "正序")
                    }
                    GridToggle(grid) { vm.setGrid(!grid) }
                }
            }
            if (line != null && d.lines.isNotEmpty()) {
                LineTabs(d, ui.line, counts = true, onSelect = vm::selectLine, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp))
            }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 20.dp)) {
                if (line == null || d.lines.isEmpty()) {
                    item(key = "none") { NoEpisodes(ui.spiderSite, a.refresh, Modifier.padding(horizontal = 4.dp, vertical = 16.dp)) }
                } else {
                    item(key = "status") { EpisodeStatus(line, record, Modifier.padding(start = 4.dp, bottom = 12.dp)) }
                    item(key = "grid") {
                        EpisodeGrid(line, ui.reverse, grid, record?.takeIf { it.flag == line.flag }, serial = isSerial(d), tv = false, v7 = true) { index -> a.play(line, index, null) }
                    }
                }
                if (ui.recommend.isNotEmpty()) {
                    item(key = "recommend") {
                        Column {
                            Text(
                                ui.recommendTitle, style = MaterialTheme.typography.titleMedium.copy(fontSize = 19.sp, lineHeight = 26.sp),
                                fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, top = 28.dp, bottom = 12.dp),
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(ui.recommend, key = { it.vodId }) { item ->
                                    VodCard(item, onClick = { a.openItem(item) }, modifier = Modifier.width(96.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
