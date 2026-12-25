package com.github.mytv.box.ui.mine

import com.github.mytv.box.ui.components.LocalBottomBarInset
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.BuildConfig
import com.github.mytv.box.ui.components.AmbientScaffold
import com.github.mytv.box.ui.components.GlassIconButton
import com.github.mytv.box.ui.components.GlassPanel
import com.github.mytv.box.ui.components.LoadingBox
import com.github.mytv.box.ui.components.PanelDivider
import com.github.mytv.box.ui.components.PanelRow
import com.github.mytv.box.ui.components.SectionTitle
import com.github.mytv.box.ui.components.StatXl
import com.github.mytv.box.ui.components.rememberStage
import com.github.mytv.box.ui.navigation.AddSourceRoute
import com.github.mytv.box.ui.navigation.ConfluxRoute
import com.github.mytv.box.ui.navigation.DetailRoute
import com.github.mytv.box.ui.navigation.DownloadsRoute
import com.github.mytv.box.ui.navigation.FavoritesRoute
import com.github.mytv.box.ui.navigation.FeedbackRoute
import com.github.mytv.box.ui.navigation.HarnessRoute
import com.github.mytv.box.ui.navigation.HistoryRoute
import com.github.mytv.box.ui.navigation.LicenseTextRoute
import com.github.mytv.box.ui.navigation.LicensesRoute
import com.github.mytv.box.ui.navigation.LocalDataRoute
import com.github.mytv.box.ui.navigation.NetdiskRoute
import com.github.mytv.box.ui.navigation.SettingsRoute
import com.github.mytv.box.ui.navigation.SourceSettingsRoute
import com.github.mytv.box.ui.navigation.SourcesRoute
import com.github.mytv.box.ui.records.ContinueShelf
import com.github.mytv.box.ui.records.MineData
import com.github.mytv.box.ui.records.MineOverview
import com.github.mytv.box.ui.records.VodMineSection
import com.github.mytv.box.ui.records.rememberMineData
import com.github.mytv.box.ui.remote.CastControlRoute
import com.github.mytv.box.ui.remote.NearbyTvsRoute
import com.github.mytv.box.ui.remote.ReceivedLogRoute
import com.github.mytv.box.ui.remote.RemoteMineSection
import com.github.mytv.box.ui.remote.RemoteManageRoute
import com.github.mytv.box.ui.theme.blurSource
import com.github.mytv.box.ui.theme.glassSegment
import com.github.mytv.box.ui.theme.AmbientBackdrop
import com.github.mytv.box.ui.theme.FrostLevel
import com.github.mytv.box.ui.theme.GlassLevel
import com.github.mytv.box.ui.theme.LargeTitleStyle
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.LocalOnAmbient
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.theme.frosted
import com.github.mytv.box.ui.theme.glass
import com.github.mytv.box.ui.vod.SiteAvatar
import com.github.mytv.box.ui.vod.WidthClass
import com.github.mytv.box.ui.vod.latencyText
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.ui.vod.widthClass
import com.github.mytv.box.update.UpdateUiState
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val SOURCE_URL = "https://github.com/mytv-android/myBox"

/** 「我的」页上的点击去处：三种布局共用一份，免得各自漏掉入口。 */
private class MineActions(
    val open: (NavKey) -> Unit,
    val bell: () -> Unit,
    val settings: () -> Unit,
    val switchPanel: () -> Unit,
    val sourcePage: () -> Unit,
    val switchSite: (String) -> Unit,
    val noticeNever: () -> Unit,
    val noticeClose: () -> Unit,
)

/**
 * 我的（设计稿 S14，v0.7）：没有账号，「我的」就是这台设备上的记录。
 * 手机：氛围底取自最近在看的封面；右上角玻璃铃铛（公告与追更更新）与设置；身份、统计、片源卡片、继续观看与入口分组。
 * 平板：左边玻璃目录，右边概览。电视：保持原来的不透明布局，最上面加片源入口（侧栏不再放当前站点头像）。
 */
@Composable
fun MineScreen(container: AppContainer, open: (NavKey) -> Unit, switchTo: (NavKey) -> Unit) {
    val tv = LocalIsTv.current
    val width = widthClass()
    val data = rememberMineData(container)
    val info = rememberSourceInfo(container)
    val update by container.updates.state.collectAsStateWithLifecycle()
    val appUpdate = update is UpdateUiState.Available || update is UpdateUiState.ReadyToInstall
    val notices by remember(container) { pendingNotices(container) }.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    /** null = 面板关着；false = 点播页签；true = 直播页签。 */
    var panel by remember { mutableStateOf<Boolean?>(null) }
    var messages by remember { mutableStateOf(false) }
    val hasMessages = notices.isNotEmpty() || data.updates > 0 || appUpdate

    val actions = MineActions(
        open = open,
        bell = { messages = true },
        settings = { open(SettingsRoute()) },
        switchPanel = { panel = false },
        sourcePage = { open(SourceSettingsRoute) },
        switchSite = { key -> switchSiteWithUndo(container, scope, snackbar, key, info.siteKey) },
        noticeNever = { closeNotice(container, scope, never = true) },
        noticeClose = { closeNotice(container, scope, never = false) },
    )

    when {
        tv -> MineTv(container, info, notices, appUpdate, actions, snackbar)
        width == WidthClass.Compact -> MinePhone(container, data, info, notices, hasMessages, appUpdate, actions, snackbar)
        else -> MineTablet(container, data, info, notices, hasMessages, appUpdate, actions, snackbar)
    }

    panel?.let { live ->
        MineSourcePanel(container, open, switchTo, onSite = actions.switchSite, onDismiss = { panel = null }, startLive = live)
    }
    if (messages) {
        MessagesSheet(
            notices = notices, updates = data.updateList, appUpdate = appUpdate,
            onNever = actions.noticeNever, onClose = actions.noticeClose,
            onUpdate = { c -> messages = false; open(DetailRoute(c.sourceKey, c.vodId, c.name, c.pic)) },
            onAllUpdates = { messages = false; open(FavoritesRoute(followOnly = true)) },
            onAppUpdate = { messages = false; open(SettingsRoute(group = "about")) },
            onDismiss = { messages = false },
        )
    }
}

// ------------------------------------------------------------------ 手机

/** 手机「我的」（设计稿 S14 手机第一屏）。 */
@Composable
private fun MinePhone(
    container: AppContainer,
    data: MineData,
    info: SourceInfo,
    notices: List<String>,
    hasMessages: Boolean,
    appUpdate: Boolean,
    a: MineActions,
    snackbar: SnackbarHostState,
) {
    val listState = rememberLazyListState()
    val stage = rememberStage(whole = { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 })
    val haze = rememberHazeState()
    // 顶栏只有两颗玻璃圆钮；内容滚上去之后背后才铺 thin 磨砂，展开时完全透明
    val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 24 } }
    val barAlpha by animateFloatAsState(if (scrolled) 1f else 0f, label = "mineBar")
    Box(Modifier.fillMaxSize()) {
        AmbientBackdrop(data.ambient, Modifier.fillMaxSize())
        CompositionLocalProvider(LocalOnAmbient provides true) {
            Scaffold(
                containerColor = Color.Transparent,
                topBar = {
                    Box {
                        Box(Modifier.matchParentSize().graphicsLayer { alpha = barAlpha }.frosted(haze, FrostLevel.Thin))
                        Row(
                            Modifier.fillMaxWidth().windowInsetsPadding(TopAppBarDefaults.windowInsets).height(64.dp).padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        ) {
                            GlassIconButton(Icons.Rounded.Notifications, if (hasMessages) "消息，有未读" else "消息", onClick = a.bell, badge = hasMessages)
                            GlassIconButton(Icons.Rounded.Settings, "设置", onClick = a.settings)
                        }
                    }
                },
                snackbarHost = { Box(Modifier.padding(bottom = LocalBottomBarInset.current)) { SnackbarHost(snackbar) } },
            ) { padding ->
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().blurSource(haze),
                    contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 32.dp + LocalBottomBarInset.current),
                ) {
                    item { IdentityRow(data.deviceName, Modifier.padding(horizontal = Space.Page).padding(top = 4.dp)) }
                    item { StatsRow(data, a, Modifier.padding(start = Space.Page, end = Space.Page, top = Space.Section)) }
                    val stage = stage.intValue
                    if (stage >= 2 && notices.isNotEmpty()) item {
                        NoticeGlassCard(notices, a.noticeNever, a.noticeClose, Modifier.padding(start = 16.dp, end = 16.dp, top = Space.Section))
                    }
                    if (stage >= 2) item {
                        GlassPanel(Modifier.padding(start = 16.dp, end = 16.dp, top = Space.Section)) {
                            PanelRow(
                                "myHarness",
                                icon = Icons.Rounded.AutoAwesome,
                                subtitle = "用你自己的模型查设置、排查播放、看记录与找片",
                                value = "✦ LLM",
                                onClick = { a.open(HarnessRoute) },
                            )
                        }
                    }
                    if (stage >= 3) item {
                        SourceCard(
                            info, onSwitch = a.switchPanel, onRecent = a.switchSite, onAdd = { a.open(AddSourceRoute()) },
                            onOpen = a.sourcePage,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = Space.Section),
                        )
                    }
                    if (stage >= 4 && data.continueList.isNotEmpty()) {
                        item { SectionTitle("继续观看", Modifier.padding(top = 6.dp), action = "全部", onAction = { a.open(HistoryRoute) }) }
                        item { ContinueShelf(data.continueList, a.open) }
                    }
                    if (stage >= 5) item { RecordsPanel(data, info, a, whole = stage >= 6, Modifier.padding(start = 16.dp, end = 16.dp, top = Space.Section)) }
                    if (stage >= 6) item { RemotePanel(container, a.open, Modifier.padding(start = 16.dp, end = 16.dp, top = Space.Section)) }
                    if (stage >= 6) item { AboutPanel(appUpdate, a.open, Modifier.padding(start = 16.dp, end = 16.dp, top = Space.Section)) }
                }
            }
        }
    }
}

/** 本机身份（设计稿 S14 标注 1）：形变头像 76 dp + 设备名 34 sp + 「记录只保存在这台设备」。 */
@Composable
private fun IdentityRow(name: String, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        MorphAvatar(name, size = 76.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(name, style = LargeTitleStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Smartphone, null, Modifier.size(16.dp), tint = c.onSurfaceVariant)
                Spacer(Modifier.width(4.dp))
                Text("记录只保存在这台设备", style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), color = c.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

/** 统计（设计稿 S14 标注 3）：看过、收藏、本月时长，点数字进对应列表。 */
@Composable
private fun StatsRow(data: MineData, a: MineActions, modifier: Modifier = Modifier) {
    val (month, unit) = data.monthStat
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        StatXl("${data.history.size}", "部看过", onClick = { a.open(HistoryRoute) })
        StatXl("${data.collects.size}", "收藏", onClick = { a.open(FavoritesRoute()) })
        StatXl(month, "本月", unit = unit, onClick = { a.open(HistoryRoute) })
    }
}

/**
 * 记录入口分组（设计稿 S14 `.group-card.glass`）：追更、历史、收藏、下载、源中心、本机数据、帮助与反馈。
 * 九行一帧做不完，[whole] 为 false 时先放前四行（见 [rememberStage]）。
 */
@Composable
private fun RecordsPanel(data: MineData, info: SourceInfo, a: MineActions, whole: Boolean, modifier: Modifier = Modifier) {
    GlassPanel(modifier) {
        PanelRow(
            "追更", icon = Icons.Rounded.NotificationsActive,
            badge = if (data.updates > 0) "${data.updates} 部有更新" else null,
            value = if (data.updates == 0) "${data.follows} 部" else null,
            onClick = { a.open(FavoritesRoute(followOnly = true)) },
        )
        PanelDivider()
        PanelRow("观看历史", icon = Icons.Rounded.History, value = "${data.history.size} 条", onClick = { a.open(HistoryRoute) })
        PanelDivider()
        PanelRow("收藏", icon = Icons.Rounded.Bookmarks, value = "${data.collects.size}", onClick = { a.open(FavoritesRoute()) })
        PanelDivider()
        PanelRow(
            "下载", icon = Icons.Rounded.Download,
            value = if (data.running.isNotEmpty()) "${data.running.size} 个进行中" else "${data.tasks.size} 集",
            onClick = { a.open(DownloadsRoute) },
        )
        if (!whole) return@GlassPanel
        PanelDivider()
        PanelRow("源中心", icon = Icons.Rounded.Hub, value = "${info.subs.size} 个来源", onClick = { a.open(SourcesRoute) })
        PanelDivider()
        PanelRow("网盘与配置中心", icon = Icons.Rounded.CloudSync, value = "扫码登录", onClick = { a.open(NetdiskRoute) })
        PanelDivider()
        PanelRow("扩展", icon = Icons.Rounded.Extension, subtitle = "Conflux 扩展包、订阅与小组件", onClick = { a.open(ConfluxRoute) })
        PanelDivider()
        PanelRow("本机数据", icon = Icons.Rounded.Storage, value = "备份与恢复", onClick = { a.open(LocalDataRoute) })
        PanelDivider()
        PanelRow("帮助与反馈", icon = Icons.Rounded.BugReport, value = "日志与诊断", onClick = { a.open(FeedbackRoute) })
    }
}

/** 远程管理与投屏（设计稿 S19）：管理地址、附近的电视（手机）、最近收到、正在投屏。 */
@Composable
private fun RemotePanel(container: AppContainer, open: (NavKey) -> Unit, modifier: Modifier = Modifier) {
    val hub = container.remote
    val isTv = LocalIsTv.current
    val address by hub.address.collectAsStateWithLifecycle(null)
    val config by hub.config.collectAsStateWithLifecycle()
    val received by hub.settings.received.collectAsStateWithLifecycle(emptyList())
    val dlna by hub.cast.dlna.collectAsStateWithLifecycle()
    GlassPanel(modifier) {
        PanelRow(
            if (isTv) "手机遥控与推送" else "远程管理", icon = Icons.Rounded.SettingsRemote,
            subtitle = when {
                address == null -> "没有连接 Wi-Fi"
                !config.lanAccess -> "局域网访问已关闭"
                else -> "手机浏览器打开 $address"
            },
            onClick = { open(RemoteManageRoute) },
        )
        if (!isTv) {
            PanelDivider()
            PanelRow("附近的电视", icon = Icons.Rounded.Devices, subtitle = "遥控电视，推送片子、配置和搜索词", onClick = { open(NearbyTvsRoute()) })
        }
        PanelDivider()
        PanelRow("最近收到", icon = Icons.Rounded.Inbox, subtitle = received.firstOrNull()?.text ?: "还没有收到过推送", onClick = { open(ReceivedLogRoute) })
        dlna?.let { c ->
            PanelDivider()
            PanelRow("正在投屏", icon = Icons.Rounded.CastConnected, subtitle = "${c.title} · ${c.device.friendlyName}", onClick = { open(CastControlRoute) })
        }
    }
}

/** 设置、关于与开源许可。 */
@Composable
private fun AboutPanel(appUpdate: Boolean, open: (NavKey) -> Unit, modifier: Modifier = Modifier) {
    GlassPanel(modifier) {
        PanelRow("设置", icon = Icons.Rounded.Settings, subtitle = "播放、直播、外观、网络、数据与同步", onClick = { open(SettingsRoute()) })
        PanelDivider()
        PanelRow(
            "关于 myBox", icon = Icons.Rounded.Info,
            subtitle = if (appUpdate) "有新版本可以更新" else "版本 ${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）",
            badge = if (appUpdate) "新" else null,
            onClick = { open(SettingsRoute(group = "about")) },
        )
        PanelDivider()
        PanelRow("开源许可与第三方声明", icon = Icons.Rounded.Gavel, subtitle = "myBox 以 AGPL-3.0 开源", onClick = { open(LicensesRoute) })
    }
}

// ------------------------------------------------------------------ 平板

/** 平板「我的」（设计稿 S14 平板「概览」）：左栏是浮在氛围底上的玻璃目录，右边一页看完继续观看、追更、下载与本机数据。 */
@Composable
private fun MineTablet(
    container: AppContainer,
    data: MineData,
    info: SourceInfo,
    notices: List<String>,
    hasMessages: Boolean,
    appUpdate: Boolean,
    a: MineActions,
    snackbar: SnackbarHostState,
) {
    val expanded = widthClass() == WidthClass.Expanded
    val listState = rememberLazyListState()
    val stage = rememberStage(whole = { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 })
    Box(Modifier.fillMaxSize()) {
        AmbientBackdrop(data.ambient, Modifier.fillMaxSize())
        CompositionLocalProvider(LocalOnAmbient provides true) {
            Scaffold(containerColor = Color.Transparent, snackbarHost = { SnackbarHost(snackbar) }) { padding ->
                Row(
                    Modifier.fillMaxSize().padding(padding).padding(start = 16.dp, top = 16.dp, bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Catalogue(data, info, hasMessages, appUpdate, a, Modifier.width(if (expanded) 320.dp else 280.dp).fillMaxHeight())
                    LazyColumn(Modifier.weight(1f).fillMaxHeight(), listState, contentPadding = PaddingValues(bottom = 32.dp)) {
                        if (notices.isNotEmpty()) item {
                            NoticeGlassCard(notices, a.noticeNever, a.noticeClose, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
                        }
                        val stage = stage.intValue
                        if (stage >= 2) item { MineOverview(container, data, a.open) }
                        if (stage >= 3) item { RemotePanel(container, a.open, Modifier.padding(start = 16.dp, end = 16.dp, top = Space.Section)) }
                    }
                }
            }
        }
    }
}

/** 平板左栏目录（设计稿 `.b7-side`）：身份、统计、概览与各列表入口，片源一行写明站点、线路与延迟。 */
@Composable
private fun Catalogue(data: MineData, info: SourceInfo, hasMessages: Boolean, appUpdate: Boolean, a: MineActions, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalContentColor provides c.onSurface) {
        Column(
            modifier.glass(RoundedCornerShape(32.dp), GlassLevel.Regular).verticalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, top = 22.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(Modifier.padding(start = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                MorphAvatar(data.deviceName, size = 56.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(data.deviceName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("本机记录，不涉及账号", style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp), color = c.onSurfaceVariant, maxLines = 1)
                }
                GlassIconButton(Icons.Rounded.Notifications, if (hasMessages) "消息，有未读" else "消息", onClick = a.bell, badge = hasMessages, size = 40.dp)
            }
            Row(Modifier.padding(start = 10.dp, top = 18.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                StatXl("${data.history.size}", "看过", onClick = { a.open(HistoryRoute) })
                StatXl("${data.collects.size}", "收藏", onClick = { a.open(FavoritesRoute()) })
                StatXl("${data.follows}", "追更", onClick = { a.open(FavoritesRoute(followOnly = true)) })
            }
            CatalogueRow(Icons.Rounded.Dashboard, "概览", selected = true) {}
            CatalogueRow(Icons.Rounded.AutoAwesome, "myHarness", subtitle = "自带模型的设置 / 播放 / 找片助手", badge = "✦") { a.open(HarnessRoute) }
            CatalogueRow(Icons.Rounded.History, "观看历史", value = "${data.history.size}") { a.open(HistoryRoute) }
            CatalogueRow(Icons.Rounded.Bookmarks, "收藏", value = "${data.collects.size}") { a.open(FavoritesRoute()) }
            CatalogueRow(Icons.Rounded.NotificationsActive, "追更", badge = data.updates.takeIf { it > 0 }?.toString(), value = if (data.updates == 0) "${data.follows}" else null) {
                a.open(FavoritesRoute(followOnly = true))
            }
            CatalogueRow(Icons.Rounded.Download, "下载", value = "${data.running.size.takeIf { it > 0 } ?: data.tasks.size}") { a.open(DownloadsRoute) }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = c.outlineVariant.copy(alpha = .35f))
            CatalogueRow(
                icon = null, title = "片源",
                subtitle = info.siteName?.let { listOfNotNull(it, info.lineName).joinToString(" · ") } ?: "还没有片源",
                value = info.site?.health?.let { latencyText(it.latencyMs, !it.ok) },
                leading = {
                    if (info.siteKey != null) SiteAvatar(info.siteName.orEmpty(), info.siteKey, 28.dp, image = info.logo, kind = info.site?.kind)
                    else Icon(Icons.Rounded.Inventory2, null, Modifier.size(24.dp), tint = c.onSurfaceVariant)
                },
                dot = healthColor(info.site?.health),
                onClick = a.sourcePage,
            )
            CatalogueRow(Icons.Rounded.Hub, "源中心") { a.open(SourcesRoute) }
            CatalogueRow(Icons.Rounded.Extension, "扩展", subtitle = "Conflux 扩展包、订阅与小组件") { a.open(ConfluxRoute) }
            CatalogueRow(Icons.Rounded.CloudSync, "网盘与配置中心", subtitle = "夸克、UC、百度、阿里云盘等账号") { a.open(NetdiskRoute) }
            CatalogueRow(Icons.Rounded.Storage, "本机数据") { a.open(LocalDataRoute) }
            CatalogueRow(Icons.Rounded.BugReport, "帮助与反馈") { a.open(FeedbackRoute) }
            CatalogueRow(Icons.Rounded.Settings, "设置") { a.settings() }
            CatalogueRow(Icons.Rounded.Info, "关于 myBox", badge = if (appUpdate) "新" else null) { a.open(SettingsRoute(group = "about")) }
            CatalogueRow(Icons.Rounded.Gavel, "开源许可") { a.open(LicensesRoute) }
        }
    }
}

/** 目录行（设计稿 `.b7-sli`）：52 dp 高、全圆角；选中项是 secondaryContainer。 */
@Composable
private fun CatalogueRow(
    icon: ImageVector?,
    title: String,
    subtitle: String? = null,
    value: String? = null,
    badge: String? = null,
    selected: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    dot: Color? = null,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(26.dp)
    Surface(
        onClick = onClick, shape = shape,
        color = if (selected) c.secondaryContainer else Color.Transparent,
        contentColor = if (selected) c.onSecondaryContainer else c.onSurface,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).tvFocus(shape, 1.02f),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (leading != null) Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) { leading() }
            else if (icon != null) Icon(icon, null, Modifier.size(24.dp), tint = if (selected) c.onSecondaryContainer else c.onSurfaceVariant)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 22.sp), fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (dot != null) Box(Modifier.size(8.dp).background(dot, CircleShape))
            if (badge != null) Badge(containerColor = c.error, contentColor = c.onError) { Text(badge, modifier = Modifier.padding(horizontal = 2.dp)) }
            if (value != null) Text(value, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp), color = c.onSurfaceVariant, maxLines = 1)
        }
    }
}

// ------------------------------------------------------------------ 电视

/**
 * 电视「我的」：保持原来的不透明布局（设计稿 S14 电视：「我的」是侧栏一级入口，第一项是片源，
 * 按确认打开全屏切源面板）；配置公告放在最上面。
 */
@Composable
private fun MineTv(
    container: AppContainer,
    info: SourceInfo,
    notices: List<String>,
    appUpdate: Boolean,
    a: MineActions,
    snackbar: SnackbarHostState,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("我的") },
                actions = { IconButton(onClick = a.settings, modifier = Modifier.tvFocus(CircleShape)) { Icon(Icons.Rounded.Settings, "设置") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (notices.isNotEmpty()) item { NoticeGlassCard(notices, a.noticeNever, a.noticeClose) }
            item { VodMineSection(container, a.open, top = { TvSourceEntry(info, onClick = a.switchPanel) }) }
            item {
                Card {
                    TvNavRow(Icons.Rounded.AutoAwesome, "myHarness", "✦ 接入自己的 LLM：查设置、播放诊断、看记录与找片") { a.open(HarnessRoute) }
                }
            }
            item { RemoteMineSection(container, a.open) }
            item {
                Card {
                    TvNavRow(Icons.Rounded.Inventory2, "配置管理", "添加、切换 TVBox 配置和多仓") { a.open(SourcesRoute) }
                    TvNavRow(Icons.Rounded.CloudSync, "网盘与配置中心", "夸克、UC、百度、阿里云盘等账号扫码登录") { a.open(NetdiskRoute) }
                    TvNavRow(Icons.Rounded.Extension, "扩展", "Conflux 扩展包、订阅与小组件") { a.open(ConfluxRoute) }
                    TvNavRow(Icons.Rounded.Settings, "设置", "播放、直播、外观、网络、数据与同步") { a.settings() }
                }
            }
            item {
                Card {
                    TvNavRow(
                        Icons.Rounded.Info, "关于 myBox",
                        if (appUpdate) "有新版本可以更新" else "版本 ${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）",
                        badge = appUpdate,
                    ) { a.open(SettingsRoute(group = "about")) }
                    TvNavRow(Icons.Rounded.Gavel, "开源许可与第三方声明", "myBox 以 AGPL-3.0 开源") { a.open(LicensesRoute) }
                }
            }
        }
    }
}

@Composable
private fun TvNavRow(icon: ImageVector, title: String, subtitle: String? = null, badge: Boolean = false, onClick: () -> Unit) {
    ListItem(
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (badge) Badge { Text("新") }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.tvFocus(RoundedCornerShape(12.dp)).clickable(onClick = onClick),
    )
}

// ---------------------------------------------------------------- 开源许可

@Serializable
private data class Notices(val project: ProjectNotice, val libraries: List<LibraryNotice> = emptyList())

@Serializable
private data class ProjectNotice(
    val name: String, val license: String, val licenseFile: String,
    val source: String = SOURCE_URL, val copyright: String = "",
)

@Serializable
private data class LibraryNotice(
    val name: String, val artifacts: List<String> = emptyList(), val version: String = "",
    val license: String, val licenseFile: String, val url: String = "", val copyright: String = "",
)

private val noticeJson = Json { ignoreUnknownKeys = true }

/** 开源许可与第三方声明（设计稿 S22）：品牌色网格作幕布，本项目一张玻璃面板，第三方组件连成一张长面板。 */
@Composable
fun LicensesScreen(open: (NavKey) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val notices by produceState<Notices?>(null) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open("licenses/notices.json").use { noticeJson.decodeFromString(Notices.serializer(), it.reader().readText()) }
            }.getOrNull()
        }
    }
    AmbientScaffold(title = "开源许可", subtitle = "myBox 以 AGPL-3.0 开源", back = back) { padding ->
        val n = notices
        if (n == null) {
            LoadingBox(Modifier.padding(padding))
            return@AmbientScaffold
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 32.dp,
            ),
        ) {
            item {
                GlassPanel {
                    PanelRow(
                        "${n.project.name} · ${n.project.license}",
                        subtitle = listOf(n.project.copyright, "依据 GNU Affero 通用公共许可证第 3 版发布，不附带任何担保。源代码：${n.project.source}")
                            .filter(String::isNotBlank).joinToString("\n"),
                        onClick = { open(LicenseTextRoute("GNU AGPL-3.0", n.project.licenseFile)) },
                    )
                    Text(
                        "通过网络向他人提供修改版时，须同时提供对应的源代码。",
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
                    )
                }
            }
            item { GroupLabel("第三方组件（${n.libraries.size}）") }
            itemsIndexed(n.libraries, key = { _, lib -> lib.name }) { i, lib ->
                Column(Modifier.glassSegment(i, n.libraries.size)) {
                    if (i > 0) PanelDivider(inset = false)
                    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                        PanelRow(
                            if (lib.version.isBlank()) lib.name else "${lib.name} ${lib.version}",
                            subtitle = listOf(lib.license, lib.copyright).filter { it.isNotBlank() }.joinToString(" · "),
                            onClick = { open(LicenseTextRoute(lib.name, lib.licenseFile)) },
                        )
                    }
                }
            }
        }
    }
}

/** 许可证全文：等宽小字放在一张玻璃面板里，可以选中复制。 */
@Composable
fun LicenseTextScreen(route: LicenseTextRoute, back: () -> Unit) {
    val context = LocalContext.current
    val text by produceState<String?>(null, route.file) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.assets.open("licenses/${route.file}").use { it.reader().readText() } }.getOrElse { "找不到许可证文本：${route.file}" }
        }
    }
    AmbientScaffold(title = route.title, back = back) { padding ->
        val t = text
        if (t == null) {
            LoadingBox(Modifier.padding(padding))
            return@AmbientScaffold
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 32.dp),
        ) {
            GlassPanel {
                SelectionContainer {
                    Text(
                        t, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 18.sp),
                        modifier = Modifier.padding(20.dp),
                    )
                }
            }
        }
    }
}
