package com.mytv.box.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AltRoute
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mytv.box.ui.theme.LocalIsTv
import kotlinx.coroutines.delay
import java.util.Locale

// ---------------------------------------------------------------------------------------------
// S11 的三屏：解析进行中（状态 + 逐步清单）、网页嗅探（清单 + 嗅探卡片）、全部失败（结论 + 每步结果 + 下一步）。
// 都画在黑色播放区域上，白字。
// ---------------------------------------------------------------------------------------------

private val Dim = Color.White.copy(alpha = .62f)

/** 解析 / 嗅探进行中。[sniffer] 是嗅探卡片（NeedsSniff 时传）。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ParseProgressView(
    steps: List<ParseStepUi>,
    current: Int,
    sniffing: Boolean,
    onCancel: () -> Unit,
    onSkip: () -> Unit,
    onSwitchLine: (() -> Unit)?,
    onSwitchSource: (() -> Unit)?,
    modifier: Modifier = Modifier,
    sniffer: (@Composable (Modifier) -> Unit)? = null,
) {
    val tv = LocalIsTv.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(100)
            now = System.currentTimeMillis()
        }
    }
    val running = steps.getOrNull(current)?.takeIf { it.status == StepStatus.Running } ?: steps.lastOrNull { it.status == StepStatus.Running }
    val started = steps.firstOrNull()?.startedAt?.takeIf { it > 0 } ?: now
    val title = if (sniffing) "正在嗅探网页" else "正在解析"
    val hint = if (sniffing) "解析接口没拿到地址，正在后台网页里找视频请求，最多 20 秒。" else "这条线路需要先换成可播放的地址，通常 3 到 10 秒。"

    if (tv) {
        val skipFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { skipFocus.requestFocus() } }
        Column(modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 27.dp), verticalArrangement = Arrangement.Bottom) {
            Text(
                "$title，第 ${(steps.indexOf(running).takeIf { it >= 0 } ?: current) + 1} 步，共 ${steps.size} 步　已用 ${(now - started) / 1000} 秒",
                color = Color.White, style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                steps.forEach { s ->
                    val active = s.status == StepStatus.Running
                    Surface(
                        Modifier.weight(1f), shape = RoundedCornerShape(14.dp),
                        color = if (active) MaterialTheme.colorScheme.primaryContainer else Color.White.copy(alpha = .08f),
                        contentColor = if (active) MaterialTheme.colorScheme.onPrimaryContainer else Color.White,
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            StepIcon(s.status, Modifier.size(20.dp))
                            Column(Modifier.padding(start = 8.dp)) {
                                Text(s.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(stepLine(s, now), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            sniffer?.let {
                Spacer(Modifier.height(12.dp))
                it(Modifier.widthIn(max = 560.dp))
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onSkip, Modifier.focusRequester(skipFocus)) {
                    Icon(Icons.Rounded.SkipNext, null)
                    Text("跳过这一步", Modifier.padding(start = 6.dp))
                }
                onSwitchLine?.let { OutlinedButton(it) { Icon(Icons.Rounded.AltRoute, null); Text("换线路", Modifier.padding(start = 6.dp), color = Color.White) } }
                onSwitchSource?.let { OutlinedButton(it) { Icon(Icons.Rounded.SwapHoriz, null); Text("换源", Modifier.padding(start = 6.dp), color = Color.White) } }
                Spacer(Modifier.weight(1f))
                Text("OK 执行　返回 取消播放", color = Dim, style = MaterialTheme.typography.labelMedium)
            }
        }
        return
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val wide = maxWidth > maxHeight && maxWidth >= 560.dp
        val status: @Composable (Modifier) -> Unit = { m ->
            Column(m, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                LoadingIndicator(Modifier.size(64.dp), color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(12.dp))
                Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(hint, color = Dim, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp, start = 16.dp, end = 16.dp))
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onCancel) { Text("取消", color = Color.White) }
                    if (running != null) TextButton(onSkip) { Icon(Icons.Rounded.SkipNext, null, tint = Color.White); Text("跳过这一步", color = Color.White) }
                    onSwitchLine?.let { TextButton(it) { Icon(Icons.Rounded.AltRoute, null, tint = Color.White); Text("换线路", color = Color.White) } }
                }
            }
        }
        val list: @Composable (Modifier) -> Unit = { m ->
            Column(m.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                steps.forEach { StepRow(it, now) }
                sniffer?.let {
                    Spacer(Modifier.height(4.dp))
                    it(Modifier.fillMaxWidth())
                }
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                status(Modifier.weight(1f))
                list(Modifier.weight(1.1f))
            }
        } else {
            Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                status(Modifier.padding(top = 32.dp))
                Spacer(Modifier.height(16.dp))
                list(Modifier.fillMaxWidth())
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StepIcon(status: StepStatus, modifier: Modifier) {
    when (status) {
        StepStatus.Done -> Icon(Icons.Rounded.CheckCircle, null, modifier, tint = Color(0xFF81C995))
        StepStatus.Failed -> Icon(Icons.Rounded.Cancel, null, modifier, tint = Color(0xFFF28B82))
        StepStatus.Skipped -> Icon(Icons.Rounded.Cancel, null, modifier, tint = Dim)
        StepStatus.Pending -> Icon(Icons.Rounded.RadioButtonUnchecked, null, modifier, tint = Dim)
        StepStatus.Running -> LoadingIndicator(modifier, color = MaterialTheme.colorScheme.primary)
    }
}

private fun seconds(ms: Long) = String.format(Locale.ROOT, "%.1f 秒", ms / 1000f)

private fun stepLine(s: ParseStepUi, now: Long): String = when (s.status) {
    StepStatus.Running -> listOf(s.detail, seconds(now - s.startedAt)).filter(String::isNotBlank).joinToString("，")
    StepStatus.Pending -> s.detail.ifBlank { "排队中" }.let { if (s.detail.isNotBlank()) it else "排队中" }
    else -> listOfNotNull(s.reason?.takeIf(String::isNotBlank) ?: s.detail.takeIf(String::isNotBlank), seconds(s.elapsedMs)).joinToString("，")
}

@Composable
private fun StepRow(s: ParseStepUi, now: Long) {
    val active = s.status == StepStatus.Running
    Row(
        Modifier.fillMaxWidth()
            .background(if (active) Color.White.copy(alpha = .1f) else Color.Transparent, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepIcon(s.status, Modifier.size(20.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(s.name, color = Color.White, style = MaterialTheme.typography.bodyLarge, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
            val detail = when (s.status) {
                StepStatus.Pending -> if (s.detail.isNotBlank()) s.detail else "排队中"
                StepStatus.Running -> s.detail
                else -> s.reason ?: s.detail
            }
            if (detail.isNotBlank()) Text(detail, color = Dim, style = MaterialTheme.typography.bodySmall)
        }
        val time = when (s.status) {
            StepStatus.Running -> seconds(now - s.startedAt)
            StepStatus.Pending -> ""
            else -> seconds(s.elapsedMs)
        }
        if (time.isNotEmpty()) Text(time, color = Dim, style = MaterialTheme.typography.labelMedium)
    }
}

/** 失败后的下一步（按最可能成功排序）。 */
data class FailureAction(val icon: ImageVector, val title: String, val detail: String, val primary: Boolean = false, val onClick: () -> Unit)

/** 全部失败（S11 第三屏）/ 站点提示（S20）。 */
@Composable
fun PlaybackFailedView(
    failed: PlayerPhase.Failed,
    actions: List<FailureAction>,
    onRetry: () -> Unit,
    onCopyDiagnostics: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tv = LocalIsTv.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (tv) runCatching { first.requestFocus() } }
    Box(modifier.fillMaxSize().background(Color.Black.copy(alpha = .86f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 48.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Rounded.LinkOff, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
            Text(if (failed.steps.isEmpty()) "无法播放" else "没拿到播放地址", color = Color.White, style = MaterialTheme.typography.headlineSmall)
            Text(failed.message, color = Dim, style = MaterialTheme.typography.bodyMedium)
            failed.siteMessage?.let { msg ->
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Rounded.Info, null, Modifier.size(18.dp))
                        Column(Modifier.padding(start = 8.dp)) {
                            Text("站点提示", style = MaterialTheme.typography.labelLarge)
                            Text(msg, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            failed.steps.filter { it.status == StepStatus.Failed || it.status == StepStatus.Skipped }.forEach { s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Close, null, Modifier.size(16.dp), tint = Color(0xFFF28B82))
                    Text("${s.name}：${s.reason ?: "失败"}", Modifier.padding(start = 8.dp), color = Color.White.copy(alpha = .85f), style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(Modifier.height(6.dp))
            actions.forEachIndexed { i, a ->
                Surface(
                    onClick = a.onClick,
                    modifier = Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(first) else Modifier),
                    shape = RoundedCornerShape(16.dp),
                    color = if (a.primary) MaterialTheme.colorScheme.primaryContainer else Color.White.copy(alpha = .08f),
                    contentColor = if (a.primary) MaterialTheme.colorScheme.onPrimaryContainer else Color.White,
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(a.icon, null)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(a.title, style = MaterialTheme.typography.titleSmall)
                            if (a.detail.isNotBlank()) Text(a.detail, style = MaterialTheme.typography.bodySmall)
                        }
                        Icon(Icons.Rounded.ChevronRight, null)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onRetry, modifier = if (actions.isEmpty()) Modifier.focusRequester(first) else Modifier) {
                    Icon(Icons.Rounded.Refresh, null, tint = Color.White)
                    Text("再试一次", Modifier.padding(start = 6.dp), color = Color.White)
                }
                if (failed.diagnostics.isNotBlank()) {
                    TextButton(onCopyDiagnostics) {
                        Icon(Icons.Rounded.ContentCopy, null, tint = Color.White)
                        Text("复制诊断信息", Modifier.padding(start = 6.dp), color = Color.White)
                    }
                }
                TextButton(onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = Color.White)
                    Text("返回", Modifier.padding(start = 6.dp), color = Color.White)
                }
            }
        }
    }
}

/** 失败页「换源 / 换线路 / 浏览器打开」的图标（给调用方组装 [FailureAction] 用）。 */
object FailureIcons {
    val Source = Icons.Rounded.SwapHoriz
    val Line = Icons.Rounded.AltRoute
    val Browser = Icons.Rounded.Public
    val External = Icons.Rounded.OpenInNew
}
