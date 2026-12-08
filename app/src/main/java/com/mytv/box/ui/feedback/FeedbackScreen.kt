package com.mytv.box.ui.feedback

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.mytv.box.AppContainer
import com.mytv.box.data.AppSettings
import com.mytv.box.data.ConfigState
import com.mytv.box.diag.AppLog
import com.mytv.box.diag.CrashReport
import com.mytv.box.diag.CrashReporter
import com.mytv.box.diag.DiagItem
import com.mytv.box.diag.DiagnosticBundle
import com.mytv.box.ui.components.BackButton
import com.mytv.box.ui.navigation.CrashReportRoute
import com.mytv.box.ui.theme.LocalIsTv
import com.mytv.box.ui.vod.tvFocus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 问题反馈（设计稿 S23，设置 › 关于与更新 › 问题反馈）：上次崩溃报告、运行日志、播放器调试信息、
 * 诊断包（逐项勾选，导出 zip 或分享）、到 GitHub 提问。都只存在本机，发不发由用户决定。
 * 手机单列；平板和电视宽屏时左右两栏，电视上所有行都能用方向键选中。
 */
@Composable
fun FeedbackScreen(container: AppContainer, open: (NavKey) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tv = LocalIsTv.current
    val snackbar = remember { SnackbarHostState() }
    val settings by container.settings.settings.collectAsStateWithLifecycle(AppSettings())
    val sources by container.sources.state.collectAsStateWithLifecycle()
    val sites by container.sites.collectAsStateWithLifecycle()

    // 崩溃报告没有可观察的数据源：进页面、删除后按 CrashReportsBus 重读
    val crashVersion by CrashReportsBus.version.collectAsStateWithLifecycle()
    var report by remember { mutableStateOf<CrashReport?>(null) }
    LaunchedEffect(crashVersion) { report = withContext(Dispatchers.IO) { CrashReporter.read(context) } }
    // 日志条数每秒刷新一次（内存环形缓冲区，没有回调）
    var logCount by remember { mutableIntStateOf(AppLog.size) }
    LaunchedEffect(Unit) {
        while (true) {
            logCount = AppLog.size
            delay(1_000)
        }
    }

    val configReady = sources as? ConfigState.Ready
    val speedCount = sites.entries.count { it.health != null }
    fun available(item: DiagItem): Boolean = when (item) {
        DiagItem.Device -> true
        DiagItem.Config -> configReady != null
        DiagItem.Logs -> logCount > 0
        DiagItem.Crash -> report != null
        DiagItem.Speed -> speedCount > 0
    }
    var checkedNames by rememberSaveable { mutableStateOf(DiagnosticBundle.DEFAULT_ITEMS.map { it.name }.toSet()) }
    val effective = DiagItem.entries.filter { it.name in checkedNames && available(it) }.toSet()
    var busy by remember { mutableStateOf<String?>(null) }

    suspend fun buildZip(): Pair<ByteArray, List<String>> = withContext(Dispatchers.IO) {
        val inputs = collectDiagnostics(context, container, tv)
        val entries = DiagnosticBundle.entries(effective, inputs)
        val titles = DiagItem.entries.filter { e -> entries.any { it.first == e.fileName } }.map { it.title }
        DiagnosticBundle.zipBytes(entries) to titles
    }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = "正在导出诊断包…"
            val msg = try {
                val (bytes, titles) = buildZip()
                withContext(Dispatchers.IO) { writeToUri(context, uri, bytes) }
                "已导出诊断包：" + titles.joinToString("、")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "导出失败：${e.message ?: e.javaClass.simpleName}"
            } finally {
                busy = null
            }
            snackbar.showSnackbar(msg)
        }
    }

    fun export() {
        try {
            exporter.launch(DiagnosticBundle.fileName())
        } catch (_: ActivityNotFoundException) {
            scope.launch { snackbar.showSnackbar("这台设备没有文件管理器，可以用「分享」发出去") }
        }
    }

    fun share() {
        scope.launch {
            busy = "正在打包…"
            val ok = try {
                val (bytes, _) = buildZip()
                val uri = withContext(Dispatchers.IO) { writeShareFile(context, DiagnosticBundle.fileName(), bytes) }
                shareFile(context, uri, "application/zip", "myBox 诊断包")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            } finally {
                busy = null
            }
            if (!ok) snackbar.showSnackbar("没有可以分享的应用，可以用「导出 zip」存到本机")
        }
    }

    val firstRow = remember { FocusRequester() }
    LaunchedEffect(tv) { if (tv) runCatching { firstRow.requestFocus() } }

    val general: @Composable ColumnScope.() -> Unit = {
        Card(Modifier.fillMaxWidth()) {
            val r = report
            FeedbackRow(
                title = "上次崩溃报告",
                subtitle = if (r == null) "没有：最近没有意外退出" else crashRowSummary(r),
                trailing = { Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                onClick = { open(CrashReportRoute) },
                modifier = Modifier.focusRequester(firstRow),
            )
            SwitchRow(
                title = "运行日志", subtitle = "只留最近 ${AppLog.MAX_ENTRIES} 条，不写网址参数和账号",
                checked = settings.internalLog,
                onChange = { v -> scope.launch { container.settings.setInternalLog(v) } },
            )
            if (settings.internalLog) {
                FeedbackRow(
                    title = "查看运行日志", subtitle = "现在有 $logCount 条，可以复制",
                    trailing = { Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                    onClick = { open(AppLogRoute) },
                )
            }
            SwitchRow(
                title = "播放器调试信息", subtitle = "在画面上显示内核、码率、丢帧和缓冲",
                checked = settings.debugOpen,
                onChange = { v -> scope.launch { container.settings.setDebugOpen(v) } },
            )
        }
    }

    val bundle: @Composable ColumnScope.() -> Unit = {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp)) {
                Text("诊断包", style = MaterialTheme.typography.titleMedium)
                Text(
                    "勾选要装进去的内容，打成一个 zip。配置摘要只有站点名、类型和域名，不含完整地址和 ext 参数。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DiagItem.entries.forEach { item ->
                val hint = when (item) {
                    DiagItem.Device -> "型号、Android 版本、ABI"
                    DiagItem.Config -> if (configReady != null) "${configReady.config.sites.size} 个站点的名称和域名" else "没有加载配置"
                    DiagItem.Logs -> if (!settings.internalLog) "运行日志已关闭" else "$logCount 条"
                    DiagItem.Crash -> if (report != null) "1 份" else "没有"
                    DiagItem.Speed -> if (speedCount > 0) "$speedCount 个站点" else "还没测过速"
                }
                CheckRow(
                    title = item.title, hint = hint,
                    checked = item in effective, enabled = available(item),
                    onChange = { v -> checkedNames = if (v) checkedNames + item.name else checkedNames - item.name },
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = ::export, enabled = busy == null && effective.isNotEmpty(),
                    modifier = Modifier.weight(1f).tvFocus(RoundedCornerShape(50)),
                ) { Icon(Icons.Rounded.Archive, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("导出 zip") }
                FilledTonalButton(
                    onClick = ::share, enabled = busy == null && effective.isNotEmpty(),
                    modifier = Modifier.weight(1f).tvFocus(RoundedCornerShape(50)),
                ) { Icon(Icons.Rounded.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("分享") }
            }
            busy?.let {
                Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    LoadingIndicator(Modifier.size(24.dp)); Spacer(Modifier.width(8.dp)); Text(it, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }

    val ask: @Composable ColumnScope.() -> Unit = {
        Card(Modifier.fillMaxWidth()) {
            FeedbackRow(
                title = "到 GitHub 提问", subtitle = "标题里自动带上版本、系统和 ABI；没有崩溃也能用",
                trailing = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                onClick = { askOnGitHub(context) },
            )
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("问题反馈") }, navigationIcon = { BackButton(back) }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val wide = maxWidth >= 840.dp
            val side = if (tv) 48.dp else 16.dp
            val intro: @Composable () -> Unit = {
                Text(
                    "遇到问题时，把下面这些附在反馈里，能更快找到原因。它们都只存在本机，发不发由你决定。",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (wide) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = side).padding(bottom = if (tv) 27.dp else 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        intro()
                        general()
                        ask()
                    }
                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) { bundle() }
                }
            } else {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = side).padding(bottom = 16.dp)
                        .widthIn(max = 720.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    intro()
                    general()
                    bundle()
                    ask()
                }
            }
        }
    }
}

/** 「昨天 22:14，播放时；已去掉 Cookie 和令牌」。 */
private fun crashRowSummary(r: CrashReport): String {
    val short = crashActivityShort(r.activity)
    return friendlyTime(r.crashedAt) + (if (short.isNotBlank()) "，$short" else "") + "；已去掉 Cookie 和令牌"
}

@Composable
private fun FeedbackRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        // 整行可点：电视上整行获得焦点
        modifier = modifier.tvFocus(RoundedCornerShape(12.dp), scale = 1.02f).clickable(role = Role.Button, onClick = onClick),
    )
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.tvFocus(RoundedCornerShape(12.dp), scale = 1.02f).toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
    )
}

@Composable
private fun CheckRow(title: String, hint: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val dim = if (enabled) 1f else 0.5f
    ListItem(
        leadingContent = { Checkbox(checked = checked, onCheckedChange = null, enabled = enabled) },
        headlineContent = { Text(title, color = MaterialTheme.colorScheme.onSurface.copy(alpha = dim)) },
        trailingContent = { Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = dim)) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.tvFocus(RoundedCornerShape(12.dp), scale = 1.02f)
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange),
    )
}
