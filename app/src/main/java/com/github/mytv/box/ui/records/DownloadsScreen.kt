package com.github.mytv.box.ui.records

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import coil3.compose.AsyncImage
import com.github.mytv.box.AppContainer
import com.github.mytv.box.ui.components.AmbientScaffold
import com.github.mytv.box.ui.components.GlassAlertDialog
import com.github.mytv.box.ui.components.GlassIconButton
import com.github.mytv.box.ui.components.PanelDivider
import com.github.mytv.box.ui.navigation.UrlPlayerRoute
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.glassSegment
import com.github.mytv.box.ui.vod.EmptyState
import com.github.mytv.box.ui.vod.ListSkeleton
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.vod.db.DownloadState
import com.github.mytv.box.vod.db.DownloadTask

/** 「1.2 GB」「640 MB」。 */
fun formatBytes(bytes: Long): String = when {
    bytes < 0 -> "未知"
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / 1_073_741_824.0)
    bytes >= 1L shl 20 -> "%.0f MB".format(bytes / 1_048_576.0)
    bytes >= 1L shl 10 -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

/** 进度条的波浪只在真的在下载时流动：排队和暂停的任务也流动的话，页面静止时一直要以 60 帧重画。 */
internal fun downloadWave(t: DownloadTask): Dp = if (t.state == DownloadState.RUNNING) WavyProgressIndicatorDefaults.LinearDeterminateWavelength else 0.dp

/** 任务状态文字：「64%」「等待中」「已暂停」「下载失败：…」「已完成，1.2 GB」。 */
fun downloadStatus(t: DownloadTask): String = when (t.state) {
    DownloadState.QUEUED -> "等待中"
    DownloadState.RUNNING -> when {
        t.segmentsTotal > 0 -> "${(t.progress * 100).toInt()}%（${t.segmentsDone}/${t.segmentsTotal} 段）"
        t.totalBytes > 0 -> "${(t.progress * 100).toInt()}%，${formatBytes(t.downloadedBytes)} / ${formatBytes(t.totalBytes)}"
        t.downloadedBytes > 0 -> "已下载 ${formatBytes(t.downloadedBytes)}"
        else -> "正在解析地址"
    }
    DownloadState.PAUSED -> "已暂停" + if (t.progress > 0) "，${(t.progress * 100).toInt()}%" else ""
    DownloadState.DONE -> "已完成" + if (t.downloadedBytes > 0) "，${formatBytes(t.downloadedBytes)}" else ""
    DownloadState.FAILED -> "下载失败" + (t.error?.let { "：$it" } ?: "")
}

/** 完成的、或已经有几段的 HLS 都能边下边播（本地服务按已下载的分片生成列表）。 */
fun canPlay(t: DownloadTask): Boolean = t.state == DownloadState.DONE || (t.kind == "hls" && t.segmentsDone > 0)

/**
 * 下载（设计稿 S14 v0.7）：氛围底取自最近下载的那部，大标题「下载」，副标题写剩余空间；
 * 按片分组，每部一张玻璃面板（片头 + 各集），显示进度、暂停 / 继续 / 删除；完成的经本地服务播放。
 * 电视保持原来的不透明列表。
 */
@Composable
fun DownloadsScreen(container: AppContainer, open: (NavKey) -> Unit, back: () -> Unit) {
    val tasks by container.downloads.tasks.collectAsStateWithLifecycle(null)
    val free = remember(tasks?.size) { container.downloads.freeSpace() }
    var confirm by remember { mutableStateOf<DownloadTask?>(null) }
    val tv = LocalIsTv.current
    val list = tasks.orEmpty()
    val active = list.count { it.state == DownloadState.RUNNING || it.state == DownloadState.QUEUED }

    AmbientScaffold(
        title = "下载",
        subtitle = "剩余空间 ${formatBytes(free)}" + if (active > 0) "，$active 个进行中" else "",
        back = back,
        ambient = list.filter { !it.vodPic.isNullOrBlank() }.maxByOrNull { it.updatedAt }?.vodPic,
        actions = {
            if (active > 0) {
                if (tv) {
                    TextButton(onClick = { container.downloads.pauseAll() }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                        Icon(Icons.Rounded.PauseCircle, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("全部暂停")
                    }
                } else {
                    GlassIconButton(Icons.Rounded.PauseCircle, "全部暂停", onClick = { container.downloads.pauseAll() }, modifier = Modifier.padding(end = 12.dp))
                }
            }
        },
    ) { padding ->
        when {
            tasks == null -> ListSkeleton(Modifier.padding(padding), rows = 5)
            list.isEmpty() -> Box(Modifier.fillMaxSize().padding(padding)) {
                EmptyState(
                    Icons.Rounded.Download, "还没有下载", "在详情页点「缓存」选几集，没网的时候也能看。剩余空间 ${formatBytes(free)}。",
                    shape = MaterialShapes.Pill,
                )
            }
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 32.dp),
            ) {
                if (tv) item {
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.SdStorage, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "剩余空间 ${formatBytes(free)}" + if (active > 0) "，$active 个进行中" else "",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                val groups = list.groupBy { it.siteKey + "|" + it.vodId }.values.sortedByDescending { g -> g.maxOf { it.updatedAt } }
                groups.forEachIndexed { gi, g ->
                    val head = g.first()
                    val eps = g.sortedBy { it.episodeIndex }
                    // 片头 + 各集拼成一张玻璃面板
                    val count = eps.size + 1
                    item(key = "g#${head.siteKey}|${head.vodId}") {
                        GroupHead(
                            head, g.size,
                            if (tv) Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp)
                            else Modifier.padding(start = 16.dp, end = 16.dp, top = if (gi == 0) 8.dp else 16.dp).glassSegment(0, count),
                        )
                    }
                    itemsIndexed(eps, key = { _, t -> t.id }) { i, t ->
                        Column(if (tv) Modifier else Modifier.padding(horizontal = 16.dp).glassSegment(i + 1, count)) {
                            if (!tv) PanelDivider(inset = false)
                            TaskRow(
                                t,
                                onPlay = {
                                    open(
                                        UrlPlayerRoute(
                                            title = "${t.vodName} ${t.episodeName}".trim(), urls = listOf(container.downloads.localUrl(t)),
                                            sourceKey = "download", itemId = t.id, pic = t.vodPic,
                                        ),
                                    )
                                },
                                onPause = { container.downloads.pause(t.id) },
                                onResume = { container.downloads.resume(t.id) },
                                onDelete = { confirm = t },
                            )
                        }
                    }
                }
            }
        }
    }

    confirm?.let { t ->
        GlassAlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("删除这一集？") },
            text = { Text("《${t.vodName}》${t.episodeName}，已下载的文件一起删除。") },
            confirmButton = { TextButton(onClick = { container.downloads.delete(t.id); confirm = null }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("取消") } },
        )
    }
}

/** 一部片的片头：小封面、片名、「站点 · 线路 · N 集」。手机上是玻璃面板的第一行。 */
@Composable
private fun GroupHead(head: DownloadTask, size: Int, modifier: Modifier) {
    val tv = LocalIsTv.current
    Row(modifier.fillMaxWidth().then(if (tv) Modifier else Modifier.padding(horizontal = 16.dp, vertical = 14.dp)), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(if (tv) 40.dp else 44.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            if (!head.vodPic.isNullOrBlank()) AsyncImage(head.vodPic, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(Icons.Rounded.Movie, null, Modifier.align(Alignment.Center))
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(
                head.vodName, style = MaterialTheme.typography.titleMedium, fontWeight = if (tv) null else FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOf(head.siteName.ifBlank { head.siteKey }, head.flag, "$size 集").joinToString(" · "),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 一集：手机上是玻璃面板里的透明行，电视保持原来的卡片行。 */
@Composable
private fun TaskRow(t: DownloadTask, onPlay: () -> Unit, onPause: () -> Unit, onResume: () -> Unit, onDelete: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val tv = LocalIsTv.current
    val shape = RoundedCornerShape(14.dp)
    val playable = canPlay(t)
    Surface(
        onClick = { if (playable) onPlay() else if (t.state == DownloadState.PAUSED || t.state == DownloadState.FAILED) onResume() else onPause() },
        shape = if (tv) shape else RectangleShape,
        color = if (tv) c.surfaceContainerLow else Color.Transparent,
        modifier = if (tv) Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp).tvFocus(shape, 1.02f) else Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = if (tv) 14.dp else 20.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t.episodeName.ifBlank { "第 ${t.episodeIndex + 1} 集" }, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    downloadStatus(t), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = if (t.state == DownloadState.FAILED) c.error else c.onSurfaceVariant,
                )
                if (t.state == DownloadState.RUNNING || t.state == DownloadState.PAUSED) {
                    LinearWavyProgressIndicator(progress = { t.progress }, waveSpeed = downloadWave(t), modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(8.dp))
                }
            }
            when (t.state) {
                DownloadState.RUNNING, DownloadState.QUEUED -> IconButton(onClick = onPause, modifier = Modifier.tvFocus(CircleShape)) { Icon(Icons.Rounded.Pause, "暂停") }
                DownloadState.PAUSED -> IconButton(onClick = onResume, modifier = Modifier.tvFocus(CircleShape)) { Icon(Icons.Rounded.Download, "继续下载") }
                DownloadState.FAILED -> IconButton(onClick = onResume, modifier = Modifier.tvFocus(CircleShape)) {
                    Icon(Icons.Rounded.Refresh, "重试")
                }
                DownloadState.DONE -> Unit
            }
            if (playable) IconButton(onClick = onPlay, modifier = Modifier.tvFocus(CircleShape)) { Icon(Icons.Rounded.PlayArrow, "播放") }
            else if (t.state == DownloadState.FAILED) Icon(Icons.Rounded.ErrorOutline, null, tint = c.error)
            IconButton(onClick = onDelete, modifier = Modifier.tvFocus(CircleShape)) { Icon(Icons.Rounded.Delete, "删除") }
        }
    }
}
