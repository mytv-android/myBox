package com.github.mytv.box.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.github.mytv.box.data.CatalogChannelDef
import com.github.mytv.box.data.HomeChannels
import com.github.mytv.box.tvbox.VodClass
import com.github.mytv.box.ui.components.GlassBottomSheet
import com.github.mytv.box.ui.discover.DiscoverEditorContent
import com.github.mytv.box.ui.discover.DiscoverUiState
import com.github.mytv.box.ui.discover.DiscoverViewModel
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.vod.catalog.CatalogGenreCard
import com.github.mytv.box.vod.catalog.CatalogItem
import com.github.mytv.box.vod.catalog.CatalogSection

// ------------------------------------------------------------------------------------- 频道模型

/** 频道条上的一个频道（设计稿 S03）：推荐固定第一个，其余是当前片源的分类。 */
internal sealed interface HomeChannel {
    val id: String
    val title: String

    data object Rec : HomeChannel {
        override val id: String = HomeChannels.REC
        override val title: String = "推荐"
    }

    data class SiteClass(val cls: VodClass) : HomeChannel {
        override val id: String get() = HomeChannels.classChannel(cls.typeName)
        override val title: String get() = cls.typeName
    }
}

/**
 * 频道条实际显示的频道：推荐固定在第一个。没保存过（[saved] 为 null）时列出当前片源返回的全部分类；
 * 保存过就按用户管理的顺序，当前片源没有的同名分类暂时隐藏（换回对应片源又会出现）。
 */
internal fun buildChannels(saved: List<String>?, classes: List<VodClass>): List<HomeChannel> {
    val byName = LinkedHashMap<String, VodClass>()
    classes.forEach { cls ->
        cls.typeName.trim().takeIf(String::isNotEmpty)?.let { byName.putIfAbsent(it, cls) }
    }
    val ids = if (saved == null) {
        listOf(HomeChannels.REC) + byName.keys.map(HomeChannels::classChannel)
    } else {
        HomeChannels.normalize(saved)
    }
    return ids.mapNotNull { id ->
        when {
            id == HomeChannels.REC -> HomeChannel.Rec
            else -> HomeChannels.className(id)?.let { byName[it] }?.let { HomeChannel.SiteClass(it) }
        }
    }
}

/** 推荐页里榜单当前选中的标签：没选过时是第一个。 */
internal fun Map<String, String>.tagOf(def: CatalogChannelDef): String = this[def.id] ?: def.tags.firstOrNull().orEmpty()

/** 首页目录内容的动作（设计稿 S03 / S24）：详情、题材、完整榜单、播出日历、在已有源中查找、Hero 简介、频道管理。 */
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

// ------------------------------------------------------------------------------------- 频道管理

private const val GRID_COLUMNS = 4
private val ChipHeight = 40.dp
private val ChipGapX = 8.dp
private val ChipGapY = 10.dp

/**
 * 频道管理（设计稿 S03「频道管理」）：两个页签，频道条与推荐页版块分开管理。
 * 「频道」：推荐固定第一个，其余是当前片源的分类（删除、长按拖动排序、添加；按分类名跨片源对应）；
 * 豆瓣、TMDB 的目录内容不混在这里。
 * 「推荐页内容」：数据来源与内容区排序、显隐。「恢复默认」只重置当前页签。
 * 电视上按确认键删除 / 添加，不支持拖动。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChannelManagerSheet(
    saved: List<String>?,
    discover: DiscoverUiState,
    dvm: DiscoverViewModel,
    classes: List<VodClass>,
    siteName: String?,
    initialTab: Int,
    onSave: (List<String>) -> Unit,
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
                    ChannelsTab(saved, classes, siteName, onSave)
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
    saved: List<String>?,
    classes: List<VodClass>,
    siteName: String?,
    onSave: (List<String>) -> Unit,
) {
    val tv = LocalIsTv.current
    val classNames = classes.map { it.typeName.trim() }.filter(String::isNotEmpty).distinct()
    // 没保存过 = 默认列出当前片源的全部分类；保存过按存档。任何改动都把完整列表存成显式存档
    val working = remember(saved, classNames) {
        saved?.let(HomeChannels::normalize) ?: (listOf(HomeChannels.REC) + classNames.map(HomeChannels::classChannel))
    }
    // 拖动时先改本地顺序，松手再存；存档变了（删除、添加、恢复默认）且没在拖时跟上存档
    val order = remember { mutableStateOf(working) }
    val dragging = remember { mutableStateOf<String?>(null) }
    val drag = remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(working) { if (dragging.value == null) order.value = working }
    val persist = rememberUpdatedState(onSave)
    val latest = rememberUpdatedState(working)
    var gridWidth by remember { mutableIntStateOf(0) }

    fun commit(next: List<String>) {
        val normalized = HomeChannels.normalize(next)
        order.value = normalized
        persist.value(normalized)
    }

    Caption("我的频道", if (tv) "按确认键删除" else "长按拖动排序")
    ChipGrid(Modifier.onSizeChanged { gridWidth = it.width }) {
        order.value.forEach { id ->
            key(id) {
                val fixed = id == HomeChannels.REC
                val active = dragging.value == id
                val dim = !fixed && HomeChannels.className(id) !in classNames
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
                            persist.value(final)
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
                    dim = dim,
                    onClick = if (tv && !fixed) ({ commit(HomeChannels.remove(order.value, id)) }) else null,
                    onRemove = if (fixed || tv) null else ({ commit(HomeChannels.remove(order.value, id)) }),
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

    if (classNames.isEmpty()) {
        Note("这个站点首页没有返回分类。")
    } else {
        val addable = classNames.filter { HomeChannels.classChannel(it) !in order.value }
        if (addable.isEmpty()) {
            Note("当前片源的分类都已经在「我的频道」里了。")
        } else {
            Caption("${siteName ?: "当前片源"} 的分类", "来自当前片源，可直接播放")
            ChipGrid {
                addable.forEach { name ->
                    key(name) { ManagerChip(name, ChipKind.Add, onClick = { commit(HomeChannels.add(order.value, HomeChannels.classChannel(name))) }) }
                }
            }
        }
    }
}

/** 管理面板里频道的显示名：站点分类频道就是分类名。 */
private fun channelLabel(id: String): String = when (id) {
    HomeChannels.REC -> "推荐"
    else -> HomeChannels.className(id) ?: id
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
