package com.github.mytv.box.update

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.mytv.box.ui.vod.tvFocus
import kotlinx.coroutines.delay

/**
 * 浮动更新条（设计稿 S22）：五种状态都画在这一条里，贴在导航栏上方 / 电视右下角。
 * - 发现新版本：5 秒后自动收起，点一下重新展开；
 * - 校验：进度条不可点；
 * - 安装包就绪：点「安装」重新拉起系统确认；
 * - 失败：换成错误色，写明原因，可重试；系统要求授权时显示「还差一步」卡片；
 * - 下载中：写出百分比与大小，右侧 ✕ 取消并删除半截文件。
 *
 * [modifier] 由外层决定位置（手机底部、电视右下角，宽 420 dp）。
 */
@Composable
fun UpdateFloatingBar(
    state: UpdateUiState,
    onUpdate: () -> Unit,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenRelease: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val check = when (state) {
        is UpdateUiState.Available -> state.check
        is UpdateUiState.Downloading -> state.check
        is UpdateUiState.Verifying -> state.check
        is UpdateUiState.ReadyToInstall -> state.check
        is UpdateUiState.Failed -> (state.retry as? UpdateUiState.Available)?.check
            ?: (state.retry as? UpdateUiState.ReadyToInstall)?.check
        else -> null
    }
    // 发现新版本时显示 5 秒后自动收起；收起后保留一个小胶囊，点一下展开
    var collapsed by remember(check?.manifest?.versionCode) { mutableStateOf(false) }
    if (state is UpdateUiState.Available) {
        LaunchedEffect(state.check.manifest.versionCode) {
            collapsed = false
            delay(5_000)
            collapsed = true
        }
    }
    if (state is UpdateUiState.Idle || state is UpdateUiState.Checking || state is UpdateUiState.Disabled ||
        state is UpdateUiState.UpToDate || check == null
    ) {
        return
    }
    val title = "myBox ${check.manifest.versionName}（构建 ${check.manifest.versionCode}）"
    Surface(
        modifier = modifier.widthIn(max = 420.dp),
        shape = RoundedCornerShape(22.dp),
        color = if (state is UpdateUiState.Failed) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
    ) {
        if (collapsed && state is UpdateUiState.Available) {
            Row(
                Modifier.clickable { collapsed = false }.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.SystemUpdate, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                Text("发现新版本", style = MaterialTheme.typography.labelLarge)
            }
        } else {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when (state) {
                is UpdateUiState.Available -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BarIcon(Icons.Rounded.SystemUpdate)
                    Column(Modifier.weight(1f)) {
                        Text("发现新版本 $title", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("点一下查看更新内容", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Button(onClick = onUpdate, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("更新") }
                }
                is UpdateUiState.Downloading -> {
                    val p = if (state.total > 0) state.read.toFloat() / state.total else 0f
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        BarIcon(Icons.Rounded.Download)
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("正在下载 $title", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${(p * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
                            }
                            LinearWavyProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                            Text("${state.read / 1048576} / ${state.total / 1048576} MB", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = onCancel, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Icon(Icons.Rounded.Close, "取消下载") }
                    }
                }
                is UpdateUiState.Verifying -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BarIcon(Icons.Rounded.VerifiedUser)
                    Column(Modifier.weight(1f)) {
                        Text("正在校验安装包", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                        Text("SHA-256、文件大小、最低系统版本", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                is UpdateUiState.ReadyToInstall -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BarIcon(Icons.Rounded.InstallMobile)
                    Column(Modifier.weight(1f)) {
                        Text("安装包已就绪", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(state.message.ifBlank { "系统会弹出安装确认，点「更新」即可" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(onClick = onInstall, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("安装") }
                }
                is UpdateUiState.Failed -> {
                    if (state.canOpenSettings) {
                        // 系统要求授权：先说明还差一步，不把用户丢进打不开的设置页
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            BarIcon(Icons.Rounded.Security)
                            Column(Modifier.weight(1f)) {
                                Text("还差一步：允许 myBox 安装更新", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text("在系统设置里打开「安装未知应用」，回到 myBox 后会自动继续安装。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            TextButton(onClick = onDismiss, modifier = Modifier.weight(1f).tvFocus(RoundedCornerShape(50))) { Text("稍后") }
                            Button(onClick = onOpenSettings, modifier = Modifier.weight(1f).tvFocus(RoundedCornerShape(50))) { Text("去系统设置") }
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            BarIcon(Icons.Rounded.Error, error = true)
                            Column(Modifier.weight(1f)) {
                                Text("更新没有完成", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(state.message, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            state.releaseUrl?.let { url ->
                                TextButton(onClick = { onOpenRelease(url) }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("发布页") }
                            }
                            OutlinedButton(onClick = onRetry, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("重试") }
                            IconButton(onClick = onDismiss, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Icon(Icons.Rounded.Close, "关闭") }
                        }
                    }
                }
                else -> Unit
            }
            }
        }
    }
}

@Composable
private fun BarIcon(icon: ImageVector, error: Boolean = false) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primaryContainer,
        contentColor = if (error) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.size(40.dp),
    ) {
        androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center, modifier = Modifier.size(40.dp)) {
            Icon(icon, null, Modifier.size(22.dp))
        }
    }
}

/**
 * 应用级更新入口（设计稿 S22）：把「启动时发现新版本」对话框和浮动更新条接在一个 composable 里。
 * 外层只需在导航栏上方（手机）或右下角（电视）放一个 `UpdateHost(container, Modifier…)`。
 */
@Composable
fun UpdateHost(container: com.github.mytv.box.AppContainer, modifier: Modifier = Modifier) {
    val state by container.updates.state.collectAsStateWithLifecycle()
    val startup by container.updates.startup.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    fun openRelease(url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
    // 启动时发现新版本：每次启动最多弹一次；「暂不更新」只在本次打开期间不再提醒
    startup?.let { s ->
        UpdateStartupDialog(
            s,
            onUpdate = { container.updates.dismissStartup(); container.updates.download() },
            onDismiss = container.updates::dismissStartup,
        )
    }
    androidx.compose.foundation.layout.Box(modifier) {
        UpdateFloatingBar(
            state = state,
            onUpdate = container.updates::download,
            onInstall = container.updates::install,
            onCancel = container.updates::cancelDownload,
            onRetry = container.updates::retryBanner,
            onDismiss = container.updates::dismissBanner,
            onOpenSettings = container.updates::install,
            onOpenRelease = ::openRelease,
        )
    }
}

/**
 * 电视「系统不允许安装」整页退路（设计稿 S22）：左边是能在电视上完成的办法（导出到 U 盘、文件管理器中打开、
 * 再试一次），右边是手机/电脑的二维码 —— 指向发布页，并写出这台电视该下哪个 ABI 的安装包。
 */
@Composable
fun UpdateBlockedFallback(
    state: UpdateUiState.Failed,
    onExportUsb: () -> Unit,
    onOpenExported: (String) -> Unit,
    onRetry: () -> Unit,
    onOpenRelease: (String) -> Unit,
    modifier: Modifier = Modifier,
    hasUsb: Boolean = false,
) {
    val check = (state.retry as? UpdateUiState.ReadyToInstall)?.check
        ?: (state.retry as? UpdateUiState.Available)?.check
    Column(modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("更新没有装上", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
        Text("这台电视不让应用自己安装更新", style = MaterialTheme.typography.headlineSmall)
        Text(
            "安装包已经下载并校验通过。系统没有可用的安装确认页，也打不开「安装未知应用」设置，只能换个办法装。",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onExportUsb, enabled = hasUsb,
                    modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(50)),
                ) { Text(if (hasUsb) "导出到 U 盘" else "导出到 U 盘（插上 U 盘后可选）") }
                state.exportedPath?.let { path ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(path, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { onOpenExported(path) },
                        modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(50)),
                    ) { Text("用文件管理器打开") }
                }
                OutlinedButton(onClick = onRetry, modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(50))) {
                    Text("再试一次系统安装")
                }
                check?.let { c ->
                    TextButton(onClick = { onOpenRelease(c.releaseUrl) }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                        Text("在浏览器打开发布页")
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                com.github.mytv.box.ui.vod.QrCode(
                    check?.releaseUrl ?: UpdateController.RELEASES_PAGE,
                    Modifier.size(188.dp).padding(12.dp),
                )
                Text("用手机或电脑下载同一个安装包", style = MaterialTheme.typography.titleSmall)
                Text(
                    check?.abi?.let { "下载 ${it} 安装包" } ?: "下载对应 ABI 的安装包",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 启动时发现新版本（设计稿 S22）：每次启动最多弹一次。
 * 「暂不更新」只在这次打开期间不再提醒；电视上初始焦点在「立即更新」，返回键等于「暂不更新」。
 */
@Composable
fun UpdateStartupDialog(
    startup: UpdateStartup,
    onUpdate: () -> Unit,
    onDismiss: () -> Unit,
) {
    val m = startup.check.manifest
    val sizeMb = "%.1f".format(startup.check.asset.size / 1048576.0)
    val date = m.publishedAt.take(10).takeIf { it.length == 10 }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    // 电视上初始焦点必须在「立即更新」；返回键等于「暂不更新」（Dialog 默认的 dismissOnBackPress）
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            modifier = Modifier.widthIn(max = 520.dp),
        ) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.SystemUpdate, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                Text("发现新版本 myBox ${m.versionName}（构建 ${m.versionCode}）", style = MaterialTheme.typography.headlineSmall)
                Text(
                    listOfNotNull(
                        "$sizeMb MB",
                        date?.let { "$it 发布" },
                        startup.check.abi?.let { "$it 安装包" } ?: "通用安装包",
                    ).joinToString("，"),
                    style = MaterialTheme.typography.bodyMedium,
                )
                m.notes.filter { it.isNotBlank() }.take(6).forEach { Text("· $it", style = MaterialTheme.typography.bodyMedium) }
                if (startup.metered) {
                    // 流量提醒：只在按流量计费的网络上出现
                    Text(
                        "正在用移动数据，下载要用约 ${"%.0f".format(startup.check.asset.size / 1048576.0)} MB 流量",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onUpdate,
                        modifier = Modifier.weight(1f).focusRequester(focus).tvFocus(RoundedCornerShape(50)),
                    ) { Text("立即更新") }
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f).tvFocus(RoundedCornerShape(50))) {
                        Text("暂不更新")
                    }
                }
            }
        }
    }
}
