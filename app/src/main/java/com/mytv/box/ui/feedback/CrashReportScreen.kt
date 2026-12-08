package com.mytv.box.ui.feedback

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytv.box.diag.CrashReport
import com.mytv.box.diag.CrashReportText
import com.mytv.box.diag.CrashReporter
import com.mytv.box.ui.components.BackButton
import com.mytv.box.ui.components.LoadingBox
import com.mytv.box.ui.components.MessageBox
import com.mytv.box.ui.theme.LocalIsTv
import com.mytv.box.ui.vod.tvFocus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 读报告的三种结果：读取中、没有、有。 */
private sealed interface ReportLoad {
    data object Loading : ReportLoad
    data object None : ReportLoad
    data class Loaded(val report: CrashReport) : ReportLoad
}

/**
 * 上次崩溃报告全文（设计稿 S23「崩溃报告」：只保留最近一份，可以查看、复制、分享或删除）。
 * 全文按行懒加载、可选中，等宽字体；电视上方向键滚动。
 */
@Composable
fun CrashReportScreen(back: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tv = LocalIsTv.current
    val version by CrashReportsBus.version.collectAsStateWithLifecycle()
    var load by remember { mutableStateOf<ReportLoad>(ReportLoad.Loading) }
    LaunchedEffect(version) {
        load = withContext(Dispatchers.IO) { CrashReporter.read(context)?.let { ReportLoad.Loaded(it) } ?: ReportLoad.None }
    }
    var confirmDelete by remember { mutableStateOf(false) }
    val report = (load as? ReportLoad.Loaded)?.report

    fun share(r: CrashReport) {
        scope.launch {
            val uri = withContext(Dispatchers.IO) {
                runCatching { writeShareFile(context, CrashReportText.fileName(r.crashedAt), r.text.toByteArray(Charsets.UTF_8)) }.getOrNull()
            }
            if (uri == null || !shareFile(context, uri, "text/plain", "myBox 崩溃报告")) {
                Toast.makeText(context, "没有可以分享的应用", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Scaffold(topBar = { TopAppBar(title = { Text("崩溃报告") }, navigationIcon = { BackButton(back) }) }) { padding ->
        when (val l = load) {
            ReportLoad.Loading -> LoadingBox(Modifier.padding(padding))
            ReportLoad.None -> MessageBox(
                Icons.Rounded.TaskAlt, "没有崩溃报告",
                "myBox 最近没有意外退出。出了问题时报告会保存在这里，只存在本机，不会自动上传。",
                Modifier.padding(padding),
            )
            is ReportLoad.Loaded -> {
                val r = l.report
                val firstAction = remember { FocusRequester() }
                LaunchedEffect(tv) { if (tv) runCatching { firstAction.requestFocus() } }
                Column(
                    Modifier.fillMaxSize().padding(padding).padding(horizontal = if (tv) 48.dp else 16.dp).padding(bottom = if (tv) 27.dp else 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.widthIn(max = 900.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(crashWhenSentence(r.crashedAt, r.activity), style = MaterialTheme.typography.titleMedium)
                        Text(r.exception, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        Text(
                            "已去掉 Cookie、令牌和网址里的密码。发出去之前看一眼有没有个人信息。",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(
                            onClick = { copyToClipboard(context, "myBox 崩溃报告", r.text, "已复制完整报告") },
                            modifier = Modifier.focusRequester(firstAction).tvFocus(RoundedCornerShape(50)),
                        ) { Icon(Icons.Rounded.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("复制") }
                        FilledTonalButton(onClick = { share(r) }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                            Icon(Icons.Rounded.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("分享")
                        }
                        OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                            Icon(Icons.Rounded.Delete, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("删除")
                        }
                    }
                    val lines = remember(r.text) { r.text.lines() }
                    MonoLines(lines, Modifier.weight(1f).fillMaxWidth())
                }
            }
        }
    }

    if (confirmDelete && report != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除这份崩溃报告？") },
            text = { Text("删除后就找不回来了。还没反馈的话，可以先复制或分享。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { CrashReporter.delete(context) }
                        CrashReportsBus.changed()
                        Toast.makeText(context, if (ok) "已删除崩溃报告" else "删除失败", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } },
        )
    }
}

/**
 * 等宽、可选中的多行文本，按行懒加载（报告和日志可能有几百 KB，一个 Text 排不动）。
 * 电视上整块可以获得焦点，方向键上下滚动、左右翻页，获得焦点时描边。
 */
@Composable
fun MonoLines(
    lines: List<String>,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    colorOf: @Composable (String) -> Color = { MaterialTheme.colorScheme.onSurface },
) {
    val tv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = if (tv) 14.sp else 12.sp, lineHeight = if (tv) 21.sp else 17.sp)
    val shape = RoundedCornerShape(16.dp)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = shape,
        modifier = modifier
            .then(if (focused) Modifier.border(BorderStroke(3.dp, if (tv) Color.White else MaterialTheme.colorScheme.primary), shape) else Modifier)
            .then(
                if (tv) {
                    Modifier
                        .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            val step = when (e.key) {
                                Key.DirectionDown -> 160f
                                Key.DirectionUp -> -160f
                                Key.DirectionRight, Key.PageDown, Key.ChannelDown -> 600f
                                Key.DirectionLeft, Key.PageUp, Key.ChannelUp -> -600f
                                else -> return@onPreviewKeyEvent false
                            }
                            // 已经到顶时上键交还给焦点系统（回到上面的按钮）
                            if (step < 0 && !state.canScrollBackward && e.key == Key.DirectionUp) return@onPreviewKeyEvent false
                            scope.launch { state.animateScrollBy(step) }
                            true
                        }
                        .focusable(interactionSource = interaction)
                } else {
                    Modifier
                },
            ),
    ) {
        SelectionContainer {
            LazyColumn(state = state, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
                itemsIndexed(lines) { _, line ->
                    Text(line.ifEmpty { " " }, style = style, color = colorOf(line))
                }
            }
        }
    }
}

/** 进页面先滚到底（日志最新的在最后）。 */
@Composable
fun ScrollToEndOnce(state: LazyListState, count: Int) {
    var done by remember { mutableStateOf(false) }
    LaunchedEffect(count) {
        if (!done && count > 0) {
            delay(16)
            state.scrollToItem(count - 1)
            done = true
        }
    }
}
