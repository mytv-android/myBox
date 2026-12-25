package com.github.mytv.box.ui.sync

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.TimerOff
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.mytv.box.AppContainer
import com.github.mytv.box.sync.LocalNetworkAccess
import com.github.mytv.box.sync.SetupPhase
import com.github.mytv.box.sync.SyncSetupRoute
import com.github.mytv.box.sync.SyncSetupSession
import com.github.mytv.box.sync.SyncSetupUi
import com.github.mytv.box.tvbox.LocalEndpoint
import com.github.mytv.box.ui.navigation.Navigator
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.vod.QrCode
import com.github.mytv.box.ui.vod.tvFocus
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * 电视：用手机设置同步（设计稿 S23「电视，用手机设置同步」）。和 S19 的推送用同一个本地服务，只是换成一次性页面：
 * 二维码里带随机令牌，10 分钟有效、只能提交一次；屏幕上只显示不带令牌的地址，不显示令牌和账号。
 * 手机提交后电视自己测试连接，第一次连上已有数据的账号时，在电视上问怎么合并。
 */
@Composable
fun SyncTvSetupScreen(container: AppContainer, nav: Navigator) {
    val sync = container.sync
    val context = LocalContext.current
    val theme = rememberSetupTheme()
    val state by sync.state.collectAsStateWithLifecycle()
    val progress by sync.setup.collectAsStateWithLifecycle()

    // 每换一次二维码 +1：旧会话作废，开一个新的
    var generation by remember { mutableIntStateOf(0) }
    var session by remember { mutableStateOf<SyncSetupSession?>(null) }
    var permissionDenied by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> permissionDenied = !granted }
    LaunchedEffect(Unit) {
        // Android 17 起不授予本地网络权限，手机连不进电视上的设置页（电视这边看不到任何报错）
        if (!LocalNetworkAccess.isGranted(context)) runCatching { permission.launch(LocalNetworkAccess.PERMISSION) }.onFailure { permissionDenied = true }
    }
    DisposableEffect(generation) {
        val s = sync.startSetup(theme)
        session = s
        onDispose { sync.stopSetup(s) }
    }

    var remaining by remember { mutableLongStateOf(SyncSetupRoute.SESSION_MILLIS / 1000) }
    var opened by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }
    var lanHost by remember { mutableStateOf(LocalEndpoint.lanHost) }
    LaunchedEffect(session) {
        val s = session ?: return@LaunchedEffect
        while (true) {
            remaining = s.remainingSeconds()
            opened = s.opened
            submitted = s.submitted
            lanHost = LocalEndpoint.lanHost
            delay(1000)
        }
    }

    val base = LocalEndpoint.baseUrl(local = false)
    val displayUrl = SyncSetupRoute.displayUrl(base)
    val qrUrl = session?.let { SyncSetupRoute.qrUrl(base, it.token) }
    val expired = remaining <= 0 && !submitted
    val tv = LocalIsTv.current
    val focus = remember { FocusRequester() }
    val phase = progress?.phase
    LaunchedEffect(tv, expired, phase) { if (tv) runCatching { focus.requestFocus() } }

    val renew: () -> Unit = { generation++ }
    SyncScaffold("用手机设置同步", nav::back) { wide ->
        val left: @Composable ColumnScope.() -> Unit = {
            Text("用手机设置同步", style = MaterialTheme.typography.headlineSmall)
            Text(
                "网址、账号和令牌在电视上很难输入。用手机扫${if (wide) "右边" else "下面"}的二维码，在手机上填好，提交后电视会自己测试连接。",
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Step(1, "手机扫码，打开设置页")
            Step(2, "选 WebDAV、GitHub Gist 或 Gitee，填写后提交")
            Step(3, "电视测试连接，第一次连上时问怎么合并")
            Spacer(Modifier.size(4.dp))
            Actions(progress, expired, focus, onRenew = renew, onDone = nav::back)
        }
        val right: @Composable ColumnScope.() -> Unit = {
            QrPanel(qrUrl, displayUrl, lanHost != null, expired, submitted, opened, remaining, progress, permissionDenied, onSettings = { LocalNetworkAccess.openSettings(context) })
        }
        if (wide) {
            Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) { left() }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) { right() }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { left() }
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) { right() }
        }
    }

    // 第一次连上已有数据的账号：在电视上选怎么合并（和手机上同一个对话框）
    state.initial?.let { prompt ->
        InitialMergeDialog(prompt, state.selfLabel, placeOf(state), onStart = sync::chooseInitial, onCancel = sync::cancelInitial)
    }
}

@Composable
private fun Step(n: Int, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(32.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Text("$n", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Spacer(Modifier.width(14.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

/** 左边的按钮：换一个二维码 / 返回；连上以后是「完成」。 */
@Composable
private fun Actions(progress: SyncSetupUi?, expired: Boolean, focus: FocusRequester, onRenew: () -> Unit, onDone: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        when (progress?.phase) {
            SetupPhase.Done -> Button(onClick = onDone, modifier = Modifier.focusRequester(focus).tvFocus(RoundedCornerShape(50))) { Text("完成") }
            SetupPhase.Working, SetupPhase.NeedsChoice -> TextButton(onClick = onDone, modifier = Modifier.focusRequester(focus).tvFocus(RoundedCornerShape(50))) { Text("返回") }
            else -> {
                val renewModifier = Modifier.tvFocus(RoundedCornerShape(50))
                if (expired || progress?.phase == SetupPhase.Failed) {
                    Button(onClick = onRenew, modifier = Modifier.focusRequester(focus).then(renewModifier)) {
                        Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("换一个二维码")
                    }
                } else {
                    OutlinedButton(onClick = onRenew, modifier = Modifier.focusRequester(focus).then(renewModifier)) {
                        Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("换一个二维码")
                    }
                }
                TextButton(onClick = onDone, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("返回") }
            }
        }
    }
}

/** 右边：二维码、状态、倒计时、不带令牌的地址。 */
@Composable
private fun QrPanel(
    qrUrl: String?,
    displayUrl: String,
    hasLan: Boolean,
    expired: Boolean,
    submitted: Boolean,
    opened: Boolean,
    remaining: Long,
    progress: SyncSetupUi?,
    permissionDenied: Boolean,
    onSettings: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    when {
        !hasLan -> Notice(Icons.Rounded.WifiOff, "电视没有连上局域网", "手机打不开设置页。请先把电视连上 Wi-Fi 或有线网络，二维码会自动更新。")
        expired -> Notice(Icons.Rounded.TimerOff, "二维码已过期", "二维码 10 分钟内有效。按「换一个二维码」再扫。")
        submitted -> {
            when (progress?.phase) {
                SetupPhase.Done -> Notice(Icons.Rounded.CheckCircle, progress.text, "可以在手机上关掉设置页了。")
                SetupPhase.Failed -> Notice(Icons.Rounded.ErrorOutline, "没有完成", progress.text, error = true)
                else -> {
                    LoadingIndicator(Modifier.size(56.dp))
                    Text(progress?.text ?: "正在测试连接…", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                }
            }
        }
        qrUrl != null -> {
            Surface(shape = RoundedCornerShape(20.dp), color = Color.White) {
                QrCode(qrUrl, Modifier.size(240.dp).padding(12.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                LoadingIndicator(Modifier.size(24.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (opened) "手机已打开设置页，等待提交" else "等待手机扫码", style = MaterialTheme.typography.titleSmall)
            }
            Text(String.format(Locale.ROOT, "%d:%02d 后失效", remaining / 60, remaining % 60), style = MaterialTheme.typography.bodyMedium, color = muted)
        }
    }
    if (!submitted && hasLan) {
        Spacer(Modifier.size(4.dp))
        Text("手机和电视连同一个 Wi-Fi", style = MaterialTheme.typography.bodyMedium, color = muted)
        // 只显示不带令牌的地址：令牌只在二维码里
        Text(displayUrl, style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace))
        Text("二维码只能用一次，10 分钟内有效", style = MaterialTheme.typography.bodySmall, color = muted)
        Text("令牌不会显示在电视屏幕上", style = MaterialTheme.typography.bodySmall, color = muted)
    }
    if (permissionDenied) {
        Text(
            "没有「本地网络」权限，手机可能打不开设置页。", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center,
        )
        TextButton(onClick = onSettings, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("去系统设置打开") }
    }
}

@Composable
private fun Notice(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, detail: String, error: Boolean = false) {
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, Modifier.size(56.dp), tint = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}
