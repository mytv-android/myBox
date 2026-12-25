package com.github.mytv.box.ui.feedback

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.AppSettings
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.diag.AppLog
import com.github.mytv.box.diag.CrashReport
import com.github.mytv.box.diag.CrashReporter
import com.github.mytv.box.diag.DiagItem
import com.github.mytv.box.diag.DiagnosticBundle
import com.github.mytv.box.ui.components.AmbientScaffold
import com.github.mytv.box.ui.components.GlassPanel
import com.github.mytv.box.ui.components.PanelDivider
import com.github.mytv.box.ui.components.PanelRow
import com.github.mytv.box.ui.navigation.CrashReportRoute
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.vod.tvFocus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 问题反馈（设计稿 S23，设置 › 关于与更新 › 问题反馈）：上次崩溃报告、运行日志、播放器调试信息、
 * 诊断包（逐项勾选，导出 zip 或分享）、到 GitHub 提问。都只存在本机，发不发由用户决定。
 * v0.7：品牌色网格氛围底、34 sp 大标题，三组内容各放一张玻璃面板（电视上退成实心面板）。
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

    // 设计稿 S23：第一张玻璃面板是崩溃报告、运行日志、播放器调试信息三行
    val general: @Composable ColumnScope.() -> Unit = {
        GlassPanel {
            val r = report
            PanelRow(
                "上次崩溃报告",
                subtitle = if (r == null) "没有：最近没有意外退出" else crashRowSummary(r),
                onClick = { open(CrashReportRoute) },
                modifier = Modifier.focusRequester(firstRow),
            )
            PanelDivider(inset = false)
            FeedbackSwitchRow(
                title = "运行日志", subtitle = "只留最近 ${AppLog.MAX_ENTRIES} 条，不写网址参数和账号",
                checked = settings.internalLog,
                onChange = { v -> scope.launch { container.settings.setInternalLog(v) } },
            )
            if (settings.internalLog) {
                PanelDivider(inset = false)
                PanelRow("查看运行日志", subtitle = "现在有 $logCount 条，可以复制", onClick = { open(AppLogRoute) })
            }
            PanelDivider(inset = false)
            FeedbackSwitchRow(
                title = "播放器调试信息", subtitle = "在画面上显示内核、码率、丢帧和缓冲",
                checked = settings.debugOpen,
                onChange = { v -> scope.launch { container.settings.setDebugOpen(v) } },
            )
        }
    }

    // 设计稿 S23「诊断包」：面板内的小标题、逐项勾选，底部两个 tonal 按钮
    val bundle: @Composable ColumnScope.() -> Unit = {
        GlassPanel {
            PanelTitle("诊断包")
            Text(
                "勾选要装进去的内容，打成一个 zip。配置摘要只有站点名、类型和域名，不含完整地址和 ext 参数。",
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 19.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 22.dp, end = 22.dp, bottom = 6.dp),
            )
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
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = ::export, enabled = busy == null && effective.isNotEmpty(),
                    modifier = Modifier.weight(1f).height(48.dp).tvFocus(RoundedCornerShape(50)),
                ) { Icon(Icons.Rounded.Archive, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("导出 zip") }
                FilledTonalButton(
                    onClick = ::share, enabled = busy == null && effective.isNotEmpty(),
                    modifier = Modifier.weight(1f).height(48.dp).tvFocus(RoundedCornerShape(50)),
                ) { Icon(Icons.Rounded.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("分享") }
            }
            busy?.let {
                Row(Modifier.padding(start = 22.dp, end = 22.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    LoadingIndicator(Modifier.size(24.dp)); Spacer(Modifier.width(8.dp)); Text(it, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }

    val ask: @Composable ColumnScope.() -> Unit = {
        GlassPanel {
            PanelRow(
                "到 GitHub 提问", subtitle = "标题里自动带上版本、系统和 ABI；没有崩溃也能用",
                chevron = false,
                trailing = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                onClick = { askOnGitHub(context) },
            )
        }
    }

    // 设计稿 S23：品牌色网格氛围底，大标题「问题反馈」，说明写在标题下方
    AmbientScaffold(
        title = "问题反馈",
        back = back,
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 840.dp
            val side = if (tv) 48.dp else 16.dp
            val top = padding.calculateTopPadding() + if (tv) 0.dp else 4.dp
            val bottom = padding.calculateBottomPadding() + if (tv) 27.dp else 32.dp
            val intro: @Composable () -> Unit = {
                Text(
                    "遇到问题时，把下面这些附在反馈里，能更快找到原因。它们都只存在本机，发不发由你决定。",
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 19.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = if (tv) 0.dp else 8.dp),
                )
            }
            if (wide) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = side),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = top, bottom = bottom),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        intro()
                        general()
                        ask()
                    }
                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = top, bottom = bottom),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) { bundle() }
                }
            } else {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(start = side, end = side, top = top, bottom = bottom)
                        .widthIn(max = 720.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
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

/** 面板里的小标题（设计稿 S23 `.set-card > .sc-t`：14 sp 半粗）。 */
@Composable
private fun PanelTitle(text: String) {
    Text(
        text, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, lineHeight = 20.sp), fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 16.dp, bottom = 4.dp),
    )
}

/** 面板里的开关行（设计稿 `.set-row`）：60 dp 起，整行可点，电视上整行获得焦点。 */
@Composable
private fun FeedbackSwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .tvFocus(RoundedCornerShape(20.dp), scale = 1.02f)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = Space.RowMin)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp), fontWeight = FontWeight.Medium)
            Text(
                subtitle, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** 诊断包的勾选行（设计稿 `.chk-row`：46 dp 起，15 sp，右边写条数）。 */
@Composable
private fun CheckRow(title: String, hint: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val dim = if (enabled) 1f else 0.5f
    Row(
        Modifier.fillMaxWidth()
            .tvFocus(RoundedCornerShape(16.dp), scale = 1.02f)
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange)
            .heightIn(min = 48.dp)
            .padding(start = 10.dp, end = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled, modifier = Modifier.padding(horizontal = 10.dp))
        Text(
            title, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = dim), modifier = Modifier.weight(1f).padding(start = 4.dp),
        )
        Text(
            hint, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = dim), maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}
