package com.github.mytv.box.ui.vod

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.data.Subscription
import com.github.mytv.box.data.UserLiveSources
import com.github.mytv.box.tvbox.Depot
import com.github.mytv.box.ui.components.GlassBottomSheet
import com.github.mytv.box.ui.components.rememberStage
import com.github.mytv.box.ui.live.LiveSourceItem
import com.github.mytv.box.ui.live.liveUrlLabel
import com.github.mytv.box.ui.mine.GlassChip
import com.github.mytv.box.ui.mine.GlassSearchField
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.SectionTitleStyle
import com.github.mytv.box.ui.theme.sheetGlassColor
import com.github.mytv.box.vod.SiteEntry
import com.github.mytv.box.vod.SiteKind
import com.github.mytv.box.vod.db.ConfigMeta
import com.github.mytv.box.vod.db.Health
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** 切源面板的类型筛选 Chip。 */
private enum class SiteFilter(val label: String) { All("全部"), Searchable("可搜索"), Cms("采集"), Spider("爬虫"), Pan("网盘") }

private fun SiteFilter.matches(e: SiteEntry): Boolean = when (this) {
    SiteFilter.All -> true
    SiteFilter.Searchable -> e.searchable
    SiteFilter.Cms -> e.kind.isCms
    SiteFilter.Spider -> e.kind in setOf(SiteKind.Jar, SiteKind.Js, SiteKind.Drpy, SiteKind.Python)
    SiteFilter.Pan -> e.kind == SiteKind.Pan
}

/**
 * 切源面板（设计稿 S04）：一个面板里选仓库、线路、站点。
 * 手机是底部面板；平板展开、电视是全屏三栏（电视不模糊，背景压暗）。
 * [onSite] 由首页提供（切换后给 4 秒撤销）。
 */
@Composable
fun SourceSwitchPanel(
    container: AppContainer,
    onDismiss: () -> Unit,
    onSite: (String) -> Unit,
    onManage: () -> Unit,
    onAdd: () -> Unit,
    speedTestOnOpen: Boolean = false,
    /** 打开时停在「直播」页签（直播页的换源入口）。 */
    startLive: Boolean = false,
    /** 选中直播源；null 时面板不显示「直播」页签。 */
    onLive: ((Int) -> Unit)? = null,
    onScan: (() -> Unit)? = null,
    onAddLive: (() -> Unit)? = null,
    currentLive: Int? = null,
) {
    val tv = LocalIsTv.current
    val expanded = widthClass() == WidthClass.Expanded
    val subs by container.sources.subscriptions.collectAsState(emptyList())
    val state by container.sources.state.collectAsState()
    val activeSub by container.sources.activeSubscription.collectAsState(null)
    val activeSite by container.sources.activeSiteKey.collectAsState(null)
    val metas by container.sources.metas.collectAsState(emptyMap())
    val lineHealth by container.sources.lineHealth.collectAsState(emptyMap())
    val dir by container.sites.collectAsState()
    val recentKeys by container.vodPrefs.recentSites.collectAsState(emptyList())
    val pushedLives by container.liveApi.lives.collectAsState(null)
    val userLives by container.userLives.lives.collectAsState(emptyList())
    val scope = rememberCoroutineScope()
    var liveTab by rememberSaveable { mutableStateOf(startLive) }

    val ready = state as? ConfigState.Ready
    val currentSite = ready?.let { container.sources.pickSite(it.config, activeSite) }?.key
    val currentSub = ready?.subscriptionUrl ?: activeSub
    val lines = ready?.lines.orEmpty()
    // 下标与 LiveViewModel 保持一致：配置 lives[] 用原下标，用户直播源从 INDEX_BASE 起
    val lives = remember(pushedLives, ready?.config?.lives, userLives) {
        val all = pushedLives ?: ready?.config?.lives.orEmpty()
        all.mapIndexedNotNull { i, l -> if (l.url.isNotBlank() || l.groups != null || l.api != null) LiveSourceItem(i, l) else null } +
            userLives.mapIndexed { i, u -> LiveSourceItem(UserLiveSources.INDEX_BASE + i, UserLiveSources.toLive(u)) }
    }
    val model = PanelModel(
        subs = subs, currentSub = currentSub, currentLine = ready?.url, lines = lines, lineHealth = lineHealth, metas = metas,
        entries = dir.entries.filter { !it.hidden || it.key == currentSite }, currentSite = currentSite,
        recent = recentSites(dir.entries, recentKeys, currentSite), testing = dir.testing,
    )
    val actions = PanelActions(
        selectSub = { sub -> container.sources.select(sub); onDismiss() },
        selectLine = { line -> subs.firstOrNull { it.url == currentSub }?.let { container.sources.selectLine(it, line) }; onDismiss() },
        selectSite = { key -> onSite(key); onDismiss() },
        speedTest = { list -> speedTestSites(container, scope, dir.configKey, list) },
        testLines = { scope.launch { container.sources.testLines(lines) } },
        pin = { e -> dir.configKey?.let { k -> scope.launch { container.siteDirectory.setPinned(k, e.key, !e.pinned) } } },
        hide = { e -> dir.configKey?.let { k -> scope.launch { container.siteDirectory.setHidden(k, e.key, true) } } },
        // 设计稿 S04「设为默认」：写入当前站点（即 home_api 的等价设置），下次启动直接进入
        setDefault = { e -> scope.launch { container.sources.setActiveSite(e.key) } },
        manage = { onDismiss(); onManage() },
        add = { onDismiss(); onAdd() },
        selectLive = { index -> if (onLive != null) { onDismiss(); onLive(index) } },
        scan = onScan?.let { scan -> { onDismiss(); scan() } },
        addLive = onAddLive?.let { add -> { onDismiss(); add() } },
    )
    LaunchedEffect(speedTestOnOpen, dir.configKey) {
        if (speedTestOnOpen && dir.configKey != null) actions.speedTest(model.entries.filter { it.supported })
    }

    if (tv || expanded) {
        Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            // 电视背景压暗到 35%（不模糊）；平板展开用浅一些的遮罩，面板是厚玻璃（设计稿 S04 三栏）
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (tv) .65f else .36f))) {
                WidePanel(model, actions, tv, onDismiss, liveTab, { liveTab = it }, lives, currentLive, onLive != null)
            }
        }
    } else {
        // 设计稿 S04 手机：底部面板，32 dp 上圆角，遮罩压暗 36%。面板在独立窗口里，Haze 取不到下面的页面，
        // 用实心面板色（与「我的」铃铛面板同一档，见 GlassBottomSheet）。
        GlassBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
        ) {
            CompactPanel(model, actions, liveTab, { liveTab = it }, lives, currentLive, onLive != null)
        }
    }
}

private data class PanelModel(
    val subs: List<Subscription>,
    val currentSub: String?,
    val currentLine: String?,
    val lines: List<Depot>,
    val lineHealth: Map<String, Health>,
    val metas: Map<String, ConfigMeta>,
    val entries: List<SiteEntry>,
    val currentSite: String?,
    val recent: List<SiteEntry>,
    val testing: Set<String>,
) {
    val orderedLines: List<Depot> get() = orderLines(lines, lineHealth)
}

private class PanelActions(
    val selectSub: (Subscription) -> Unit,
    val selectLine: (Depot) -> Unit,
    val selectSite: (String) -> Unit,
    val speedTest: (List<SiteEntry>) -> Unit,
    val testLines: () -> Unit,
    val pin: (SiteEntry) -> Unit,
    val hide: (SiteEntry) -> Unit,
    val setDefault: (SiteEntry) -> Unit,
    val manage: () -> Unit,
    val add: () -> Unit,
    val selectLive: (Int) -> Unit,
    val scan: (() -> Unit)?,
    val addLive: (() -> Unit)?,
)

/**
 * 线路的展示顺序（设计稿 S04「超时线路沉底」）：健康的最好（延迟升序），
 * 没测过的次之，测速失败的排最后但仍可选。当前线路不做特殊提权。「我的 › 片源」用同一个顺序。
 */
internal fun orderLines(lines: List<Depot>, health: Map<String, Health>): List<Depot> = lines.sortedWith(
    compareBy<Depot> {
        when (val h = health[it.url]) {
            null -> 1
            else -> if (h.ok) 0 else 2
        }
    }.thenBy { health[it.url]?.takeIf { h -> h.ok }?.latencyMs ?: Long.MAX_VALUE },
)

/** 线路摘要（设计稿 S04「我的 › 片源」）：「线路一 86 ms · 线路二 132 ms · 线路三 超时」，没测过的只写名字。 */
internal fun linesSummary(lines: List<Depot>, health: Map<String, Health>): String =
    orderLines(lines, health).joinToString(" · ") { line ->
        val h = health[line.url]
        if (h == null) line.name else "${line.name} ${latencyText(h.latencyMs, !h.ok)}"
    }

/**
 * 最近用过的站点（设计稿 S04 标注 5 / 8）：当前站点在前，最多 3 个，跳过隐藏与不支持的站点。
 * 切源面板的「最近使用」与「我的」片源卡片上的最近站点是同一份列表。
 */
internal fun recentSites(entries: List<SiteEntry>, recentKeys: List<String>, current: String?): List<SiteEntry> {
    val byKey = entries.associateBy { it.key }
    return (listOfNotNull(current) + recentKeys).distinct().mapNotNull { byKey[it] }
        .filter { it.supported && (!it.hidden || it.key == current) }.take(3)
}

/** 测速（设计稿 S04「全部测速」）：并发请求各站点首页，结果写进站点目录的健康度。 */
internal fun speedTestSites(container: AppContainer, scope: CoroutineScope, configKey: String?, list: List<SiteEntry>) {
    val key = configKey ?: return
    scope.launch { container.siteDirectory.speedTest(key, list.map { it.site }) }
}

/**
 * 手机底部面板（设计稿 S04 手机第一屏）：26 sp 标题，点播 / 直播胶囊页签，仓库卡片横排，
 * 线路按钮组，玻璃搜索框与类型 Chip，「最近使用」在「全部站点」之上。
 */
@Composable
private fun CompactPanel(
    m: PanelModel,
    a: PanelActions,
    live: Boolean,
    onTab: (Boolean) -> Unit,
    lives: List<LiveSourceItem>,
    currentLive: Int?,
    showLiveTab: Boolean,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(SiteFilter.All) }
    val filtered = m.entries.filter { filter.matches(it) && matchesQuery(it, query) }
    // 开面板那一帧还要新建窗口，内容从上到下分几帧放；列表高度是定死的，面板不会跟着变高
    val list = rememberLazyListState()
    val stage = rememberStage(whole = { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0 })
    LazyColumn(Modifier.fillMaxWidth().fillMaxHeight(0.92f), state = list, contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("切换源", style = SectionTitleStyle.copy(fontSize = 26.sp, lineHeight = 32.sp), modifier = Modifier.weight(1f))
                IconButton(onClick = { a.speedTest(m.entries.filter { it.supported }); if (m.lines.isNotEmpty()) a.testLines() }) { Icon(Icons.Rounded.Speed, "全部测速") }
                a.scan?.let { scan -> IconButton(onClick = scan) { Icon(Icons.Rounded.QrCodeScanner, "扫码添加") } }
                TextButton(onClick = a.manage) { Text("管理") }
            }
        }
        if (showLiveTab) item { PillTabs(live, onTab) }
        if (live) {
            items(lives, key = { it.index }) { item -> LiveRow(item, item.index == currentLive, a.selectLive) }
            if (lives.isEmpty()) item {
                Text("还没有直播源", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
            }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = a.manage) { Text("管理订阅") }
                    a.addLive?.let { add -> TextButton(onClick = add) { Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Text(" 添加直播地址") } }
                }
            }
            return@LazyColumn
        }
        val stage = stage.intValue
        if (stage < 2) return@LazyColumn
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                items(m.subs, key = { it.url }) { sub -> RepoTile(sub, m.metas[sub.url], sub.url == m.currentSub) { a.selectSub(sub) } }
                item {
                    // 添加仓库：只有描边的窄卡片（设计稿 `.a7-repo.add`）
                    Surface(
                        onClick = a.add, shape = RoundedCornerShape(22.dp), color = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.width(64.dp).height(RepoTileHeight),
                    ) {
                        Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Add, "添加仓库") }
                    }
                }
            }
        }
        if (m.lines.isNotEmpty()) item {
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, top = 2.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("线路", style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(end = 16.dp)) {
                    // 超时线路沉底但仍可选（设计稿 S04）
                    items(m.orderedLines, key = { it.url }) { line -> LineButton(line, m.lineHealth[line.url], line.url == m.currentLine) { a.selectLine(line) } }
                }
            }
        }
        if (stage < 3) return@LazyColumn
        item {
            GlassSearchField(
                query, { query = it }, "在 ${m.entries.size} 个站点中查找",
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        if (stage < 4) return@LazyColumn
        item { FilterChips(m.entries, filter, glass = true) { filter = it } }
        if (stage < 5) return@LazyColumn
        if (query.isBlank() && filter == SiteFilter.All && m.recent.isNotEmpty()) {
            item { SectionLabel("最近使用") }
            items(m.recent, key = { "recent#" + it.key }) { e -> SiteRow(e, e.key == m.currentSite, e.key in m.testing, a) }
            item { SectionLabel("全部站点") }
        }
        if (stage < 6) return@LazyColumn
        items(filtered, key = { it.key }) { e -> SiteRow(e, e.key == m.currentSite, e.key in m.testing, a) }
        if (filtered.isEmpty()) item {
            Text("没有匹配的站点", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
        }
    }
}

private val RepoTileHeight = 120.dp

/** 仓库卡片（设计稿 `.a7-repo`）：形状头像在上，名称与站点数在下；当前仓库换成 secondaryContainer。 */
@Composable
private fun RepoTile(sub: Subscription, meta: ConfigMeta?, current: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(22.dp)
    Surface(
        onClick = onClick, shape = shape,
        color = if (current) c.secondaryContainer else c.surfaceContainerHighest.copy(alpha = .4f),
        contentColor = if (current) c.onSecondaryContainer else c.onSurface,
        modifier = Modifier.width(124.dp).height(RepoTileHeight).tvFocus(shape),
    ) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SiteAvatar(sub.name, sub.url, 34.dp)
            Spacer(Modifier.height(2.dp))
            Text(sub.name, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val count = meta?.siteCount?.takeIf { it > 0 }?.let { "$it 个站点" } ?: "未加载"
            Text(count, style = MaterialTheme.typography.bodySmall, color = LocalContentColor.current.copy(alpha = .78f), maxLines = 1)
        }
    }
}

/** 线路按钮（设计稿 S04 `.btn-group`）：当前线路实心主色全圆角，其余浅色；超时的延迟标红。 */
@Composable
private fun LineButton(line: Depot, health: Health?, current: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val failed = health != null && !health.ok
    val shape = if (current) RoundedCornerShape(20.dp) else RoundedCornerShape(10.dp)
    Surface(
        onClick = onClick, shape = shape,
        color = if (current) c.primary else c.surfaceContainerHighest.copy(alpha = .5f),
        contentColor = if (current) c.onPrimary else c.onSurface,
        modifier = Modifier.height(36.dp).tvFocus(shape),
    ) {
        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(line.name, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            if (health != null) {
                Spacer(Modifier.width(6.dp))
                Text(
                    latencyText(health.latencyMs, failed), style = MaterialTheme.typography.labelMedium,
                    color = if (failed && !current) c.error else LocalContentColor.current.copy(alpha = .8f),
                )
            }
        }
    }
}

/** 手机面板的「点播 | 直播」胶囊页签（设计稿 `.tabs.pills.a7-pills`）：选中的是反色实心胶囊。 */
@Composable
private fun PillTabs(live: Boolean, onTab: (Boolean) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.padding(horizontal = 24.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(false to "点播", true to "直播").forEach { (isLive, label) ->
            val on = live == isLive
            Surface(
                onClick = { onTab(isLive) }, shape = CircleShape,
                color = if (on) c.onSurface else c.surfaceContainerHighest.copy(alpha = .42f),
                contentColor = if (on) c.surface else c.onSurface,
                modifier = Modifier.height(40.dp),
            ) {
                Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (isLive) Icons.Rounded.LiveTv else Icons.Rounded.VideoLibrary, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium)
                }
            }
        }
    }
}

/** 面板顶部的「点播 | 直播」页签（设计稿 S04）。 */
@Composable
private fun SourceTabs(live: Boolean, onTab: (Boolean) -> Unit) {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = !live, onClick = { onTab(false) }, label = { Text("点播") }, leadingIcon = { Icon(Icons.Rounded.VideoLibrary, null, Modifier.size(18.dp)) })
        FilterChip(selected = live, onClick = { onTab(true) }, label = { Text("直播") }, leadingIcon = { Icon(Icons.Rounded.LiveTv, null, Modifier.size(18.dp)) })
    }
}

/** 直播源行：名称 + 地址摘要；当前源打勾。 */
@Composable
private fun LiveRow(item: LiveSourceItem, current: Boolean, onSelect: (Int) -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Surface(
        onClick = { onSelect(item.index) }, shape = shape,
        color = if (current) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.LiveTv, null, Modifier.size(22.dp))
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    item.live.name.ifBlank { "直播 ${item.index + 1}" },
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    liveUrlLabel(item.live.url).takeIf { it != "（地址未识别）" } ?: "内置 / 爬虫",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (current) Icon(Icons.Rounded.CheckCircle, "正在使用", tint = MaterialTheme.colorScheme.primary)
        }
    }
}

private fun matchesQuery(e: SiteEntry, q: String): Boolean {
    val t = q.trim()
    if (t.isEmpty()) return true
    return e.site.name.contains(t, ignoreCase = true) || e.key.contains(t, ignoreCase = true)
}

/** 「最近使用」「全部站点」小标题（设计稿 `.a7-h`）：14 sp 半粗主色。 */
@Composable
private fun SectionLabel(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp), fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 24.dp, top = 16.dp, bottom = 6.dp),
    )
}

/** 站点类型筛选；[glass] 时用玻璃 Chip（手机底部面板，设计稿 `.chip.gl`），平板与电视保持 FilterChip。 */
@Composable
private fun FilterChips(entries: List<SiteEntry>, current: SiteFilter, glass: Boolean = false, onPick: (SiteFilter) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
        items(SiteFilter.entries.toList()) { f ->
            val n = entries.count { f.matches(it) }
            if (n > 0 || f == SiteFilter.All) {
                if (glass) {
                    GlassChip(f == current, { onPick(f) }, "${f.label} $n")
                } else {
                    FilterChip(selected = f == current, onClick = { onPick(f) }, label = { Text("${f.label} $n") }, modifier = Modifier.tvFocus(RoundedCornerShape(8.dp)))
                }
            }
        }
    }
}

/** 站点行：形状头像、名称、类型徽章、能力图标、健康点与延迟；当前站点整行容器色并打勾。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SiteRow(e: SiteEntry, current: Boolean, testing: Boolean, a: PanelActions, onFocus: ((SiteEntry) -> Unit)? = null) {
    val c = MaterialTheme.colorScheme
    // 设计稿 S04 电视焦点：焦点行反色放大，站点图标从曲奇形切换为晴日形
    val tv = LocalIsTv.current
    var focused by remember { mutableStateOf(false) }
    val inverted = tv && focused
    val secondary = if (inverted) c.surface.copy(alpha = .78f) else c.onSurfaceVariant
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Box(Modifier.padding(horizontal = 8.dp, vertical = 2.dp)) {
        Row(
            Modifier.fillMaxWidth()
                .onFocusChanged {
                    focused = it.hasFocus
                    if (it.hasFocus) onFocus?.invoke(e)
                }
                .tvFocus(shape, 1.03f).clip(shape)
                .background(
                    when {
                        // 焦点行反色优先于「当前站点」的容器色（设计稿 S04 电视）
                        inverted -> c.onSurface
                        current -> c.secondaryContainer
                        else -> Color.Transparent
                    },
                )
                .combinedClickable(enabled = e.supported, onClick = { a.selectSite(e.key) }, onLongClick = { menu = true })
                .alpha(if (e.failed || !e.supported) .5f else 1f)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SiteAvatar(
                name = e.site.name, key = e.key, size = 40.dp,
                health = when {
                    e.latencyMs != null -> true
                    e.failed -> false
                    else -> null
                },
                kind = e.kind,
                shape = if (inverted) MaterialShapes.Sunny.toShape() else null,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        e.site.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (inverted) c.surface else Color.Unspecified, modifier = Modifier.weight(1f, fill = false),
                    )
                    if (e.pinned) Icon(Icons.Rounded.PushPin, "已置顶", Modifier.padding(start = 4.dp).size(14.dp), tint = if (inverted) c.surface else c.primary)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    KindBadge(e.kind, e.supported)
                    if (e.searchable) Icon(Icons.Rounded.Search, "可搜索", Modifier.size(14.dp), tint = secondary)
                    if (e.filterable) Icon(Icons.Rounded.Tune, "可筛选", Modifier.size(14.dp), tint = secondary)
                    if (!e.searchable && e.supported) Text("仅浏览", style = MaterialTheme.typography.labelSmall, color = secondary)
                }
            }
            when {
                testing -> LoadingIndicator(Modifier.size(24.dp))
                else -> Text(
                    latencyText(e.health?.latencyMs, e.failed),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (e.failed) c.error else secondary,
                )
            }
            if (e.failed && !testing) {
                IconButton(onClick = { a.speedTest(listOf(e)) }) { Icon(Icons.Rounded.Refresh, "重试") }
            }
            if (current) {
                Spacer(Modifier.width(6.dp))
                Icon(Icons.Rounded.CheckCircle, "当前站点", tint = if (inverted) c.surface else c.primary)
            }
        }
        DropdownMenu(menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text(if (e.pinned) "取消置顶" else "置顶") }, leadingIcon = { Icon(Icons.Rounded.PushPin, null) }, onClick = { menu = false; a.pin(e) })
            DropdownMenuItem(text = { Text("设为默认") }, leadingIcon = { Icon(Icons.Rounded.Home, null) }, onClick = { menu = false; a.setDefault(e) })
            DropdownMenuItem(text = { Text("测速") }, leadingIcon = { Icon(Icons.Rounded.Speed, null) }, onClick = { menu = false; a.speedTest(listOf(e)) })
            DropdownMenuItem(text = { Text("隐藏") }, leadingIcon = { Icon(Icons.Rounded.VisibilityOff, null) }, onClick = { menu = false; a.hide(e) })
        }
    }
}

/** 平板展开与电视：左栏仓库与线路、中栏站点、右栏焦点站点的详情与健康度；「直播」页签只列直播源。 */
@Composable
private fun WidePanel(
    m: PanelModel,
    a: PanelActions,
    tv: Boolean,
    onDismiss: () -> Unit,
    live: Boolean,
    onTab: (Boolean) -> Unit,
    lives: List<LiveSourceItem>,
    currentLive: Int?,
    showLiveTab: Boolean,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(SiteFilter.All) }
    var focused by remember { mutableStateOf(m.entries.firstOrNull { it.key == m.currentSite }) }
    val filtered = m.entries.filter { filter.matches(it) && matchesQuery(it, query) }
    Surface(
        color = if (tv) MaterialTheme.colorScheme.surfaceContainerLow else sheetGlassColor(),
        modifier = Modifier.fillMaxSize().padding(if (tv) 0.dp else 24.dp).clip(RoundedCornerShape(if (tv) 0.dp else 32.dp)),
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = if (tv) 48.dp else 16.dp, vertical = if (tv) 27.dp else 16.dp)) {
        if (showLiveTab) SourceTabs(live, onTab)
        if (live) {
            LivePicker(lives, currentLive, a, tv)
            return@Column
        }
        Row(Modifier.fillMaxSize()) {
            // 左栏：仓库与线路
            Column(Modifier.width(260.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
                Text("仓库", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(8.dp))
                m.subs.forEach { sub ->
                    val current = sub.url == m.currentSub
                    val shape = RoundedCornerShape(16.dp)
                    Surface(
                        onClick = { a.selectSub(sub) }, shape = shape,
                        color = if (current) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).tvFocus(shape, 1.03f),
                    ) {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            SiteAvatar(sub.name, sub.url, 36.dp)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(sub.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                                val meta = m.metas[sub.url]
                                Text(meta?.siteCount?.takeIf { it > 0 }?.let { "$it 站点" } ?: "未加载", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (current && m.orderedLines.isNotEmpty()) {
                        m.orderedLines.forEach { line ->
                            val h = m.lineHealth[line.url]
                            val failed = h != null && !h.ok
                            val lshape = RoundedCornerShape(12.dp)
                            Surface(
                                onClick = { a.selectLine(line) }, shape = lshape,
                                color = if (line.url == m.currentLine) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                modifier = Modifier.fillMaxWidth().padding(start = 46.dp, top = 2.dp, bottom = 2.dp).tvFocus(lshape, 1.03f),
                            ) {
                                Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                    Text(line.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                    if (h != null) Text(latencyText(h.latencyMs, failed), style = MaterialTheme.typography.labelMedium, color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                TextButton(onClick = a.add, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                    Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(6.dp)); Text("添加")
                }
                TextButton(onClick = a.manage, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("管理源") }
            }
            Spacer(Modifier.width(16.dp))
            // 中栏：站点
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!tv) {
                        OutlinedTextField(
                            value = query, onValueChange = { query = it }, singleLine = true,
                            placeholder = { Text("查找站点") }, leadingIcon = { Icon(Icons.Rounded.Search, null) },
                            shape = RoundedCornerShape(50), modifier = Modifier.weight(1f),
                        )
                    } else {
                        Text("站点", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { a.speedTest(m.entries.filter { it.supported }); if (m.lines.isNotEmpty()) a.testLines() }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                        Icon(Icons.Rounded.Speed, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("全部测速")
                    }
                }
                Spacer(Modifier.height(8.dp))
                FilterChips(m.entries, filter) { filter = it }
                Spacer(Modifier.height(4.dp))
                LazyColumn(Modifier.weight(1f)) {
                    items(filtered, key = { it.key }) { e -> SiteRow(e, e.key == m.currentSite, e.key in m.testing, a, onFocus = { focused = it }) }
                }
                if (tv) {
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.padding(top = 8.dp)) {
                        com.github.mytv.box.ui.home.KeyHint("OK", "切换到此站点")
                        com.github.mytv.box.ui.home.KeyHint("长按 OK", "置顶、测速、隐藏")
                        com.github.mytv.box.ui.home.KeyHint("返回", "关闭")
                    }
                }
            }
            Spacer(Modifier.width(16.dp))
            // 右栏：焦点站点详情
            Column(Modifier.width(300.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
                val e = focused ?: m.entries.firstOrNull()
                if (e != null) SiteDetail(e, e.key == m.currentSite, a)
                Spacer(Modifier.height(16.dp))
                if (!tv) TextButton(onClick = onDismiss) { Text("关闭") }
            }
        }
        }
    }
}

/** 宽面板的「直播」页签：直播源列表 + 管理入口。 */
@Composable
private fun LivePicker(lives: List<LiveSourceItem>, currentLive: Int?, a: PanelActions, tv: Boolean) {
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(), contentPadding = PaddingValues(vertical = 8.dp)) {
            items(lives, key = { it.index }) { item -> LiveRow(item, item.index == currentLive, a.selectLive) }
            if (lives.isEmpty()) item {
                Text("还没有直播源", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            TextButton(onClick = a.manage, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("管理订阅") }
            a.addLive?.let { add ->
                TextButton(onClick = add, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Text(" 添加直播地址")
                }
            }
            if (tv) {
                Spacer(Modifier.width(16.dp))
                com.github.mytv.box.ui.home.KeyHint("OK", "切换直播源")
                com.github.mytv.box.ui.home.KeyHint("返回", "关闭")
            }
        }
    }
}

@Composable
private fun SiteDetail(e: SiteEntry, current: Boolean, a: PanelActions) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.padding(8.dp)) {
        SiteAvatar(name = e.site.name, key = e.key, size = 56.dp, kind = e.kind)
        Spacer(Modifier.height(10.dp))
        Text(e.site.name, style = MaterialTheme.typography.headlineSmall)
        Text("key: ${e.key}", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            KindBadge(e.kind, e.supported)
            Tag("type ${e.site.type}")
            if (e.searchable) Tag("可搜索")
            if (e.quickSearch) Tag("快速搜索")
            if (e.filterable) Tag("可筛选")
        }
        Spacer(Modifier.height(10.dp))
        Text("接口", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
        Text(e.site.api, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
        if (e.site.categories.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text("分类", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
            Text(e.site.categories.joinToString("、"), style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(8.dp))
        Text("健康度", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
        Text(
            when {
                e.health == null -> "还没测过"
                e.failed -> "上次测速失败：${e.health.error ?: "超时"}"
                else -> "上次 ${latencyText(e.health.latencyMs, false)}，${com.github.mytv.box.ui.home.relativeTime(e.health.checkedAt)}"
            },
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(16.dp))
        if (!current && e.supported) {
            Button(onClick = { a.selectSite(e.key) }, modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(50))) {
                Icon(Icons.Rounded.SwapHoriz, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("切换")
            }
            Spacer(Modifier.height(8.dp))
            // 设计稿 S04：设为默认（记住当前站点，下次启动直接进入）
            OutlinedButton(onClick = { a.setDefault(e) }, modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(50))) {
                Icon(Icons.Rounded.Home, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("设为默认")
            }
        } else if (current) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Home, null, tint = c.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("正在使用", style = MaterialTheme.typography.bodyMedium, color = c.primary, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun Tag(text: String) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = RoundedCornerShape(6.dp)) {
        Text(text, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp))
    }
}
