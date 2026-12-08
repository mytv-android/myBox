package com.mytv.box.ui.records

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.mytv.box.AppContainer
import com.mytv.box.data.ConfigState
import com.mytv.box.ui.home.ContinueCard
import com.mytv.box.ui.navigation.DetailRoute
import com.mytv.box.ui.navigation.DownloadsRoute
import com.mytv.box.ui.navigation.FavoritesRoute
import com.mytv.box.ui.navigation.HistoryRoute
import com.mytv.box.ui.navigation.LocalDataRoute
import com.mytv.box.ui.navigation.VodPlayerRoute
import com.mytv.box.ui.vod.tvFocus
import com.mytv.box.vod.RecordGroups
import com.mytv.box.vod.db.DownloadState

/**
 * 「我的」页里点播的部分（设计稿 S14）：统计、继续观看，以及观看历史、收藏、追更、下载、本机数据五个入口。
 * 记录只保存在本机，统计数字点进去是对应列表。
 */
@Composable
fun VodMineSection(container: AppContainer, open: (NavKey) -> Unit) {
    val history by container.history.observe().collectAsStateWithLifecycle(emptyList())
    val collects by container.favorites.observe().collectAsStateWithLifecycle(emptyList())
    val tasks by container.downloads.tasks.collectAsStateWithLifecycle(emptyList())
    val config by container.sources.state.collectAsStateWithLifecycle()
    val hidden by container.vodExtras.vodPrefs().observeHidden().collectAsStateWithLifecycle(emptyList())
    val keys = (config as? ConfigState.Ready)?.config?.sites?.map { it.key }?.toSet().orEmpty()
    val hiddenMap = hidden.associate { RecordGroups.key(it.sourceKey, it.vodId) to it.hiddenAt }
    val continueList = history.filter { !it.finished && it.sourceKey in keys && (hiddenMap[RecordGroups.key(it.sourceKey, it.vodId)] ?: 0L) < it.updateTime }.take(10)
    val follows = collects.count { it.follow }
    val updates = collects.count { it.follow && it.hasUpdate }
    val running = tasks.count { it.state == DownloadState.RUNNING || it.state == DownloadState.QUEUED }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Stat("${history.size}", "看过", Modifier.weight(1f)) { open(HistoryRoute) }
            Stat("${collects.size}", "收藏", Modifier.weight(1f)) { open(FavoritesRoute()) }
            Stat("$follows", "追更", Modifier.weight(1f), badge = updates > 0) { open(FavoritesRoute(followOnly = true)) }
            Stat("${tasks.size}", "下载", Modifier.weight(1f)) { open(DownloadsRoute) }
        }
        if (continueList.isNotEmpty()) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("继续观看", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { open(HistoryRoute) }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("全部") }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(continueList, key = { it.id }) { r ->
                        ContinueCard(
                            r, Modifier.width(200.dp),
                            onClick = { open(VodPlayerRoute(r.sourceKey, r.vodId, r.vodName, r.vodPic, r.flag, r.episodeIndex)) },
                            onLongClick = { open(DetailRoute(r.sourceKey, r.vodId, r.vodName, r.vodPic)) },
                        )
                    }
                }
            }
        }
        Card {
            EntryRow(Icons.Rounded.History, "观看历史", "${history.size} 条") { open(HistoryRoute) }
            EntryRow(Icons.Rounded.Bookmarks, "收藏", "${collects.size} 部") { open(FavoritesRoute()) }
            EntryRow(Icons.Rounded.NotificationsActive, "追更", if (updates > 0) "$updates 部有更新" else "$follows 部", badge = updates > 0) { open(FavoritesRoute(followOnly = true)) }
            EntryRow(Icons.Rounded.Download, "下载", if (running > 0) "$running 个进行中" else "${tasks.size} 集") { open(DownloadsRoute) }
            EntryRow(Icons.Rounded.Storage, "本机数据", "保留条数、备份与恢复") { open(LocalDataRoute) }
        }
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier, badge: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Surface(onClick = onClick, shape = shape, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = modifier.tvFocus(shape)) {
        Column(Modifier.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (badge) Badge(Modifier.padding(start = 2.dp))
            }
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun EntryRow(icon: ImageVector, title: String, subtitle: String, badge: Boolean = false, onClick: () -> Unit) {
    ListItem(
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (badge) Badge { Text("新") }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.tvFocus(RoundedCornerShape(12.dp)).clickable(onClick = onClick),
    )
}
