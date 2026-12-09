package com.mytv.box.ui.records

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import coil3.compose.AsyncImage
import com.mytv.box.AppContainer
import com.mytv.box.data.ConfigState
import com.mytv.box.data.db.VodCollect
import com.mytv.box.ui.home.ContinueCard
import com.mytv.box.ui.navigation.DetailRoute
import com.mytv.box.ui.navigation.DownloadsRoute
import com.mytv.box.ui.navigation.FavoritesRoute
import com.mytv.box.ui.navigation.FeedbackRoute
import com.mytv.box.ui.navigation.HistoryRoute
import com.mytv.box.ui.navigation.LocalDataRoute
import com.mytv.box.ui.navigation.SourcesRoute
import com.mytv.box.ui.navigation.VodPlayerRoute
import com.mytv.box.ui.vod.WidthClass
import com.mytv.box.ui.vod.tvFocus
import com.mytv.box.ui.vod.widthClass
import com.mytv.box.vod.RecordGroups
import com.mytv.box.vod.db.DownloadState
import com.mytv.box.vod.follow.FollowCheck
import java.time.Instant
import java.time.ZoneId

/**
 * 「我的」页里点播的部分（设计稿 S14）：本机身份、统计、继续观看，以及观看历史、收藏、追更、下载、本机数据入口。
 * 没有账号：头像与名字只用来区分设备。宽屏把左栏目录与右侧概览拆开。
 */
@Composable
fun VodMineSection(container: AppContainer, open: (NavKey) -> Unit) {
    val history by container.history.observe().collectAsStateWithLifecycle(emptyList())
    val collects by container.favorites.observe().collectAsStateWithLifecycle(emptyList())
    val tasks by container.downloads.tasks.collectAsStateWithLifecycle(emptyList())
    val config by container.sources.state.collectAsStateWithLifecycle()
    val hidden by container.vodExtras.vodPrefs().observeHidden().collectAsStateWithLifecycle(emptyList())
    val prefs by container.vodExtras.vodPrefs().observeAll().collectAsStateWithLifecycle(emptyList())
    val keys = (config as? ConfigState.Ready)?.config?.sites?.map { it.key }?.toSet().orEmpty()
    val hiddenMap = hidden.associate { RecordGroups.key(it.sourceKey, it.vodId) to it.hiddenAt }
    val continueList = history.filter { !it.finished && it.sourceKey in keys && (hiddenMap[RecordGroups.key(it.sourceKey, it.vodId)] ?: 0L) < it.updateTime }.take(10)
    val follows = collects.count { it.follow }
    val updates = collects.count { it.follow && it.hasUpdate }
    val updateList = collects.filter { it.follow && it.hasUpdate }
    val running = tasks.filter { it.state == DownloadState.RUNNING || it.state == DownloadState.QUEUED }
    val deviceName = remember(container) { container.media.settings.deviceName().trim().ifEmpty { "本机" } }
    val monthMs = remember(history) {
        val monthStart = Instant.now().atZone(ZoneId.systemDefault()).toLocalDate().withDayOfMonth(1)
            .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        history.filter { it.updateTime >= monthStart }.sumOf { it.positionMs }
    }
    val monthLabel = when {
        monthMs >= 3_600_000 -> "${monthMs / 3_600_000} 时"
        monthMs >= 60_000 -> "${monthMs / 60_000} 分"
        else -> "0 分"
    }
    val seen = prefs.associate { RecordGroups.key(it.sourceKey, it.vodId) to it.seenEpisodes }
    val width = widthClass()

    val stats: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Stat("${history.size}", "看过", Modifier.weight(1f)) { open(HistoryRoute) }
            Stat("${collects.size}", "收藏", Modifier.weight(1f)) { open(FavoritesRoute()) }
            Stat("$follows", "追更", Modifier.weight(1f), badge = updates > 0) { open(FavoritesRoute(followOnly = true)) }
            Stat(monthLabel, "本月", Modifier.weight(1f)) { open(HistoryRoute) }
        }
    }
    val entries: @Composable () -> Unit = {
        Card {
            EntryRow(Icons.Rounded.History, "观看历史", "${history.size} 条") { open(HistoryRoute) }
            EntryRow(Icons.Rounded.Bookmarks, "收藏", "${collects.size} 部") { open(FavoritesRoute()) }
            EntryRow(Icons.Rounded.NotificationsActive, "追更", if (updates > 0) "$updates 部有更新" else "$follows 部", badge = updates > 0) { open(FavoritesRoute(followOnly = true)) }
            EntryRow(Icons.Rounded.Download, "下载", if (running.isNotEmpty()) "${running.size} 个进行中" else "${tasks.size} 集") { open(DownloadsRoute) }
            // 设计稿 S14：源中心与帮助反馈也在「我的」的入口列表里
            EntryRow(Icons.Rounded.Dns, "源中心", "${keys.size} 个站点，配置与直播源") { open(SourcesRoute) }
            EntryRow(Icons.Rounded.Storage, "本机数据", "保留条数、备份与恢复") { open(LocalDataRoute) }
            EntryRow(Icons.Rounded.BugReport, "帮助与反馈", "崩溃报告、运行日志与诊断") { open(FeedbackRoute) }
        }
    }

    if (width != WidthClass.Compact) {
        // 平板 / 宽屏 / 电视（≥600 dp）：左侧目录，右侧一页看完继续观看、追更、下载与本机数据
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(Modifier.width(if (width == WidthClass.Expanded) 300.dp else 240.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                IdentityHeader(deviceName)
                stats()
                entries()
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Overview(
                    continueList = continueList,
                    updates = updateList,
                    seen = seen,
                    running = running,
                    allTasks = tasks.size,
                    history = history.size,
                    collects = collects.size,
                    follows = follows,
                    freeBytes = remember(tasks.size) { container.downloads.freeSpace() },
                    open = open,
                )
            }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            IdentityHeader(deviceName)
            stats()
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
            if (updateList.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("追更：$updates 部有更新", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { open(FavoritesRoute(followOnly = true)) }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("管理追更") }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(updateList, key = { it.id }) { c ->
                        FollowUpdateCard(c, FollowCheck.newEpisodes(c, seen[RecordGroups.key(c.sourceKey, c.vodId)] ?: -1)) {
                            open(DetailRoute(c.sourceKey, c.vodId, c.name, c.pic))
                        }
                    }
                }
            }
            entries()
        }
    }
}

@Composable
private fun IdentityHeader(name: String) {
    val c = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Surface(shape = RoundedCornerShape(18.dp), color = c.primaryContainer, modifier = Modifier.size(56.dp)) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    name.trim().firstOrNull()?.toString() ?: "本",
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = c.onPrimaryContainer,
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Smartphone, null, Modifier.size(15.dp), tint = c.onSurfaceVariant)
                Spacer(Modifier.width(4.dp))
                Text(
                    "记录只保存在这台设备，不涉及账号",
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 宽屏概览：继续观看、追更更新、下载与本机数据。 */
@Composable
private fun Overview(
    continueList: List<com.mytv.box.data.db.VodRecord>,
    updates: List<VodCollect>,
    seen: Map<String, Int>,
    running: List<com.mytv.box.vod.db.DownloadTask>,
    allTasks: Int,
    history: Int,
    collects: Int,
    follows: Int,
    freeBytes: Long,
    open: (NavKey) -> Unit,
) {
    if (continueList.isNotEmpty()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("继续观看", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = { open(HistoryRoute) }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("全部") }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
            items(continueList, key = { it.id }) { r ->
                ContinueCard(
                    r, Modifier.width(240.dp),
                    onClick = { open(VodPlayerRoute(r.sourceKey, r.vodId, r.vodName, r.vodPic, r.flag, r.episodeIndex)) },
                    onLongClick = { open(DetailRoute(r.sourceKey, r.vodId, r.vodName, r.vodPic)) },
                )
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(if (updates.isEmpty()) "追更" else "追更：${updates.size} 部有更新", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = { open(FavoritesRoute(followOnly = true)) }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("管理追更") }
    }
    if (updates.isEmpty()) {
        Text("还没有追更的剧。在详情页点「追更」即可。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
            items(updates, key = { it.id }) { c ->
                FollowUpdateCard(c, FollowCheck.newEpisodes(c, seen[RecordGroups.key(c.sourceKey, c.vodId)] ?: -1), wide = true) {
                    open(DetailRoute(c.sourceKey, c.vodId, c.name, c.pic))
                }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth()) {
        Card(Modifier.weight(1f)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Download, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("下载", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Text("剩余空间 ${formatBytes(freeBytes)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (running.isEmpty()) {
                    Text(if (allTasks == 0) "还没有下载。" else "没有进行中的下载。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    running.take(2).forEach { t ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row {
                                Text(
                                    "${t.vodName} ${t.episodeName}".trim(), style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                                )
                                Text(downloadStatus(t), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            }
                            LinearWavyProgressIndicator(progress = { t.progress }, modifier = Modifier.fillMaxWidth().height(6.dp))
                        }
                    }
                }
                TextButton(onClick = { open(DownloadsRoute) }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("打开下载") }
            }
        }
        Card(Modifier.weight(1f)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Storage, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("本机数据", style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    "看过 $history 部，收藏 $collects 部，追更 $follows 部。备份与保留条数在这里。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { open(LocalDataRoute) }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("备份与恢复") }
                    TextButton(onClick = { open(SourcesRoute) }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("源中心") }
                }
            }
        }
    }
}

@Composable
private fun FollowUpdateCard(collect: VodCollect, newEpisodes: Int, wide: Boolean = false, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.width(if (wide) 118.dp else 108.dp).tvFocus(shape).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(shape).background(c.surfaceContainerHigh)) {
            if (!collect.pic.isNullOrBlank()) AsyncImage(collect.pic, collect.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Surface(color = c.error, shape = RoundedCornerShape(6.dp), modifier = Modifier.padding(6.dp)) {
                Text(
                    "新 ${newEpisodes.coerceAtLeast(1)} 集", color = c.onError, style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
        }
        Text(collect.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Text(
            collect.remarks?.takeIf(String::isNotBlank) ?: "共 ${collect.episodeCount} 集",
            style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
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
