package com.github.mytv.box.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.github.mytv.box.data.UserLiveSources
import com.github.mytv.box.ui.components.GlassAlertDialog
import com.github.mytv.box.ui.components.GlassFieldShape
import com.github.mytv.box.ui.components.glassFieldColors
import com.github.mytv.box.ui.live.AddLiveAddressDialog
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.PanelShape
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.theme.glass
import com.github.mytv.box.ui.theme.glassSegment
import com.github.mytv.box.ui.vod.tvFocus
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------------------------
// 手机 / 平板的设置行（设计稿 S18）：开关、连接式按钮组、「当前值 ›」、步进、文字输入、动作、只读说明。
// 电视的三级排版在 SettingsTv.kt，对话框两边共用。
// ---------------------------------------------------------------------------------------------

/** 搜索跳转过来时闪一下背景（设计稿 S18「搜索设置」）。 */
@Composable
fun Modifier.flash(active: Boolean): Modifier {
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        if (active) {
            repeat(2) { on = true; delay(450); on = false; delay(250) }
        }
    }
    val color by animateColorAsState(
        if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        tween(300), label = "flash",
    )
    return this.background(color, RoundedCornerShape(16.dp))
}

/** 分组详情：一串设置行。[highlight] 是要闪一下的设置项 key。 */
@Composable
fun SettingsList(
    nodes: List<SettingNode>,
    env: SettingsEnv,
    highlight: String?,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    header: (@Composable () -> Unit)? = null,
) {
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    val placed = remember(nodes) { layoutCards(nodes) }
    LaunchedEffect(highlight, nodes.size) {
        val i = nodes.indexOfFirst { it.key == highlight }
        if (i >= 0) state.animateScrollToItem(i + if (header != null) 1 else 0)
    }
    val dir = LocalLayoutDirection.current
    LazyColumn(
        modifier, state = state,
        contentPadding = PaddingValues(
            start = contentPadding.calculateStartPadding(dir), end = contentPadding.calculateEndPadding(dir),
            top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding() + 32.dp,
        ),
    ) {
        if (header != null) item("#header") { header() }
        items(placed, key = { it.node.key }) { p ->
            val flash = Modifier.flash(p.node.key == highlight)
            if (p.count == 0) {
                SettingRow(p.node, env, if (p.node is SettingSection) flash.padding(start = 16.dp, top = 10.dp) else flash)
            } else {
                Column(
                    Modifier.padding(horizontal = 16.dp).padding(bottom = if (p.index == p.count - 1) 14.dp else 0.dp)
                        .fillMaxWidth().glassSegment(p.index, p.count),
                ) {
                    if (p.divider) SetDivider()
                    SettingRow(p.node, env, flash)
                }
            }
        }
    }
}

/** [layoutCards] 的一项：[count] 为 0 时单独成块（自定义卡片、预览），否则是第 [index] 行、共 [count] 行的玻璃卡片。 */
internal class PlacedNode(val node: SettingNode, val index: Int, val count: Int, val divider: Boolean)

/**
 * 设计稿 S18 `.set-card.glass`：分组标题和它下面的设置行拼成一张玻璃卡片，标题在卡片里；
 * 自定义内容（缓存列表、解析报告、预览图）本身是卡片，单独成块。
 */
internal fun layoutCards(nodes: List<SettingNode>): List<PlacedNode> {
    val out = ArrayList<PlacedNode>(nodes.size)
    var start = 0
    fun flush(end: Int) {
        for (k in start until end) out += PlacedNode(nodes[k], k - start, end - start, divider = k > start && nodes[k - 1] !is SettingSection)
    }
    nodes.forEachIndexed { i, n ->
        when {
            // 小节下面直接是自定义卡片（「缓存与存储」）：标题放在卡片外面，不单独占一块空面板
            n is SettingSection && (i == nodes.lastIndex || nodes[i + 1] is CustomItem) -> { flush(i); out += PlacedNode(n, 0, 0, false); start = i + 1 }
            n is SettingSection -> { flush(i); start = i }
            n is CustomItem -> { flush(i); out += PlacedNode(n, 0, 0, false); start = i + 1 }
            else -> Unit
        }
    }
    flush(nodes.size)
    return out
}

/** 卡片里两行之间的分隔线（设计稿 `.set-row + .set-row`：左右 22 dp，28% 透明）。 */
@Composable
private fun SetDivider() {
    HorizontalDivider(Modifier.padding(horizontal = 22.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .28f))
}

private val TitleStyle @Composable get() = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
private val NoteStyle @Composable get() = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp)

/**
 * 设置行（设计稿 `.app.v7 .set-row`）：60 dp 起，左右 22 dp；标题 500 / 16 sp，说明 13 sp；
 * 右边是开关、步进或主色的「当前值 ›」。
 */
@Composable
private fun SetRow(
    title: String,
    description: String?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    titleColor: Color = enabledColor(enabled),
    leading: (@Composable () -> Unit)? = null,
    role: Role? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.tvFocus(RoundedCornerShape(20.dp), 1.02f).clickable(enabled = enabled, role = role, onClick = onClick) else Modifier)
            .heightIn(min = Space.RowMin)
            .padding(horizontal = 22.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, style = TitleStyle, color = titleColor)
            description?.let { Text(it, style = NoteStyle, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        trailing()
    }
}

/** 「当前值 ›」（设计稿 `.sr-v`：500 / 14 sp，主色）。 */
@Composable
private fun RowScope.ValueTrail(value: String?, chevron: Boolean = true) {
    val c = MaterialTheme.colorScheme
    value?.let {
        Text(
            it, style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, lineHeight = 20.sp), fontWeight = FontWeight.Medium,
            color = c.primary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp),
        )
    }
    if (chevron) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(20.dp), tint = if (value != null) c.primary else c.onSurfaceVariant)
}

@Composable
fun SettingRow(node: SettingNode, env: SettingsEnv, modifier: Modifier = Modifier) {
    when (node) {
        is SettingSection -> Text(
            node.title, style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, lineHeight = 20.sp), fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = modifier.padding(start = 22.dp, end = 22.dp, top = 16.dp, bottom = 4.dp),
        )
        is ToggleItem -> SetRow(
            node.title, node.description, modifier, node.enabled, role = Role.Switch,
            onClick = { node.onChange(!node.checked) },
        ) { Switch(checked = node.checked, onCheckedChange = null, enabled = node.enabled) }
        is ChoiceItem -> when {
            node.style == ChoiceStyle.Cards -> ChoiceCards(node, modifier)
            node.inline -> Column(modifier.padding(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(node.title, style = TitleStyle, color = enabledColor(node.enabled))
                node.description?.let { Text(it, style = NoteStyle, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                ConnectedChoices(node, Modifier.padding(top = 8.dp))
            }
            else -> SetRow(node.title, node.description, modifier, node.enabled, onClick = { env.showDialog(SettingsDialog.Choice(node)) }) { ValueTrail(node.value) }
        }
        is StepperItem -> SetRow(node.title, node.description, modifier, node.enabled) { Stepper(node) }
        is TextItem -> SetRow(node.title, node.description, modifier, node.enabled, onClick = { env.showDialog(SettingsDialog.Text(node)) }) { ValueTrail(node.value) }
        is ActionItem -> {
            val c = MaterialTheme.colorScheme
            SetRow(
                node.title, node.description, modifier, node.enabled,
                titleColor = if (node.destructive) c.error else enabledColor(node.enabled),
                leading = node.icon?.let { { Icon(it, null, Modifier.size(24.dp), tint = if (node.destructive) c.error else c.onSurfaceVariant) } },
                onClick = node.onClick,
            ) { ValueTrail(node.value, chevron = node.navigates) }
        }
        is InfoItem -> SetRow(node.title, node.description, modifier) { ValueTrail(node.value, chevron = false) }
        is CustomItem -> Column(modifier) { node.content() }
    }
}

/** 单选的连接式按钮组（设计稿 `.btn-group`，M3 Expressive connected button group）。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ConnectedChoices(node: ChoiceItem, modifier: Modifier = Modifier) {
    val n = node.options.size
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        node.options.forEachIndexed { i, o ->
            ToggleButton(
                checked = node.selected == i,
                onCheckedChange = { node.onSelect(i) },
                enabled = node.enabled,
                shapes = when {
                    n == 1 -> ToggleButtonDefaults.shapesFor(ButtonDefaults.MinHeight)
                    i == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    i == n - 1 -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                colors = ToggleButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .5f)),
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton }.tvFocus(RoundedCornerShape(50), 1.04f),
            ) { Text(o.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun enabledColor(enabled: Boolean): Color =
    if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)

/** 选项卡片平铺：主题色来源的三张卡片本身就是色板预览（设计稿 `.theme-opt`，选中项是 secondaryContainer + 主色描边）。 */
@Composable
private fun ChoiceCards(node: ChoiceItem, modifier: Modifier) {
    Column(modifier.padding(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(node.title, style = TitleStyle)
        node.description?.let { Text(it, style = NoteStyle, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            node.options.forEachIndexed { i, o ->
                val selected = node.selected == i
                val shape = RoundedCornerShape(20.dp)
                Card(
                    onClick = { node.onSelect(i) },
                    enabled = node.enabled,
                    shape = shape,
                    colors = CardDefaults.cardColors(
                        containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .5f),
                    ),
                    border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                    modifier = Modifier.weight(1f).tvFocus(shape, 1.04f),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        o.preview?.invoke()
                        Text(o.label, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        o.description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2) }
                    }
                }
            }
        }
    }
}

/**
 * 设置里的卡片（设计稿 `.set-card`）：手机、平板是一块玻璃面板（压在氛围底上，只画着色层）；
 * 电视保持原来的实心卡片，[tvPlain] 时电视上不加卡片。
 */
@Composable
fun SettingsCard(modifier: Modifier = Modifier, tvPlain: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    when {
        !LocalIsTv.current -> Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp).glass(PanelShape), content = content)
        tvPlain -> Column(modifier.fillMaxWidth(), content = content)
        else -> Card(
            modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            content = content,
        )
    }
}

/** 「− 值 +」，按住连续调整（设计稿 S18「时间偏移：步进 0.1 秒，长按连续调整」）。 */
@Composable
fun Stepper(node: StepperItem) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        RepeatButton(node.enabled && node.canDecrease, node.onDecrease) { Icon(Icons.Rounded.Remove, "减少") }
        Text(node.value, style = MaterialTheme.typography.titleMedium, modifier = Modifier.widthIn(min = 56.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        RepeatButton(node.enabled && node.canIncrease, node.onIncrease) { Icon(Icons.Rounded.Add, "增加") }
    }
}

@Composable
private fun RepeatButton(enabled: Boolean, onStep: () -> Unit, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val step by rememberUpdatedState(onStep)
    val canStep by rememberUpdatedState(enabled)
    FilledTonalIconButton(
        onClick = { step() },
        enabled = enabled,
        modifier = Modifier.tvFocus(CircleShape).pointerInput(Unit) {
            // 按住 400 ms 后每 80 ms 调一次；松手即停。单击仍交给 onClick
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                var job: Job? = scope.launch {
                    delay(400)
                    while (canStep) { step(); delay(80) }
                }
                waitForUpOrCancellation()
                job?.cancel()
                job = null
            }
        },
    ) { content() }
}

// ---------------------------------------------------------------------------------------------
// 对话框（手机、平板、电视共用）
// ---------------------------------------------------------------------------------------------

@Composable
fun SettingsDialogHost(dialog: SettingsDialog?, ui: SettingsUiState, env: SettingsEnv, dismiss: () -> Unit) {
    when (dialog) {
        null -> Unit
        is SettingsDialog.Choice -> ChoiceDialog(dialog.item, dismiss)
        is SettingsDialog.Text -> TextDialog(dialog.item, dismiss)
        is SettingsDialog.ConfirmReset -> GlassAlertDialog(
            onDismissRequest = dismiss,
            title = { Text("恢复「${dialog.group.title}」的默认设置？") },
            text = { Text("只影响这一组，其它分组和观看记录不受影响。") },
            confirmButton = { TextButton(onClick = { env.vm.reset(dialog.group); dismiss() }) { Text("恢复默认") } },
            dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
        )
        is SettingsDialog.ChannelSwitch -> GlassAlertDialog(
            onDismissRequest = dismiss,
            title = { Text("切换到${dialog.target.label}？") },
            text = {
                Text(
                    if (dialog.target == com.github.mytv.box.data.UpdateChannel.Dev) {
                        "测试版每次提交都会构建，可能不稳定，随时可以切回正式版。"
                    } else {
                        "切回正式版后只接收正式发布；已经装上的测试版如果构建号更高，不会退回旧版本。"
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    env.vm.launch { settings.setUpdateChannel(dialog.target) }
                    dismiss()
                }) { Text("切换") }
            },
            dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
        )
        is SettingsDialog.ConfirmClear -> GlassAlertDialog(
            onDismissRequest = dismiss,
            title = { Text("清理${dialog.entry.title}？") },
            text = { Text(dialog.entry.description + "。" + clearNote(dialog.entry.id)) },
            confirmButton = { TextButton(onClick = { env.vm.clearStorage(dialog.entry.id); dismiss() }) { Text("清理") } },
            dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
        )
        SettingsDialog.SitePlayers -> {
            val sites = ui.readyConfig?.sites.orEmpty().filter { it.playerType >= 0 }
            GlassAlertDialog(
                onDismissRequest = dismiss,
                title = { Text("站点单独指定的播放器") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("配置里这些站点写了 playerType。播放内核由播放页按站点指定的值选择，找不到对应实现时跟随「点播内核」的全局设置。", style = MaterialTheme.typography.bodyMedium)
                        sites.forEach { s ->
                            Row {
                                Text(s.name.ifBlank { s.key }, Modifier.weight(1f))
                                Text(SettingsItems.playerTypeLabel(s.playerType), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = dismiss) { Text("知道了") } },
            )
        }
        SettingsDialog.AddLive -> AddLiveAddressDialog(dismiss) { name, url ->
            env.vm.launch {
                val position = userLives.add(name, url)
                env.vm.container.live.rememberLiveIndex(UserLiveSources.INDEX_BASE + position)
            }
        }
        is SettingsDialog.Component -> ComponentDialog(dialog.component, ui, env, dismiss)
    }
}

private fun clearNote(id: String): String = when (id) {
    "spider" -> "正在用的站点会重新加载爬虫。"
    "torrent" -> "正在边下边播的片子会重新下载。"
    "image" -> "海报会重新下载。"
    else -> "用到时会重新下载。"
}

@Composable
private fun ChoiceDialog(item: ChoiceItem, dismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    GlassAlertDialog(
        onDismissRequest = dismiss,
        title = { Text(item.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                item.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp)) }
                item.options.forEachIndexed { i, o ->
                    val selected = item.selected == i
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp)
                            .then(if (selected) Modifier.focusRequester(first) else Modifier)
                            .tvFocus(RoundedCornerShape(12.dp), 1.02f)
                            .selectable(selected = selected, role = Role.RadioButton) { item.onSelect(i); dismiss() }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected, onClick = null)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(o.label, style = MaterialTheme.typography.bodyLarge)
                            o.description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                        }
                        o.preview?.let { Column(Modifier.padding(start = 8.dp)) { it() } }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text("取消") } },
    )
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

@Composable
private fun TextDialog(item: TextItem, dismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(item.text) }
    val error = item.validate(text)
    val focus = remember { FocusRequester() }
    GlassAlertDialog(
        onDismissRequest = dismiss,
        title = { Text(item.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                TextField(
                    value = text, onValueChange = { text = it },
                    placeholder = { Text(item.placeholder) },
                    singleLine = true, isError = error != null,
                    shape = if (LocalIsTv.current) TextFieldDefaults.shape else GlassFieldShape,
                    colors = glassFieldColors(),
                    supportingText = error?.let { { Text(it) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { item.onSubmit(text); dismiss() }, enabled = error == null) { Text("保存") }
        },
        dismissButton = {
            Row {
                if (item.text.isNotEmpty()) TextButton(onClick = { item.onSubmit(""); dismiss() }) { Text("清空") }
                TextButton(onClick = dismiss) { Text("取消") }
            }
        },
    )
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

