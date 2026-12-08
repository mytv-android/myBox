package com.mytv.box.ui.sync

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyOff
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SyncProblem
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.mytv.box.AppContainer
import com.mytv.box.sync.SyncBackendKind
import com.mytv.box.sync.SyncCategory
import com.mytv.box.sync.SyncCounts
import com.mytv.box.sync.SyncStatus
import com.mytv.box.sync.SyncText
import com.mytv.box.sync.SyncUiState
import com.mytv.box.ui.navigation.Navigator
import com.mytv.box.ui.theme.LocalIsTv
import com.mytv.box.ui.vod.tvFocus

/**
 * 同步页（设计稿 S23「设置 › 数据 › 同步」）：没设置时选同步方式；设置好以后是状态卡片（后端、位置、上次同步、
 * 立即同步、更换）、冲突提示、设备、「同步哪些」、自动同步和只用 Wi-Fi，最后说明哪些不会上传。
 */
@Composable
fun SyncScreen(container: AppContainer, nav: Navigator) {
    val sync = container.sync
    val state by sync.state.collectAsStateWithLifecycle()
    val counts by produceState(SyncCounts(), state.lastSyncAt, state.prefs.account) { value = sync.localCounts() }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var confirmDisconnect by rememberSaveable { mutableStateOf(false) }

    SyncScaffold("同步", nav::back) { wide ->
        val account = state.account
        if (account == null) {
            SetupChooser(nav, intro = true)
            return@SyncScaffold
        }
        val left: @Composable ColumnScope.() -> Unit = {
            StatusCard(state, onSync = sync::syncNow, onChange = { nav.open(SyncAccountRoute()) }, onCredentials = { nav.open(SyncAccountRoute(account.kind)) })
            if (state.conflicts > 0) ConflictBanner(state) { nav.open(SyncConflictsRoute) }
            DevicesRow(state) { renaming = true }
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Rounded.KeyOff, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                Text(
                    "NAS、Emby 的密码和这个同步账号本身不会上传。新设备第一次打开那个位置时再输入密码。",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val right: @Composable ColumnScope.() -> Unit = {
            Categories(state, counts) { c, on -> sync.setCategory(c, on) }
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                SyncSwitchRow("自动同步", "打开应用时，以及改动后 30 秒", state.prefs.autoSync, sync::setAutoSync)
                SyncSwitchRow("只用 Wi-Fi", "用移动数据时先不同步，连上 Wi-Fi 再传", state.prefs.wifiOnly, sync::setWifiOnly, enabled = state.prefs.autoSync)
            }
            Text(
                "数据放在你自己的网盘或代码片段里，myBox 没有服务器。播放器内核、解码、界面缩放这类跟设备有关的设置不同步。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { confirmDisconnect = true }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("断开同步") }
        }
        if (wide) {
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) { left() }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) { right() }
            }
        } else {
            left()
            right()
        }
    }

    state.initial?.let { prompt ->
        InitialMergeDialog(
            prompt, state.selfLabel, placeOf(state),
            onStart = sync::chooseInitial,
            onCancel = sync::cancelInitial,
        )
    }
    if (renaming) {
        DeviceNameDialog(
            current = state.customDeviceName,
            placeholder = state.defaultDeviceName,
            onSave = { sync.setDeviceName(it); renaming = false },
            onDismiss = { renaming = false },
        )
    }
    if (confirmDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text("断开同步？") },
            text = { Text("这台设备不再同步，删掉保存的账号和密码。本机的收藏、记录和云端的文件都保留，以后可以再连上。") },
            confirmButton = {
                TextButton(onClick = { confirmDisconnect = false; sync.disconnect() }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("断开") }
            },
            dismissButton = { TextButton(onClick = { confirmDisconnect = false }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("取消") } },
        )
    }
}

/** 「这个目录」「这个代码片段」。 */
internal fun placeOf(state: SyncUiState): String =
    if (state.account?.backend == SyncBackendKind.WebDav) "这个目录" else "这个代码片段"

/** 状态卡片：后端、位置、上次同步的状态，「立即同步」「更换」。 */
@Composable
private fun StatusCard(state: SyncUiState, onSync: () -> Unit, onChange: () -> Unit, onCredentials: () -> Unit) {
    val account = state.account ?: return
    val tv = LocalIsTv.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(tv) { if (tv) runCatching { focus.requestFocus() } }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Cloud, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(account.title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    Text(
                        account.location, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                SyncStatusDot(state.status)
                Spacer(Modifier.width(10.dp))
                Text(state.message.ifBlank { "还没有同步过" }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.status == SyncStatus.NeedsCredentials) {
                    Button(onClick = onCredentials, modifier = Modifier.focusRequester(focus).tvFocus(RoundedCornerShape(50))) {
                        Icon(Icons.Rounded.Key, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text(if (account.backend == SyncBackendKind.WebDav) "重新输入密码" else "重新输入令牌")
                    }
                } else {
                    Button(onClick = onSync, enabled = !state.busy, modifier = Modifier.focusRequester(focus).tvFocus(RoundedCornerShape(50))) {
                        Icon(Icons.Rounded.Sync, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text(if (state.busy) "正在同步" else "立即同步")
                    }
                }
                OutlinedButton(onClick = onChange, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("更换") }
            }
        }
    }
}

/** 有冲突：「有 1 处需要你决定」「处理前不会上传这台手机的改动」。 */
@Composable
private fun ConflictBanner(state: SyncUiState, onOpen: () -> Unit) {
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(20.dp), scale = 1.03f),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.SyncProblem, null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("有 ${state.conflicts} 处需要你决定", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onTertiaryContainer)
                Text("处理前不会上传${state.selfLabel}的改动", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onTertiaryContainer)
            }
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
        }
    }
}

/** 「这台手机、客厅电视（21:30）、书房平板（3 天前）」；点一下改这台设备的名字。 */
@Composable
private fun DevicesRow(state: SyncUiState, onRename: () -> Unit) {
    val now = System.currentTimeMillis()
    Surface(
        onClick = onRename,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(16.dp), scale = 1.03f),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Devices, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(SyncText.devices(state.selfLabel, state.deviceId, state.devices, now), style = MaterialTheme.typography.bodyLarge)
                Text("别的设备上显示为「${state.deviceName}」", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Rounded.Edit, "改名字", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 「同步哪些」：每一类带条数和开关。 */
@Composable
private fun Categories(state: SyncUiState, counts: SyncCounts, onToggle: (SyncCategory, Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("同步哪些", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 4.dp))
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
            SyncCategory.entries.forEach { c ->
                SyncSwitchRow(c.label, categoryDetail(c, counts), c in state.prefs.categories, { onToggle(c, it) })
            }
        }
    }
}

private fun categoryDetail(c: SyncCategory, n: SyncCounts): String = when (c) {
    SyncCategory.Favorites -> "${n.favorites} 部"
    SyncCategory.History -> "${n.history} 条"
    SyncCategory.Configs -> buildString {
        append("${n.configs} 个配置地址")
        if (n.lives > 0) append("、${n.lives} 个直播源")
        append("，NAS 和 Emby 的位置")
    }
    SyncCategory.Scrape -> "${n.choices} 处手动选择，${n.rules} 条规则"
    SyncCategory.Settings -> "不含播放器、解码这类跟设备有关的"
}

/**
 * 选同步方式（还没设置、点了「更换」）。电视上把「用手机设置」排第一：网址、账号和令牌在电视上很难输入。
 * [intro] = 同步页本身（多一段说明）；否则是「更换」打开的选择页，选完替换当前页。
 */
@Composable
internal fun SetupChooser(nav: Navigator, intro: Boolean) {
    val tv = LocalIsTv.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(tv) { if (tv) runCatching { focus.requestFocus() } }
    val go: (NavKey) -> Unit = { route -> if (intro) nav.open(route) else nav.replace(route) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (intro) {
            Text("在几台设备之间同步收藏、观看进度、配置和设置", style = MaterialTheme.typography.titleLarge)
            Text(
                "数据放在你自己的网盘或代码片段里，myBox 没有服务器。NAS、Emby 的密码和同步账号本身不会上传。",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text("选一个存放同步文件的地方", style = MaterialTheme.typography.titleMedium)
        }
        if (tv) {
            ChoiceCard(Icons.Rounded.QrCode2, "用手机设置", "扫码在手机上填写，电视自己测试连接", Modifier.focusRequester(focus)) { go(SyncTvSetupRoute) }
        }
        ChoiceCard(
            Icons.Rounded.Storage, "WebDAV", "坚果云、群晖、Nextcloud、AList 等，填地址、用户名和密码",
            if (tv) Modifier else Modifier.focusRequester(focus),
        ) { go(SyncAccountRoute(SyncBackendKind.WebDav.id)) }
        ChoiceCard(Icons.Rounded.Code, "GitHub Gist", "存在 GitHub 的私密代码片段里，需要一个有 gist 权限的令牌") { go(SyncAccountRoute(SyncBackendKind.Gist.id)) }
        ChoiceCard(Icons.Rounded.Code, "Gitee 代码片段", "存在 Gitee 的私有代码片段里，国内访问更稳") { go(SyncAccountRoute(SyncBackendKind.Gitee.id)) }
    }
}

@Composable
private fun ChoiceCard(icon: ImageVector, title: String, detail: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth().tvFocus(RoundedCornerShape(20.dp), scale = 1.03f).clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 填写页上的「测试连接」结果、错误提示用的一行。 */
@Composable
internal fun ResultLine(ok: Boolean, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        SyncStatusDot(if (ok) SyncStatus.Ok else SyncStatus.Error)
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = if (ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
    }
}

/** 电视上提示改用手机输入。 */
@Composable
internal fun PhoneHint(onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
        Icon(Icons.Rounded.QrCode2, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("用手机输入更方便")
    }
}
