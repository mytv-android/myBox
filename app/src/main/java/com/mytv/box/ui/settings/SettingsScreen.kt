package com.mytv.box.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mytv.box.AppContainer
import com.mytv.box.data.ConfigState
import com.mytv.box.ui.components.BackButton
import com.mytv.box.ui.navigation.Navigator
import com.mytv.box.ui.navigation.SettingsRoute
import com.mytv.box.ui.navigation.SourcesRoute
import com.mytv.box.ui.theme.LocalIsTv
import com.mytv.box.ui.vod.SiteAvatar
import com.mytv.box.ui.vod.WidthClass
import com.mytv.box.ui.vod.tvFocus
import com.mytv.box.ui.vod.widthClass

/**
 * 设置（设计稿 S18）。手机逐级进入（首页 → 分组，各是一个返回栈页面）；平板列表加详情两栏；
 * 电视「分组 / 设置项 / 取值」三级左右展开（SettingsTv.kt）。
 */
@Composable
fun SettingsScreen(container: AppContainer, route: SettingsRoute, nav: Navigator) {
    val context = LocalContext.current
    val vm: SettingsViewModel = viewModel { SettingsViewModel(container, context.applicationContext) }
    val ui by vm.state.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<SettingsDialog?>(null) }
    val tv = LocalIsTv.current
    val env = SettingsEnv(vm, context, tv, nav::open) { dialog = it }
    val items = SettingsItems(ui, env)

    when {
        tv -> SettingsTvScreen(ui, items, env, route, nav::back)
        widthClass() != WidthClass.Compact -> SettingsTwoPane(ui, items, env, route, nav::back)
        route.group == null -> SettingsHomePhone(ui, items, env, nav)
        else -> SettingsGroupPhone(SettingsGroup.of(route.group) ?: SettingsGroup.Sources, items, env, route.item, nav::back)
    }
    SettingsDialogHost(dialog, ui, env) { dialog = null }
}

// ---------------------------------------------------------------- 手机

@Composable
private fun SettingsHomePhone(ui: SettingsUiState, items: SettingsItems, env: SettingsEnv, nav: Navigator) {
    var query by rememberSaveable { mutableStateOf("") }
    Scaffold(topBar = { TopAppBar(title = { Text("设置") }, navigationIcon = { BackButton(nav::back) }) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            item("#search") { SearchField(query, { query = it }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            if (query.isNotBlank()) {
                val hits = search(items, query)
                if (hits.isEmpty()) item("#empty") { NoHits(query) }
                items(hits, key = { "${it.group?.id}/${it.item.key}" }) { hit ->
                    HitRow(hit) { openHit(hit, env) { g, k -> nav.open(SettingsRoute(g.id, k)) } }
                }
            } else {
                item("#config") { CurrentConfigCard(ui, env, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                items(SettingsGroup.entries, key = { "group:" + it.id }) { g ->
                    GroupRow(g, SettingsSummary.of(g, ui.snapshot), selected = false) { nav.open(SettingsRoute(g.id)) }
                }
            }
        }
    }
}

@Composable
private fun SettingsGroupPhone(group: SettingsGroup, items: SettingsItems, env: SettingsEnv, highlight: String?, back: () -> Unit) {
    Scaffold(topBar = { TopAppBar(title = { Text(group.title) }, navigationIcon = { BackButton(back) }) }) { padding ->
        SettingsList(items.of(group), env, highlight, Modifier.fillMaxSize().padding(padding), header = { GroupIntro(group) })
    }
}

// ---------------------------------------------------------------- 平板

@Composable
private fun SettingsTwoPane(ui: SettingsUiState, items: SettingsItems, env: SettingsEnv, route: SettingsRoute, back: () -> Unit) {
    var selected by rememberSaveable(route.group) { mutableStateOf(route.group ?: SettingsGroup.Sources.id) }
    var highlight by rememberSaveable(route.item) { mutableStateOf(route.item) }
    var query by rememberSaveable { mutableStateOf("") }
    val group = SettingsGroup.of(selected) ?: SettingsGroup.Sources
    Scaffold(
        topBar = { TopAppBar(title = { Text("设置") }, navigationIcon = { BackButton(back) }) },
    ) { padding ->
        Row(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(Modifier.width(360.dp).fillMaxHeight(), contentPadding = PaddingValues(bottom = 24.dp)) {
                item("#search") { SearchField(query, { query = it }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                if (query.isNotBlank()) {
                    val hits = search(items, query)
                    if (hits.isEmpty()) item("#empty") { NoHits(query) }
                    items(hits, key = { "${it.group?.id}/${it.item.key}" }) { hit ->
                        HitRow(hit) { openHit(hit, env) { g, k -> selected = g.id; highlight = k } }
                    }
                } else {
                    item("#config") { CurrentConfigCard(ui, env, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                    items(SettingsGroup.entries, key = { "group:" + it.id }) { g ->
                        GroupRow(g, SettingsSummary.of(g, ui.snapshot), selected = g == group) { selected = g.id; highlight = null }
                    }
                }
            }
            VerticalDivider()
            SettingsList(
                items.of(group), env, highlight, Modifier.weight(1f).fillMaxHeight(),
                header = { GroupIntro(group, large = true) },
            )
        }
    }
}

// ---------------------------------------------------------------- 公用

@Composable
fun GroupIntro(group: SettingsGroup, large: Boolean = false) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        if (large) Text(group.title, style = MaterialTheme.typography.headlineSmall)
        Text(group.intro, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun GroupRow(group: SettingsGroup, summary: String, selected: Boolean, onClick: () -> Unit) {
    ListItem(
        leadingContent = { Icon(group.icon, null, tint = MaterialTheme.colorScheme.primary) },
        headlineContent = { Text(group.title) },
        supportingContent = { Text(summary, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        colors = ListItemDefaults.colors(containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent),
        modifier = Modifier.padding(horizontal = 8.dp).tvFocus(RoundedCornerShape(16.dp), 1.02f)
            .background(Color.Transparent, RoundedCornerShape(16.dp)).clickable(onClick = onClick),
    )
}

@Composable
fun SearchField(query: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, placeholder: String = "搜索设置，比如「超时」") {
    OutlinedTextField(
        value = query, onValueChange = onChange,
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = if (query.isNotEmpty()) ({ IconButton(onClick = { onChange("") }) { Icon(Icons.Rounded.Close, "清空") } }) else null,
        placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        singleLine = true, shape = RoundedCornerShape(50),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun NoHits(query: String) {
    Text(
        "没有找到「$query」相关的设置", Modifier.padding(24.dp),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun HitRow(hit: SettingHit, onClick: () -> Unit) {
    ListItem(
        overlineContent = { Text(hit.path) },
        headlineContent = { Text(hit.item.title) },
        supportingContent = hit.item.description?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                hit.item.value?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.tvFocus(RoundedCornerShape(16.dp), 1.02f).clickable(onClick = onClick),
    )
}

/** 搜索全部分组（加上刮削设置这类分组外的入口），标题命中排前面。 */
fun search(items: SettingsItems, query: String): List<SettingHit> {
    val inGroups = SettingsGroup.entries.flatMap { g ->
        items.of(g).filterIsInstance<SettingItem>()
            .filter { SettingsSearch.matches(it, query, g.title) }
            .map { SettingHit(g, it, "设置 › ${g.title}") }
    }
    val extras = items.extras().filter { SettingsSearch.matches(it, query) }.map { SettingHit(null, it, "媒体库 › 影视库") }
    return (inGroups + extras).sortedBy { SettingsSearch.rank(it.item, query) }
}

/** 打开搜索结果：分组内的跳到那一项并闪一下；分组外的入口直接执行。 */
fun openHit(hit: SettingHit, env: SettingsEnv, jump: (SettingsGroup, String) -> Unit) {
    val g = hit.group
    if (g == null) {
        (hit.item as? ActionItem)?.onClick?.invoke()
    } else {
        jump(g, hit.item.key)
    }
}

/** 设置首页最上面的当前配置（设计稿 S18「当前配置」）：点「切换」打开配置管理。 */
@Composable
fun CurrentConfigCard(ui: SettingsUiState, env: SettingsEnv, modifier: Modifier = Modifier) {
    val snap = ui.snapshot
    Card(
        modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val name = snap.configName
            if (name != null) SiteAvatar(name, ui.subscription?.url ?: name, size = 44.dp, image = (ui.config as? ConfigState.Ready)?.config?.logo)
            Column(Modifier.weight(1f)) {
                Text(
                    if (name == null) "还没有添加配置" else listOfNotNull(name, snap.lineName).joinToString(" "),
                    style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    when {
                        ui.config is ConfigState.Loading -> "正在加载…"
                        ui.config is ConfigState.Failed -> "加载失败：" + (ui.config as ConfigState.Failed).message
                        name == null -> "添加 TVBox 配置地址后就能看点播"
                        else -> "点播 ${snap.siteCount} 个站点" + (snap.liveNames.firstOrNull()?.let { "，直播 $it" } ?: "")
                    },
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            FilledTonalButton(onClick = { env.open(SourcesRoute) }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                Text(if (name == null) "添加" else "切换")
            }
        }
    }
}

/** 没有登记的页面（远程管理、投屏接收由别的功能提供）：显示说明而不是崩溃。 */
@Composable
fun UnavailableScreen(title: String, back: () -> Unit) {
    Scaffold(topBar = { TopAppBar(title = { Text(title) }, navigationIcon = { BackButton(back) }) }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Search, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("「$title」在这个版本里还不可用", style = MaterialTheme.typography.titleMedium)
                FilledTonalButton(onClick = back, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("返回") }
            }
        }
    }
}
