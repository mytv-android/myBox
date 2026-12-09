package com.mytv.box.ui.feedback

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SubtitlesOff
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.mytv.box.AppContainer
import com.mytv.box.data.AppSettings
import com.mytv.box.diag.AppLog
import com.mytv.box.ui.components.BackButton
import com.mytv.box.ui.components.MessageBox
import com.mytv.box.ui.theme.LocalIsTv
import com.mytv.box.ui.vod.tvFocus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 运行日志全文（问题反馈页里「查看运行日志」）。只在 ui/feedback 里用，所以路由放在这里。 */
@Serializable data object AppLogRoute : NavKey

/**
 * 当前的运行日志（内存里最近 [AppLog.MAX_ENTRIES] 条，写入时已脱敏）：最新的在最下面，可以复制、清空。
 * 运行日志关着时给一个打开的按钮。
 */
@Composable
fun AppLogScreen(container: AppContainer, back: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tv = LocalIsTv.current
    val settings by container.settings.settings.collectAsStateWithLifecycle(AppSettings())
    var refresh by remember { mutableIntStateOf(0) }
    var entries by remember { mutableStateOf(AppLog.snapshot()) }
    LaunchedEffect(refresh, settings.internalLog) { entries = AppLog.snapshot() }
    val lines = remember(entries) { entries.map { it.format() } }
    val listState = rememberLazyListState()
    ScrollToEndOnce(listState, lines.size)
    val first = remember { FocusRequester() }
    LaunchedEffect(tv) { if (tv) runCatching { first.requestFocus() } }

    val enableLog: () -> Unit = { scope.launch { container.settings.setInternalLog(true) } }

    Scaffold(topBar = { TopAppBar(title = { Text("运行日志") }, navigationIcon = { BackButton(back) }) }) { padding ->
        if (!settings.internalLog) {
            MessageBox(
                Icons.Rounded.SubtitlesOff, "运行日志已关闭",
                "关着时不记录，已有的也清掉了。打开后只在内存里留最近 ${AppLog.MAX_ENTRIES} 条，不写网址参数和账号。",
                Modifier.padding(padding),
                primary = "打开运行日志" to enableLog,
            )
            return@Scaffold
        }
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = if (tv) 48.dp else 16.dp).padding(bottom = if (tv) 27.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "共 ${lines.size} 条，最多留 ${AppLog.MAX_ENTRIES} 条。凭据已换成 <redacted>，网址参数换成 …；崩溃时会一起写进报告。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = { refresh++ },
                    modifier = Modifier.focusRequester(first).tvFocus(RoundedCornerShape(50)),
                ) { Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("刷新") }
                FilledTonalButton(
                    onClick = { copyToClipboard(context, "myBox 运行日志", lines.joinToString("\n"), "已复制 ${lines.size} 条日志") },
                    enabled = lines.isNotEmpty(),
                    modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                ) { Icon(Icons.Rounded.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("复制") }
                FilledTonalButton(
                    onClick = {
                        val text = AppLog.exportText()
                        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
                        scope.launch {
                            val ok = runCatching {
                                val uri = withContext(Dispatchers.IO) { writeShareFile(context, "myBox-log-$stamp.txt", text.toByteArray(Charsets.UTF_8)) }
                                shareFile(context, uri, "text/plain", "myBox 运行日志")
                            }.getOrDefault(false)
                            if (!ok) Toast.makeText(context, "没有可以分享的应用，可以先用「复制」", Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = lines.isNotEmpty(),
                    modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                ) { Icon(Icons.Rounded.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("分享") }
                OutlinedButton(
                    onClick = { AppLog.clear(); refresh++ },
                    enabled = lines.isNotEmpty(),
                    modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                ) { Icon(Icons.Rounded.DeleteSweep, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("清空") }
            }
            if (lines.isEmpty()) {
                MessageBox(Icons.Rounded.Notes, "还没有日志", "播放、加载配置、出错时会记在这里。", Modifier.weight(1f))
            } else {
                val scheme = MaterialTheme.colorScheme
                MonoLines(
                    lines, Modifier.weight(1f).fillMaxWidth(), state = listState,
                    colorOf = { line ->
                        // 「12-09 21:30:01.123 E/Tag: …」：按级别上色
                        when (line.getOrNull(19)) {
                            'E' -> scheme.error
                            'W' -> scheme.tertiary
                            else -> scheme.onSurface
                        }
                    },
                )
            }
        }
    }
}
