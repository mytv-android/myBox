package com.mytv.box.ui.settings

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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mytv.box.ui.vod.tvFocus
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

private val rowColors @Composable get() = ListItemDefaults.colors(containerColor = Color.Transparent)

/** 分组详情：一串设置行。[highlight] 是要闪一下的设置项 key。 */
@Composable
fun SettingsList(nodes: List<SettingNode>, env: SettingsEnv, highlight: String?, modifier: Modifier = Modifier, header: (@Composable () -> Unit)? = null) {
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(highlight, nodes.size) {
        val i = nodes.indexOfFirst { it.key == highlight }
        if (i >= 0) state.animateScrollToItem(i + if (header != null) 1 else 0)
    }
    LazyColumn(modifier, state = state, contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 32.dp)) {
        if (header != null) item("#header") { header() }
        itemsIndexed(nodes, key = { _, n -> n.key }) { _, node ->
            SettingRow(node, env, Modifier.flash(node.key == highlight))
        }
    }
}

@Composable
fun SettingRow(node: SettingNode, env: SettingsEnv, modifier: Modifier = Modifier) {
    when (node) {
        is SettingSection -> Text(
            node.title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
            modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
        )
        is ToggleItem -> ListItem(
            headlineContent = { Text(node.title) },
            supportingContent = node.description?.let { { Text(it) } },
            trailingContent = { Switch(checked = node.checked, onCheckedChange = null, enabled = node.enabled) },
            colors = rowColors,
            modifier = modifier.tvFocus(RoundedCornerShape(16.dp), 1.02f)
                .clickable(enabled = node.enabled, role = Role.Switch) { node.onChange(!node.checked) },
        )
        is ChoiceItem -> when {
            node.style == ChoiceStyle.Cards -> ChoiceCards(node, modifier)
            node.inline -> Column(modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(node.title, style = MaterialTheme.typography.bodyLarge, color = enabledColor(node.enabled))
                node.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    node.options.forEachIndexed { i, o ->
                        SegmentedButton(
                            selected = node.selected == i, enabled = node.enabled,
                            onClick = { node.onSelect(i) },
                            shape = SegmentedButtonDefaults.itemShape(i, node.options.size),
                            modifier = Modifier.tvFocus(RoundedCornerShape(50), 1.04f),
                        ) { Text(o.label, maxLines = 1) }
                    }
                }
            }
            else -> ValueRow(node.title, node.description, node.value, node.enabled, modifier) { env.showDialog(SettingsDialog.Choice(node)) }
        }
        is StepperItem -> ListItem(
            headlineContent = { Text(node.title, color = enabledColor(node.enabled)) },
            supportingContent = node.description?.let { { Text(it) } },
            trailingContent = { Stepper(node) },
            colors = rowColors,
            modifier = modifier,
        )
        is TextItem -> ValueRow(node.title, node.description, node.value, node.enabled, modifier) { env.showDialog(SettingsDialog.Text(node)) }
        is ActionItem -> ListItem(
            leadingContent = node.icon?.let { { Icon(it, null, tint = if (node.destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) } },
            headlineContent = { Text(node.title, color = if (node.destructive) MaterialTheme.colorScheme.error else enabledColor(node.enabled)) },
            supportingContent = node.description?.let { { Text(it) } },
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    node.value?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp)) }
                    if (node.navigates) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
                }
            },
            colors = rowColors,
            modifier = modifier.tvFocus(RoundedCornerShape(16.dp), 1.02f).clickable(enabled = node.enabled, onClick = node.onClick),
        )
        is InfoItem -> ListItem(
            headlineContent = { Text(node.title) },
            supportingContent = node.description?.let { { Text(it) } },
            trailingContent = node.value?.let { { Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
            colors = rowColors,
            modifier = modifier,
        )
        is CustomItem -> Column(modifier) { node.content() }
    }
}

@Composable
private fun enabledColor(enabled: Boolean): Color =
    if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)

@Composable
private fun ValueRow(title: String, description: String?, value: String?, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title, color = enabledColor(enabled)) },
        supportingContent = description?.let { { Text(it) } },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                value?.let {
                    Text(
                        it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp),
                    )
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
            }
        },
        colors = rowColors,
        modifier = modifier.tvFocus(RoundedCornerShape(16.dp), 1.02f).clickable(enabled = enabled, onClick = onClick),
    )
}

/** 选项卡片平铺：主题色来源的三张卡片本身就是色板预览。 */
@Composable
private fun ChoiceCards(node: ChoiceItem, modifier: Modifier) {
    Column(modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(node.title, style = MaterialTheme.typography.bodyLarge)
        node.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            node.options.forEachIndexed { i, o ->
                val selected = node.selected == i
                Card(
                    onClick = { node.onSelect(i) },
                    enabled = node.enabled,
                    colors = CardDefaults.cardColors(
                        containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    ),
                    border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                    modifier = Modifier.weight(1f).tvFocus(RoundedCornerShape(12.dp), 1.04f),
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        o.preview?.invoke()
                        Text(o.label, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        o.description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2) }
                    }
                }
            }
        }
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
        is SettingsDialog.ConfirmReset -> AlertDialog(
            onDismissRequest = dismiss,
            title = { Text("恢复「${dialog.group.title}」的默认设置？") },
            text = { Text("只影响这一组，其它分组和观看记录不受影响。") },
            confirmButton = { TextButton(onClick = { env.vm.reset(dialog.group); dismiss() }) { Text("恢复默认") } },
            dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
        )
        is SettingsDialog.ConfirmClear -> AlertDialog(
            onDismissRequest = dismiss,
            title = { Text("清理${dialog.entry.title}？") },
            text = { Text(dialog.entry.description + "。" + clearNote(dialog.entry.id)) },
            confirmButton = { TextButton(onClick = { env.vm.clearStorage(dialog.entry.id); dismiss() }) { Text("清理") } },
            dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
        )
        SettingsDialog.SitePlayers -> {
            val sites = ui.readyConfig?.sites.orEmpty().filter { it.playerType >= 0 }
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text("站点单独指定的播放器") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("配置里这些站点写了 playerType。这个版本只带 Media3 ExoPlayer，它们也都用 Exo 播放。", style = MaterialTheme.typography.bodyMedium)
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
        SettingsDialog.AddLive -> AddLiveDialog(env, dismiss)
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
    AlertDialog(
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
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(item.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    placeholder = { Text(item.placeholder) },
                    singleLine = true, isError = error != null,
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

@Composable
private fun AddLiveDialog(env: SettingsEnv, dismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    val valid = url.trim().let { it.startsWith("http://") || it.startsWith("https://") || it.startsWith("file://") }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("添加直播地址") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("m3u 或 txt（「频道名,地址」）频道列表。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    url, { url = it }, label = { Text("地址") }, singleLine = true,
                    isError = url.isNotBlank() && !valid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(name, { name = it }, label = { Text("名字（可不填）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                env.vm.launch { userLives.add(name, url) }
                dismiss()
            }) { Text("添加") }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
    )
}
