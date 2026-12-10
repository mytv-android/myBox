package com.github.mytv.box.ui.settings

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.ui.components.AmbientScaffold
import com.github.mytv.box.ui.components.GlassGroupItem
import com.github.mytv.box.ui.components.PageAction
import com.github.mytv.box.ui.mine.GlassSearchField
import com.github.mytv.box.ui.navigation.Navigator
import com.github.mytv.box.ui.navigation.SettingsRoute
import com.github.mytv.box.ui.navigation.SourcesRoute
import com.github.mytv.box.ui.theme.LargeTitleStyle
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.PanelShape
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.theme.glassPrimary
import com.github.mytv.box.ui.vod.SiteAvatar
import com.github.mytv.box.ui.vod.WidthClass
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.ui.vod.widthClass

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

/**
 * 设置首页（设计稿 S18 手机）：品牌色网格上的大标题「设置」，右上角玻璃搜索钮；
 * 当前配置是一张主色玻璃卡片，十个分组拼成一块玻璃面板，每组直接写出当前值。
 */
@Composable
private fun SettingsHomePhone(ui: SettingsUiState, items: SettingsItems, env: SettingsEnv, nav: Navigator) {
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    AmbientScaffold(
        title = "设置",
        back = nav::back,
        actions = {
            PageAction(
                if (searching) Icons.Rounded.Close else Icons.Rounded.Search, if (searching) "关闭搜索" else "搜索设置",
                onClick = {
                    if (searching) query = ""
                    searching = !searching
                },
            )
            Spacer(Modifier.width(8.dp))
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 32.dp)) {
            if (searching || query.isNotBlank()) {
                item("#search") { SettingsSearchBox(query, { query = it }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            }
            if (query.isNotBlank()) {
                hitItems(items, query, env) { g, k -> nav.open(SettingsRoute(g.id, k)) }
            } else {
                item("#config") { CurrentConfigCard(ui, env, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                val groups = SettingsGroup.entries
                itemsIndexed(groups, key = { _, g -> "group:" + g.id }) { i, g ->
                    GlassGroupItem(i, groups.size, Modifier.padding(horizontal = 16.dp).padding(top = if (i == 0) 8.dp else 0.dp)) {
                        GroupRow(g, SettingsSummary.of(g, ui.snapshot), selected = false) { nav.open(SettingsRoute(g.id)) }
                    }
                }
            }
        }
    }
}

/** 分组详情（设计稿 S18「外观」「字幕与弹幕」）：大标题是分组名，下面一句说明，设置按小节拼成玻璃卡片。 */
@Composable
private fun SettingsGroupPhone(group: SettingsGroup, items: SettingsItems, env: SettingsEnv, highlight: String?, back: () -> Unit) {
    AmbientScaffold(title = group.title, back = back) { padding ->
        SettingsList(items.of(group), env, highlight, Modifier.fillMaxSize(), contentPadding = padding, header = { GroupIntro(group) })
    }
}

// ---------------------------------------------------------------- 平板

/** 平板（设计稿 S18 平板）：左栏是搜索、当前配置和分组玻璃面板，右栏是选中分组的详情。 */
@Composable
private fun SettingsTwoPane(ui: SettingsUiState, items: SettingsItems, env: SettingsEnv, route: SettingsRoute, back: () -> Unit) {
    var selected by rememberSaveable(route.group) { mutableStateOf(route.group ?: SettingsGroup.Sources.id) }
    var highlight by rememberSaveable(route.item) { mutableStateOf(route.item) }
    var query by rememberSaveable { mutableStateOf("") }
    val group = SettingsGroup.of(selected) ?: SettingsGroup.Sources
    AmbientScaffold(title = "设置", back = back) { padding ->
        Row(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            LazyColumn(
                Modifier.width(380.dp).fillMaxHeight(),
                contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 24.dp),
            ) {
                item("#search") { SettingsSearchBox(query, { query = it }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                if (query.isNotBlank()) {
                    hitItems(items, query, env) { g, k -> selected = g.id; highlight = k }
                } else {
                    item("#config") { CurrentConfigCard(ui, env, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                    val groups = SettingsGroup.entries
                    itemsIndexed(groups, key = { _, g -> "group:" + g.id }) { i, g ->
                        GlassGroupItem(i, groups.size, Modifier.padding(horizontal = 16.dp).padding(top = if (i == 0) 8.dp else 0.dp), divider = false) {
                            GroupRow(g, SettingsSummary.of(g, ui.snapshot), selected = g == group) { selected = g.id; highlight = null }
                        }
                    }
                }
            }
            SettingsList(
                items.of(group), env, highlight, Modifier.weight(1f).fillMaxHeight(),
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = padding.calculateBottomPadding()),
                header = { GroupIntro(group, large = true) },
            )
        }
    }
}

// ---------------------------------------------------------------- 公用

/** 分组说明（设计稿 `.c7-note`）；平板右栏 [large] 时上面再放一个 34 sp 的分组大标题。 */
@Composable
fun GroupIntro(group: SettingsGroup, large: Boolean = false) {
    Column(Modifier.padding(start = Space.Page, end = Space.Page, top = if (large) 4.dp else 0.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (large) Text(group.title, style = LargeTitleStyle)
        Text(group.intro, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 分组行（设计稿 `.c7-set .li` / 平板 `.set-li`）：图标、分组名和当前值摘要；平板上选中项是 secondaryContainer 实心色。 */
@Composable
private fun GroupRow(group: SettingsGroup, summary: String, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    CompositionLocalProvider(LocalContentColor provides if (selected) c.onSecondaryContainer else c.onSurface) {
        Row(
            Modifier.fillMaxWidth()
                .then(if (selected) Modifier.padding(horizontal = 8.dp, vertical = 4.dp).background(c.secondaryContainer, shape) else Modifier)
                .tvFocus(shape, 1.02f).clickable(onClick = onClick)
                .heightIn(min = Space.RowMin)
                .padding(horizontal = if (selected) 12.dp else 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Icon(group.icon, null, Modifier.size(24.dp), tint = if (selected) c.onSecondaryContainer else c.onSurfaceVariant)
            Column(Modifier.weight(1f)) {
                Text(group.title, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp), fontWeight = FontWeight.Medium, maxLines = 1)
                Text(
                    summary, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    color = if (selected) c.onSecondaryContainer.copy(alpha = .8f) else c.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 手机、平板的设置搜索框：玻璃输入框，打开时自动聚焦。 */
@Composable
private fun SettingsSearchBox(query: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val focus = remember { FocusRequester() }
    GlassSearchField(query, onChange, "搜索设置，比如「超时」", modifier.focusRequester(focus))
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/** 电视的设置搜索框（SettingsTv.kt 里用）。 */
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

/** 搜索结果拼成一块玻璃面板；没有命中时显示一句说明。 */
private fun LazyListScope.hitItems(items: SettingsItems, query: String, env: SettingsEnv, jump: (SettingsGroup, String) -> Unit) {
    val hits = search(items, query)
    if (hits.isEmpty()) item("#empty") { NoHits(query) }
    itemsIndexed(hits, key = { _, h -> "${h.group?.id}/${h.item.key}" }) { i, hit ->
        GlassGroupItem(i, hits.size, Modifier.padding(horizontal = 16.dp).padding(top = if (i == 0) 8.dp else 0.dp), inset = false) {
            HitRow(hit) { openHit(hit, env, jump) }
        }
    }
}

@Composable
private fun NoHits(query: String) {
    Text(
        "没有找到「$query」相关的设置", Modifier.padding(horizontal = Space.Page, vertical = 24.dp),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 搜索结果行：上面一行小字是所在位置（「设置 › 播放」），右边是当前值。 */
@Composable
private fun HitRow(hit: SettingHit, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(20.dp), 1.02f).clickable(onClick = onClick)
            .heightIn(min = Space.RowMin).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(hit.path, style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp), color = c.primary)
            Text(hit.item.title, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp), fontWeight = FontWeight.Medium)
            hit.item.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp), color = c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        hit.item.value?.let { Text(it, style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp), color = c.primary, maxLines = 1) }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(20.dp), tint = c.onSurfaceVariant)
    }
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

/**
 * 设置首页最上面的当前配置（设计稿 S18「当前配置」`.src-card.glass.pri`）：点「切换」打开配置管理。
 * 手机、平板是主色玻璃卡片；电视保持原来的实心卡片。
 */
@Composable
fun CurrentConfigCard(ui: SettingsUiState, env: SettingsEnv, modifier: Modifier = Modifier) {
    val snap = ui.snapshot
    val name = snap.configName
    val summary = when {
        ui.config is ConfigState.Loading -> "正在加载…"
        ui.config is ConfigState.Failed -> "加载失败：" + (ui.config as ConfigState.Failed).message
        name == null -> "添加 TVBox 配置地址后就能看点播"
        else -> "点播 ${snap.siteCount} 个站点" + (snap.liveNames.firstOrNull()?.let { "，直播 $it" } ?: "")
    }
    val title = if (name == null) "还没有添加配置" else listOfNotNull(name, snap.lineName).joinToString(" ")
    if (LocalIsTv.current) {
        Card(
            modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (name != null) SiteAvatar(name, ui.subscription?.url ?: name, size = 44.dp, image = (ui.config as? ConfigState.Ready)?.config?.logo)
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                FilledTonalButton(onClick = { env.open(SourcesRoute) }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                    Text(if (name == null) "添加" else "切换")
                }
            }
        }
        return
    }
    val c = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalContentColor provides c.onPrimaryContainer) {
        Row(
            modifier.fillMaxWidth().glassPrimary(PanelShape).padding(start = 18.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (name != null) {
                SiteAvatar(name, ui.subscription?.url ?: name, size = 52.dp, image = (ui.config as? ConfigState.Ready)?.config?.logo)
            } else {
                Box(Modifier.size(52.dp).background(c.surfaceContainerHighest.copy(alpha = .6f), RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Inventory2, null, tint = c.onSurfaceVariant)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("当前配置", style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, letterSpacing = .4.sp), color = c.onPrimaryContainer.copy(alpha = .75f))
                Text(title, style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, lineHeight = 26.sp), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    summary, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                    color = if (ui.config is ConfigState.Failed) c.error else c.onPrimaryContainer.copy(alpha = .75f),
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            FilledTonalButton(
                onClick = { env.open(SourcesRoute) },
                contentPadding = PaddingValues(horizontal = 14.dp),
                modifier = Modifier.height(40.dp).tvFocus(RoundedCornerShape(50)),
            ) {
                Icon(if (name == null) Icons.Rounded.Add else Icons.Rounded.SwapHoriz, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (name == null) "添加" else "切换")
            }
        }
    }
}

/** 没有登记的页面（远程管理、投屏接收由别的功能提供）：显示说明而不是崩溃。 */
@Composable
fun UnavailableScreen(title: String, back: () -> Unit) {
    AmbientScaffold(title = title, back = back) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Search, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("「$title」在这个版本里还不可用", style = MaterialTheme.typography.titleMedium)
                FilledTonalButton(onClick = back, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("返回") }
            }
        }
    }
}
