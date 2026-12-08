package com.mytv.box.ui.records

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import coil3.compose.AsyncImage
import com.mytv.box.AppContainer
import com.mytv.box.ui.components.BackButton
import com.mytv.box.ui.navigation.UrlPlayerRoute
import com.mytv.box.ui.vod.EmptyState
import com.mytv.box.ui.vod.ListSkeleton
import com.mytv.box.ui.vod.tvFocus
import com.mytv.box.vod.db.DownloadState
import com.mytv.box.vod.db.DownloadTask

/** 「1.2 GB」「640 MB」。 */
fun formatBytes(bytes: Long): String = when {
    bytes < 0 -> "未知"
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / 1_073_741_824.0)
    bytes >= 1L shl 20 -> "%.0f MB".format(bytes / 1_048_576.0)
    bytes >= 1L shl 10 -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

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

/** 下载（设计稿 S14）：按片分组，显示进度、暂停 / 继续 / 删除；完成的经本地服务播放。 */
@Composable
fun DownloadsScreen(container: AppContainer, open: (NavKey) -> Unit, back: () -> Unit) {
    val tasks by container.downloads.tasks.collectAsStateWithLifecycle(null)
    val free = remember(tasks?.size) { container.downloads.freeSpace() }
    var confirm by remember { mutableStateOf<DownloadTask?>(null) }
    val list = tasks.orEmpty()
    val active = list.count { it.state == DownloadState.RUNNING || it.state == DownloadState.QUEUED }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("下载") },
                navigationIcon = { BackButton(back) },
                actions = {
                    if (active > 0) {
                        TextButton(onClick = { container.downloads.pauseAll() }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                            Icon(Icons.Rounded.PauseCircle, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("全部暂停")
                        }
                    }
                },
            )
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
            else -> LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 32.dp)) {
                item {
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
                groups.forEach { g ->
                    val head = g.first()
                    item(key = "g#${head.siteKey}|${head.vodId}") {
                        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(40.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                                if (!head.vodPic.isNullOrBlank()) AsyncImage(head.vodPic, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                else Icon(Icons.Rounded.Movie, null, Modifier.align(Alignment.Center))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(head.vodName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    listOf(head.siteName.ifBlank { head.siteKey }, head.flag, "${g.size} 集").joinToString(" · "),
                                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    items(g.sortedBy { it.episodeIndex }, key = { it.id }) { t ->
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

    confirm?.let { t ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("删除这一集？") },
            text = { Text("《${t.vodName}》${t.episodeName}，已下载的文件一起删除。") },
            confirmButton = { TextButton(onClick = { container.downloads.delete(t.id); confirm = null }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun TaskRow(t: DownloadTask, onPlay: () -> Unit, onPause: () -> Unit, onResume: () -> Unit, onDelete: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    val playable = canPlay(t)
    Surface(
        onClick = { if (playable) onPlay() else if (t.state == DownloadState.PAUSED || t.state == DownloadState.FAILED) onResume() else onPause() },
        shape = shape, color = c.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp).tvFocus(shape, 1.02f),
    ) {
        Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t.episodeName.ifBlank { "第 ${t.episodeIndex + 1} 集" }, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    downloadStatus(t), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = if (t.state == DownloadState.FAILED) c.error else c.onSurfaceVariant,
                )
                if (t.state == DownloadState.RUNNING || t.state == DownloadState.PAUSED) {
                    LinearWavyProgressIndicator(progress = { t.progress }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(8.dp))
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
