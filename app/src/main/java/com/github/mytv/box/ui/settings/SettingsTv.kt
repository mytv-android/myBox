package com.github.mytv.box.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.box.ui.navigation.SettingsRoute
import com.github.mytv.box.ui.vod.tvFocus

// ---------------------------------------------------------------------------------------------
// 电视：分组、设置项、取值三级左右展开（设计稿 S18 电视）。取值直接列在右栏，不弹对话框：
// 上下选择，右键展开，左键 / 返回键回上一级；确认即生效。
// ---------------------------------------------------------------------------------------------

private enum class TvLevel { Groups, Items, Values, Search }

@Composable
fun SettingsTvScreen(ui: SettingsUiState, items: SettingsItems, env: SettingsEnv, route: SettingsRoute, back: () -> Unit) {
    var selected by rememberSaveable(route.group) { mutableStateOf(SettingsGroup.of(route.group) ?: SettingsGroup.Sources) }
    var focusedKey by rememberSaveable(route.item) { mutableStateOf(route.item) }
    var level by remember { mutableStateOf(if (route.group != null) TvLevel.Items else TvLevel.Groups) }
    var query by rememberSaveable { mutableStateOf("") }
    val groupFocus = remember { SettingsGroup.entries.associateWith { FocusRequester() } }
    val itemFocus = remember { HashMap<String, FocusRequester>() }
    val valuesFocus = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }
    val nodes = items.of(selected)
    val focusable = nodes.filterIsInstance<SettingItem>().filter { it !is CustomItem }
    val focused = focusable.firstOrNull { it.key == focusedKey }
    fun requester(key: String) = itemFocus.getOrPut(key) { FocusRequester() }

    fun focusItems() {
        val target = focused ?: focusable.firstOrNull() ?: return
        focusedKey = target.key
        level = TvLevel.Items
        runCatching { requester(target.key).requestFocus() }
    }

    fun focusGroups() {
        level = TvLevel.Groups
        runCatching { groupFocus.getValue(selected).requestFocus() }
    }

    fun focusValues() {
        if (focused == null || !hasValues(focused)) return
        level = TvLevel.Values
        runCatching { valuesFocus.requestFocus() }
    }

    BackHandler {
        when (level) {
            TvLevel.Values -> focusItems()
            TvLevel.Items, TvLevel.Search -> focusGroups()
            TvLevel.Groups -> back()
        }
    }
    LaunchedEffect(Unit) {
        if (route.group != null) focusItems() else runCatching { groupFocus.getValue(selected).requestFocus() }
    }

    // 设计稿 S18 电视三级展开（960dp 宽）：分组 250dp，设置项约 390dp，取值约 220dp。
    // 设置项和取值两栏按 1.6 : 1 分剩下的宽度：960dp 的电视上约 373 / 233dp，更宽的屏幕上一起变宽。
    Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(horizontal = 32.dp, vertical = 24.dp)) {
        // ---- 左栏：十个分组 ----
        Column(Modifier.width(250.dp).fillMaxHeight()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp, bottom = 12.dp)) {
                Icon(Icons.Rounded.Settings, null, tint = MaterialTheme.colorScheme.primary)
                Text("  设置", style = MaterialTheme.typography.headlineSmall)
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp)) {
                item("#search") {
                    Row(
                        Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(14.dp), 1.04f)
                            .clickable { level = TvLevel.Search; runCatching { searchFocus.requestFocus() } }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.primary)
                        Text("搜索设置", Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleMedium)
                    }
                }
                items(SettingsGroup.entries, key = { "group:" + it.id }) { g ->
                    val active = g == selected
                    Row(
                        Modifier.fillMaxWidth()
                            .focusRequester(groupFocus.getValue(g))
                            .onFocusChanged {
                                if (it.isFocused) {
                                    if (g != selected) { selected = g; focusedKey = null }
                                    level = TvLevel.Groups
                                }
                            }
                            .onPreviewKeyEvent { e ->
                                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight) { focusItems(); true } else false
                            }
                            .tvFocus(RoundedCornerShape(14.dp), 1.04f)
                            .background(if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent, RoundedCornerShape(14.dp))
                            .clickable { selected = g; focusItems() }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(g.icon, null, tint = if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.primary)
                        Text(
                            g.title, Modifier.padding(start = 12.dp).weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                            color = if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                        )
                        if (active) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                }
            }
        }
        Spacer(Modifier.width(16.dp))
        // ---- 中栏：设置项 ----
        Column(Modifier.weight(1.6f).fillMaxHeight()) {
            Text(selected.title, style = MaterialTheme.typography.headlineSmall)
            Text(selected.intro, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
            if (selected == SettingsGroup.Sources) CurrentConfigCard(ui, env, Modifier.padding(vertical = 6.dp))
            val listState = rememberLazyListState()
            LaunchedEffect(selected, focusedKey) {
                val i = nodes.indexOfFirst { it.key == focusedKey }
                if (i >= 0) listState.animateScrollToItem((i - 2).coerceAtLeast(0))
            }
            LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp)) {
                items(nodes, key = { it.key }) { node ->
                    when (node) {
                        is SettingSection -> Text(
                            node.title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 14.dp, top = 14.dp, bottom = 4.dp),
                        )
                        is CustomItem -> Column(Modifier.flash(node.key == route.item)) { node.content() }
                        is SettingItem -> TvItemRow(
                            node, focused = node.key == focusedKey && level != TvLevel.Groups,
                            modifier = Modifier
                                .focusRequester(requester(node.key))
                                .onFocusChanged { if (it.isFocused) { focusedKey = node.key; level = TvLevel.Items } }
                                .onPreviewKeyEvent { e ->
                                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when (e.key) {
                                        Key.DirectionLeft -> { focusGroups(); true }
                                        Key.DirectionRight -> { focusValues(); hasValues(node) }
                                        else -> false
                                    }
                                }
                                .flash(node.key == route.item),
                            onClick = {
                                when (node) {
                                    is ToggleItem -> if (node.enabled) node.onChange(!node.checked)
                                    is ActionItem -> if (node.enabled) node.onClick()
                                    is TextItem -> if (node.enabled) env.showDialog(SettingsDialog.Text(node))
                                    is ChoiceItem, is StepperItem -> focusValues()
                                    else -> Unit
                                }
                            },
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(24.dp))
        // ---- 右栏：取值 ----
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(24.dp),
            modifier = Modifier.weight(1f).fillMaxHeight(),
        ) {
            val paneItem = if (level == TvLevel.Groups || level == TvLevel.Search) null else focused
            ValuesPane(paneItem, valuesFocus, searchFocus, onLeft = { focusItems() }, onPicked = { focusItems() }, env = env, query = query, onQuery = { query = it }, items = items) { g, k ->
                selected = g
                focusedKey = k
                focusItems()
            }
        }
    }
}

private fun hasValues(item: SettingItem): Boolean = item.enabled && (item is ChoiceItem || item is StepperItem)

@Composable
private fun TvItemRow(item: SettingItem, focused: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth()
            .tvFocus(RoundedCornerShape(14.dp), 1.03f)
            .background(if (focused) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            val color = when {
                item is ActionItem && item.destructive -> MaterialTheme.colorScheme.error
                item.enabled -> MaterialTheme.colorScheme.onSurface
                else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            }
            Text(item.title, style = MaterialTheme.typography.titleMedium, color = color)
            // 焦点项多一行说明（设计稿 S18「电视设置项」）
            if (focused && item.description != null) {
                Text(item.description!!, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        when (item) {
            is ToggleItem -> Switch(checked = item.checked, onCheckedChange = null, enabled = item.enabled)
            else -> item.value?.let {
                Text(
                    it, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp).padding(start = 12.dp),
                )
            }
        }
        if (hasValues(item) || item is ActionItem && item.navigates) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 右栏：焦点项的取值；没有焦点项时是设置搜索。 */
@Composable
private fun ValuesPane(
    item: SettingItem?,
    focus: FocusRequester,
    searchFocus: FocusRequester,
    onLeft: () -> Unit,
    onPicked: () -> Unit,
    env: SettingsEnv,
    query: String,
    onQuery: (String) -> Unit,
    items: SettingsItems,
    jump: (SettingsGroup, String) -> Unit,
) {
    val leftKey = Modifier.onPreviewKeyEvent { e ->
        if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft) { onLeft(); true } else false
    }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (item) {
            null -> {
                Text("搜索设置", style = MaterialTheme.typography.titleMedium)
                SearchField(query, onQuery, Modifier.focusRequester(searchFocus), placeholder = "比如「超时」")
                if (query.isNotBlank()) {
                    val hits = search(items, query)
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        items(hits, key = { "${it.group?.id}/${it.item.key}" }) { hit ->
                            Column(
                                Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(12.dp), 1.03f)
                                    .clickable { openHit(hit, env, jump) }.padding(10.dp),
                            ) {
                                Text(hit.path, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(hit.item.title, style = MaterialTheme.typography.titleSmall)
                            }
                        }
                    }
                } else {
                    Text("在左边选一个分组，按右键进入；或者选「搜索设置」输入关键字。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            is ChoiceItem -> {
                Text(item.title, style = MaterialTheme.typography.titleMedium)
                item.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Spacer(Modifier.height(4.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(item.options.size) { i ->
                        val o = item.options[i]
                        val selected = i == item.selected
                        Row(
                            Modifier.fillMaxWidth()
                                .then(if (selected || (item.selected !in item.options.indices && i == 0)) Modifier.focusRequester(focus) else Modifier)
                                .then(leftKey)
                                .tvFocus(RoundedCornerShape(12.dp), 1.03f)
                                .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent, RoundedCornerShape(12.dp))
                                .clickable(enabled = item.enabled) { item.onSelect(i); onPicked() }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(o.label, style = MaterialTheme.typography.titleSmall, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                                o.description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2) }
                                o.preview?.let { Box(Modifier.padding(top = 6.dp)) { it() } }
                            }
                            if (selected) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            is StepperItem -> {
                Text(item.title, style = MaterialTheme.typography.titleMedium)
                item.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilledTonalButton(
                        onClick = item.onDecrease, enabled = item.enabled && item.canDecrease,
                        modifier = Modifier.focusRequester(focus).then(leftKey).tvFocus(RoundedCornerShape(50)),
                    ) { Text("减少") }
                    Text(item.value, style = MaterialTheme.typography.headlineSmall)
                    FilledTonalButton(
                        onClick = item.onIncrease, enabled = item.enabled && item.canIncrease,
                        modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                    ) { Text("增加") }
                }
            }
            is TextItem -> {
                Text(item.title, style = MaterialTheme.typography.titleMedium)
                item.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Text(item.value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                Text("按确认键修改；地址也可以用远程管理从手机推送。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            is ToggleItem -> {
                Text(item.title, style = MaterialTheme.typography.titleMedium)
                item.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Text(if (item.checked) "现在：开。按确认键关闭。" else "现在：关。按确认键打开。", style = MaterialTheme.typography.bodyMedium)
            }
            else -> {
                Text(item.title, style = MaterialTheme.typography.titleMedium)
                item.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                item.value?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary) }
            }
        }
        if (item != null) {
            Spacer(Modifier.weight(1f))
            Text("上下 选择　右 展开　左 返回上一级", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
