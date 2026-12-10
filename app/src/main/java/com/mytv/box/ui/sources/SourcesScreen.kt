package com.mytv.box.ui.sources

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import com.mytv.box.AppContainer
import com.mytv.box.data.ConfigState
import com.mytv.box.data.Subscription
import com.mytv.box.tvbox.Depot
import com.mytv.box.ui.home.PushDialog
import com.mytv.box.ui.home.relativeDay
import com.mytv.box.ui.home.relativeTime
import com.mytv.box.ui.scan.QrScanRoute
import com.mytv.box.ui.navigation.AddSourceRoute
import com.mytv.box.ui.navigation.LibraryRoute
import com.mytv.box.ui.navigation.LiveRoute
import com.mytv.box.ui.theme.LocalIsTv
import com.mytv.box.ui.vod.ConfigDetailRoute
import com.mytv.box.ui.vod.EmptyState
import com.mytv.box.ui.vod.RawConfigRoute
import com.mytv.box.ui.vod.SiteAvatar
import com.mytv.box.ui.vod.importLocalConfig
import com.mytv.box.ui.vod.latencyText
import com.mytv.box.ui.vod.tvFocus
import com.mytv.box.vod.ConfigUrls
import com.mytv.box.vod.db.ConfigMeta
import com.mytv.box.vod.db.Health
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

@Serializable
private data class SourceExport(val app: String = "myBox", val kind: String = "sources", val sources: List<Subscription> = emptyList())

private val exportJson = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

/** 来源分类（设计稿 S05）：仓库、媒体服务器、网盘、直播源同级管理，数量写在 Chip 上。 */
private enum class SourceFilter(val label: String) {
    All("全部"), Repos("仓库"), Servers("服务器"), Drives("网盘"), Live("直播"),
}

/**
 * 源中心（设计稿 S05）：仓库卡片（状态、更新时间、四个数字）、线路就地切换、刷新失败保留缓存、
 * FAB 菜单与首次添加的入口一致；「更多」里导出 / 导入全部来源。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcesScreen(container: AppContainer, open: (NavKey) -> Unit, back: () -> Unit) {
    val repo = container.sources
    val context = LocalContext.current
    val subs by repo.subscriptions.collectAsState(emptyList())
    val state by repo.state.collectAsState()
    val activeSub by repo.activeSubscription.collectAsState(null)
    val metas by repo.metas.collectAsState(emptyMap())
    val lineHealth by repo.lineHealth.collectAsState(emptyMap())
    // 媒体服务器 / 网盘 / 直播源（设计稿 S05：所有来源同级排列）
    val emby by container.media.emby.accounts.collectAsState(emptyList())
    val drives by container.media.drives.drives.collectAsState(emptyList())
    val userLives by container.userLives.lives.collectAsState(emptyList())
    val liveApiUrl by container.liveApi.url.collectAsState(null)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var fab by rememberSaveable { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var sourceFilter by rememberSaveable { mutableStateOf(SourceFilter.All) }
    // 平板 / 电视并排布局里右栏选中的仓库
    var paneUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var push by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Subscription?>(null) }
    var removing by remember { mutableStateOf<Subscription?>(null) }
    var reason by remember { mutableStateOf<Pair<String, String>?>(null) }
    var refreshing by remember { mutableStateOf<Set<String>>(emptySet()) }
    val ready = state as? ConfigState.Ready
    val current = ready?.subscriptionUrl ?: activeSub
    // 设计稿 S05：拖动排序时先改本地顺序，松手后一次写回；首页、切源面板和搜索结果都按这个顺序
    val order = remember { mutableStateListOf<Subscription>() }
    var dragging by remember { mutableStateOf<String?>(null) }
    // 只跟着订阅列表变化同步；拖动期间与松手后等写回的这一小段时间不要覆盖本地顺序
    LaunchedEffect(subs) {
        if (dragging == null && order != subs) {
            order.clear()
            order.addAll(subs)
        }
    }
    fun moveInOrder(url: String, delta: Int) {
        val from = order.indexOfFirst { it.url == url }
        if (from < 0) return
        val to = (from + delta).coerceIn(0, order.lastIndex)
        if (to == from) return
        order.add(to, order.removeAt(from))
    }
    fun persistOrder() {
        val list = order.toList()
        scope.launch { runCatching { repo.reorder(list) }.onFailure { snackbar.showSnackbar("保存顺序失败") } }
    }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(exportJson.encodeToString(SourceExport.serializer(), SourceExport(sources = subs)).toByteArray()) }
                }.isSuccess
            }
            snackbar.showSnackbar(if (ok) "已导出 ${subs.size} 个来源" else "导出失败")
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val text = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.getOrNull() }
            val list = text?.let { t ->
                runCatching { exportJson.decodeFromString(SourceExport.serializer(), t).sources }.getOrNull()
                    ?: runCatching { exportJson.decodeFromString(ListSerializer(Subscription.serializer()), t) }.getOrNull()
            }
            if (list != null) {
                val n = repo.importSubscriptions(list)
                snackbar.showSnackbar(if (n > 0) "导入了 $n 个来源" else "没有新的来源")
            } else {
                // 不是来源列表：当成一个配置文件，复制进本机后加成仓库
                val local = importLocalConfig(context, uri)
                if (local != null) {
                    repo.addSubscription(local.second, local.first)
                    snackbar.showSnackbar("已把文件「${local.second}」加成仓库")
                } else {
                    snackbar.showSnackbar("读不了这个文件")
                }
            }
        }
    }

    fun refresh(sub: Subscription) {
        refreshing = refreshing + sub.url
        scope.launch {
            val r = repo.refresh(sub)
            refreshing = refreshing - sub.url
            snackbar.showSnackbar(if (r.isSuccess) "「${sub.name}」已刷新" else "「${sub.name}」刷新失败：${r.exceptionOrNull()?.message ?: "未知原因"}")
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("源中心") },
                navigationIcon = { IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回") } },
                actions = {
                    IconButton(onClick = {
                        scope.launch {
                            snackbar.showSnackbar("正在测速…")
                            ready?.lines?.takeIf { it.isNotEmpty() }?.let { repo.testLines(it) }
                            val dir = container.sites.value
                            dir.configKey?.let { k -> container.siteDirectory.speedTest(k, dir.entries.filter { it.supported }.map { it.site }) }
                            snackbar.showSnackbar("测速完成")
                        }
                    }) { Icon(Icons.Rounded.Speed, "全部测速") }
                    Box {
                        IconButton(onClick = { more = true }) { Icon(Icons.Rounded.MoreVert, "更多") }
                        DropdownMenu(more, onDismissRequest = { more = false }) {
                            DropdownMenuItem(text = { Text("导出全部来源") }, leadingIcon = { Icon(Icons.Rounded.FileDownload, null) }, onClick = { more = false; exporter.launch("mybox-sources.json") })
                            DropdownMenuItem(text = { Text("从文件导入") }, leadingIcon = { Icon(Icons.Rounded.FileUpload, null) }, onClick = { more = false; importer.launch(arrayOf("*/*")) })
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (!LocalIsTv.current) {
                FloatingActionButtonMenu(
                    expanded = fab,
                    button = {
                        ToggleFloatingActionButton(checked = fab, onCheckedChange = { fab = it }) {
                            val icon = if (checkedProgress > 0.5f) Icons.Rounded.Close else Icons.Rounded.Add
                            Icon(icon, if (fab) "收起" else "添加", Modifier.animateIcon({ checkedProgress }))
                        }
                    },
                ) {
                    FloatingActionButtonMenuItem(onClick = { fab = false; open(AddSourceRoute()) }, text = { Text("配置地址") }, icon = { Icon(Icons.Rounded.Link, null) })
                    // 设计稿 S05：FAB 菜单与首次添加一致，补上扫码与电脑推送
                    FloatingActionButtonMenuItem(onClick = { fab = false; open(QrScanRoute) }, text = { Text("扫码") }, icon = { Icon(Icons.Rounded.QrCodeScanner, null) })
                    FloatingActionButtonMenuItem(onClick = { fab = false; push = true }, text = { Text("从电脑推送") }, icon = { Icon(Icons.Rounded.Devices, null) })
                    FloatingActionButtonMenuItem(onClick = { fab = false; importer.launch(arrayOf("*/*")) }, text = { Text("本机文件") }, icon = { Icon(Icons.Rounded.FolderOpen, null) })
                    FloatingActionButtonMenuItem(onClick = { fab = false; open(LibraryRoute) }, text = { Text("Emby / Jellyfin") }, icon = { Icon(Icons.Rounded.Dns, null) })
                    FloatingActionButtonMenuItem(onClick = { fab = false; open(LibraryRoute) }, text = { Text("SMB / WebDAV / AList") }, icon = { Icon(Icons.Rounded.Cloud, null) })
                    FloatingActionButtonMenuItem(onClick = { fab = false; open(LiveRoute) }, text = { Text("直播源") }, icon = { Icon(Icons.Rounded.LiveTv, null) })
                }
            }
        },
    ) { padding ->
        val configLives = ready?.config?.lives.orEmpty()
        val liveCount = configLives.size + userLives.size + if (liveApiUrl != null) 1 else 0
        val total = subs.size + emby.size + drives.size + liveCount
        if (total == 0) {
            Box(Modifier.fillMaxSize().padding(padding)) {
                EmptyState(
                    Icons.Rounded.Inventory2, "还没有仓库",
                    "myBox 本身不带任何片源。添加一个 TVBox 格式的配置地址，站点、直播和解析都从配置里来。",
                    primary = "添加配置地址" to { open(AddSourceRoute()) }, secondary = "从文件导入" to { importer.launch(arrayOf("*/*")) },
                )
            }
            return@Scaffold
        }
        // 设计稿 S05：平板 / 电视上列表与详情并排（电视的第三栏是导航轨）
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
        val wide = maxWidth >= 840.dp
        if (wide) {
            val target = subs.firstOrNull { it.url == (paneUrl ?: current) } ?: subs.firstOrNull()
            Row(Modifier.fillMaxSize()) {
                LazyColumn(
                    Modifier.width(320.dp).fillMaxHeight(),
                    contentPadding = PaddingValues(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(SourceFilter.entries.toList(), key = { it.name }) { f ->
                                val n = when (f) {
                                    SourceFilter.All -> total
                                    SourceFilter.Repos -> subs.size
                                    SourceFilter.Servers -> emby.size
                                    SourceFilter.Drives -> drives.size
                                    SourceFilter.Live -> liveCount
                                }
                                FilterChip(
                                    selected = sourceFilter == f, onClick = { sourceFilter = f },
                                    label = { Text("${f.label} $n") }, modifier = Modifier.tvFocus(RoundedCornerShape(8.dp)),
                                )
                            }
                        }
                    }
                    if (sourceFilter == SourceFilter.All || sourceFilter == SourceFilter.Repos) {
                        items(order, key = { "wide#${it.url}" }) { sub ->
                            val meta = metas[sub.url]
                            val isActive = sub.url == current
                            val selected = target?.url == sub.url
                            val failing = meta != null && meta.lastErrorAt > meta.lastSuccess
                            Surface(
                                onClick = { paneUrl = sub.url },
                                shape = RoundedCornerShape(16.dp),
                                color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                                modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(16.dp), 1.01f),
                            ) {
                                Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    SiteAvatar(
                                        sub.name, sub.url, 36.dp,
                                        health = when {
                                            failing -> false
                                            meta?.lastSuccess?.let { it > 0 } == true -> true
                                            else -> null
                                        },
                                    )
                                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                        Text(sub.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            meta?.let { "${it.siteCount} 站点" + if (it.liveCount > 0) "，${it.liveCount} 直播" else "" }
                                                ?: if (failing) "解析失败，用缓存" else ConfigUrls.short(sub.url),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (failing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (isActive) {
                                        Surface(color = MaterialTheme.colorScheme.primary, shape = RoundedCornerShape(6.dp)) {
                                            Text("默认", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if ((sourceFilter == SourceFilter.All || sourceFilter == SourceFilter.Servers) && emby.isNotEmpty()) {
                        item { SectionLine("媒体服务器 ${emby.size}") }
                        items(emby, key = { "wemby#${it.id}" }) { account ->
                            WideRow(account.server.name, "已登录 ${account.userName}") { open(LibraryRoute) }
                        }
                    }
                    if ((sourceFilter == SourceFilter.All || sourceFilter == SourceFilter.Drives) && drives.isNotEmpty()) {
                        item { SectionLine("网盘与 NAS ${drives.size}") }
                        items(drives, key = { "wdrive#${it.id}" }) { drive ->
                            WideRow(drive.name, listOf(drive.type.label, drive.summary).filter(String::isNotBlank).joinToString("，")) { open(LibraryRoute) }
                        }
                    }
                    if ((sourceFilter == SourceFilter.All || sourceFilter == SourceFilter.Live) && liveCount > 0) {
                        item { SectionLine("直播源 $liveCount") }
                        items(configLives, key = { "wlive#${it.name}#${it.url}" }) { live ->
                            WideRow(live.name.ifBlank { "直播源" }, live.url.ifBlank { live.api.orEmpty() }) { open(LiveRoute) }
                        }
                        items(userLives, key = { "wulive#${it.url}" }) { live ->
                            WideRow(live.name.ifBlank { "直播源" }, live.url) { open(LiveRoute) }
                        }
                        if (liveApiUrl != null) item { WideRow("单独设置的直播地址", liveApiUrl.orEmpty()) { open(LiveRoute) } }
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    if (target != null) {
                        ConfigDetailBody(container, ConfigDetailRoute(target.url, target.name), open, snackbar, Modifier.fillMaxSize())
                    } else {
                        EmptyState(
                            Icons.Rounded.Inventory2, "选一个来源",
                            "左边选择一个仓库；媒体服务器、网盘与直播源点开进入对应的管理页。",
                        )
                    }
                }
            }
            return@BoxWithConstraints
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 设计稿 S05：来源分类 Chip，数量写在 Chip 上
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SourceFilter.entries.toList(), key = { it.name }) { f ->
                        val n = when (f) {
                            SourceFilter.All -> total
                            SourceFilter.Repos -> subs.size
                            SourceFilter.Servers -> emby.size
                            SourceFilter.Drives -> drives.size
                            SourceFilter.Live -> liveCount
                        }
                        FilterChip(
                            selected = sourceFilter == f, onClick = { sourceFilter = f },
                            label = { Text("${f.label} $n") }, modifier = Modifier.tvFocus(RoundedCornerShape(8.dp)),
                        )
                    }
                }
            }
            if (sourceFilter == SourceFilter.All || sourceFilter == SourceFilter.Repos) {
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("仓库 ${subs.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        // 设计稿 S05：拖动调整顺序；电视上仍然用菜单里的上移 / 下移
                        if (!LocalIsTv.current) {
                            Text("拖动左侧手柄排序", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                itemsIndexed(order, key = { _, s -> s.url }) { _, sub ->
                    val isActive = sub.url == current
                    RepoCard(
                        sub = sub, meta = metas[sub.url], active = isActive, loading = isActive && state is ConfigState.Loading || sub.url in refreshing,
                        dragging = dragging == sub.url,
                        lines = if (isActive) ready?.lines.orEmpty() else repo.decodeLines(metas[sub.url]?.linesJson ?: "[]"),
                        currentLine = if (isActive) ready?.url else metas[sub.url]?.activeLine,
                        lineHealth = lineHealth,
                        onOpen = { open(ConfigDetailRoute(sub.url, sub.name)) },
                        onUse = { repo.select(sub) },
                        onLine = { line -> repo.selectLine(sub, line) },
                        onRefresh = { refresh(sub) },
                        onEdit = { editing = sub },
                        onRaw = {
                            val url = (if (isActive) ready?.url else metas[sub.url]?.activeLine) ?: sub.url
                            open(RawConfigRoute(url, sub.name))
                        },
                        onClearCache = { scope.launch { repo.clearCache(sub); snackbar.showSnackbar("已清除「${sub.name}」的缓存") } },
                        onDelete = { removing = sub },
                        onReason = { reason = sub.name to (metas[sub.url]?.lastError ?: "未知原因") },
                        onMove = { delta -> moveInOrder(sub.url, delta); persistOrder() },
                        onDragStart = { dragging = sub.url },
                        onDragMove = { steps -> moveInOrder(sub.url, steps) },
                        onDragEnd = { dragging = null; persistOrder() },
                        onDragCancel = {
                            dragging = null
                            order.clear()
                            order.addAll(subs)
                        },
                    )
                }
            }
            if ((sourceFilter == SourceFilter.All || sourceFilter == SourceFilter.Servers) && emby.isNotEmpty()) {
                item { SectionLine("媒体服务器 ${emby.size}") }
                items(emby, key = { "emby#${it.id}" }) { account ->
                    SourceRow(
                        icon = Icons.Rounded.Dns, title = account.server.name,
                        text = "已登录 ${account.userName}，${account.server.kind.name}",
                        onClick = { open(LibraryRoute) },
                    )
                }
            }
            if ((sourceFilter == SourceFilter.All || sourceFilter == SourceFilter.Drives) && drives.isNotEmpty()) {
                item { SectionLine("网盘与 NAS ${drives.size}") }
                items(drives, key = { "drive#${it.id}" }) { drive ->
                    SourceRow(
                        icon = Icons.Rounded.Cloud, title = drive.name,
                        text = listOf(drive.type.label, drive.summary).filter(String::isNotBlank).joinToString("，"),
                        onClick = { open(LibraryRoute) },
                    )
                }
            }
            if ((sourceFilter == SourceFilter.All || sourceFilter == SourceFilter.Live) && liveCount > 0) {
                item { SectionLine("直播源 $liveCount") }
                items(configLives, key = { "live#${it.name}#${it.url}" }) { live ->
                    SourceRow(Icons.Rounded.LiveTv, live.name.ifBlank { "直播源" }, live.url.ifBlank { live.api.orEmpty() }, onClick = { open(LiveRoute) })
                }
                items(userLives, key = { "ulive#${it.url}" }) { live ->
                    SourceRow(Icons.Rounded.LiveTv, live.name.ifBlank { "直播源" }, live.url, onClick = { open(LiveRoute) })
                }
                if (liveApiUrl != null) item {
                    SourceRow(Icons.Rounded.LiveTv, "单独设置的直播地址", liveApiUrl.orEmpty(), onClick = { open(LiveRoute) })
                }
            }
            if (sourceFilter == SourceFilter.All) item {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text("其他来源", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (sourceFilter == SourceFilter.All) item { OtherSource(Icons.Rounded.Dns, "媒体服务器与网盘", "Emby、Jellyfin、SMB、WebDAV、AList 在「媒体库」里管理") { open(LibraryRoute) } }
            if (sourceFilter == SourceFilter.All) item { OtherSource(Icons.Rounded.LiveTv, "直播源", "配置里的 lives[] 与单独添加的直播地址") { open(LiveRoute) } }
        }
        }
    }
    if (push) PushDialog { push = false }

    editing?.let { sub -> EditDialog(sub, onDismiss = { editing = null }) { name, url -> editing = null; scope.launch { repo.updateSubscription(sub, name, url) } } }
    removing?.let { sub ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("删除仓库") },
            text = { Text("删除「${sub.name}」？只从列表里移除并清掉它的缓存，不影响配置本身。") },
            confirmButton = { TextButton(onClick = { removing = null; scope.launch { repo.removeSubscription(sub) } }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("取消") } },
        )
    }
    reason?.let { (name, text) ->
        AlertDialog(
            onDismissRequest = { reason = null },
            title = { Text("「$name」刷新失败") },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { reason = null }) { Text("知道了") } },
        )
    }
}

/** 仓库卡：状态点 + 更新时间 + 四个数字（站点、直播、解析、爬虫包）；多仓订阅的线路就地切换。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RepoCard(
    sub: Subscription,
    meta: ConfigMeta?,
    active: Boolean,
    loading: Boolean,
    /** 正在拖动这一张卡：手柄高亮（设计稿 S05）。 */
    dragging: Boolean,
    lines: List<Depot>,
    currentLine: String?,
    lineHealth: Map<String, Health>,
    onOpen: () -> Unit,
    onUse: () -> Unit,
    onLine: (Depot) -> Unit,
    onRefresh: () -> Unit,
    onEdit: () -> Unit,
    onRaw: () -> Unit,
    onClearCache: () -> Unit,
    onDelete: () -> Unit,
    onReason: () -> Unit,
    onMove: (Int) -> Unit,
    onDragStart: () -> Unit,
    onDragMove: (Int) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    // 拖动排序：每跨过约 64 dp 触发一次上移 / 下移（设计稿 S05）
    var dragAccum by remember { mutableStateOf(0f) }
    val dragStepPx = with(LocalDensity.current) { 64.dp.toPx() }
    val startDrag by rememberUpdatedState(onDragStart)
    val moveDrag by rememberUpdatedState(onDragMove)
    val endDrag by rememberUpdatedState(onDragEnd)
    val cancelDrag by rememberUpdatedState(onDragCancel)
    val failing = meta != null && meta.lastErrorAt > meta.lastSuccess
    val shape = RoundedCornerShape(20.dp)
    Card(
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = if (active) c.secondaryContainer.copy(alpha = .55f) else c.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth().tvFocus(shape, 1.02f).combinedClickable(onClick = onOpen, onLongClick = { menu = true }),
    ) {
        Column(Modifier.padding(start = 16.dp, top = 14.dp, end = 4.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 设计稿 S05：拖动左侧手柄调整来源顺序，松手后写回（首页 / 切源面板 / 搜索都按它）
                if (!LocalIsTv.current) {
                    Box(
                        Modifier.size(26.dp).pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = {
                                    dragAccum = 0f
                                    startDrag()
                                },
                                onDragEnd = {
                                    dragAccum = 0f
                                    endDrag()
                                },
                                onDragCancel = {
                                    dragAccum = 0f
                                    cancelDrag()
                                },
                            ) { change, amount ->
                                change.consume()
                                dragAccum += amount.y
                                val steps = (dragAccum / dragStepPx).roundToInt()
                                if (steps != 0) {
                                    moveDrag(steps)
                                    dragAccum -= steps * dragStepPx
                                }
                            }
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.DragIndicator, "拖动排序",
                            tint = if (dragging) c.primary else c.outline,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.width(2.dp))
                }
                SiteAvatar(sub.name, sub.url, 44.dp, health = when {
                    failing -> false
                    meta?.lastSuccess?.let { it > 0 } == true -> true
                    else -> null
                })
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(sub.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (active) {
                            Spacer(Modifier.width(6.dp))
                            Surface(color = c.primary, shape = RoundedCornerShape(6.dp)) {
                                Text("正在用", color = c.onPrimary, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp))
                            }
                        }
                    }
                    Text(
                        when {
                            failing && meta.lastSuccess > 0 -> "刷新失败，正在用${relativeDay(meta.lastSuccess)}的缓存"
                            failing -> "加载失败"
                            meta != null && meta.lastSuccess > 0 -> "${relativeTime(meta.lastSuccess)} 更新" + if (lines.isNotEmpty()) "，多仓订阅" else ""
                            else -> "还没加载过"
                        },
                        style = MaterialTheme.typography.bodySmall, color = if (failing) c.error else c.onSurfaceVariant, maxLines = 1,
                    )
                    Text(ConfigUrls.short(sub.url), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (loading) LoadingIndicator(Modifier.size(32.dp))
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "更多") }
                    DropdownMenu(menu, onDismissRequest = { menu = false }) {
                        if (!active) DropdownMenuItem(text = { Text("使用这个仓库") }, leadingIcon = { Icon(Icons.Rounded.PlayCircle, null) }, onClick = { menu = false; onUse() })
                        DropdownMenuItem(text = { Text("刷新") }, leadingIcon = { Icon(Icons.Rounded.Refresh, null) }, onClick = { menu = false; onRefresh() })
                        DropdownMenuItem(text = { Text("编辑") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { menu = false; onEdit() })
                        DropdownMenuItem(text = { Text("原始配置") }, leadingIcon = { Icon(Icons.Rounded.DataObject, null) }, onClick = { menu = false; onRaw() })
                        DropdownMenuItem(text = { Text("清除缓存") }, leadingIcon = { Icon(Icons.Rounded.CleaningServices, null) }, onClick = { menu = false; onClearCache() })
                        DropdownMenuItem(text = { Text("上移") }, leadingIcon = { Icon(Icons.Rounded.ArrowUpward, null) }, onClick = { menu = false; onMove(-1) })
                        DropdownMenuItem(text = { Text("下移") }, leadingIcon = { Icon(Icons.Rounded.ArrowDownward, null) }, onClick = { menu = false; onMove(1) })
                        DropdownMenuItem(text = { Text("删除", color = c.error) }, leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = c.error) }, onClick = { menu = false; onDelete() })
                    }
                }
            }
            if (meta != null && meta.lastSuccess > 0) {
                Row(Modifier.padding(top = 10.dp, end = 12.dp), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Stat(meta.siteCount, "站点")
                    Stat(meta.liveCount, "直播")
                    Stat(meta.parseCount, "解析")
                    if (meta.hasSpider) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Verified, null, Modifier.size(16.dp), tint = c.primary)
                            Spacer(Modifier.width(4.dp))
                            Text("爬虫包", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            if (failing) {
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onReason) { Text("查看原因") }
                    TextButton(onClick = onRefresh) { Text("重试") }
                }
            }
            if (lines.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(top = 8.dp, end = 12.dp)) {
                    items(lines, key = { it.url }) { line ->
                        val h = lineHealth[line.url]
                        val failed = h != null && !h.ok
                        FilterChip(
                            selected = line.url == currentLine, onClick = { onLine(line) },
                            label = {
                                Text(line.name)
                                if (h != null) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(latencyText(h.latencyMs, failed), style = MaterialTheme.typography.labelSmall, color = if (failed) c.error else c.onSurfaceVariant)
                                }
                            },
                            leadingIcon = if (line.url == currentLine) ({ Icon(Icons.Rounded.CheckCircle, null, Modifier.size(16.dp)) }) else null,
                            modifier = Modifier.tvFocus(RoundedCornerShape(8.dp)),
                        )
                    }
                }
            }
        }
    }
}

/** 并排布局左栏的一行（媒体服务器 / 网盘 / 直播）：紧凑显示名称和说明。 */
@Composable
private fun WideRow(title: String, text: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick, shape = RoundedCornerShape(14.dp), color = Color.Transparent,
        modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(14.dp), 1.01f),
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (text.isNotBlank()) Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SectionLine(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
}

/** 媒体服务器 / 网盘 / 直播源的一行：与仓库卡同级，点开进入对应管理页。 */
@Composable
private fun SourceRow(icon: ImageVector, title: String, text: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(16.dp), 1.02f),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (text.isNotBlank()) Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Stat(n: Int, label: String) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(n.toString(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(3.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 2.dp))
    }
}

@Composable
private fun OtherSource(icon: ImageVector, title: String, text: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(16.dp), 1.02f)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(14.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun EditDialog(sub: Subscription, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var name by remember { mutableStateOf(sub.name) }
    var url by remember { mutableStateOf(sub.url) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑仓库") },
        text = {
            Column(Modifier.widthIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(url, { url = it }, label = { Text("配置地址") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                ConfigUrls.hints(url).forEach { Text(it.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                Spacer(Modifier.height(4.dp))
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, url) }, enabled = url.isNotBlank()) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
