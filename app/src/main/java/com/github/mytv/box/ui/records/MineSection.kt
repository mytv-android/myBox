package com.github.mytv.box.ui.records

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
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import coil3.compose.AsyncImage
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.AppSettings
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.data.db.VodCollect
import com.github.mytv.box.data.db.VodRecord
import com.github.mytv.box.ui.components.SectionTitle
import com.github.mytv.box.ui.home.ContinueCard
import com.github.mytv.box.ui.navigation.DetailRoute
import com.github.mytv.box.ui.navigation.DownloadsRoute
import com.github.mytv.box.ui.navigation.FavoritesRoute
import com.github.mytv.box.ui.navigation.FeedbackRoute
import com.github.mytv.box.ui.navigation.HistoryRoute
import com.github.mytv.box.ui.navigation.LocalDataRoute
import com.github.mytv.box.ui.navigation.SourcesRoute
import com.github.mytv.box.ui.navigation.VodPlayerRoute
import com.github.mytv.box.ui.theme.GlassLevel
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.theme.glass
import com.github.mytv.box.ui.vod.WidthClass
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.ui.vod.widthClass
import com.github.mytv.box.vod.RecordGroups
import com.github.mytv.box.vod.db.DownloadState
import com.github.mytv.box.vod.db.DownloadTask
import com.github.mytv.box.vod.follow.FollowCheck
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/**
 * 「我的」页要的记录数据（设计稿 S14）：历史、收藏、下载、继续观看、追更更新、本月时长。
 * 手机、平板、电视三种布局共用。
 */
class MineData(
    val history: List<VodRecord>,
    val collects: List<VodCollect>,
    val tasks: List<DownloadTask>,
    /** 当前配置里的站点 key（继续观看只列还在的站点）。 */
    val siteKeys: Set<String>,
    val continueList: List<VodRecord>,
    /** 追更中的收藏：有更新的在前。 */
    val followList: List<VodCollect>,
    val running: List<DownloadTask>,
    val deviceName: String,
    val monthMs: Long,
    /** `sourceKey|vodId` → 已看过的集数（算「新 N 集」）。 */
    val seen: Map<String, Int>,
) {
    val follows: Int get() = followList.size
    val updateList: List<VodCollect> get() = followList.filter { it.hasUpdate }
    val updates: Int get() = updateList.size

    /** 最近在看的封面：氛围底取它（设计稿 S14「氛围底取自最近在看的封面」）。 */
    val ambient: String? get() = history.firstOrNull { !it.vodPic.isNullOrBlank() }?.vodPic

    fun newEpisodes(c: VodCollect): Int = FollowCheck.newEpisodes(c, seen[RecordGroups.key(c.sourceKey, c.vodId)] ?: -1)

    /** 本月时长：满 1 小时按小时，否则按分钟（设计稿 `.stat-xl`「23 小时」）。 */
    val monthStat: Pair<String, String>
        get() = when {
            monthMs >= 3_600_000 -> "${monthMs / 3_600_000}" to "小时"
            else -> "${monthMs / 60_000}" to "分钟"
        }
}

@Composable
fun rememberMineData(container: AppContainer): MineData {
    val history by container.history.observe().collectAsStateWithLifecycle(emptyList())
    val collects by container.favorites.observe().collectAsStateWithLifecycle(emptyList())
    val tasks by container.downloads.tasks.collectAsStateWithLifecycle(emptyList())
    val config by container.sources.state.collectAsStateWithLifecycle()
    val hidden by container.vodExtras.vodPrefs().observeHidden().collectAsStateWithLifecycle(emptyList())
    val prefs by container.vodExtras.vodPrefs().observeAll().collectAsStateWithLifecycle(emptyList())
    val keys = (config as? ConfigState.Ready)?.config?.sites?.map { it.key }?.toSet().orEmpty()
    val deviceName = remember(container) { container.media.settings.deviceName().trim().ifEmpty { "本机" } }
    val monthMs = remember(history) {
        val monthStart = Instant.now().atZone(ZoneId.systemDefault()).toLocalDate().withDayOfMonth(1)
            .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        history.filter { it.updateTime >= monthStart }.sumOf { it.positionMs }
    }
    val continueList = remember(history, hidden, keys) {
        val hiddenMap = hidden.associate { RecordGroups.key(it.sourceKey, it.vodId) to it.hiddenAt }
        history.filter { !it.finished && it.sourceKey in keys && (hiddenMap[RecordGroups.key(it.sourceKey, it.vodId)] ?: 0L) < it.updateTime }.take(10)
    }
    return MineData(
        history = history,
        collects = collects,
        tasks = tasks,
        siteKeys = keys,
        continueList = continueList,
        followList = collects.filter { it.follow }.sortedByDescending { it.hasUpdate },
        running = tasks.filter { it.state == DownloadState.RUNNING || it.state == DownloadState.QUEUED },
        deviceName = deviceName,
        monthMs = monthMs,
        seen = prefs.associate { RecordGroups.key(it.sourceKey, it.vodId) to it.seenEpisodes },
    )
}

/** 继续观看卡片的点击：直接续播；长按进详情。 */
private fun resume(r: VodRecord) = VodPlayerRoute(r.sourceKey, r.vodId, r.vodName, r.vodPic, r.flag, r.episodeIndex)

/** 继续观看的横向书架（设计稿 S14 标注 4）：与首页同一份数据，左右留 24 dp 页边距。 */
@Composable
fun ContinueShelf(list: List<VodRecord>, open: (NavKey) -> Unit, cardWidth: Int = 240, modifier: Modifier = Modifier) {
    LazyRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(horizontal = Space.Page, vertical = 4.dp),
    ) {
        items(list, key = { it.id }) { r ->
            ContinueCard(
                r, Modifier.width(cardWidth.dp),
                onClick = { open(resume(r)) },
                onLongClick = { open(DetailRoute(r.sourceKey, r.vodId, r.vodName, r.vodPic)) },
            )
        }
    }
}

/**
 * 平板概览（设计稿 S14 平板「概览」）：继续观看、追更、下载与本机数据拼成一页，
 * 下载和本机数据是两张玻璃卡片。左边目录由调用方放。
 */
@Composable
fun MineOverview(container: AppContainer, data: MineData, open: (NavKey) -> Unit) {
    val settings by container.settings.settings.collectAsStateWithLifecycle(AppSettings())
    val scope = rememberCoroutineScope()
    val free = remember(data.tasks.size) { container.downloads.freeSpace() }
    Column {
        if (data.continueList.isNotEmpty()) {
            SectionTitle("继续观看", action = "全部", onAction = { open(HistoryRoute) })
            ContinueShelf(data.continueList, open, cardWidth = 260)
        }
        SectionTitle(
            if (data.updates > 0) "追更：${data.updates} 部有更新" else "追更",
            modifier = Modifier.padding(top = 8.dp),
            action = "管理追更", onAction = { open(FavoritesRoute(followOnly = true)) },
        )
        if (data.followList.isEmpty()) {
            Text(
                "还没有追更的剧。在详情页点「追更」即可。",
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Space.Page, vertical = 8.dp),
            )
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = Space.Page, vertical = 4.dp)) {
                items(data.followList, key = { it.id }) { c ->
                    FollowUpdateCard(c, data.newEpisodes(c), wide = true) { open(DetailRoute(c.sourceKey, c.vodId, c.name, c.pic)) }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = Space.Section),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OverviewCard(Icons.Rounded.Download, "下载", Modifier.weight(1f), trailing = "剩余空间 ${formatBytes(free)}") {
                if (data.running.isEmpty()) {
                    Text(
                        if (data.tasks.isEmpty()) "还没有下载。在详情页点「缓存」选几集。" else "没有进行中的下载，共 ${data.tasks.size} 集。",
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    data.running.take(2).forEach { t -> DownloadLine(t) }
                }
                TextButton(onClick = { open(DownloadsRoute) }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("打开下载") }
            }
            OverviewCard(Icons.Rounded.Storage, "本机数据", Modifier.weight(1f)) {
                Text("历史保留条数", style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    HISTORY_LIMITS.forEachIndexed { i, n ->
                        SegmentedButton(
                            selected = settings.historyLimit == n || (n == -1 && settings.historyLimit <= 0),
                            onClick = { scope.launch { container.settings.setHistoryLimit(n) } },
                            shape = SegmentedButtonDefaults.itemShape(i, HISTORY_LIMITS.size),
                            modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                        ) { Text(if (n < 0) "不限" else "$n") }
                    }
                }
                Text(
                    "看过 ${data.history.size} 部，收藏 ${data.collects.size} 部，追更 ${data.follows} 部。",
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { open(LocalDataRoute) }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("备份与恢复") }
                    TextButton(onClick = { open(SourcesRoute) }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("源中心") }
                }
            }
        }
    }
}

/** 平板概览底部的玻璃卡片（设计稿 `.b7-tcard`）：28 dp 圆角，主色图标 + 16 sp 标题。 */
@Composable
private fun OverviewCard(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Column(
            modifier.glass(RoundedCornerShape(Space.Panel), GlassLevel.Regular).padding(horizontal = 22.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (trailing != null) Text(trailing, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            content()
        }
    }
}

@Composable
private fun DownloadLine(t: DownloadTask) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.width(64.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
            if (!t.vodPic.isNullOrBlank()) AsyncImage(t.vodPic, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row {
                Text(
                    "${t.vodName} ${t.episodeName}".trim(), style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Text(
                    if (t.state == DownloadState.QUEUED) "等待中" else "${(t.progress * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                )
            }
            LinearWavyProgressIndicator(progress = { t.progress }, waveSpeed = downloadWave(t), modifier = Modifier.fillMaxWidth().height(6.dp))
        }
    }
}

// ------------------------------------------------------------------ 电视（保持原来的不透明布局）

/**
 * 电视「我的」（设计稿 S14 电视）：左栏本机身份、统计与入口，右侧概览；不透明。
 * [top] 放在左栏最上面，电视上是片源入口（按确认打开全屏切源面板）。
 */
@Composable
fun VodMineSection(container: AppContainer, open: (NavKey) -> Unit, top: (@Composable () -> Unit)? = null) {
    val data = rememberMineData(container)
    val width = widthClass()
    val follows = data.follows
    val updates = data.updates
    val (monthValue, monthUnit) = data.monthStat
    val monthLabel = "$monthValue ${if (monthUnit == "小时") "时" else "分"}"

    val stats: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Stat("${data.history.size}", "看过", Modifier.weight(1f)) { open(HistoryRoute) }
            Stat("${data.collects.size}", "收藏", Modifier.weight(1f)) { open(FavoritesRoute()) }
            Stat("$follows", "追更", Modifier.weight(1f), badge = updates > 0) { open(FavoritesRoute(followOnly = true)) }
            Stat(monthLabel, "本月", Modifier.weight(1f)) { open(HistoryRoute) }
        }
    }
    val entries: @Composable () -> Unit = {
        Card {
            EntryRow(Icons.Rounded.History, "观看历史", "${data.history.size} 条") { open(HistoryRoute) }
            EntryRow(Icons.Rounded.Bookmarks, "收藏", "${data.collects.size} 部") { open(FavoritesRoute()) }
            EntryRow(Icons.Rounded.NotificationsActive, "追更", if (updates > 0) "$updates 部有更新" else "$follows 部", badge = updates > 0) { open(FavoritesRoute(followOnly = true)) }
            EntryRow(Icons.Rounded.Download, "下载", if (data.running.isNotEmpty()) "${data.running.size} 个进行中" else "${data.tasks.size} 集") { open(DownloadsRoute) }
            EntryRow(Icons.Rounded.Dns, "源中心", "${data.siteKeys.size} 个站点，配置与直播源") { open(SourcesRoute) }
            EntryRow(Icons.Rounded.Storage, "本机数据", "保留条数、备份与恢复") { open(LocalDataRoute) }
            EntryRow(Icons.Rounded.BugReport, "帮助与反馈", "崩溃报告、运行日志与诊断") { open(FeedbackRoute) }
        }
    }

    if (width != WidthClass.Compact) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(Modifier.width(if (width == WidthClass.Expanded) 300.dp else 240.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                top?.invoke()
                IdentityHeader(data.deviceName)
                stats()
                entries()
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                TvOverview(data, free = remember(data.tasks.size) { container.downloads.freeSpace() }, open = open)
            }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            top?.invoke()
            IdentityHeader(data.deviceName)
            stats()
            if (data.continueList.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("继续观看", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { open(HistoryRoute) }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("全部") }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(data.continueList, key = { it.id }) { r ->
                        ContinueCard(
                            r, Modifier.width(200.dp),
                            onClick = { open(resume(r)) },
                            onLongClick = { open(DetailRoute(r.sourceKey, r.vodId, r.vodName, r.vodPic)) },
                        )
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

/** 电视概览：继续观看、追更更新、下载与本机数据。 */
@Composable
private fun TvOverview(data: MineData, free: Long, open: (NavKey) -> Unit) {
    val updates = data.updateList
    if (data.continueList.isNotEmpty()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("继续观看", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = { open(HistoryRoute) }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("全部") }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
            items(data.continueList, key = { it.id }) { r ->
                ContinueCard(
                    r, Modifier.width(240.dp),
                    onClick = { open(resume(r)) },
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
                FollowUpdateCard(c, data.newEpisodes(c), wide = true) { open(DetailRoute(c.sourceKey, c.vodId, c.name, c.pic)) }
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
                    Text("剩余空间 ${formatBytes(free)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (data.running.isEmpty()) {
                    Text(if (data.tasks.isEmpty()) "还没有下载。" else "没有进行中的下载。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    data.running.take(2).forEach { t ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row {
                                Text(
                                    "${t.vodName} ${t.episodeName}".trim(), style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                                )
                                Text(downloadStatus(t), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            }
                            LinearWavyProgressIndicator(progress = { t.progress }, waveSpeed = downloadWave(t), modifier = Modifier.fillMaxWidth().height(6.dp))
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
                    "看过 ${data.history.size} 部，收藏 ${data.collects.size} 部，追更 ${data.follows} 部。备份与保留条数在这里。",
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

/**
 * 追更海报卡（设计稿 S14 `.card` + `.upd`）：有更新的左上角红标「新 N 集」；
 * 没有更新的只写角标（「每周四更新」「已完结」）。
 */
@Composable
fun FollowUpdateCard(collect: VodCollect, newEpisodes: Int, wide: Boolean = false, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Column(Modifier.width(if (wide) 118.dp else 108.dp).tvFocus(shape).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(shape).background(c.surfaceContainerHigh)) {
            if (!collect.pic.isNullOrBlank()) {
                AsyncImage(collect.pic, collect.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(Icons.Rounded.Movie, null, Modifier.align(Alignment.Center), tint = c.onSurfaceVariant)
            }
            if (collect.hasUpdate) {
                Surface(color = c.error, shape = RoundedCornerShape(6.dp), modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                    Text(
                        "新 ${newEpisodes.coerceAtLeast(1)} 集", color = c.onError, style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
        }
        Text(collect.name, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Text(
            collect.remarks?.takeIf(String::isNotBlank) ?: "共 ${collect.episodeCount} 集",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp), color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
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
