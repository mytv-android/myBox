package com.github.mytv.box.ui.sync

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.box.sync.InitialPrompt
import com.github.mytv.box.sync.InitialStrategy
import com.github.mytv.box.sync.LocalNetworkAccess
import com.github.mytv.box.sync.SyncCounts
import com.github.mytv.box.sync.SyncSetupTheme
import com.github.mytv.box.sync.SyncStatus
import com.github.mytv.box.sync.SyncText
import com.github.mytv.box.ui.components.AmbientScaffold
import com.github.mytv.box.ui.components.GlassAlertDialog
import com.github.mytv.box.ui.components.GlassFieldShape
import com.github.mytv.box.ui.components.glassFieldColors
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.vod.tvFocus
import java.util.Locale

/** 宽屏（平板横屏、电视）分两列。 */
internal val WIDE_BREAKPOINT = 840.dp

/**
 * 同步各页的外框（设计稿 S23 v0.7）：品牌色网格氛围底、34 sp 大标题；手机单列、内容最宽 720dp；
 * 平板和电视更宽，[content] 拿到 wide = true 时自己分两列。电视四周留出 48×27dp 的安全区。
 * 上下留白放在滚动内容里，内容能滚到折叠的标题栏下面。
 */
@Composable
internal fun SyncScaffold(
    title: String,
    onBack: () -> Unit,
    content: @Composable ColumnScope.(wide: Boolean) -> Unit,
) {
    val tv = LocalIsTv.current
    AmbientScaffold(title = title, back = onBack) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val wide = maxWidth >= WIDE_BREAKPOINT
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(top = padding.calculateTopPadding() + if (tv) 27.dp else 8.dp, bottom = padding.calculateBottomPadding() + if (tv) 27.dp else 32.dp)
                    .padding(horizontal = if (tv) 48.dp else 16.dp)
                    .widthIn(max = if (wide) 1100.dp else 720.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) { content(wide) }
        }
    }
}

/** 状态圆点：同步正常 / 需要处理 / 出错 / 没开始。 */
@Composable
internal fun SyncStatusDot(status: SyncStatus, modifier: Modifier = Modifier) {
    if (status == SyncStatus.Syncing) {
        LoadingIndicator(modifier.size(20.dp))
        return
    }
    val c = MaterialTheme.colorScheme
    val color = when (status) {
        SyncStatus.Ok -> c.primary
        SyncStatus.Attention -> c.tertiary
        SyncStatus.Error, SyncStatus.NeedsCredentials -> c.error
        else -> c.outline
    }
    Box(modifier.size(10.dp).background(color, CircleShape))
}

/** 一行开关（设计稿 `.set-row`：60 dp 起，标题 500 / 16 sp，说明 13 sp）：整行可以点、电视上整行获得焦点，按确认键切换。 */
@Composable
internal fun SyncSwitchRow(
    title: String,
    supporting: String?,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .tvFocus(RoundedCornerShape(20.dp), scale = 1.02f)
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = Space.RowMin)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp), fontWeight = FontWeight.Medium,
                color = if (enabled) c.onSurface else c.onSurface.copy(alpha = .38f),
            )
            if (!supporting.isNullOrBlank()) {
                Text(supporting, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp), color = c.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(12.dp))
        // 开关本身不接收焦点和点击：交给整行
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

/** 本地服务的设置页配色：跟随当前主题，只下发颜色。 */
@Composable
internal fun rememberSetupTheme(): SyncSetupTheme {
    val c = MaterialTheme.colorScheme
    return remember(c) {
        SyncSetupTheme(
            background = c.background.hex(),
            surface = c.surfaceContainer.hex(),
            surfaceHigh = c.surfaceContainerHighest.hex(),
            primary = c.primary.hex(),
            onPrimary = c.onPrimary.hex(),
            primaryContainer = c.primaryContainer.hex(),
            onPrimaryContainer = c.onPrimaryContainer.hex(),
            onSurface = c.onSurface.hex(),
            onSurfaceVariant = c.onSurfaceVariant.hex(),
            outline = c.outline.hex(),
            error = c.error.hex(),
        )
    }
}

private fun Color.hex(): String = String.format(Locale.ROOT, "#%06X", toArgb() and 0xFFFFFF)

/**
 * 申请本地网络权限（Android 17 / targetSdk 37 起，连家里 NAS、让手机打开电视上的设置页都要）。
 * 返回的函数：已经有了（或系统不需要）直接回调 true，否则弹系统授权框。
 */
@Composable
internal fun rememberLocalNetworkRequest(onResult: (Boolean) -> Unit): () -> Unit {
    val context = LocalContext.current
    val callback by rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { callback(it) }
    return remember(launcher) {
        {
            if (LocalNetworkAccess.isGranted(context)) callback(true)
            else runCatching { launcher.launch(LocalNetworkAccess.PERMISSION) }.onFailure { callback(false) }
        }
    }
}

/**
 * 第一次连上已有数据的账号：先给两边的数量，再让人选（设计稿 S23「云端已经有数据了」）。默认「两边合在一起」。
 * [selfLabel] =「这台手机」；[place] =「这个目录」「这个代码片段」。
 */
@Composable
internal fun InitialMergeDialog(
    prompt: InitialPrompt,
    selfLabel: String,
    place: String,
    onStart: (InitialStrategy) -> Unit,
    onCancel: () -> Unit,
) {
    var choice by rememberSaveable { mutableStateOf(InitialStrategy.Merge) }
    val now = System.currentTimeMillis()
    val who = "「${prompt.remoteDevice}」"
    val whenText = if (prompt.remoteAt > 0) SyncText.date(prompt.remoteAt, now) else ""
    GlassAlertDialog(
        onDismissRequest = onCancel,
        title = { Text("云端已经有数据了") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${place}里有$who${whenText}上传的数据。要怎么和${selfLabel}上的合在一起？")
                CountsTable(selfLabel, prompt.local, prompt.remote)
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    InitialStrategy.entries.forEach { s ->
                        val (label, detail) = strategyText(s, selfLabel, prompt)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .tvFocus(RoundedCornerShape(12.dp), scale = 1.03f)
                                .selectable(choice == s, role = Role.RadioButton, onClick = { choice = s })
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(choice == s, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = if (s == InitialStrategy.Merge) FontWeight.SemiBold else null)
                                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onStart(choice) }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("开始同步") } },
        dismissButton = { TextButton(onClick = onCancel, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("取消") } },
    )
}

private fun strategyText(s: InitialStrategy, selfLabel: String, p: InitialPrompt): Pair<String, String> = when (s) {
    InitialStrategy.Merge -> s.label to "同一部片保留更新的进度，两边都收藏的只算一次"
    InitialStrategy.UseRemote -> "用云端的替换$selfLabel" to when {
        p.local.favorites > 0 -> "${selfLabel}上的 ${p.local.favorites} 部收藏会被替换"
        p.local.history > 0 -> "${selfLabel}上的 ${p.local.history} 条观看历史会被替换"
        else -> "${selfLabel}上的配置会被替换"
    }
    InitialStrategy.UseLocal -> "用${selfLabel}的覆盖云端" to "${p.remoteDevice}下次同步时也会变成这样"
}

/** 两边的数量对比表：收藏、观看历史、配置地址、刮削选择。 */
@Composable
private fun CountsTable(selfLabel: String, local: SyncCounts, remote: SyncCounts) {
    val rows = listOf(
        "收藏" to (local.favorites to remote.favorites),
        "观看历史" to (local.history to remote.history),
        "配置地址" to ((local.configs + local.lives) to (remote.configs + remote.lives)),
        "刮削选择" to (local.choices to remote.choices),
    )
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(20.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row {
            Spacer(Modifier.weight(1.2f))
            Text(selfLabel, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.End, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("云端", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.End, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        rows.forEach { (label, v) ->
            Row {
                Text(label, Modifier.weight(1.2f), style = MaterialTheme.typography.bodyMedium)
                Text("${v.first}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End)
                Text("${v.second}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End)
            }
        }
    }
}

/** 改这台设备在别的设备上显示的名字。 */
@Composable
internal fun DeviceNameDialog(current: String, placeholder: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(current) }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("这台设备的名字") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("别的设备在同步页上看到的名字，比如「客厅电视」「书房平板」。", style = MaterialTheme.typography.bodyMedium)
                TextField(
                    text, { text = it.take(40) }, singleLine = true,
                    placeholder = { Text(placeholder) },
                    shape = GlassFieldShape, colors = glassFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("留空就用型号：$placeholder", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text) }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("取消") } },
    )
}

/** 玻璃卡片里的小标题（设计稿 `.set-card > .sc-t`：14 sp 半粗，主色）。 */
@Composable
internal fun SyncCardTitle(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, lineHeight = 20.sp), fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp),
    )
}
