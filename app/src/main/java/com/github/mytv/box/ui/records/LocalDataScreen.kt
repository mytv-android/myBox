package com.github.mytv.box.ui.records

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.AppSettings
import com.github.mytv.box.ui.components.AmbientScaffold
import com.github.mytv.box.ui.components.GlassAlertDialog
import com.github.mytv.box.ui.components.GlassPanel
import com.github.mytv.box.ui.components.PanelDivider
import com.github.mytv.box.ui.components.PanelRow
import com.github.mytv.box.ui.mine.GroupLabel
import com.github.mytv.box.ui.vod.tvFocus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 历史保留条数（`history_num`）的几个档位；-1 = 不限。 */
val HISTORY_LIMITS = listOf(50, 100, 200, -1)

/**
 * 本机数据（设计稿 S14 底部，v0.7）：氛围底取自最近看过的封面，大标题「本机数据」，每一节一张玻璃面板：
 * 历史保留条数、清空历史（可选连同进度）、导出 / 恢复备份、立即检查追更。
 * 备份走系统文件选择器（SAF），不需要存储权限；能导入 myBox JSON、FongMi 备份与 TVBox OSC 数据库。
 */
@Composable
fun LocalDataScreen(container: AppContainer, back: () -> Unit) {
    val settings by container.settings.settings.collectAsStateWithLifecycle(AppSettings())
    val history by container.history.observe().collectAsStateWithLifecycle(emptyList())
    val collects by container.favorites.observe().collectAsStateWithLifecycle(emptyList())
    val checking by container.follow.checking.collectAsStateWithLifecycle(false)
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var withProgress by rememberSaveable { mutableStateOf(true) }
    var confirmClear by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    // 设计稿 S18：恢复前先列清这份备份里有什么，确认后才写入
    var pendingRestore by remember { mutableStateOf<Pair<android.net.Uri, com.github.mytv.box.vod.backup.ImportSummary>?>(null) }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = "正在导出…"
            val msg = try {
                val (r, c) = container.backup.export(uri)
                "已导出：历史 $r 条，收藏 $c 条"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "导出失败：${e.message ?: e.javaClass.simpleName}"
            }
            busy = null
            snackbar.showSnackbar(msg)
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = "正在读取备份…"
            val msg = try {
                val data = container.backup.preview(uri)
                pendingRestore = uri to container.backup.summaryOf(data)
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "恢复失败：${e.message ?: e.javaClass.simpleName}"
            }
            busy = null
            msg?.let { snackbar.showSnackbar(it) }
        }
    }

    AmbientScaffold(
        title = "本机数据",
        subtitle = "记录只保存在这台设备",
        back = back,
        ambient = history.firstOrNull { !it.vodPic.isNullOrBlank() }?.vodPic,
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val hint = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 32.dp)
                .widthIn(max = 720.dp),
        ) {
            GlassPanel {
                PanelRow(
                    "记录只保存在这台设备", icon = Icons.Rounded.PhoneAndroid,
                    subtitle = "看过 ${history.size} 部，收藏 ${collects.size} 部，追更 ${collects.count { it.follow }} 部。换设备时用下面的备份带走。",
                )
            }

            GroupLabel("历史保留条数")
            GlassPanel {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                    Text("超出的旧记录在下次播放时清掉；收藏不受影响。", style = hint, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            GroupLabel("清空历史")
            GlassPanel {
                PanelRow(
                    "同时清除播放进度", subtitle = "关掉时只删列表，重新打开同一部片仍从上次的位置继续",
                    chevron = false, trailing = { Switch(withProgress, null) },
                    onClick = { withProgress = !withProgress },
                )
                PanelDivider(inset = false)
                Row(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
                    OutlinedButton(onClick = { confirmClear = true }, enabled = history.isNotEmpty(), modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                        Icon(Icons.Rounded.DeleteSweep, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("清空历史")
                    }
                }
            }

            GroupLabel("备份与恢复")
            GlassPanel {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "导出一个 JSON：观看历史、收藏与追更、播放进度、搜索记录和配置地址。恢复时与现有数据合并，同一部片保留较新的那条。" +
                            "也能直接导入 FongMi 影视的备份和旧版 TVBox 的数据库文件。",
                        style = hint, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { exporter.launch("mybox-backup-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".json") },
                            enabled = busy == null, modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                        ) { Icon(Icons.Rounded.Upload, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("导出备份") }
                        FilledTonalButton(
                            onClick = { importer.launch(arrayOf("*/*")) },
                            enabled = busy == null, modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                        ) { Icon(Icons.Rounded.Restore, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("从备份恢复") }
                    }
                    busy?.let {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LoadingIndicator(Modifier.size(24.dp)); Spacer(Modifier.width(8.dp)); Text(it)
                        }
                    }
                }
            }

            GroupLabel("追更")
            GlassPanel {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("每天在后台检查一次追更的剧；只在打开 App 时用角标和「新 N 集」提示，不发系统通知。", style = hint, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = { container.follow.checkNow() }, enabled = !checking, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                        if (checking) LoadingIndicator(Modifier.size(18.dp)) else Icon(Icons.Rounded.NotificationsActive, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (checking) "正在检查…" else "立即检查 ${collects.count { it.follow }} 部追更")
                    }
                }
            }
        }
    }

    if (confirmClear) {
        GlassAlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空观看历史？") },
            text = { Text("共 ${history.size} 条" + if (withProgress) "，播放进度一起清除。" else "，播放进度保留。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    scope.launch {
                        container.backup.clearHistory(withProgress)
                        snackbar.showSnackbar("已清空观看历史")
                    }
                }) { Text("清空") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } },
        )
    }

    pendingRestore?.let { (uri, summary) ->
        GlassAlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("从${summary.format}恢复？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(summary.text.ifEmpty { "这份备份是空的" })
                    Text("合并到现有记录：同一部片子保留更新的一条，不会清空本机已有数据。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingRestore = null
                    scope.launch {
                        busy = "正在恢复…"
                        val msg = try {
                            val s = container.backup.import(uri)
                            "已从${s.format}恢复：${s.text}"
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            "恢复失败：${e.message ?: e.javaClass.simpleName}"
                        }
                        busy = null
                        snackbar.showSnackbar(msg)
                    }
                }) { Text("恢复") }
            },
            dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text("取消") } },
        )
    }
}
