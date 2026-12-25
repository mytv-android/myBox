package com.github.mytv.box.ui.sources

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.spider.SpiderSpecs
import com.github.mytv.box.tvbox.TvBoxConfig
import com.github.mytv.box.ui.components.AmbientScaffold
import com.github.mytv.box.ui.components.GlassGroupItem
import com.github.mytv.box.ui.components.GlassPanel
import com.github.mytv.box.ui.components.PageAction
import com.github.mytv.box.ui.components.PanelDivider
import com.github.mytv.box.ui.mine.GlassSearchField
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.theme.glass
import com.github.mytv.box.ui.theme.glassPrimary
import com.github.mytv.box.ui.theme.glassSegment
import com.github.mytv.box.ui.vod.ConfigDetailRoute
import com.github.mytv.box.ui.vod.EmptyState
import com.github.mytv.box.ui.vod.KindBadge
import com.github.mytv.box.ui.vod.ListSkeleton
import com.github.mytv.box.ui.vod.RawConfigRoute
import com.github.mytv.box.ui.vod.SiteAvatar
import com.github.mytv.box.ui.vod.Tone
import com.github.mytv.box.ui.vod.latencyText
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.vod.SiteEntry
import com.github.mytv.box.vod.SiteSort
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 仓库详情（设计稿 S05）：站点（两个开关：参与搜索、在切源面板显示；排序与测速）、解析、直播、爬虫包与壁纸、原始配置。
 * 只有正在用的仓库有完整的站点数据；其余仓库给出「使用这个仓库」。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfigDetailScreen(container: AppContainer, route: ConfigDetailRoute, open: (NavKey) -> Unit, back: () -> Unit) {
    val subs by container.sources.subscriptions.collectAsState(emptyList())
    val ready = (container.sources.state.collectAsState().value as? ConfigState.Ready)?.takeIf { it.subscriptionUrl == route.url }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    AmbientScaffold(
        title = route.name,
        back = back,
        actions = {
            PageAction(Icons.Rounded.Refresh, "刷新", onClick = {
                val sub = subs.firstOrNull { it.url == route.url } ?: return@PageAction
                scope.launch {
                    val r = container.sources.refresh(sub)
                    snackbar.showSnackbar(if (r.isSuccess) "已刷新" else "刷新失败：${r.exceptionOrNull()?.message}")
                }
            })
            PageAction(Icons.Rounded.DataObject, "原始配置", onClick = { open(RawConfigRoute(ready?.url ?: route.url, route.name)) })
            Spacer(Modifier.width(8.dp))
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        ConfigDetailBody(container, route, open, snackbar, Modifier.fillMaxSize().padding(padding))
    }
}

/** 仓库详情正文：平板右栏与手机整页共用（设计稿 S05「列表与详情并排」）。 */
@Composable
fun ConfigDetailBody(
    container: AppContainer,
    route: ConfigDetailRoute,
    open: (NavKey) -> Unit,
    snackbar: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    val state by container.sources.state.collectAsState()
    val subs by container.sources.subscriptions.collectAsState(emptyList())
    val dir by container.sites.collectAsState()
    val sort by container.vodPrefs.siteSort.collectAsState(SiteSort.Config)
    val lineHealth by container.sources.lineHealth.collectAsState(emptyMap())
    val appSettings by container.settings.settings.collectAsState(initial = com.github.mytv.box.data.AppSettings())
    val playerSettings by container.playerSettings.settings.collectAsState(initial = com.github.mytv.box.data.PlayerSettings())
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val ready = (state as? ConfigState.Ready)?.takeIf { it.subscriptionUrl == route.url }
    val sub = subs.firstOrNull { it.url == route.url }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var jarVersion by remember { mutableIntStateOf(0) }

    if (ready == null) {
        Box(modifier) {
            if (state is ConfigState.Loading) {
                ListSkeleton()
            } else {
                EmptyState(
                    Icons.Rounded.Extension, "这个仓库还没在用",
                    "站点、解析和直播要加载后才能管理。切换到这个仓库后再来看。",
                    tone = Tone.Tertiary, shape = MaterialShapes.Cookie9Sided,
                    primary = "使用这个仓库" to { sub?.let { container.sources.select(it) } },
                    secondary = "查看原始配置" to { open(RawConfigRoute(route.url, route.name)) },
                )
            }
        }
        return
    }
    val config = ready.config
    Column(modifier) {
        // 设计稿 S05：多仓订阅的线路就地切换，失败按顺序回退
        if (ready.lines.size > 1 && sub != null) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("线路", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ready.lines.forEach { line ->
                    val h = lineHealth[line.url]
                    val failed = h != null && !h.ok
                    FilterChip(
                        selected = line.url == ready.url,
                        onClick = { scope.launch { container.sources.selectLine(sub, line) } },
                        label = {
                            Text(line.name + (h?.let { " ${latencyText(it.latencyMs, failed)}" } ?: ""))
                        },
                    )
                }
                Text(
                    "当前线路失败时按顺序回退",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 12.dp, containerColor = Color.Transparent, divider = {}) {
            Tab(tab == 0, { tab = 0 }, text = { Text("站点 ${dir.entries.size}") })
            Tab(tab == 1, { tab = 1 }, text = { Text("解析 ${config.parses.size}") })
            Tab(tab == 2, { tab = 2 }, text = { Text("直播 ${config.lives.size}") })
            Tab(tab == 3, { tab = 3 }, text = { Text("爬虫包与壁纸") })
        }
        when (tab) {
            0 -> SitesTab(
                entries = dir.entries, testing = dir.testing, sort = sort,
                onSort = { s -> scope.launch { container.vodPrefs.setSiteSort(s) } },
                onSpeed = { list -> dir.configKey?.let { k -> scope.launch { container.siteDirectory.speedTest(k, list.map { it.site }) } } },
                onSearch = { e, on -> dir.configKey?.let { k -> scope.launch { container.siteDirectory.setSearchOff(k, e.key, !on) } } },
                onVisible = { e, on -> dir.configKey?.let { k -> scope.launch { container.siteDirectory.setHidden(k, e.key, !on) } } },
                onPin = { e -> dir.configKey?.let { k -> scope.launch { container.siteDirectory.setPinned(k, e.key, !e.pinned) } } },
                onMove = { e, delta ->
                    dir.configKey?.let { k ->
                        val keys = dir.entries.map { it.key }.toMutableList()
                        val i = keys.indexOf(e.key)
                        val to = (i + delta).coerceIn(0, keys.lastIndex)
                        if (i >= 0 && to != i) {
                            keys.add(to, keys.removeAt(i))
                            scope.launch { container.siteDirectory.saveOrder(k, keys) }
                        }
                    }
                },
                onReorder = { keys -> dir.configKey?.let { k -> scope.launch { container.siteDirectory.saveOrder(k, keys) } } },
                onReset = { dir.configKey?.let { k -> scope.launch { container.siteDirectory.resetPrefs(k) } } },
            )
            1 -> ParsesTab(
                config, playerSettings.parseDefault,
                onDefault = { name -> scope.launch { container.playerSettings.setParseDefault(if (name == "自动") "" else name) } },
            )
            2 -> LivesTab(config)
            else -> ExtrasTab(
                config, jarVersion,
                onRedownload = {
                    // 设计稿 S05「全部重下」：删掉这份配置用到的爬虫包缓存，下次打开时重新下载
                    scope.launch {
                        val specs = listOfNotNull(config.spider) + config.sites.mapNotNull { it.jar?.takeIf(String::isNotBlank) }
                        val n = withContext(Dispatchers.IO) {
                            specs.mapNotNull { runCatching { SpiderSpecs.parseJar(it).cacheName }.getOrNull() }.distinct()
                                .count { File(context.filesDir, "spider/jar/$it").delete() }
                        }
                        jarVersion++
                        snackbar.showSnackbar(if (n > 0) "已清除 $n 个爬虫包，下次打开时重新下载" else "没有缓存的爬虫包")
                    }
                },
                wallpaperOn = appSettings.homeWallpaper,
                onWallpaper = { on -> scope.launch { container.settings.setHomeWallpaper(on) } },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SitesTab(
    entries: List<SiteEntry>,
    testing: Set<String>,
    sort: SiteSort,
    onSort: (SiteSort) -> Unit,
    onSpeed: (List<SiteEntry>) -> Unit,
    onSearch: (SiteEntry, Boolean) -> Unit,
    onVisible: (SiteEntry, Boolean) -> Unit,
    onPin: (SiteEntry) -> Unit,
    onMove: (SiteEntry, Int) -> Unit,
    /** 长按拖动结束后保存完整顺序（设计稿 S05「手动拖动后自动切到自定义」）。 */
    onReorder: (List<String>) -> Unit,
    onReset: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    var sortMenu by remember { mutableStateOf(false) }
    // 拖动中的本地顺序：松手后才写回 SiteDirectory（保存后自动切到「自定义」）
    var working by remember { mutableStateOf(entries) }
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragDelta by remember { mutableStateOf(0f) }
    val rowHeightPx = with(LocalDensity.current) { 68.dp.toPx() }
    LaunchedEffect(entries) { if (dragKey == null) working = entries }
    fun move(key: String, steps: Int) {
        val list = working.toMutableList()
        val from = list.indexOfFirst { it.key == key }
        if (from < 0) return
        val to = (from + steps).coerceIn(0, list.lastIndex)
        if (to == from) return
        list.add(to, list.removeAt(from))
        working = list
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    AssistChip(onClick = { sortMenu = true }, label = { Text(sort.label) }, leadingIcon = { Icon(Icons.Rounded.Sort, null, Modifier.size(18.dp)) }, trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, null) })
                    DropdownMenu(sortMenu, onDismissRequest = { sortMenu = false }) {
                        SiteSort.entries.forEach { s -> DropdownMenuItem(text = { Text(s.label) }, onClick = { sortMenu = false; onSort(s) }) }
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("恢复默认（清除置顶、隐藏与顺序）") }, onClick = { sortMenu = false; onReset() })
                    }
                }
                Text("可搜索 ${entries.count { it.searchable }}", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
                AssistChip(onClick = { onSpeed(entries.filter { it.supported }) }, label = { Text("测速") }, leadingIcon = { Icon(Icons.Rounded.Speed, null, Modifier.size(18.dp)) })
            }
        }
        itemsIndexed(working, key = { _, e -> e.key }) { i, e ->
            var menu by remember { mutableStateOf(false) }
            GlassGroupItem(i, working.size, Modifier.padding(horizontal = 16.dp), inset = false) { Box {
                Row(
                    Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(20.dp), 1.02f)
                        .combinedClickable(onClick = { menu = true }, onLongClick = { menu = true })
                        .graphicsLayer {
                            translationY = if (dragKey == e.key) dragDelta else 0f
                            alpha = if (e.hidden) .55f else 1f
                        }
                        .heightIn(min = 68.dp)
                        .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 长按拖动排序：落到自定义顺序（设计稿 S05）
                    Box(
                        Modifier.size(36.dp).pointerInput(e.key) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { dragKey = e.key; dragDelta = 0f },
                                onDragEnd = {
                                    val keys = working.map { it.key }
                                    dragKey = null
                                    dragDelta = 0f
                                    onReorder(keys)
                                },
                                onDragCancel = { dragKey = null; dragDelta = 0f; working = entries },
                                onDrag = { change, amount ->
                                    change.consume()
                                    dragDelta += amount.y
                                    val steps = (dragDelta / rowHeightPx).roundToInt()
                                    if (steps != 0) {
                                        move(e.key, steps)
                                        dragDelta -= steps * rowHeightPx
                                    }
                                },
                            )
                        },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.DragIndicator, "长按拖动排序", tint = if (dragKey == e.key) c.primary else c.outline) }
                    Spacer(Modifier.width(4.dp))
                    SiteAvatar(
                        name = e.site.name, key = e.key, size = 40.dp,
                        health = when {
                            e.latencyMs != null -> true
                            e.failed -> false
                            else -> null
                        },
                        kind = e.kind,
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(e.site.name, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            if (e.pinned) Icon(Icons.Rounded.PushPin, null, Modifier.padding(start = 4.dp).size(14.dp), tint = c.primary)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            KindBadge(e.kind, e.supported)
                            if (!e.hidden && (e.latencyMs != null || e.failed || e.key in testing)) {
                                // 设计稿 S05：延迟前的状态点（绿 / 黄 / 红）
                                StatusDot(
                                    when {
                                        e.failed -> c.error
                                        e.key in testing -> c.tertiary
                                        e.latencyMs != null -> DotOk
                                        else -> c.outline
                                    },
                                )
                            }
                            Text(
                                if (e.hidden) "已隐藏，不出现在切源面板" else listOf(
                                    latencyText(e.health?.latencyMs, e.failed),
                                    "${(e.site.timeout ?: 15).coerceIn(5, 60)} s",
                                ).filter(String::isNotEmpty).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall, color = if (e.failed) c.error else c.onSurfaceVariant,
                            )
                        }
                    }
                    if (e.key in testing) LoadingIndicator(Modifier.size(24.dp))
                    val canSearch = e.site.searchable != 0 && e.supported
                    IconToggleButton(checked = e.searchable, onCheckedChange = { onSearch(e, it) }, enabled = canSearch) {
                        Icon(if (e.searchable) Icons.Rounded.Search else Icons.Rounded.SearchOff, if (e.searchable) "参与搜索" else "不参与搜索", tint = if (e.searchable) c.primary else c.outline)
                    }
                    IconToggleButton(checked = !e.hidden, onCheckedChange = { onVisible(e, it) }) {
                        Icon(if (e.hidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (e.hidden) "已隐藏" else "显示", tint = if (e.hidden) c.outline else c.primary)
                    }
                }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(if (e.pinned) "取消置顶" else "置顶") }, leadingIcon = { Icon(Icons.Rounded.PushPin, null) }, onClick = { menu = false; onPin(e) })
                    DropdownMenuItem(text = { Text("上移") }, leadingIcon = { Icon(Icons.Rounded.ArrowUpward, null) }, onClick = { menu = false; onMove(e, -1) })
                    DropdownMenuItem(text = { Text("下移") }, leadingIcon = { Icon(Icons.Rounded.ArrowDownward, null) }, onClick = { menu = false; onMove(e, 1) })
                    DropdownMenuItem(text = { Text("测速") }, leadingIcon = { Icon(Icons.Rounded.Speed, null) }, onClick = { menu = false; onSpeed(listOf(e)) })
                }
            } }
        }
        item {
            Text(
                "排序会作用到首页、切源面板和搜索结果。放大镜控制是否参与聚合搜索，眼睛控制是否在切源面板与首页出现。",
                style = NoteStyle, color = c.onSurfaceVariant, modifier = Modifier.padding(horizontal = Space.Page, vertical = 14.dp),
            )
        }
    }
}

private val DotOk = Color(0xFF81C995)

@Composable
private fun StatusDot(color: Color) {
    Box(Modifier.size(7.dp).background(color, CircleShape))
}

private fun parseType(type: Int): String = when (type) {
    0 -> "嗅探"
    1 -> "JSON"
    2 -> "JSON 扩展"
    3 -> "聚合"
    else -> "type $type"
}

@Composable
private fun ParsesTab(config: TvBoxConfig, defaultName: String, onDefault: (String) -> Unit) {
    // 配置里没有同名解析时按「自动」处理（设计稿 S05：默认：自动）
    val chosen = defaultName.takeIf { name -> config.parses.any { it.name == name } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        if (config.parses.isEmpty()) {
            item { Text("这份配置没有解析。", modifier = Modifier.padding(Space.Page), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            val n = config.parses.size + 1
            item {
                GlassGroupItem(0, n, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
                    DetailRow("自动", "按顺序逐个尝试下面的解析，先拿到地址的就用", onClick = { onDefault("自动") }, leading = {
                        RadioButton(selected = chosen == null, onClick = null)
                    })
                }
            }
            itemsIndexed(config.parses) { i, p ->
                GlassGroupItem(i + 1, n, Modifier.padding(horizontal = 16.dp)) {
                    DetailRow(p.name.ifBlank { "未命名" }, p.url, value = parseType(p.type), onClick = { onDefault(p.name) }, leading = {
                        RadioButton(selected = chosen == p.name, onClick = null)
                    })
                }
            }
            item {
                Text(
                    "默认解析只影响起播时先试哪个；播放器里还能对单部片临时换。",
                    style = NoteStyle, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Space.Page, vertical = 14.dp),
                )
            }
        }
        if (config.flags.isNotEmpty()) item {
            Text("VIP 标志：${config.flags.joinToString("、")}", style = NoteStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = Space.Page))
        }
    }
}

@Composable
private fun LivesTab(config: TvBoxConfig) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        if (config.lives.isEmpty()) item { Text("这份配置没有直播源。", modifier = Modifier.padding(Space.Page), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        itemsIndexed(config.lives) { i, l ->
            GlassGroupItem(i, config.lives.size, Modifier.padding(horizontal = 16.dp).padding(top = if (i == 0) 8.dp else 0.dp), inset = false) {
                DetailRow(l.name.ifBlank { "直播" }, l.url.ifBlank { l.api.orEmpty() }, value = if (l.type == 0) "txt / m3u" else "type ${l.type}")
            }
        }
    }
}

@Composable
private fun ExtrasTab(
    config: TvBoxConfig,
    jarVersion: Int,
    onRedownload: () -> Unit,
    wallpaperOn: Boolean,
    onWallpaper: (Boolean) -> Unit,
) {
    val jars = config.sites.mapNotNull { s -> s.jar?.takeIf(String::isNotBlank)?.let { it to s.name } }.groupBy({ it.first }, { it.second })
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("爬虫包", style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                // 设计稿 S05：全部重下，清掉缓存后下次打开时重新下载
                TextButton(onClick = onRedownload) { Text("全部重下") }
            }
        }
        if (config.spider == null && jars.isEmpty()) item { Text("没有爬虫包。", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        config.spider?.let { sp -> item { JarRow(sp, "顶层 spider", jarVersion) } }
        jars.forEach { (jar, names) -> item { JarRow(jar, "${names.size} 个站点：${names.take(3).joinToString("、")}", jarVersion) } }
        item { Text("md5 一致时用缓存；无 md5 的缓存满一周后自动重新下载。", style = NoteStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp)) }
        item {
            // 设计稿 S05：可以关掉配置壁纸，改用封面取色的渐变背景
            val walls = config.wallpapers.ifEmpty { listOfNotNull(config.wallpaper) }
            GlassPanel(Modifier.padding(top = 14.dp)) {
                DetailRow(
                    "壁纸",
                    if (wallpaperOn) "首页没有推荐海报时，用配置里的壁纸铺底。" else "已关闭配置壁纸，首页改用封面取色的渐变背景。",
                    onClick = { onWallpaper(!wallpaperOn) },
                    trailing = { Switch(checked = wallpaperOn, onCheckedChange = null) },
                )
                if (walls.isEmpty()) {
                    PanelDivider(inset = false)
                    DetailRow("配置里没有壁纸", null)
                }
                walls.forEach { w ->
                    PanelDivider(inset = false)
                    DetailRow(w, null, leading = { Icon(Icons.Rounded.Image, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) })
                }
            }
        }
        item {
            Text(
                "规则 ${config.rules.size} 条，广告过滤 ${config.ads.size} 条，hosts ${config.hosts.size} 条，DoH ${config.doh.size} 个",
                style = NoteStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }
}

private data class JarCacheStatus(
    val cached: Boolean = false,
    val md5: String = "",
    val md5Matched: Boolean? = null,
    val days: Long = 0,
    val file: File? = null,
)

/** 读缓存文件：md5 是否一致、缓存了几天（设计稿 S05：爬虫包显示 md5 与缓存年龄）。 */
private fun jarCacheStatus(context: android.content.Context, spec: String): JarCacheStatus {
    val parsed = SpiderSpecs.parseJar(spec)
    val file = File(context.filesDir, "spider/jar/${parsed.cacheName}")
    if (!file.isFile || file.length() == 0L) return JarCacheStatus(md5 = parsed.md5)
    val days = ((System.currentTimeMillis() - file.lastModified()) / TimeUnit.DAYS.toMillis(1)).coerceAtLeast(0)
    // md5 段可以是 URL（规范 §4.3.2.1）：要联网才知道期望值，本地不能判成「不一致」
    val md5 = parsed.md5.takeUnless { it.startsWith("http://", true) || it.startsWith("https://", true) }
    val matched = md5?.takeIf(String::isNotEmpty)?.let { SpiderSpecs.md5Hex(file).equals(it, ignoreCase = true) }
    return JarCacheStatus(cached = true, md5 = parsed.md5, md5Matched = matched, days = days, file = file)
}

@Composable
private fun JarRow(spec: String, sub: String, version: Int) {
    val context = LocalContext.current
    val status by produceState(JarCacheStatus(md5 = SpiderSpecs.parseJar(spec).md5), spec, version) {
        value = withContext(Dispatchers.IO) { jarCacheStatus(context, spec) }
    }
    val bad = status.md5Matched == false || (status.md5.isEmpty() && status.days >= 7)
    val c = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().then(if (LocalIsTv.current) Modifier.background(c.surfaceContainerLow, RoundedCornerShape(12.dp)) else Modifier.glass(RoundedCornerShape(22.dp)))) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (bad) Icons.Rounded.Error else Icons.Rounded.CheckCircle, null, tint = if (bad) c.error else c.primary)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(spec.substringBefore(";md5;").substringAfterLast('/').ifBlank { spec }, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1)
                val md5Text = when {
                    !status.cached -> "未缓存，下次加载时下载"
                    status.md5Matched == true -> "md5 一致"
                    status.md5Matched == false -> "md5 不一致，下次加载时重新下载"
                    status.md5.startsWith("http://", true) || status.md5.startsWith("https://", true) ->
                        "md5 取自线上地址，加载时校验"
                    else -> "无 md5，缓存 ${status.days} 天" + if (status.days >= 7) "（已过期，下次加载时重新下载）" else "（满一周后自动重新下载）"
                }
                Text(
                    md5Text,
                    style = MaterialTheme.typography.labelSmall, color = if (bad) c.error else c.onSurfaceVariant,
                )
                if (status.cached) {
                    val size = status.file?.let { "%.1f MB".format(it.length() / 1048576.0) } ?: ""
                    Text(
                        "缓存 ${status.days} 天" + if (size.isNotEmpty()) "，$size" else "",
                        style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------- 原始配置

private val TOP_KEYS = listOf("spider", "sites", "lives", "parses", "flags", "rules", "ads", "doh", "wallpaper")

/** 原始配置（设计稿 S05）：解密并补全相对路径后的文本；按顶层键跳转、搜索、复制、另存、分享。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RawConfigScreen(container: AppContainer, route: RawConfigRoute, back: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var text by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var matchIndex by remember { mutableIntStateOf(0) }
    val list = rememberLazyListState()
    LaunchedEffect(route.url) {
        val r = container.sources.rawText(route.url)
        text = r.getOrNull()
        error = r.exceptionOrNull()?.message
    }
    val lines = remember(text) { text?.lines().orEmpty() }
    val matches = remember(lines, query) { if (query.isBlank()) emptyList() else lines.indices.filter { lines[it].contains(query, ignoreCase = true) } }
    LaunchedEffect(matches, matchIndex) { matches.getOrNull(matchIndex)?.let { list.animateScrollToItem(it + 1) } }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val t = text
        if (uri != null && t != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(t.toByteArray()) } }.isSuccess }
            snackbar.showSnackbar(if (ok) "已保存" else "保存失败")
        }
    }

    AmbientScaffold(
        title = "原始配置",
        subtitle = route.name,
        back = back,
        actions = {
            PageAction(if (searching) Icons.Rounded.Close else Icons.Rounded.Search, "搜索", onClick = { searching = !searching; if (!searching) query = "" })
            PageAction(Icons.Rounded.ContentCopy, "复制", onClick = { text?.let { clipboard.setText(AnnotatedString(it)); scope.launch { snackbar.showSnackbar("已复制 ${it.length} 个字符") } } })
            PageAction(Icons.Rounded.Share, "分享", onClick = {
                val t = text ?: return@PageAction
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t.take(100_000)).putExtra(Intent.EXTRA_SUBJECT, route.name)
                runCatching { context.startActivity(Intent.createChooser(send, "发给源作者")) }
            })
            Spacer(Modifier.width(8.dp))
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val t = text
        when {
            t == null && error == null -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { LoadingIndicator() }
            t == null -> Box(Modifier.fillMaxSize().padding(padding)) {
                EmptyState(Icons.Rounded.DataObject, "没有原始配置", "这份配置还没成功下载过，或者缓存已被清除。$error", tone = Tone.Neutral)
            }
            else -> LazyColumn(Modifier.fillMaxSize().padding(padding), state = list, contentPadding = PaddingValues(bottom = 32.dp)) {
                item {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (searching) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                GlassSearchField(query, { query = it; matchIndex = 0 }, "搜索", Modifier.weight(1f))
                                if (matches.isNotEmpty()) {
                                    Text("${matchIndex + 1}/${matches.size}", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp))
                                    PageAction(Icons.Rounded.ArrowDownward, "下一个", onClick = { matchIndex = (matchIndex + 1) % matches.size })
                                }
                            }
                        }
                        Box(Modifier.fillMaxWidth().then(if (LocalIsTv.current) Modifier.background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(12.dp)) else Modifier.glassPrimary(RoundedCornerShape(22.dp)))) {
                            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.LockOpen, null)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    "${route.name}，解密并补全路径后的明文，${lines.size} 行，${t.length / 1024} KB",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(top = 8.dp)) {
                            items(TOP_KEYS.filter { k -> t.contains("\"$k\"") }) { k ->
                                AssistChip(onClick = {
                                    val i = lines.indexOfFirst { it.contains("\"$k\"") }
                                    if (i >= 0) scope.launch { list.animateScrollToItem(i + 1) }
                                }, label = { Text(k) })
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { saver.launch("${route.name}.json") }) {
                                Icon(Icons.Rounded.Save, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("另存为文件")
                            }
                        }
                    }
                }
                itemsIndexed(lines) { i, line ->
                    val hit = matches.getOrNull(matchIndex) == i
                    Row(
                        Modifier.padding(horizontal = 16.dp).fillMaxWidth()
                            .then(if (LocalIsTv.current) Modifier else Modifier.glassSegment(i, lines.size))
                            .background(if (hit) MaterialTheme.colorScheme.tertiaryContainer else Color.Transparent)
                            .padding(horizontal = 8.dp, vertical = if (i == 0 || i == lines.lastIndex) 6.dp else 0.dp),
                    ) {
                        Text(
                            (i + 1).toString().padStart(4), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.outline, modifier = Modifier.width(40.dp),
                        )
                        Text(line, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                    }
                }
            }
        }
    }
}

private val NoteStyle @Composable get() = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 19.sp)

/** 仓库详情里的一行（设计稿 `.app.v7 .li`）：60 dp 起，标题 500 / 16 sp、说明 13 sp、右侧取值。 */
@Composable
private fun DetailRow(
    title: String,
    subtitle: String?,
    value: String? = null,
    onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.tvFocus(RoundedCornerShape(20.dp), 1.02f).clickable(onClick = onClick) else Modifier)
            .heightIn(min = Space.RowMin)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, style = NoteStyle, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        value?.let { Text(it, style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp), color = c.onSurfaceVariant) }
        trailing?.invoke()
    }
}
