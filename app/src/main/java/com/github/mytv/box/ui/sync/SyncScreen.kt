package com.github.mytv.box.ui.sync

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.KeyOff
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SyncProblem
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.sync.SyncBackendKind
import com.github.mytv.box.sync.SyncCategory
import com.github.mytv.box.sync.SyncCounts
import com.github.mytv.box.sync.SyncStatus
import com.github.mytv.box.sync.SyncText
import com.github.mytv.box.sync.SyncUiState
import com.github.mytv.box.ui.components.GlassAlertDialog
import com.github.mytv.box.ui.components.GlassPanel
import com.github.mytv.box.ui.components.PanelDivider
import com.github.mytv.box.ui.navigation.Navigator
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.PanelShape
import com.github.mytv.box.ui.theme.glassPrimary
import com.github.mytv.box.ui.vod.tvFocus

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
        // 设计稿 S23 v0.7：主色玻璃的账号卡片（含设备）、「同步哪些」玻璃卡片、不上传的说明、自动同步玻璃卡片
        val head: @Composable ColumnScope.() -> Unit = {
            StatusCard(
                state, onSync = sync::syncNow, onChange = { nav.open(SyncAccountRoute()) },
                onCredentials = { nav.open(SyncAccountRoute(account.kind)) }, onRename = { renaming = true },
            )
            if (state.conflicts > 0) ConflictBanner(state) { nav.open(SyncConflictsRoute) }
        }
        val keyNote: @Composable ColumnScope.() -> Unit = {
            Row(Modifier.padding(start = 10.dp, end = 24.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Rounded.KeyOff, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(10.dp))
                Text(
                    "NAS、Emby 的密码和这个同步账号本身不会上传。新设备第一次打开那个位置时再输入密码。",
                    style = NoteStyle, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val auto: @Composable ColumnScope.() -> Unit = {
            GlassPanel {
                SyncSwitchRow("自动同步", "打开应用时，以及改动后 30 秒", state.prefs.autoSync, sync::setAutoSync)
                PanelDivider(inset = false)
                SyncSwitchRow("只用 Wi-Fi", "用移动数据时先不同步，连上 Wi-Fi 再传", state.prefs.wifiOnly, sync::setWifiOnly, enabled = state.prefs.autoSync)
            }
            Text(
                "数据放在你自己的网盘或代码片段里，myBox 没有服务器。播放器内核、解码、界面缩放这类跟设备有关的设置不同步。",
                style = NoteStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 10.dp),
            )
            TextButton(onClick = { confirmDisconnect = true }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                Text("断开同步", color = MaterialTheme.colorScheme.error)
            }
        }
        if (wide) {
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) { head(); keyNote() }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Categories(state, counts) { c, on -> sync.setCategory(c, on) }
                    auto()
                }
            }
        } else {
            head()
            Categories(state, counts) { c, on -> sync.setCategory(c, on) }
            keyNote()
            auto()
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
        GlassAlertDialog(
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

/**
 * 账号卡片（设计稿 S23 v0.7 `.sync-acct.glass.pri`）：四角饼干形云图标、后端名称和位置、状态点；
 * 上次同步的说明；同步的设备（点一下改这台设备的名字）；「立即同步」「更换」。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StatusCard(state: SyncUiState, onSync: () -> Unit, onChange: () -> Unit, onCredentials: () -> Unit, onRename: () -> Unit) {
    val account = state.account ?: return
    val tv = LocalIsTv.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(tv) { if (tv) runCatching { focus.requestFocus() } }
    val c = MaterialTheme.colorScheme
    val fg = c.onPrimaryContainer
    CompositionLocalProvider(LocalContentColor provides fg) {
        Column(
            Modifier.fillMaxWidth().glassPrimary(PanelShape).padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(MaterialShapes.Cookie4Sided.toShape()).background(c.primary), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Cloud, null, Modifier.size(24.dp), tint = c.onPrimary)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(account.title, style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp, lineHeight = 24.sp), fontWeight = FontWeight.SemiBold)
                    Text(account.location, style = NoteStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, color = fg.copy(alpha = .8f))
                }
                Spacer(Modifier.width(10.dp))
                SyncStatusDot(state.status)
            }
            Text(state.message.ifBlank { "还没有同步过" }, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp))
            // 同步的设备：点一下改这台设备的名字
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).tvFocus(RoundedCornerShape(12.dp), 1.02f).clickable(onClick = onRename).padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Devices, null, Modifier.size(18.dp), tint = fg.copy(alpha = .85f))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(SyncText.devices(state.selfLabel, state.deviceId, state.devices, System.currentTimeMillis()), style = NoteStyle, color = fg.copy(alpha = .85f))
                    Text("别的设备上显示为「${state.deviceName}」", style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp), color = fg.copy(alpha = .7f))
                }
                Icon(Icons.Rounded.Edit, "改名字", Modifier.size(18.dp), tint = fg.copy(alpha = .7f))
            }
            Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (state.status == SyncStatus.NeedsCredentials) {
                    Button(onClick = onCredentials, modifier = Modifier.weight(1f).height(44.dp).focusRequester(focus).tvFocus(RoundedCornerShape(50))) {
                        Icon(Icons.Rounded.Key, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text(if (account.backend == SyncBackendKind.WebDav) "重新输入密码" else "重新输入令牌")
                    }
                } else {
                    Button(onClick = onSync, enabled = !state.busy, modifier = Modifier.weight(1f).height(44.dp).focusRequester(focus).tvFocus(RoundedCornerShape(50))) {
                        Icon(Icons.Rounded.Sync, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text(if (state.busy) "正在同步" else "立即同步")
                    }
                }
                TextButton(
                    onClick = onChange, colors = ButtonDefaults.textButtonColors(contentColor = fg),
                    modifier = Modifier.height(44.dp).tvFocus(RoundedCornerShape(50)),
                ) { Text("更换") }
            }
        }
    }
}

private val NoteStyle @Composable get() = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp)

/** 有冲突：「有 1 处需要你决定」「处理前不会上传这台手机的改动」。 */
@Composable
private fun ConflictBanner(state: SyncUiState, onOpen: () -> Unit) {
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(24.dp), scale = 1.02f),
    ) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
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

/** 「同步哪些」：每一类带条数和开关。 */
@Composable
private fun Categories(state: SyncUiState, counts: SyncCounts, onToggle: (SyncCategory, Boolean) -> Unit) {
    // 设计稿 `.set-card.glass`：小标题在卡片里
    GlassPanel {
        SyncCardTitle("同步哪些")
        SyncCategory.entries.forEachIndexed { i, c ->
            if (i > 0) PanelDivider(inset = false)
            SyncSwitchRow(c.label, categoryDetail(c, counts), c in state.prefs.categories, { onToggle(c, it) })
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
        Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (intro) {
                Text("在几台设备之间同步收藏、观看进度、配置和设置", style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 28.sp), fontWeight = FontWeight.SemiBold)
                Text(
                    "数据放在你自己的网盘或代码片段里，myBox 没有服务器。NAS、Emby 的密码和同步账号本身不会上传。",
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text("选一个存放同步文件的地方", style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp), fontWeight = FontWeight.SemiBold)
            }
        }
        // 几种同步方式拼成一块玻璃面板（电视上是实心面板）
        GlassPanel(Modifier.padding(top = 4.dp)) {
            if (tv) {
                ChoiceRow(Icons.Rounded.QrCode2, "用手机设置", "扫码在手机上填写，电视自己测试连接", Modifier.focusRequester(focus)) { go(SyncTvSetupRoute) }
                PanelDivider()
            }
            ChoiceRow(
                Icons.Rounded.Storage, "WebDAV", "坚果云、群晖、Nextcloud、AList 等，填地址、用户名和密码",
                if (tv) Modifier else Modifier.focusRequester(focus),
            ) { go(SyncAccountRoute(SyncBackendKind.WebDav.id)) }
            PanelDivider()
            ChoiceRow(Icons.Rounded.Code, "GitHub Gist", "存在 GitHub 的私密代码片段里，需要一个有 gist 权限的令牌") { go(SyncAccountRoute(SyncBackendKind.Gist.id)) }
            PanelDivider()
            ChoiceRow(Icons.Rounded.Code, "Gitee 代码片段", "存在 Gitee 的私有代码片段里，国内访问更稳") { go(SyncAccountRoute(SyncBackendKind.Gitee.id)) }
        }
    }
}

/** 一种同步方式（设计稿 `.li`）：图标、名称与说明、箭头；整行可点，电视上整行获得焦点。 */
@Composable
private fun ChoiceRow(icon: ImageVector, title: String, detail: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().tvFocus(RoundedCornerShape(20.dp), scale = 1.02f).clickable(onClick = onClick)
            .heightIn(min = 68.dp).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = c.primary)
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp), fontWeight = FontWeight.Medium)
            Text(detail, style = NoteStyle, color = c.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(20.dp), tint = c.onSurfaceVariant)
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
