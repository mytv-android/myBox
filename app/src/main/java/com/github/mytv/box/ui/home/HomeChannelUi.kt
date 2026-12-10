package com.github.mytv.box.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.box.data.CatalogChannelDef
import com.github.mytv.box.data.HomeChannels
import com.github.mytv.box.tvbox.VodClass
import com.github.mytv.box.ui.components.GlassBottomSheet
import com.github.mytv.box.ui.discover.DiscoverEditorContent
import com.github.mytv.box.ui.discover.DiscoverUiState
import com.github.mytv.box.ui.discover.DiscoverViewModel
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.vod.catalog.CatalogGenreCard
import com.github.mytv.box.vod.catalog.CatalogItem
import com.github.mytv.box.vod.catalog.CatalogSection

// ------------------------------------------------------------------------------------- 频道模型

/** 频道条上的一个频道（设计稿 S03），推荐固定第一个，其余是片库与当前片源的分类。 */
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

    data class SiteClass(val cls: VodClass) : HomeChannel {
        override val id: String get() = HomeChannels.classChannel(cls.typeName)
        override val title: String get() = cls.typeName
    }
}

/**
 * 频道条实际显示的频道：推荐固定在第一个，紧接着是当前片源的分类（按站点返回的顺序，不存档），
 * 最后是片库（频道管理里可以隐藏）。
 */
internal fun buildChannels(saved: List<String>, classes: List<VodClass>): List<HomeChannel> {
    val siteClasses = classes.mapNotNull { cls ->
        cls.typeName.trim().takeIf(String::isNotEmpty)?.let { HomeChannel.SiteClass(cls) }
    }.distinctBy { it.id }
    return listOf(HomeChannel.Rec) + siteClasses + if (HomeChannels.LIB in saved) listOf(HomeChannel.Lib) else emptyList()
}

/** 推荐页里榜单当前选中的标签：没选过时是第一个。 */
internal fun Map<String, String>.tagOf(def: CatalogChannelDef): String = this[def.id] ?: def.tags.firstOrNull().orEmpty()

/** 首页目录内容的动作（设计稿 S03 / S24）：详情、题材、完整榜单、播出日历、在已有源中查找、Hero 简介、推荐页编辑。 */
internal class CatalogActions(
    val onDetail: (CatalogItem) -> Unit,
    val onGenre: (CatalogGenreCard) -> Unit,
    val onList: (CatalogSection) -> Unit,
    val onCalendar: (CatalogSection) -> Unit,
    val onSearch: (CatalogItem) -> Unit,
    /** Hero 停在某个目录条目上：没有简介时去补一句。 */
    val onHero: (CatalogItem) -> Unit,
    /** 打开推荐页编辑：0 = 频道，1 = 推荐页内容。 */
    val onManage: (Int) -> Unit,
)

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

// ------------------------------------------------------------------------------------- 频道管理

private const val GRID_COLUMNS = 4
private val ChipHeight = 40.dp
private val ChipGapX = 8.dp
private val ChipGapY = 10.dp

/**
 * 频道管理（设计稿 S03「频道管理」）：两个页签。
 * 「频道」：推荐固定在第一个，片库可以隐藏；当前片源的分类自动排在推荐后面，随片源变化，不在这里增删；
 * 「推荐页内容」：数据来源与内容区排序、显隐。「恢复默认」只重置当前页签。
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
    var tab by rememberSaveable { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    GlassBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("频道管理", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        "推荐固定在第一个，后面跟着当前片源的分类",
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
                    ChannelsTab(saved, classNames, siteName, onUpdate)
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
    classNames: List<String>,
    siteName: String?,
    onUpdate: ((List<String>) -> List<String>) -> Unit,
) {
    val ids = HomeChannels.normalize(saved)
    val lib = HomeChannels.LIB in ids
    Caption("我的频道", "推荐固定在第一个")
    ChipGrid {
        key(HomeChannels.REC) { ManagerChip("推荐", ChipKind.Fixed) }
        key(HomeChannels.LIB) {
            ManagerChip(
                label = "片库",
                style = if (lib) ChipKind.Mine else ChipKind.Add,
                onClick = if (lib) null else ({ onUpdate { HomeChannels.add(it, HomeChannels.LIB) } }),
                onRemove = if (lib) ({ onUpdate { HomeChannels.remove(it, HomeChannels.LIB) } }) else null,
            )
        }
    }

    Caption("${siteName ?: "当前片源"} 的分类", "自动排在推荐后面")
    if (classNames.isEmpty()) {
        Note("这个站点首页没有返回分类。换一个站点，频道条上就只剩推荐与片库。")
    } else {
        Note(classNames.joinToString("、") + "。分类随片源自动更新，不用逐个添加。")
    }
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

/** 四列等宽的频道格子。 */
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

/** 频道格子（设计稿 `.chm`）：固定频道带图钉、已添加的右上角是删除小圆钮、可添加的是描边加号。 */
@Composable
private fun ManagerChip(
    label: String,
    style: ChipKind,
    onClick: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Box {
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
                ChipKind.Mine -> c.onSurface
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
