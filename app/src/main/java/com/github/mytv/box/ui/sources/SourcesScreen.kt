package com.github.mytv.box.ui.sources

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.unit.sp
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.data.LocalFileAccess
import com.github.mytv.box.data.Subscription
import com.github.mytv.box.tvbox.Depot
import com.github.mytv.box.ui.components.AmbientScaffold
import com.github.mytv.box.ui.components.GlassIconButton
import com.github.mytv.box.ui.components.GlassPanel
import com.github.mytv.box.ui.components.PanelDivider
import com.github.mytv.box.ui.components.PanelRow
import com.github.mytv.box.ui.components.StatXl
import com.github.mytv.box.ui.home.PushDialog
import com.github.mytv.box.ui.home.relativeDay
import com.github.mytv.box.ui.home.relativeTime
import com.github.mytv.box.ui.mine.GlassChip
import com.github.mytv.box.ui.navigation.AddSourceRoute
import com.github.mytv.box.ui.navigation.LibraryRoute
import com.github.mytv.box.ui.navigation.LiveRoute
import com.github.mytv.box.ui.navigation.NetdiskRoute
import com.github.mytv.box.ui.scan.QrScanRoute
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.PanelShape
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.theme.glass
import com.github.mytv.box.ui.theme.glassPrimary
import com.github.mytv.box.ui.vod.ConfigDetailRoute
import com.github.mytv.box.ui.vod.EmptyState
import com.github.mytv.box.ui.vod.RawConfigRoute
import com.github.mytv.box.ui.vod.SiteAvatar
import com.github.mytv.box.ui.vod.SiteAvatarShapes
import com.github.mytv.box.ui.vod.LocalConfigImport
import com.github.mytv.box.ui.vod.completeLocalConfigImport
import com.github.mytv.box.ui.vod.importLocalConfig
import com.github.mytv.box.ui.vod.latencyText
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.vod.ConfigUrls
import com.github.mytv.box.vod.db.ConfigMeta
import com.github.mytv.box.vod.db.Health
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt
import com.github.mytv.box.ui.components.GlassAlertDialog
import com.github.mytv.box.ui.components.glassFieldColors
import com.github.mytv.box.ui.components.GlassFieldShape

@Serializable
private data class SourceExport(val app: String = "myBox", val kind: String = "sources", val sources: List<Subscription> = emptyList())

private val exportJson = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

/** 来源分类（设计稿 S05）：仓库、媒体服务器、网盘、直播源同级管理，数量写在 Chip 上。 */
private enum class SourceFilter(val label: String) {
    All("全部"), Repos("仓库"), Servers("服务器"), Drives("网盘"), Live("直播"),
}

/** 状态点颜色（设计稿 `.dot-ok / .dot-bad`）。 */
private val DotOk = Color(0xFF3FB26B)

/**
 * 源中心（设计稿 S05，v0.7）：品牌色网格氛围底，大标题「源中心」与「9 个来源，星河仓为默认」；
 * 来源分类是玻璃 Chip；仓库是玻璃片源卡片（默认仓库用主色玻璃），写状态点、更新时间与四个大数字，
 * 多仓订阅的线路是连接式按钮组，就地切换；刷新失败保留缓存并给出原因与重试；
 * 媒体服务器、网盘、直播源各自一张玻璃面板。FAB 菜单与首次添加的入口一致；「更多」里导出 / 导入全部来源。
 * 平板与电视上列表与详情并排（左栏是玻璃面板，右栏是仓库详情）。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SourcesScreen(container: AppContainer, open: (NavKey) -> Unit, back: () -> Unit) {
    val repo = container.sources
    val context = LocalContext.current
    val tv = LocalIsTv.current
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
    var pendingLocal by remember { mutableStateOf<LocalConfigImport?>(null) }
    val treeImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val selected = pendingLocal
        pendingLocal = null
        if (tree == null || selected == null) {
            scope.launch { snackbar.showSnackbar("没有授权所在文件夹，未添加这个配置") }
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val local = completeLocalConfigImport(context, selected, tree)
            if (local != null) {
                repo.addSubscription(local.name, local.url)
                snackbar.showSnackbar("已把文件「${local.name}」加成仓库")
            } else {
                snackbar.showSnackbar("刚才选的配置不在这个文件夹里，请重新选择")
            }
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
                // 不是来源列表：保留系统文档授权；有相对引用时补选所在文件夹
                val local = importLocalConfig(context, uri)
                if (local == null) {
                    snackbar.showSnackbar("读不了这个文件")
                } else if (local.needsDirectory) {
                    pendingLocal = local
                    val launched = runCatching { treeImporter.launch(Uri.parse(local.url)) }.isSuccess
                    snackbar.showSnackbar(if (launched) "配置还引用同目录的 jar 等文件，请再授权它所在的文件夹" else "系统文件夹选择器不可用")
                } else {
                    repo.addSubscription(local.name, local.url)
                    snackbar.showSnackbar("已把文件「${local.name}」加成仓库")
                }
            }
        }
    }

    // Android TV 的系统没有文件选择器（点了只弹系统的英文提示）：说明原因，引导去「添加配置地址」手填文件路径
    val pickerAvailable = remember { LocalFileAccess.hasDocumentPicker(context) }
    fun pickFile() {
        if (pickerAvailable) {
            importer.launch(arrayOf("*/*"))
        } else {
            scope.launch { snackbar.showSnackbar("这台设备没有系统文件选择器：请用「添加配置地址」直接输入文件的完整路径") }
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
    fun rawOf(sub: Subscription) {
        val isActive = sub.url == current
        val url = (if (isActive) ready?.url else metas[sub.url]?.activeLine) ?: sub.url
        open(RawConfigRoute(url, sub.name))
    }
    /** 仓库的「更多」菜单动作：卡片和平板右栏的页头共用一套（设计稿 S05）。 */
    fun actionsOf(sub: Subscription) = RepoActions(
        onUse = { repo.select(sub) },
        onRefresh = { refresh(sub) },
        onEdit = { editing = sub },
        onRaw = { rawOf(sub) },
        onClearCache = { scope.launch { repo.clearCache(sub); snackbar.showSnackbar("已清除「${sub.name}」的缓存") } },
        onMove = { delta -> moveInOrder(sub.url, delta); persistOrder() },
        onDelete = { removing = sub },
    )

    val configLives = ready?.config?.lives.orEmpty()
    val liveCount = configLives.size + userLives.size + if (liveApiUrl != null) 1 else 0
    val total = subs.size + emby.size + drives.size + liveCount
    val defaultName = subs.firstOrNull { it.url == current }?.name

    AmbientScaffold(
        title = "源中心",
        subtitle = if (total > 0) "$total 个来源" + (defaultName?.let { "，${it}为默认" } ?: "") else null,
        back = back,
        actions = {
            BarIcon(Icons.Rounded.Speed, "全部测速") {
                scope.launch {
                    snackbar.showSnackbar("正在测速…")
                    ready?.lines?.takeIf { it.isNotEmpty() }?.let { repo.testLines(it) }
                    val dir = container.sites.value
                    dir.configKey?.let { k -> container.siteDirectory.speedTest(k, dir.entries.filter { it.supported }.map { it.site }) }
                    snackbar.showSnackbar("测速完成")
                }
            }
            if (!tv) Spacer(Modifier.width(8.dp))
            Box(Modifier.padding(end = if (tv) 0.dp else 12.dp)) {
                BarIcon(Icons.Rounded.MoreVert, "更多") { more = true }
                DropdownMenu(more, onDismissRequest = { more = false }) {
                    // 电视没有右下角的添加菜单（没有系统文件选择器的设备同理）：这里直接给出手填地址的入口，本机文件路径也在这里输
                    if (tv || !pickerAvailable) {
                        DropdownMenuItem(text = { Text("添加配置地址") }, leadingIcon = { Icon(Icons.Rounded.Link, null) }, onClick = { more = false; open(AddSourceRoute()) })
                    }
                    DropdownMenuItem(text = { Text("导出全部来源") }, leadingIcon = { Icon(Icons.Rounded.FileDownload, null) }, onClick = { more = false; exporter.launch("mybox-sources.json") })
                    DropdownMenuItem(text = { Text("从文件导入") }, leadingIcon = { Icon(Icons.Rounded.FileUpload, null) }, onClick = { more = false; pickFile() })
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (!tv) {
                // 设计稿 S05 标注 5：Expressive 的 FAB 展开为胶囊菜单，与首次添加（S02）的入口一致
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
                    FloatingActionButtonMenuItem(onClick = { fab = false; pickFile() }, text = { Text("本机文件") }, icon = { Icon(Icons.Rounded.FolderOpen, null) })
                    FloatingActionButtonMenuItem(onClick = { fab = false; open(LibraryRoute) }, text = { Text("Emby / Jellyfin") }, icon = { Icon(Icons.Rounded.Dns, null) })
                    FloatingActionButtonMenuItem(onClick = { fab = false; open(LibraryRoute) }, text = { Text("SMB / WebDAV / AList") }, icon = { Icon(Icons.Rounded.Cloud, null) })
                    FloatingActionButtonMenuItem(onClick = { fab = false; open(LiveRoute) }, text = { Text("直播源") }, icon = { Icon(Icons.Rounded.LiveTv, null) })
                }
            }
        },
    ) { padding ->
        if (total == 0) {
            Box(Modifier.fillMaxSize().padding(padding)) {
                EmptyState(
                    Icons.Rounded.Inventory2, "还没有仓库",
                    "myBox 本身不带任何片源。添加一个 TVBox 格式的配置地址，站点、直播和解析都从配置里来。",
                    primary = "添加配置地址" to { open(AddSourceRoute()) }, secondary = "从文件导入" to { pickFile() },
                )
            }
            return@AmbientScaffold
        }
        fun countOf(f: SourceFilter) = when (f) {
            SourceFilter.All -> total
            SourceFilter.Repos -> subs.size
            SourceFilter.Servers -> emby.size
            SourceFilter.Drives -> drives.size
            SourceFilter.Live -> liveCount
        }
        // 设计稿 S05：平板 / 电视上列表与详情并排（电视的第三栏是导航轨）
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 840.dp
            if (wide) {
                val target = subs.firstOrNull { it.url == (paneUrl ?: current) } ?: subs.firstOrNull()
                Row(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
                    // 左栏：所有来源放在一张玻璃面板上（设计稿 S05 平板 `.abs.col.glass`）
                    Box(
                        Modifier.width(340.dp).fillMaxHeight()
                            .padding(start = 16.dp, end = 8.dp, bottom = padding.calculateBottomPadding() + 16.dp)
                            .then(if (tv) Modifier else Modifier.glass(PanelShape)),
                    ) {
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 88.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            item {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)) {
                                    items(SourceFilter.entries.toList(), key = { it.name }) { f ->
                                        GlassChip(selected = sourceFilter == f, onClick = { sourceFilter = f }, label = "${f.label} ${countOf(f)}")
                                    }
                                }
                            }
                            if (sourceFilter == SourceFilter.All || sourceFilter == SourceFilter.Repos) {
                                items(order, key = { "wide#${it.url}" }) { sub ->
                                    val meta = metas[sub.url]
                                    val failing = meta != null && meta.lastErrorAt > meta.lastSuccess
                                    WideRow(
                                        title = sub.name,
                                        text = meta?.takeIf { !failing }?.let { "${it.siteCount} 站点" + if (it.liveCount > 0) "，${it.liveCount} 直播" else "" }
                                            ?: if (failing) "解析失败，用缓存" else ConfigUrls.short(sub.url),
                                        error = failing,
                                        selected = target?.url == sub.url,
                                        badge = if (sub.url == current) "默认" else null,
                                        avatar = { SiteAvatar(sub.name, sub.url, 40.dp) },
                                        onClick = { paneUrl = sub.url },
                                    )
                                }
                            }
                            if ((sourceFilter == SourceFilter.All || sourceFilter == SourceFilter.Servers) && emby.isNotEmpty()) {
                                item { PaneLabel("媒体服务器 ${emby.size}") }
                                items(emby, key = { "wemby#${it.id}" }) { account ->
                                    WideRow(
                                        account.server.name, "已登录 ${account.userName}",
                                        avatar = { SiteAvatar(account.server.name, account.id, 40.dp, shape = SiteAvatarShapes.Emby) },
                                    ) { open(LibraryRoute) }
                                }
                            }
                            if ((sourceFilter == SourceFilter.All || sourceFilter == SourceFilter.Drives) && drives.isNotEmpty()) {
                                item { PaneLabel("网盘与 NAS ${drives.size}") }
                                items(drives, key = { "wdrive#${it.id}" }) { drive ->
                                    WideRow(
                                        drive.name, listOf(drive.type.label, drive.summary).filter(String::isNotBlank).joinToString("，"),
                                        avatar = { SiteAvatar(drive.name, drive.id, 40.dp, shape = SiteAvatarShapes.Drive) },
                                    ) { open(LibraryRoute) }
                                }
                            }
                            if ((sourceFilter == SourceFilter.All || sourceFilter == SourceFilter.Live) && liveCount > 0) {
                                item { PaneLabel("直播源 $liveCount") }
                                items(configLives, key = { "wlive#${it.name}#${it.url}" }) { live ->
                                    val name = live.name.ifBlank { "直播源" }
                                    WideRow(name, live.url.ifBlank { live.api.orEmpty() }, avatar = { SiteAvatar(name, live.url + name, 40.dp, shape = SiteAvatarShapes.Live) }) { open(LiveRoute) }
                                }
                                items(userLives, key = { "wulive#${it.url}" }) { live ->
                                    val name = live.name.ifBlank { "直播源" }
                                    WideRow(name, live.url, avatar = { SiteAvatar(name, live.url, 40.dp, shape = SiteAvatarShapes.Live) }) { open(LiveRoute) }
                                }
                                if (liveApiUrl != null) item {
                                    WideRow("单独设置的直播地址", liveApiUrl.orEmpty(), avatar = { SiteAvatar("直播", liveApiUrl.orEmpty(), 40.dp, shape = SiteAvatarShapes.Live) }) { open(LiveRoute) }
                                }
                            }
                        }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        if (target != null) {
                            val isActive = target.url == current
                            DetailHeader(
                                sub = target, meta = metas[target.url], active = isActive,
                                loading = isActive && state is ConfigState.Loading || target.url in refreshing,
                                actions = actionsOf(target),
                            )
                            ConfigDetailBody(
                                container, ConfigDetailRoute(target.url, target.name), open, snackbar,
                                Modifier.weight(1f).fillMaxWidth().padding(bottom = padding.calculateBottomPadding()),
                            )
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
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp,
                    top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 120.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 设计稿 S05 标注 1：来源分类玻璃 Chip，数量写在 Chip 上
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(SourceFilter.entries.toList(), key = { it.name }) { f ->
                            GlassChip(selected = sourceFilter == f, onClick = { sourceFilter = f }, label = "${f.label} ${countOf(f)}")
                        }
                    }
                }
                if (sourceFilter == SourceFilter.All || sourceFilter == SourceFilter.Repos) {
                    item {
                        // 设计稿 S05：拖动调整顺序；电视上仍然用菜单里的上移 / 下移
                        GroupHead("仓库 ${subs.size}", hint = if (!tv) "拖动左侧手柄排序" else null)
                    }
                    itemsIndexed(order, key = { _, s -> s.url }) { _, sub ->
                        val isActive = sub.url == current
                        RepoCard(
                            sub = sub, meta = metas[sub.url], active = isActive, loading = isActive && state is ConfigState.Loading || sub.url in refreshing,
                            dragging = dragging == sub.url,
                            lines = if (isActive) ready?.lines.orEmpty() else repo.decodeLines(metas[sub.url]?.linesJson ?: "[]"),
                            currentLine = if (isActive) ready?.url else metas[sub.url]?.activeLine,
                            lineHealth = lineHealth,
                            actions = actionsOf(sub),
                            onOpen = { open(ConfigDetailRoute(sub.url, sub.name)) },
                            onLine = { line -> repo.selectLine(sub, line) },
                            onReason = { reason = sub.name to (metas[sub.url]?.lastError ?: "未知原因") },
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
                    item { GroupHead("媒体服务器 ${emby.size}") }
                    item {
                        GlassPanel {
                            emby.forEachIndexed { i, account ->
                                if (i > 0) PanelDivider()
                                SourceLi(
                                    avatar = { SiteAvatar(account.server.name, account.id, 40.dp, shape = SiteAvatarShapes.Emby) },
                                    title = account.server.name,
                                    text = "已登录 ${account.userName}，${account.server.kind.name}",
                                    onClick = { open(LibraryRoute) },
                                )
                            }
                        }
                    }
                }
                if ((sourceFilter == SourceFilter.All || sourceFilter == SourceFilter.Drives) && drives.isNotEmpty()) {
                    item { GroupHead("网盘与 NAS ${drives.size}") }
                    item {
                        GlassPanel {
                            drives.forEachIndexed { i, drive ->
                                if (i > 0) PanelDivider()
                                SourceLi(
                                    avatar = { SiteAvatar(drive.name, drive.id, 40.dp, shape = SiteAvatarShapes.Drive) },
                                    title = drive.name,
                                    text = listOf(drive.type.label, drive.summary).filter(String::isNotBlank).joinToString("，"),
                                    onClick = { open(LibraryRoute) },
                                )
                            }
                        }
                    }
                }
                if ((sourceFilter == SourceFilter.All || sourceFilter == SourceFilter.Live) && liveCount > 0) {
                    item { GroupHead("直播源 $liveCount") }
                    item {
                        val lives = configLives.map { it.name.ifBlank { "直播源" } to it.url.ifBlank { it.api.orEmpty() } } +
                            userLives.map { it.name.ifBlank { "直播源" } to it.url } +
                            listOfNotNull(liveApiUrl?.let { "单独设置的直播地址" to it })
                        GlassPanel {
                            lives.forEachIndexed { i, (name, url) ->
                                if (i > 0) PanelDivider()
                                SourceLi(
                                    avatar = { SiteAvatar(name, url + name, 40.dp, shape = SiteAvatarShapes.Live) },
                                    title = name, text = url, onClick = { open(LiveRoute) },
                                )
                            }
                        }
                    }
                }
                if (sourceFilter == SourceFilter.All) {
                    item { GroupHead("其他来源") }
                    item {
                        GlassPanel {
                            PanelRow(
                                "媒体服务器与网盘", icon = Icons.Rounded.Dns,
                                subtitle = "Emby、Jellyfin、SMB、WebDAV、AList 在「媒体库」里管理",
                                onClick = { open(LibraryRoute) },
                            )
                            PanelDivider()
                            PanelRow(
                                "网盘账号", icon = Icons.Rounded.CloudSync,
                                subtitle = "夸克、UC、百度、阿里云盘等 10 个网盘的扫码登录与 Cookie",
                                onClick = { open(NetdiskRoute) },
                            )
                            PanelDivider()
                            PanelRow(
                                "直播源", icon = Icons.Rounded.LiveTv,
                                subtitle = "配置里的 lives[] 与单独添加的直播地址",
                                onClick = { open(LiveRoute) },
                            )
                        }
                    }
                }
            }
        }
    }
    if (push) PushDialog { push = false }

    editing?.let { sub -> EditDialog(sub, onDismiss = { editing = null }) { name, url -> editing = null; scope.launch { repo.updateSubscription(sub, name, url) } } }
    removing?.let { sub ->
        GlassAlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("删除仓库") },
            text = { Text("删除「${sub.name}」？只从列表里移除并清掉它的缓存，不影响配置本身。") },
            confirmButton = { TextButton(onClick = { removing = null; scope.launch { repo.removeSubscription(sub) } }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("取消") } },
        )
    }
    reason?.let { (name, text) ->
        GlassAlertDialog(
            onDismissRequest = { reason = null },
            title = { Text("「$name」刷新失败") },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { reason = null }) { Text("知道了") } },
        )
    }
}

/** 顶栏的图标按钮：手机 / 平板是玻璃圆钮（设计稿 `.icon-btn.gl`），电视保持原来的普通图标按钮。 */
@Composable
internal fun BarIcon(icon: ImageVector, contentDescription: String, onClick: () -> Unit) {
    if (LocalIsTv.current) {
        IconButton(onClick = onClick) { Icon(icon, contentDescription) }
    } else {
        GlassIconButton(icon, contentDescription, onClick = onClick)
    }
}

/** 仓库「更多」菜单里的动作（设计稿 S05）：使用、刷新、编辑、原始配置、清缓存、上移 / 下移、删除。 */
private class RepoActions(
    val onUse: () -> Unit,
    val onRefresh: () -> Unit,
    val onEdit: () -> Unit,
    val onRaw: () -> Unit,
    val onClearCache: () -> Unit,
    val onMove: (Int) -> Unit,
    val onDelete: () -> Unit,
)

@Composable
private fun RepoMenu(expanded: Boolean, active: Boolean, actions: RepoActions, onDismiss: () -> Unit) {
    val c = MaterialTheme.colorScheme
    DropdownMenu(expanded, onDismissRequest = onDismiss) {
        if (!active) DropdownMenuItem(text = { Text("使用这个仓库") }, leadingIcon = { Icon(Icons.Rounded.PlayCircle, null) }, onClick = { onDismiss(); actions.onUse() })
        DropdownMenuItem(text = { Text("刷新") }, leadingIcon = { Icon(Icons.Rounded.Refresh, null) }, onClick = { onDismiss(); actions.onRefresh() })
        DropdownMenuItem(text = { Text("编辑") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { onDismiss(); actions.onEdit() })
        DropdownMenuItem(text = { Text("原始配置") }, leadingIcon = { Icon(Icons.Rounded.DataObject, null) }, onClick = { onDismiss(); actions.onRaw() })
        DropdownMenuItem(text = { Text("清除缓存") }, leadingIcon = { Icon(Icons.Rounded.CleaningServices, null) }, onClick = { onDismiss(); actions.onClearCache() })
        DropdownMenuItem(text = { Text("上移") }, leadingIcon = { Icon(Icons.Rounded.ArrowUpward, null) }, onClick = { onDismiss(); actions.onMove(-1) })
        DropdownMenuItem(text = { Text("下移") }, leadingIcon = { Icon(Icons.Rounded.ArrowDownward, null) }, onClick = { onDismiss(); actions.onMove(1) })
        DropdownMenuItem(text = { Text("删除", color = c.error) }, leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = c.error) }, onClick = { onDismiss(); actions.onDelete() })
    }
}

/** 「默认」徽标（设计稿 `.badge.pri`）。 */
@Composable
private fun DefaultBadge() {
    val c = MaterialTheme.colorScheme
    Surface(color = c.primary, contentColor = c.onPrimary, shape = RoundedCornerShape(8.dp)) {
        Text("默认", style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
    }
}

/** 仓库状态一句话：「今天 20:14 更新，多仓订阅」或「刷新失败，正在用昨天的缓存」。 */
private fun repoStatus(meta: ConfigMeta?, multi: Boolean): String {
    val failing = meta != null && meta.lastErrorAt > meta.lastSuccess
    return when {
        failing && meta!!.lastSuccess > 0 -> "刷新失败，正在用${relativeDay(meta.lastSuccess)}的缓存"
        failing -> "加载失败"
        meta != null && meta.lastSuccess > 0 -> "${relativeTime(meta.lastSuccess)} 更新" + if (multi) "，多仓订阅" else ""
        else -> "还没加载过"
    }
}

/**
 * 仓库卡（设计稿 S05 标注 2 / 3 / 4，`.a7-panel.glass`）：曲奇 4 头像 52 dp、19 sp 名称与「默认」徽标、
 * 状态点 + 更新时间；下面是站点 / 直播 / 解析 / 爬虫包四个大数字；多仓订阅的线路是连接式按钮组，就地切换。
 * 默认仓库用主色玻璃。刷新失败时保留缓存，卡片写明原因，给「查看原因」与「重试」。长按或「更多」打开菜单。
 */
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
    actions: RepoActions,
    onOpen: () -> Unit,
    onLine: (Depot) -> Unit,
    onReason: () -> Unit,
    onDragStart: () -> Unit,
    onDragMove: (Int) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val tv = LocalIsTv.current
    var menu by remember { mutableStateOf(false) }
    // 拖动排序：每跨过约 64 dp 触发一次上移 / 下移（设计稿 S05）
    var dragAccum by remember { mutableStateOf(0f) }
    val dragStepPx = with(LocalDensity.current) { 64.dp.toPx() }
    val startDrag by rememberUpdatedState(onDragStart)
    val moveDrag by rememberUpdatedState(onDragMove)
    val endDrag by rememberUpdatedState(onDragEnd)
    val cancelDrag by rememberUpdatedState(onDragCancel)
    val failing = meta != null && meta.lastErrorAt > meta.lastSuccess
    val content = if (active) c.onPrimaryContainer else c.onSurface
    val note = if (active) c.onPrimaryContainer.copy(alpha = .78f) else c.onSurfaceVariant
    val noteStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp)
    CompositionLocalProvider(LocalContentColor provides content) {
        Column(
            Modifier.fillMaxWidth()
                .tvFocus(PanelShape, 1.02f)
                .then(if (active) Modifier.glassPrimary(PanelShape) else Modifier.glass(PanelShape))
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true })
                .padding(start = if (tv) 18.dp else 8.dp, end = 6.dp, top = 16.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 设计稿 S05：拖动左侧手柄调整来源顺序，松手后写回（首页 / 切源面板 / 搜索都按它）
                if (!tv) {
                    Box(
                        Modifier.size(width = 28.dp, height = 52.dp).pointerInput(Unit) {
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
                        Icon(Icons.Rounded.DragIndicator, "拖动排序", tint = if (dragging) c.primary else note, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(2.dp))
                }
                SiteAvatar(sub.name, sub.url, 52.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            sub.name, style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, lineHeight = 26.sp),
                            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                        )
                        if (active) {
                            Spacer(Modifier.width(8.dp))
                            DefaultBadge()
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // 设计稿 `.dot-ok / .dot-bad`：状态点放在更新时间前
                        val dot = when {
                            failing -> c.error
                            meta?.lastSuccess?.let { it > 0 } == true -> DotOk
                            else -> null
                        }
                        if (dot != null) {
                            Box(Modifier.size(8.dp).background(dot, CircleShape))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(repoStatus(meta, lines.isNotEmpty()), style = noteStyle, color = if (failing) c.error else note, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(ConfigUrls.short(sub.url), style = noteStyle, color = note, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (loading) LoadingIndicator(Modifier.size(32.dp))
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.tvFocus(CircleShape)) { Icon(Icons.Rounded.MoreVert, "更多") }
                    RepoMenu(menu, active, actions) { menu = false }
                }
            }
            val bodyStart = if (tv) 0.dp else 10.dp
            if (failing) {
                // 设计稿 S05 标注 4：失败也能用，写明还剩什么，给原因与重试
                Row(Modifier.fillMaxWidth().padding(start = bodyStart, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        meta?.takeIf { it.lastSuccess > 0 }?.let { "${it.siteCount} 站点，${it.liveCount} 直播，${it.parseCount} 解析" } ?: "没有可用的缓存",
                        style = noteStyle, color = note, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(onClick = onReason, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("查看原因") }
                    FilledTonalButton(onClick = actions.onRefresh, modifier = Modifier.height(36.dp).tvFocus(RoundedCornerShape(50)), contentPadding = PaddingValues(horizontal = 14.dp)) { Text("重试") }
                }
            } else if (meta != null && meta.lastSuccess > 0) {
                // 设计稿 S05 标注 2：四个大数字（站点、直播、解析、爬虫包）
                Row(Modifier.fillMaxWidth().padding(start = bodyStart, end = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                    StatXl(meta.siteCount.toString(), "站点")
                    StatXl(meta.liveCount.toString(), "直播")
                    StatXl(meta.parseCount.toString(), "解析")
                    if (meta.hasSpider) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Box(Modifier.height(34.dp), contentAlignment = Alignment.CenterStart) {
                                Icon(Icons.Rounded.Verified, "爬虫包已就绪", Modifier.size(28.dp), tint = c.primary)
                            }
                            Text("爬虫包", style = noteStyle, color = c.onSurfaceVariant)
                        }
                    }
                }
            }
            if (lines.isNotEmpty()) {
                // 设计稿 S05 标注 3：多仓订阅的线路就地切换，不必进详情
                LineGroup(lines, currentLine, lineHealth, onLine, Modifier.padding(start = bodyStart, end = 12.dp))
            }
        }
    }
}

/**
 * 线路的连接式按钮组（设计稿 `.btn-group` 「线路一 86ms」）：横向滚动，选中项是主色实心。
 * 电视上保持原来的 FilterChip。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LineGroup(
    lines: List<Depot>,
    current: String?,
    health: Map<String, Health>,
    onSelect: (Depot) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    if (LocalIsTv.current) {
        LazyRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(lines, key = { it.url }) { line ->
                val h = health[line.url]
                val failed = h != null && !h.ok
                FilterChip(
                    selected = line.url == current, onClick = { onSelect(line) },
                    label = {
                        Text(line.name)
                        if (h != null) {
                            Spacer(Modifier.width(6.dp))
                            Text(latencyText(h.latencyMs, failed), style = MaterialTheme.typography.labelSmall, color = if (failed) c.error else c.onSurfaceVariant)
                        }
                    },
                    leadingIcon = if (line.url == current) ({ Icon(Icons.Rounded.CheckCircle, null, Modifier.size(16.dp)) }) else null,
                    modifier = Modifier.tvFocus(RoundedCornerShape(8.dp)),
                )
            }
        }
        return
    }
    val colors = ToggleButtonDefaults.colors(
        containerColor = c.surfaceContainerHighest.copy(alpha = .5f),
        contentColor = c.onSurface,
        checkedContainerColor = c.primary,
        checkedContentColor = c.onPrimary,
    )
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        lines.forEachIndexed { i, line ->
            if (i > 0) Spacer(Modifier.width(ButtonGroupDefaults.ConnectedSpaceBetween))
            val h = health[line.url]
            val failed = h != null && !h.ok
            val checked = line.url == current
            ToggleButton(
                checked = checked, onCheckedChange = { if (!checked) onSelect(line) },
                shapes = connectedShapes(i, lines.size), colors = colors,
                contentPadding = PaddingValues(horizontal = 14.dp),
                modifier = Modifier.height(36.dp),
            ) {
                Text(line.name, style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp), maxLines = 1)
                if (h != null) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        latencyText(h.latencyMs, failed), style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                        color = when {
                            checked -> c.onPrimary.copy(alpha = .8f)
                            failed -> c.error
                            else -> c.onSurfaceVariant
                        },
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 连接式按钮组里第 [i] 个按钮的形状：首尾外侧全圆，中间小圆角。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun connectedShapes(i: Int, n: Int): ToggleButtonShapes = when {
    n == 1 -> ToggleButtonDefaults.shapesFor(ButtonDefaults.MinHeight)
    i == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
    i == n - 1 -> ButtonGroupDefaults.connectedTrailingButtonShapes()
    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
}

/**
 * 平板 / 电视右栏的仓库页头（设计稿 S05 平板）：头像、名称与「默认」、地址与更新时间，
 * 右边「刷新」「原始配置」和「更多」菜单（编辑、清缓存、排序、删除也能在这里做）。
 */
@Composable
private fun DetailHeader(sub: Subscription, meta: ConfigMeta?, active: Boolean, loading: Boolean, actions: RepoActions) {
    val c = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(start = Space.Page, end = 16.dp, top = 4.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SiteAvatar(sub.name, sub.url, 52.dp)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    sub.name, style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp),
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                if (active) {
                    Spacer(Modifier.width(8.dp))
                    DefaultBadge()
                }
            }
            Text(
                ConfigUrls.masked(sub.url) + "，" + repoStatus(meta, false),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp), color = c.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (loading) LoadingIndicator(Modifier.size(32.dp))
        FilledTonalButton(onClick = actions.onRefresh, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
            Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("刷新")
        }
        OutlinedButton(onClick = actions.onRaw, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
            Icon(Icons.Rounded.DataObject, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("原始配置")
        }
        Box {
            IconButton(onClick = { menu = true }, modifier = Modifier.tvFocus(CircleShape)) { Icon(Icons.Rounded.MoreVert, "更多") }
            RepoMenu(menu, active, actions) { menu = false }
        }
    }
}

/** 并排布局左栏的一行（设计稿 S05 平板 `.li.rounded`）：头像、名称与说明；选中项是 secondaryContainer。 */
@Composable
private fun WideRow(
    title: String,
    text: String,
    error: Boolean = false,
    selected: Boolean = false,
    badge: String? = null,
    avatar: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    Surface(
        onClick = onClick, shape = shape,
        color = if (selected) c.secondaryContainer else Color.Transparent,
        contentColor = if (selected) c.onSecondaryContainer else c.onSurface,
        modifier = Modifier.fillMaxWidth().tvFocus(shape, 1.01f),
    ) {
        Row(Modifier.heightIn(min = 60.dp).padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            avatar()
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (text.isNotBlank()) {
                    Text(
                        text, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                        color = if (error) c.error else c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (badge != null) {
                Spacer(Modifier.width(8.dp))
                DefaultBadge()
            }
        }
    }
}

/** 左栏里的分组小标题（设计稿 S05 平板「直播」）。 */
@Composable
private fun PaneLabel(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp), fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp, top = 14.dp, bottom = 4.dp),
    )
}

/** 玻璃分组上方的小标题（同「我的 › 片源」的 `.a7-h`：14 sp 半粗、主色），右侧可带一句提示。 */
@Composable
private fun GroupHead(text: String, hint: String? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text, style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = .3.sp),
            fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f),
        )
        if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * 媒体服务器 / 网盘 / 直播源在玻璃面板里的一行（设计稿 S05 `.group-card.glass .li`）：形状头像（四叶 / 拱形 / 胶囊）、
 * 名称与说明，60 dp 起；点开进入对应管理页。
 */
@Composable
private fun SourceLi(avatar: @Composable () -> Unit, title: String, text: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(20.dp), 1.02f).clickable(onClick = onClick)
            .heightIn(min = Space.RowMin).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        avatar()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 24.sp), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (text.isNotBlank()) Text(text, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp), color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 编辑仓库的名称与地址（设计稿 S05）：厚玻璃对话框里两个玻璃输入框，地址下面实时给出识别提示。 */
@Composable
fun EditDialog(sub: Subscription, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var name by remember { mutableStateOf(sub.name) }
    var url by remember { mutableStateOf(sub.url) }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑仓库") },
        text = {
            Column(Modifier.widthIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TextField(
                    name, { name = it }, label = { Text("名称") }, singleLine = true,
                    shape = GlassFieldShape, colors = glassFieldColors(), modifier = Modifier.fillMaxWidth(),
                )
                TextField(
                    url, { url = it }, label = { Text("配置地址") }, singleLine = true,
                    shape = GlassFieldShape, colors = glassFieldColors(), modifier = Modifier.fillMaxWidth(),
                )
                ConfigUrls.hints(url).forEach { Text(it.text, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = MaterialTheme.colorScheme.primary) }
                Spacer(Modifier.height(4.dp))
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, url) }, enabled = url.isNotBlank()) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
