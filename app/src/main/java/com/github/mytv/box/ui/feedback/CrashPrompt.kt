package com.github.mytv.box.ui.feedback

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.diag.CrashReport
import com.github.mytv.box.diag.CrashReportPage
import com.github.mytv.box.diag.CrashReportPageRoute
import com.github.mytv.box.diag.CrashReportText
import com.github.mytv.box.diag.CrashReporter
import com.github.mytv.box.diag.PageColors
import com.github.mytv.box.tvbox.LocalEndpoint
import com.github.mytv.box.ui.components.GlassAlertDialog
import com.github.mytv.box.ui.home.KeyHint
import com.github.mytv.box.ui.navigation.CrashReportRoute
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.vod.QrCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 进程级的「待提示」状态：[CrashReporter.consumePending] 只返回一次（写了标记），
 * 转屏、换深浅色重建界面时对话框不能因此消失，所以报告放在这里，直到用户关掉。
 */
private object PendingCrash {
    @Volatile var checked = false
    val report = mutableStateOf<CrashReport?>(null)
}

/**
 * 崩溃后的下一次启动（设计稿 S23）：有没提示过的报告就弹一次。
 * - 手机 / 平板：对话框「myBox 上次意外退出了」，关闭 / 复制 / 去 GitHub 反馈；点预览看全文。
 * - 电视：整屏「上次意外退出」，初始焦点「用手机看报告」，返回键等于「知道了」。
 *
 * 放在 MyBoxApp 里一次即可；[open] 用来打开 [CrashReportRoute]。
 */
@Composable
fun CrashPrompt(container: AppContainer, open: (NavKey) -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        if (PendingCrash.checked) return@LaunchedEffect
        PendingCrash.checked = true
        // 用进程级作用域：读到一半界面重建，报告也不会丢（标记已经写了，不会再读到第二次）
        val app = context.applicationContext
        container.appScope.launch(Dispatchers.IO) {
            val r = runCatching { CrashReporter.consumePending(app) }.getOrNull()
            if (r != null) PendingCrash.report.value = r
        }
    }
    val report = PendingCrash.report.value ?: return
    val dismiss = { PendingCrash.report.value = null }
    if (LocalIsTv.current) {
        TvCrashDialog(container, report, dismiss)
    } else {
        PhoneCrashDialog(report, dismiss) {
            dismiss()
            open(CrashReportRoute)
        }
    }
}

// ------------------------------------------------------------------------------------ 手机 / 平板

@Composable
private fun PhoneCrashDialog(report: CrashReport, onDismiss: () -> Unit, onOpenFull: () -> Unit) {
    val context = LocalContext.current
    val tablet = LocalConfiguration.current.smallestScreenWidthDp >= 600
    val scheme = MaterialTheme.colorScheme
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(max = 420.dp),
        icon = {
            Box(
                Modifier.size(52.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(scheme.errorContainer),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.BugReport, null, tint = scheme.onErrorContainer, modifier = Modifier.size(28.dp)) }
        },
        title = { Text("myBox 上次意外退出了", textAlign = TextAlign.Center) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    crashWhenSentence(report.crashedAt, report.activity) + "报告只存在这台${if (tablet) "平板" else "手机"}上，不会自动上传。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                CrashPreviewBox(report, onClick = onOpenFull)
            }
        },
        confirmButton = {
            Button(onClick = { reportOnGitHub(context, report) }) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("去 GitHub 反馈")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onDismiss) { Text("关闭") }
                FilledTonalButton(onClick = { copyToClipboard(context, "myBox 崩溃报告", report.text, "已复制完整报告") }) {
                    Icon(Icons.Rounded.ContentCopy, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("复制")
                }
            }
        },
    )
}

/** 报告的前几行：环境、异常、两行调用栈、最后两条日志（已脱敏）。点一下看全文。 */
@Composable
private fun CrashPreviewBox(report: CrashReport, onClick: () -> Unit) {
    val lines = remember(report.text) { report.preview() }
    val scheme = MaterialTheme.colorScheme
    val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, lineHeight = 16.sp)
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = scheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            lines.forEachIndexed { i, line ->
                if (i == 1) {
                    val (cls, msg) = CrashReportText.splitException(line)
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(cls) }
                            if (msg != null) append(": $msg")
                        },
                        style = mono, color = scheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Text(line, style = mono, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Text(
                "查看完整报告 ›", style = MaterialTheme.typography.labelMedium, color = scheme.primary,
                modifier = Modifier.align(Alignment.End).padding(top = 4.dp),
            )
        }
    }
}

// ------------------------------------------------------------------------------------ 电视

/** Material 配色 → 报告页的颜色。 */
fun ColorScheme.toPageColors(): PageColors {
    fun hex(c: Color) = String.format(java.util.Locale.ROOT, "#%06X", c.toArgb() and 0xFFFFFF)
    return PageColors(
        background = hex(background),
        surfaceHigh = hex(surfaceContainerHigh),
        onSurface = hex(onSurface),
        onSurfaceVariant = hex(onSurfaceVariant),
        primary = hex(primary),
        onPrimary = hex(onPrimary),
        tonal = hex(secondaryContainer),
        onTonal = hex(onSecondaryContainer),
        error = hex(error),
        outline = hex(outlineVariant),
        dark = background.luminance() < 0.5f,
    )
}

@Composable
private fun TvCrashDialog(container: AppContainer, report: CrashReport, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val whenText = remember(report.crashedAt) { friendlyTime(report.crashedAt) }
    val fileName = remember(report.crashedAt) { CrashReportText.fileName(report.crashedAt) }

    // 报告页只在这个对话框打开时可以访问：打开时挂上路由，关掉时撤掉
    val pageColors = scheme.toPageColors()
    val route = remember { CrashReportPageRoute() }
    DisposableEffect(report, pageColors) {
        route.open(CrashReportPage.html(report, whenText, pageColors))
        container.server.register(route)
        onDispose {
            route.close()
            container.server.unregister(route)
        }
    }
    // 局域网地址可能在对话框打开期间变（刚连上 Wi-Fi）
    var lanHost by remember { mutableStateOf(LocalEndpoint.lanHost) }
    var running by remember { mutableStateOf(container.server.isRunning) }
    LaunchedEffect(Unit) {
        while (true) {
            lanHost = LocalEndpoint.lanHost
            running = container.server.isRunning
            delay(2_000)
        }
    }
    val address = lanHost?.takeIf { running }?.let { "http://$it:${LocalEndpoint.port}${CrashReportPageRoute.PATH}" }
    val blocked = when {
        !running -> "本地服务没有启动，手机打不开报告页面。可以导出到 U 盘。"
        lanHost == null -> "这台电视没有连上局域网，手机扫不到。可以导出到 U 盘。"
        !container.server.lanEnabled -> "局域网访问已关闭（设置 › 远程管理），手机打不开报告页面。可以导出到 U 盘。"
        else -> null
    }
    var bigQr by remember { mutableStateOf(false) }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { writeToUri(context, uri, report.text.toByteArray(Charsets.UTF_8)) }.isSuccess }
            Toast.makeText(context, if (ok) "已导出 $fileName" else "导出失败：写不进这个位置", Toast.LENGTH_LONG).show()
        }
    }

    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        // 对话框窗口挂上去要一点时间，焦点请求失败就再试几次
        repeat(10) {
            if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect
            delay(50)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
        val errorTint = scheme.error.copy(alpha = 0.12f)
        Box(
            Modifier
                .fillMaxSize()
                .background(scheme.surface)
                .drawBehind {
                    drawRect(
                        Brush.radialGradient(listOf(errorTint, Color.Transparent), center = Offset.Zero, radius = size.maxDimension * 0.7f),
                    )
                },
        ) {
            Row(Modifier.fillMaxSize().padding(start = 56.dp, end = 48.dp, top = 48.dp, bottom = 56.dp)) {
                Column(Modifier.weight(1f).widthIn(max = 520.dp)) {
                    Text("上次意外退出", style = MaterialTheme.typography.labelLarge, color = scheme.error)
                    Text("myBox $whenText 退出了", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 6.dp))
                    val activity = report.activity.takeIf { it.isNotBlank() && it != "未知" }?.let { "当时$it。" }.orEmpty()
                    Text(
                        activity + "报告只存在这台电视上，已经去掉了 Cookie、令牌和网址里的密码。",
                        style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                    Column(Modifier.padding(top = 22.dp).widthIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        TvChoice(
                            icon = Icons.Rounded.Smartphone, title = "用手机看报告",
                            subtitle = if (bigQr) "再按一次把二维码缩小" else "扫右边的码，手机上可以复制或者去 GitHub 反馈",
                            accent = scheme.primaryContainer, onAccent = scheme.onPrimaryContainer,
                            modifier = Modifier.focusRequester(first),
                            onClick = { bigQr = !bigQr },
                        )
                        TvChoice(
                            icon = Icons.Rounded.Usb, title = "导出到 U 盘", subtitle = fileName,
                            accent = scheme.surfaceContainerHighest, onAccent = scheme.onSurfaceVariant,
                            onClick = {
                                try {
                                    exporter.launch(fileName)
                                } catch (_: ActivityNotFoundException) {
                                    Toast.makeText(context, "这台电视没有文件管理器，用手机扫码查看吧", Toast.LENGTH_LONG).show()
                                }
                            },
                        )
                        TvChoice(
                            icon = Icons.Rounded.Close, title = "知道了", subtitle = "报告还留在「关于与更新 › 问题反馈」里",
                            accent = scheme.surfaceContainerHighest, onAccent = scheme.onSurfaceVariant,
                            onClick = onDismiss,
                        )
                    }
                }
                Spacer(Modifier.width(48.dp))
                Column(
                    Modifier.widthIn(min = 260.dp, max = 420.dp).padding(top = 18.dp).animateContentSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (address != null && blocked == null) {
                        Surface(shape = RoundedCornerShape(16.dp), color = Color.White) {
                            QrCode(address, Modifier.size(if (bigQr) 320.dp else 188.dp).padding(12.dp))
                        }
                        Text("在手机上看完整报告", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 18.dp))
                        Text(
                            address, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            color = scheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
                        )
                        Text(
                            "页面只在这个对话框打开时可以访问", style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp),
                        )
                    } else {
                        Surface(shape = RoundedCornerShape(16.dp), color = scheme.surfaceContainerHigh, modifier = Modifier.width(260.dp)) {
                            Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Rounded.WifiOff, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(40.dp))
                                Text(
                                    blocked ?: "正在准备报告页面…", style = MaterialTheme.typography.bodyMedium,
                                    color = scheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp),
                                )
                            }
                        }
                    }
                }
            }
            Row(
                Modifier.align(Alignment.BottomEnd).padding(end = 40.dp, bottom = 22.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                KeyHint("OK", "选择")
                KeyHint("返回", "知道了")
            }
        }
    }
}

/** 电视上的一行选项：获得焦点时反色（浅底深字）并略放大（设计稿 5 电视交互规范）。 */
@Composable
private fun TvChoice(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    onAccent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scheme = MaterialTheme.colorScheme
    val scale by animateFloatAsState(if (focused) 1.03f else 1f, label = "tvChoiceScale")
    val bg = if (focused) scheme.onSurface else scheme.surfaceContainer
    val fg = if (focused) scheme.surface else scheme.onSurface
    Row(
        modifier
            .scale(scale)
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(bg)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(accent), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = onAccent, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = fg)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = fg.copy(alpha = 0.75f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
