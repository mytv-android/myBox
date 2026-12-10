package com.github.mytv.box.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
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

/** 频道条实际显示的频道：推荐固定在第一个，紧接着是当前片源的分类（按站点返回的顺序，不存档）。 */
internal fun buildChannels(classes: List<VodClass>): List<HomeChannel> {
    val siteClasses = classes.mapNotNull { cls ->
        cls.typeName.trim().takeIf(String::isNotEmpty)?.let { HomeChannel.SiteClass(cls) }
    }.distinctBy { it.id }
    return listOf(HomeChannel.Rec) + siteClasses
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
    /** 打开频道管理：推荐页的数据来源与内容区排序、显隐。 */
    val onManage: () -> Unit,
)

// ------------------------------------------------------------------------------------- 频道管理

/**
 * 频道管理（设计稿 S03「频道管理」）：频道条固定是「推荐 + 当前片源的分类」，[classNames] 只做说明；
 * 能调的只有推荐页的数据来源与内容区排序、显隐，「恢复默认」重置推荐页内容。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChannelManagerSheet(
    discover: DiscoverUiState,
    dvm: DiscoverViewModel,
    classNames: List<String>,
    siteName: String?,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    GlassBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("频道管理", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        "推荐固定在第一个，后面自动跟着当前片源的分类",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.tvFocus(CircleShape)) { Icon(Icons.Rounded.Close, "关闭") }
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
                Text(
                    if (classNames.isEmpty()) "${siteName ?: "当前片源"}没有返回分类，频道条上只有推荐。"
                    else "${siteName ?: "当前片源"}的分类：${classNames.joinToString("、")}。",
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                DiscoverEditorContent(discover, dvm)
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TextButton(onClick = { dvm.resetLayout() }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("恢复默认") }
                Button(onClick = onDismiss, modifier = Modifier.weight(1f).height(48.dp).tvFocus(RoundedCornerShape(50))) { Text("完成") }
            }
        }
    }
}
