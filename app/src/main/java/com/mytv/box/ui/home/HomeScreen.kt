package com.mytv.box.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import dev.chrisbanes.haze.rememberHazeState
import dev.chrisbanes.haze.hazeSource
import com.mytv.box.ui.theme.frosted
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.mytv.box.AppContainer
import com.mytv.box.data.ConfigState
import com.mytv.box.tvbox.Site
import com.mytv.box.ui.components.LoadingBox
import com.mytv.box.ui.components.MessageBox
import com.mytv.box.ui.components.PosterCard
import com.mytv.box.ui.navigation.DetailRoute
import com.mytv.box.ui.navigation.SearchRoute
import com.mytv.box.ui.navigation.SourcesRoute

@Composable
fun HomeScreen(container: AppContainer, open: (NavKey) -> Unit) {
    val vm: HomeViewModel = viewModel { HomeViewModel(container) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    var pickSite by rememberSaveable { mutableStateOf(false) }

    val haze = rememberHazeState()
    Scaffold(
        topBar = {
            Column(Modifier.frosted(haze)) {
                TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent),
                title = {
                    val site = ui.site
                    if (site == null) Text("myBox")
                    else AssistChip(
                        onClick = { pickSite = true },
                        label = { Text(site.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, null) },
                    )
                },
                actions = {
                    IconButton(onClick = { open(SearchRoute) }) { Icon(Icons.Rounded.Search, "搜索") }
                    IconButton(onClick = vm::reloadConfig) { Icon(Icons.Rounded.Refresh, "刷新配置") }
                },
            )
            if (ui.config is ConfigState.Ready && ui.classes.isNotEmpty()) {
                PrimaryScrollableTabRow(selectedTabIndex = ui.tab, edgePadding = 16.dp, containerColor = Color.Transparent) {
                    Tab(selected = ui.tab == 0, onClick = { vm.selectTab(0) }, text = { Text("推荐") })
                    ui.classes.forEachIndexed { i, cls ->
                        Tab(selected = ui.tab == i + 1, onClick = { vm.selectTab(i + 1) }, text = { Text(cls.typeName) })
                    }
                }
            }
            }
        },
    ) { padding ->
        // 海报网格从顶栏下面滚过去，顶栏磨砂才有东西可透；其余状态页正常留出顶栏高度
        Box(Modifier.fillMaxSize().hazeSource(haze)) {
            val inset = Modifier.padding(padding)
            when (val cfg = ui.config) {
                ConfigState.Empty -> MessageBox(
                    Icons.Rounded.Inventory2, "还没有配置",
                    "myBox 本身不带任何片源。添加一个 TVBox 格式的配置地址，站点、直播和解析都从配置里来。",
                    modifier = inset, primary = "添加配置" to { open(SourcesRoute) },
                )
                is ConfigState.Loading -> LoadingBox(inset, label = "正在加载配置")
                is ConfigState.Failed -> MessageBox(
                    Icons.Rounded.CloudOff, "配置加载失败", cfg.message, modifier = inset,
                    primary = "重试" to vm::reloadConfig, secondary = "管理配置" to { open(SourcesRoute) },
                )
                is ConfigState.Depots -> MessageBox(
                    Icons.Rounded.Inventory2, "这是一个多仓配置",
                    "「${cfg.subscription.name}」里有 ${cfg.depots.size} 个仓，先选一个再浏览。",
                    modifier = inset, primary = "选择仓库" to { open(SourcesRoute) },
                )
                is ConfigState.Ready -> when {
                    ui.site == null -> MessageBox(
                        Icons.Rounded.SearchOff, "没有可用的站点",
                        "这份配置里的站点都需要 jar / js / py 爬虫（type 3），当前版本只支持 type 0 / 1 的苹果 CMS 接口。",
                        modifier = inset, secondary = "管理配置" to { open(SourcesRoute) },
                    )
                    else -> HomeContent(ui, vm, open, padding)
                }
            }
        }
    }

    if (pickSite) {
        SitePicker(
            sites = ui.sites, current = ui.site, isSupported = vm::isSupported,
            onPick = { vm.selectSite(it); pickSite = false }, onDismiss = { pickSite = false },
        )
    }
}

@Composable
private fun HomeContent(ui: HomeUiState, vm: HomeViewModel, open: (NavKey) -> Unit, padding: PaddingValues) {
    val inset = Modifier.padding(padding)
    Box(Modifier.fillMaxSize()) {
        when {
            ui.loading -> LoadingBox(inset)
            ui.error != null -> MessageBox(Icons.Rounded.CloudOff, "加载失败", ui.error, modifier = inset, primary = "重试" to vm::retry)
            ui.items.isEmpty() -> MessageBox(Icons.Rounded.SearchOff, "这里什么都没有", "换个分类或站点看看。", modifier = inset)
            else -> {
                val grid = rememberLazyGridState()
                val nearEnd by remember {
                    derivedStateOf {
                        val last = grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                        last >= grid.layoutInfo.totalItemsCount - 6
                    }
                }
                LaunchedEffect(nearEnd, ui.items.size) { if (nearEnd) vm.loadMore() }
                LazyVerticalGrid(
                    state = grid,
                    columns = GridCells.Adaptive(minSize = 116.dp),
                    contentPadding = PaddingValues(
                        start = 16.dp, end = 16.dp,
                        top = padding.calculateTopPadding() + 12.dp, bottom = padding.calculateBottomPadding() + 16.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(ui.items, key = { it.vodId }) { item ->
                        PosterCard(item, onClick = {
                            val site = ui.site ?: return@PosterCard
                            open(DetailRoute(site.key, item.vodId, item.vodName, item.vodPic))
                        })
                    }
                    if (ui.loadingMore) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.fillMaxWidth().heightIn(min = 64.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SitePicker(
    sites: List<Site>,
    current: Site?,
    isSupported: (Site) -> Boolean,
    onPick: (Site) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("切换站点") },
        text = {
            LazyColumn {
                items(sites, key = { it.key }) { site ->
                    val ok = isSupported(site)
                    ListItem(
                        headlineContent = { Text(site.name) },
                        supportingContent = if (ok) null else ({ Text("type ${site.type}：当前版本还不支持") }),
                        trailingContent = if (site.key == current?.key) ({ Icon(Icons.Rounded.Check, "当前站点") }) else null,
                        colors = ListItemDefaults.colors(
                            headlineColor = if (ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = .38f),
                        ),
                        modifier = Modifier.clickable(enabled = ok) { onPick(site) },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}
