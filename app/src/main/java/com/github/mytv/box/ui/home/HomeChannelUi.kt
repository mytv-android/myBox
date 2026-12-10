package com.github.mytv.box.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import com.github.mytv.box.data.CatalogChannelDef
import com.github.mytv.box.data.CatalogChannelKind
import com.github.mytv.box.data.DiscoverPrefs
import com.github.mytv.box.data.DiscoverSections
import com.github.mytv.box.data.HomeChannels
import com.github.mytv.box.tvbox.VodClass
import com.github.mytv.box.ui.components.GlassBottomSheet
import com.github.mytv.box.ui.discover.DiscoverEditorContent
import com.github.mytv.box.ui.discover.DiscoverUiState
import com.github.mytv.box.ui.discover.DiscoverViewModel
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.vod.EmptyState
import com.github.mytv.box.ui.vod.PosterGridSkeleton
import com.github.mytv.box.ui.vod.Tone
import com.github.mytv.box.ui.vod.WidthClass
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.ui.vod.widthClass
import com.github.mytv.box.vod.catalog.CatalogGenreCard
import com.github.mytv.box.vod.catalog.CatalogItem
import com.github.mytv.box.vod.catalog.CatalogSection
import com.github.mytv.box.vod.catalog.airDateLabel
import com.github.mytv.box.vod.catalog.boardId
import com.github.mytv.box.vod.catalog.updatedAgoLabel

// ------------------------------------------------------------------------------------- 频道模型

/** 频道条上的一个频道（设计稿 S03），由存档里的 id、当前站点的分类与目录状态算出来。 */
internal sealed interface HomeChannel {
    val id: String
    val title: String

    data object Rec : HomeChannel {
        override val id: String = HomeChannels.REC
        override val title: String = "推荐"
    }

    data object Lib : HomeChannel {
        override val id: String = HomeChannels.LIB
        override val title: String = "片库"
    }

    data class Catalog(val def: CatalogChannelDef) : HomeChannel {
        override val id: String get() = def.id
        override val title: String get() = def.title
    }

    data class SiteClass(val cls: VodClass) : HomeChannel {
        override val id: String get() = HomeChannels.classChannel(cls.typeName)
        override val title: String get() = cls.typeName
    }
}

/**
 * 频道条实际显示的频道：存档先按来源开关与当前站点的分类过滤（[HomeChannels.visible]），
 * 再去掉从未成功过的目录频道（设计稿 S03「从未成功过时频道隐藏」）。
 */
internal fun buildChannels(saved: List<String>, discover: DiscoverUiState, classes: List<VodClass>): List<HomeChannel> {
    val byName = classes.associateBy { it.typeName.trim() }
    return HomeChannels.visible(saved, discover.prefs, byName.keys).mapNotNull { id ->
        when (id) {
            HomeChannels.REC -> HomeChannel.Rec
            HomeChannels.LIB -> HomeChannel.Lib
            else -> HomeChannels.className(id)?.let { name -> byName[name]?.let { HomeChannel.SiteClass(it) } }
                ?: HomeChannels.catalogDef(id)?.takeUnless { catalogDead(it, discover) }?.let { HomeChannel.Catalog(it) }
        }
    }
}

/** 目录频道是否「从未成功过」：豆瓣看默认标签的榜单；TMDB 频道看发现页快照取完后有没有对应内容。 */
private fun catalogDead(def: CatalogChannelDef, d: DiscoverUiState): Boolean = when (def.kind) {
    CatalogChannelKind.DoubanBoard -> d.boards[boardId(def.type, def.tags.first())]?.dead == true
    else -> !d.loading && !d.refreshing && catalogFeed(def, "", d).items.isEmpty()
}

/** 一个目录频道当前要显示的内容。 */
internal data class CatalogFeed(
    val items: List<CatalogItem> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val fetchedAt: Long = 0,
)

/** 目录频道的内容：豆瓣频道取 [tag] 对应的榜单；TMDB 频道取发现页快照里的内容区或题材卡。 */
internal fun catalogFeed(def: CatalogChannelDef, tag: String, d: DiscoverUiState): CatalogFeed = when (def.kind) {
    CatalogChannelKind.DoubanBoard -> d.boards[boardId(def.type, tag.ifEmpty { def.tags.first() })].let { b ->
        CatalogFeed(b?.items.orEmpty(), loading = b == null || b.loading, error = b?.error, fetchedAt = b?.section?.fetchedAt ?: 0)
    }
    CatalogChannelKind.Section -> d.snapshot?.section(def.ref).let { s ->
        CatalogFeed(s?.items.orEmpty(), loading = (d.loading || d.refreshing) && s?.hasContent != true, error = s?.error, fetchedAt = s?.fetchedAt ?: 0)
    }
    CatalogChannelKind.Genre -> d.snapshot?.section(DiscoverSections.Genres.id).let { s ->
        val card = s?.genres?.firstOrNull { it.id == def.ref }
        CatalogFeed(card?.items.orEmpty(), loading = (d.loading || d.refreshing) && card == null, error = s?.error, fetchedAt = s?.fetchedAt ?: 0)
    }
}

/** 频道当前选中的榜单标签：没选过时是第一个。 */
internal fun Map<String, String>.tagOf(def: CatalogChannelDef): String = this[def.id] ?: def.tags.firstOrNull().orEmpty()

/** 首页目录内容的动作（设计稿 S03 / S24）：详情弹层、题材、完整榜单、播出日历、在已有源中查找、Hero 简介、频道管理。 */
internal class CatalogActions(
    val onDetail: (CatalogItem) -> Unit,
    val onGenre: (CatalogGenreCard) -> Unit,
    val onList: (CatalogSection) -> Unit,
    val onCalendar: (CatalogSection) -> Unit,
    val onSearch: (CatalogItem) -> Unit,
    /** Hero 停在某个目录条目上：没有简介时去补一句。 */
    val onHero: (CatalogItem) -> Unit,
    /** 打开频道管理：0 = 频道，1 = 推荐页内容。 */
    val onManage: (Int) -> Unit,
)

// ------------------------------------------------------------------------------------- 目录频道页

/** 让网格里的整行内容（横向滚动的 Chip）伸进网格左右留白，滚动时不在页边被裁掉。 */
internal fun Modifier.bleed(horizontal: Dp): Modifier = layout { measurable, constraints ->
    val extra = horizontal.roundToPx()
    if (!constraints.hasBoundedWidth || extra == 0) {
        val p = measurable.measure(constraints)
        return@layout layout(p.width, p.height) { p.place(0, 0) }
    }
    val wide = constraints.maxWidth + extra * 2
    val placeable = measurable.measure(constraints.copy(minWidth = wide, maxWidth = wide))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
}

/**
 * 目录频道（设计稿 S03「热门电影频道」）：榜单标签 Chip、「豆瓣 · 23 分钟前更新」、整页海报网格。
 * 前三名排名角标用主色；评分写在右上角并带来源；没查过可播源的条目不标「N 个源」（目前没有匹配缓存）。
 * 电视上 [onFocusItem] 让背景大图跟随焦点海报。
 */
@Composable
internal fun CatalogChannelPage(
    def: CatalogChannelDef,
    discover: DiscoverUiState,
    tag: String,
    onTag: (String) -> Unit,
    onRetry: () -> Unit,
    onItem: (CatalogItem) -> Unit,
    state: LazyGridState,
    contentPadding: PaddingValues,
    onFocusItem: ((CatalogItem) -> Unit)? = null,
) {
    val tv = LocalIsTv.current
    val compact = widthClass() == WidthClass.Compact
    val feed = catalogFeed(def, tag, discover)
    val pad = if (tv) 4.dp else Space.Page
    // 取不到的标签直接不显示（设计稿 S03「榜单标签」）；当前选中的标签总是保留
    val tags = def.tags.filter { it == tag || discover.boards[boardId(def.type, it)]?.dead != true }
    val airing = def.kind == CatalogChannelKind.Section && def.ref == DiscoverSections.Airing.id
    LazyVerticalGrid(
        state = state,
        columns = when {
            tv -> GridCells.Adaptive(150.dp)
            compact -> GridCells.Fixed(3)
            else -> GridCells.Adaptive(132.dp)
        },
        contentPadding = PaddingValues(
            start = pad, end = pad,
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(if (tv) 20.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (tv) 20.dp else 18.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (tags.size > 1) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "#tags") {
                LazyRow(
                    Modifier.bleed(pad),
                    contentPadding = PaddingValues(horizontal = pad),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(tags, key = { it }) { t ->
                        val selected = t == tag
                        FilterChip(
                            selected = selected,
                            onClick = { onTag(t) },
                            label = { Text(t, style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp)) },
                            shape = RoundedCornerShape(50),
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer),
                            modifier = Modifier.tvFocus(RoundedCornerShape(50), 1.05f),
                        )
                    }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }, key = "#updated") { UpdatedLine(def, feed) }
        when {
            feed.items.isEmpty() && feed.loading -> item(span = { GridItemSpan(maxLineSpan) }, key = "#skeleton") {
                PosterGridSkeleton(columns = if (tv) 6 else 3, rows = 3)
            }
            feed.items.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }, key = "#empty") {
                Box(Modifier.fillMaxWidth().height(420.dp)) {
                    EmptyState(
                        Icons.Rounded.CloudOff, "「${def.title}」暂时取不到",
                        feed.error ?: "目录来源没有返回内容；目录只取元数据，不影响站点播放。",
                        tone = Tone.Neutral, primary = "重试" to onRetry,
                    )
                }
            }
            else -> itemsIndexed(feed.items, key = { i, it -> "${it.id}#$i" }) { i, item ->
                CatalogRankCard(
                    item, rank = if (def.ranked) i + 1 else null, airing = airing,
                    onClick = { onItem(item) },
                    onFocus = onFocusItem?.let { f -> { f(item) } },
                )
            }
        }
    }
}

/** 「豆瓣 · 23 分钟前更新」（设计稿 S03）；刷新失败但有旧数据时补一句。 */
@Composable
private fun UpdatedLine(def: CatalogChannelDef, feed: CatalogFeed) {
    val c = MaterialTheme.colorScheme
    val small = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp)
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Schedule, null, Modifier.size(16.dp), tint = c.onSurfaceVariant)
        Spacer(Modifier.width(6.dp))
        val age = updatedAgoLabel(feed.fetchedAt) ?: if (feed.loading) "正在更新…" else "还没有数据"
        Text("${def.sourceLabel} · $age", style = small, color = c.onSurfaceVariant, maxLines = 1)
        if (feed.error != null && feed.items.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            Text("刷新失败，显示的是上次的数据", style = small, color = c.error, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        }
        Spacer(Modifier.weight(1f))
        if (feed.loading && feed.items.isNotEmpty()) SmallLoading()
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SmallLoading() = LoadingIndicator(Modifier.size(24.dp))

/**
 * 目录海报卡（设计稿 S03 `.home-grid .card`）：排名左上（前三名主色）、来源评分右上，
 * 播出日历频道左下标「今天 / 周三」。目录条目没有播放地址，点开是目录详情。
 */
@Composable
internal fun CatalogRankCard(
    item: CatalogItem,
    rank: Int?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    airing: Boolean = false,
    onFocus: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(16.dp)
    val c = MaterialTheme.colorScheme
    Column(modifier) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                .then(if (onFocus != null) Modifier.onFocusChanged { if (it.hasFocus) onFocus() } else Modifier)
                .tvFocus(shape).clip(shape).background(c.surfaceContainerHigh)
                .clickable(onClick = onClick),
        ) {
            AsyncImage(item.poster ?: item.backdrop, item.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (rank != null) {
                val top = rank <= 3
                Box(
                    Modifier.align(Alignment.TopStart).clip(RoundedCornerShape(bottomEnd = 10.dp))
                        .background(if (top) c.primary else Color.Black.copy(alpha = .55f))
                        .defaultMinSize(minWidth = 26.dp, minHeight = 24.dp).padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("$rank", color = if (top) c.onPrimary else Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
            item.scoreLabel?.let { score ->
                Surface(
                    color = c.tertiaryContainer.copy(alpha = .94f), contentColor = c.onTertiaryContainer,
                    shape = RoundedCornerShape(bottomStart = 8.dp), modifier = Modifier.align(Alignment.TopEnd),
                ) {
                    Text(score, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
            if (airing) {
                airDateLabel(item.airDate)?.let { day ->
                    Surface(
                        color = c.primary.copy(alpha = .92f), contentColor = c.onPrimary,
                        shape = RoundedCornerShape(topEnd = 8.dp), modifier = Modifier.align(Alignment.BottomStart),
                    ) {
                        Text(day, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
            }
        }
        Text(
            item.title, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
            fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp, start = 2.dp, end = 2.dp),
        )
        val sub = catalogSubtitle(item, airing)
        if (sub.isNotEmpty()) {
            Text(
                sub, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
                color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}

/** 卡片副标题：「2025 · 科幻」；豆瓣榜单没有年份与类型时用「更新至 12 集」之类的备注，再不行写电影 / 剧集。 */
internal fun catalogSubtitle(item: CatalogItem, airing: Boolean = false): String {
    if (airing) return listOfNotNull(item.episodeLabel).joinToString(" · ")
    val extra = item.remark?.split(" · ")?.firstOrNull { it.isNotBlank() && !it.startsWith("豆瓣") }
    val parts = listOfNotNull(item.year?.toString(), item.genres.firstOrNull(), extra)
    return parts.ifEmpty { listOf(item.typeLabel) }.joinToString(" · ")
}

// ------------------------------------------------------------------------------------- 频道管理

private const val GRID_COLUMNS = 4
private val ChipHeight = 40.dp
private val ChipGapX = 8.dp
private val ChipGapY = 10.dp

/**
 * 频道管理（设计稿 S03「频道管理」）：两个页签。
 * 「频道」：我的频道（推荐固定第一，其余可删、长按拖动排序）、可添加的目录频道、当前站点的分类；
 * 「推荐页内容」：原「编辑发现页」的数据来源与内容区排序、显隐。「恢复默认」只重置当前页签。
 * 电视上按确认键删除 / 添加，不支持拖动。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChannelManagerSheet(
    saved: List<String>,
    discover: DiscoverUiState,
    dvm: DiscoverViewModel,
    classNames: List<String>,
    siteName: String?,
    initialTab: Int,
    onUpdate: ((List<String>) -> List<String>) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val tv = LocalIsTv.current
    var tab by rememberSaveable { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    GlassBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("频道管理", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (tv) "按确认键删除或添加频道；推荐固定在第一个" else "长按拖动排序；推荐固定在第一个",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.tvFocus(CircleShape)) { Icon(Icons.Rounded.Close, "关闭") }
            }
            Row(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SheetTab("频道", tab == 0) { tab = 0 }
                SheetTab("推荐页内容", tab == 1) { tab = 1 }
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                if (tab == 0) {
                    ChannelsTab(saved, discover.prefs, classNames, siteName, onUpdate)
                } else {
                    Box(Modifier.padding(horizontal = 24.dp)) { DiscoverEditorContent(discover, dvm) }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TextButton(onClick = { if (tab == 0) onReset() else dvm.resetLayout() }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("恢复默认") }
                Button(onClick = onDismiss, modifier = Modifier.weight(1f).height(48.dp).tvFocus(RoundedCornerShape(50))) { Text("完成") }
            }
        }
    }
}

/** 面板里的药丸页签（设计稿 `.tabs.pills`）。 */
@Composable
private fun SheetTab(text: String, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(50)
    Surface(
        onClick = onClick, shape = shape,
        color = if (selected) c.secondaryContainer else Color.Transparent,
        contentColor = if (selected) c.onSecondaryContainer else c.onSurfaceVariant,
        border = if (selected) null else BorderStroke(1.dp, c.outlineVariant),
        modifier = Modifier.tvFocus(shape),
    ) {
        Text(
            text, style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp),
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
        )
    }
}

@Composable
private fun ChannelsTab(
    saved: List<String>,
    prefs: DiscoverPrefs,
    classNames: List<String>,
    siteName: String?,
    onUpdate: ((List<String>) -> List<String>) -> Unit,
) {
    val tv = LocalIsTv.current
    // 拖动时先改本地顺序，松手再存；存档变了（删除、添加、恢复默认）且没在拖时跟上存档
    val order = remember { mutableStateOf(HomeChannels.normalize(saved)) }
    val dragging = remember { mutableStateOf<String?>(null) }
    val drag = remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(saved) { if (dragging.value == null) order.value = HomeChannels.normalize(saved) }
    val persist = rememberUpdatedState(onUpdate)
    val latest = rememberUpdatedState(saved)
    var gridWidth by remember { mutableIntStateOf(0) }
    val visible = HomeChannels.visible(order.value, prefs, classNames)

    Caption("我的频道", "显示在频道条上")
    ChipGrid(Modifier.onSizeChanged { gridWidth = it.width }) {
        order.value.forEach { id ->
            key(id) {
                val fixed = id == HomeChannels.REC
                val active = dragging.value == id
                val dragModifier = if (fixed || tv) Modifier else Modifier.pointerInput(id) {
                    val gapX = ChipGapX.toPx()
                    val pitchY = (ChipHeight + ChipGapY).toPx()
                    fun pitchX() = (gridWidth - gapX * (GRID_COLUMNS - 1)) / GRID_COLUMNS + gapX
                    fun cellOf(index: Int) = Offset((index % GRID_COLUMNS) * pitchX(), (index / GRID_COLUMNS) * pitchY)
                    // 手指所在的格子 = 起点格子 + 累计位移；格子变了就把频道挪过去，残差留给拖动中的平移
                    var origin = Offset.Zero
                    var total = Offset.Zero
                    detectDragGesturesAfterLongPress(
                        onDragStart = {
                            dragging.value = id
                            origin = cellOf(order.value.indexOf(id))
                            total = Offset.Zero
                            drag.value = Offset.Zero
                        },
                        onDragEnd = {
                            val final = order.value
                            dragging.value = null
                            drag.value = Offset.Zero
                            persist.value { final }
                        },
                        onDragCancel = {
                            dragging.value = null
                            drag.value = Offset.Zero
                            order.value = HomeChannels.normalize(latest.value)
                        },
                    ) { change, amount ->
                        change.consume()
                        total += amount
                        val point = origin + total
                        val col = ((point.x + pitchX() / 2) / pitchX()).toInt().coerceIn(0, GRID_COLUMNS - 1)
                        val row = ((point.y + pitchY / 2) / pitchY).toInt().coerceAtLeast(0)
                        val target = (row * GRID_COLUMNS + col).coerceIn(1, order.value.lastIndex)
                        if (target != order.value.indexOf(id)) order.value = HomeChannels.moveTo(order.value, id, target)
                        drag.value = point - cellOf(order.value.indexOf(id))
                    }
                }
                ManagerChip(
                    label = channelLabel(id),
                    style = if (fixed) ChipKind.Fixed else ChipKind.Mine,
                    dim = id !in visible,
                    onClick = if (tv && !fixed) ({ onUpdate { HomeChannels.remove(it, id) } }) else null,
                    onRemove = if (fixed || tv) null else ({ onUpdate { HomeChannels.remove(it, id) } }),
                    modifier = dragModifier
                        .zIndex(if (active) 1f else 0f)
                        .graphicsLayer {
                            if (active) {
                                translationX = drag.value.x
                                translationY = drag.value.y
                                scaleX = 1.06f
                                scaleY = 1.06f
                                rotationZ = -2f
                            }
                        }
                        .then(if (active) Modifier.shadow(8.dp, RoundedCornerShape(12.dp)) else Modifier),
                )
            }
        }
    }

    Caption("目录频道", "豆瓣、TMDB，不含播放地址")
    val addable = HomeChannels.addableCatalog(order.value, prefs)
    if (addable.isEmpty()) {
        Note(if (!prefs.enabled) "目录已在「设置 › 源与配置 › 发现」里关闭" else "目录频道都已经加上了")
    } else {
        ChipGrid {
            addable.forEach { def ->
                key(def.id) { ManagerChip(def.title, ChipKind.Add, onClick = { onUpdate { HomeChannels.add(it, def.id) } }) }
            }
        }
    }

    if (classNames.isNotEmpty()) {
        Caption("${siteName ?: "当前站点"} 的分类", "来自当前片源，可直接播放")
        val classes = HomeChannels.addableClasses(order.value, classNames)
        if (classes.isEmpty()) {
            Note("分类都已经加上了")
        } else {
            ChipGrid {
                classes.forEach { name ->
                    key(name) { ManagerChip(name, ChipKind.Add, onClick = { onUpdate { HomeChannels.add(it, HomeChannels.classChannel(name)) } }) }
                }
            }
        }
    }
}

/** 管理面板里频道的显示名：站点分类频道就是分类名。 */
private fun channelLabel(id: String): String = when (id) {
    HomeChannels.REC -> "推荐"
    HomeChannels.LIB -> "片库"
    else -> HomeChannels.className(id) ?: HomeChannels.catalogDef(id)?.title ?: id
}

@Composable
private fun Caption(title: String, note: String) {
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
        Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text(note, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp), color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
    )
}

/** 四列等宽的频道格子：所有频道挂在同一个父布局下，拖动换位时频道不会被重建，手势不中断。 */
@Composable
private fun ChipGrid(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier.fillMaxWidth().padding(horizontal = 20.dp)) { measurables, constraints ->
        val gapX = ChipGapX.roundToPx()
        val gapY = ChipGapY.roundToPx()
        val width = constraints.maxWidth
        val cellW = ((width - gapX * (GRID_COLUMNS - 1)) / GRID_COLUMNS).coerceAtLeast(0)
        val placeables = measurables.map { it.measure(Constraints.fixed(cellW, ChipHeight.roundToPx())) }
        val rows = (placeables.size + GRID_COLUMNS - 1) / GRID_COLUMNS
        val rowH = ChipHeight.roundToPx()
        val height = if (rows == 0) 0 else rows * rowH + (rows - 1) * gapY
        layout(width, height) {
            placeables.forEachIndexed { i, p -> p.place((i % GRID_COLUMNS) * (cellW + gapX), (i / GRID_COLUMNS) * (rowH + gapY)) }
        }
    }
}

private enum class ChipKind { Fixed, Mine, Add }

/** 频道格子（设计稿 `.chm`）：推荐带图钉、我的频道右上角是删除小圆钮、可添加的是描边加号。 */
@Composable
private fun ManagerChip(
    label: String,
    style: ChipKind,
    modifier: Modifier = Modifier,
    dim: Boolean = false,
    onClick: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Box(modifier) {
        Surface(
            onClick = onClick ?: {},
            enabled = onClick != null,
            shape = shape,
            color = when (style) {
                ChipKind.Fixed -> c.secondaryContainer
                ChipKind.Mine -> c.surfaceContainerHigh
                ChipKind.Add -> Color.Transparent
            },
            contentColor = when (style) {
                ChipKind.Fixed -> c.onSecondaryContainer
                ChipKind.Mine -> if (dim) c.onSurfaceVariant.copy(alpha = .6f) else c.onSurface
                ChipKind.Add -> c.onSurfaceVariant
            },
            border = if (style == ChipKind.Add) BorderStroke(1.dp, c.outlineVariant) else null,
            modifier = Modifier.fillMaxSize().tvFocus(shape, 1.05f),
        ) {
            Row(Modifier.fillMaxSize().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                when (style) {
                    ChipKind.Fixed -> Icon(Icons.Rounded.PushPin, null, Modifier.size(16.dp))
                    ChipKind.Add -> Icon(Icons.Rounded.Add, null, Modifier.size(16.dp), tint = c.primary)
                    ChipKind.Mine -> Unit
                }
                if (style != ChipKind.Mine) Spacer(Modifier.width(4.dp))
                Text(
                    label, style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                    fontWeight = if (style == ChipKind.Fixed) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onRemove != null) {
            Box(
                Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp).size(22.dp).clip(CircleShape)
                    .clickable(onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(18.dp).clip(CircleShape).background(c.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, "删除$label", Modifier.size(12.dp), tint = c.onSurfaceVariant)
                }
            }
        }
    }
}
