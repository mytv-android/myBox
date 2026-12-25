package com.github.mytv.box.ui.mine

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AltRoute
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.ui.components.AmbientScaffold
import com.github.mytv.box.ui.components.GlassIconButton
import com.github.mytv.box.ui.components.GlassPanel
import com.github.mytv.box.ui.components.PanelDivider
import com.github.mytv.box.ui.components.PanelRow
import com.github.mytv.box.ui.navigation.AddSourceRoute
import com.github.mytv.box.ui.navigation.SourcesRoute
import com.github.mytv.box.ui.scan.QrScanRoute
import com.github.mytv.box.ui.theme.AmbientShade
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.vod.SiteAvatar
import com.github.mytv.box.ui.vod.latencyText
import com.github.mytv.box.ui.vod.linesSummary
import com.github.mytv.box.ui.vod.orderLines
import com.github.mytv.box.ui.vod.speedTestSites
import kotlinx.coroutines.launch

/**
 * 我的 › 片源（设计稿 S04 手机第二屏）：大标题「片源」，当前片源的玻璃卡片与最近站点；
 * 「点播」分组里选仓库与线路、打开全部站点；「直播与管理」分组进直播源、源中心与添加配置。
 * 右上角是全部测速与扫码添加。切换后 4 秒内可撤销。仓库、线路、站点的切换与测速和切源面板走同一套逻辑。
 */
@Composable
fun SourceSettingsScreen(container: AppContainer, open: (NavKey) -> Unit, switchTo: (NavKey) -> Unit, back: () -> Unit) {
    val info = rememberSourceInfo(container)
    val history by container.history.observe().collectAsStateWithLifecycle(emptyList())
    val userLives by container.userLives.lives.collectAsStateWithLifecycle(emptyList())
    val pushedLives by container.liveApi.lives.collectAsStateWithLifecycle(null)
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    /** null = 面板关着；false = 点播页签；true = 直播页签。 */
    var panel by remember { mutableStateOf<Boolean?>(null) }
    var reposOpen by rememberSaveable { mutableStateOf(false) }
    var linesOpen by rememberSaveable { mutableStateOf(false) }

    val ready = info.ready
    val entries = info.dir.entries.filter { !it.hidden }
    val liveCount = (pushedLives ?: ready?.config?.lives.orEmpty()).count { it.url.isNotBlank() || it.groups != null || it.api != null } + userLives.size
    val lines = orderLines(info.lines, info.lineHealth)
    val testingLines = remember { mutableStateOf(false) }

    fun switchSite(key: String) = switchSiteWithUndo(container, scope, snackbar, key, info.siteKey)
    fun testLines() {
        if (info.lines.isEmpty() || testingLines.value) return
        testingLines.value = true
        scope.launch {
            try { container.sources.testLines(info.lines) } finally { testingLines.value = false }
        }
    }
    fun speedAll() {
        val list = info.dir.entries.filter { it.supported }
        speedTestSites(container, scope, info.dir.configKey, list)
        testLines()
        scope.launch { snackbar.showSnackbar(if (list.isEmpty()) "还没有可测速的站点" else "正在测速 ${list.size} 个站点") }
    }

    AmbientScaffold(
        title = "片源",
        subtitle = "换源只影响首页分类频道和站点推荐",
        back = back,
        ambient = history.firstOrNull()?.vodPic,
        shade = AmbientShade.Deep,
        actions = {
            GlassIconButton(Icons.Rounded.Speed, "全部测速", onClick = ::speedAll)
            Spacer(Modifier.width(8.dp))
            GlassIconButton(Icons.Rounded.QrCodeScanner, "扫码添加", onClick = { open(QrScanRoute) }, modifier = Modifier.padding(end = 12.dp))
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + Space.Section + 8.dp,
            ),
        ) {
            item {
                SourceCard(
                    info, label = "当前 · 点播",
                    onSwitch = { panel = false }, onRecent = ::switchSite, onAdd = { open(AddSourceRoute()) },
                )
            }
            item { GroupLabel("点播") }
            item {
                GlassPanel {
                    val repoSummary = info.subName?.let { name ->
                        val n = info.metas[info.currentSub]?.siteCount?.takeIf { it > 0 } ?: entries.size.takeIf { it > 0 }
                        if (n != null) "$name，$n 个站点" else name
                    } ?: if (info.subs.isEmpty()) "还没有添加配置" else "${info.subs.size} 个仓库"
                    PanelRow(
                        "仓库", icon = Icons.Rounded.Hub, subtitle = repoSummary, chevron = false,
                        trailing = { ExpandIcon(reposOpen) },
                        onClick = { reposOpen = !reposOpen },
                    )
                    AnimatedVisibility(reposOpen) {
                        androidx.compose.foundation.layout.Column {
                            info.subs.forEach { sub ->
                                val current = sub.url == info.currentSub
                                val count = info.metas[sub.url]?.siteCount?.takeIf { it > 0 }?.let { "$it 个站点" } ?: "未加载"
                                PanelDivider()
                                PanelRow(
                                    sub.name, subtitle = count, chevron = false,
                                    icon = null,
                                    trailing = {
                                        if (current) Icon(Icons.Rounded.CheckCircle, "正在使用", tint = MaterialTheme.colorScheme.primary)
                                        else SiteAvatar(sub.name, sub.url, 28.dp)
                                    },
                                    onClick = { if (!current) container.sources.select(sub) },
                                    modifier = Modifier.padding(start = 42.dp),
                                )
                            }
                            PanelDivider()
                            PanelRow("添加配置", icon = Icons.Rounded.Add, subtitle = "输入地址、扫码或接收推送", onClick = { open(AddSourceRoute()) })
                        }
                    }
                    if (info.lines.isNotEmpty()) {
                        PanelDivider()
                        PanelRow(
                            "线路", icon = Icons.Rounded.AltRoute, subtitle = linesSummary(info.lines, info.lineHealth), chevron = false,
                            trailing = { ExpandIcon(linesOpen) },
                            onClick = { linesOpen = !linesOpen },
                        )
                        AnimatedVisibility(linesOpen) {
                            androidx.compose.foundation.layout.Column {
                                // 超时线路沉底但仍可选（设计稿 S04 标注 3）
                                lines.forEach { line ->
                                    val h = info.lineHealth[line.url]
                                    val current = line.url == info.currentLine
                                    PanelDivider()
                                    PanelRow(
                                        line.name,
                                        value = h?.let { latencyText(it.latencyMs, !it.ok) },
                                        chevron = false,
                                        trailing = {
                                            if (current) {
                                                Icon(Icons.Rounded.CheckCircle, "当前线路", tint = MaterialTheme.colorScheme.primary)
                                            } else {
                                                healthColor(h)?.let { dot -> Box(Modifier.size(10.dp).background(dot, CircleShape)) }
                                            }
                                        },
                                        onClick = {
                                            if (!current) info.subs.firstOrNull { it.url == info.currentSub }?.let { container.sources.selectLine(it, line) }
                                        },
                                        modifier = Modifier.padding(start = 42.dp),
                                    )
                                }
                                PanelDivider()
                                PanelRow(
                                    if (testingLines.value) "正在测速…" else "线路测速", icon = Icons.Rounded.Speed, chevron = false,
                                    trailing = { if (testingLines.value) LoadingIndicator(Modifier.size(24.dp)) },
                                    onClick = ::testLines,
                                )
                            }
                        }
                    }
                    PanelDivider()
                    PanelRow(
                        "全部站点", icon = Icons.Rounded.Apps,
                        subtitle = if (entries.isEmpty()) "配置加载后列出站点" else "${entries.size} 个站点，${entries.count { it.searchable }} 个可搜索",
                        onClick = { panel = false },
                    )
                }
            }
            item { GroupLabel("直播与管理") }
            item {
                GlassPanel {
                    PanelRow("直播源", icon = Icons.Rounded.LiveTv, value = if (liveCount > 0) "$liveCount 个" else "未配置", onClick = { panel = true })
                    PanelDivider()
                    PanelRow("源中心", icon = Icons.Rounded.Tune, value = "${info.subs.size} 个来源", onClick = { open(SourcesRoute) })
                    PanelDivider()
                    PanelRow("添加配置", icon = Icons.Rounded.Add, subtitle = "输入地址、扫码或接收推送", onClick = { open(AddSourceRoute()) })
                }
            }
        }
    }

    panel?.let { live ->
        MineSourcePanel(container, open, switchTo, onSite = ::switchSite, onDismiss = { panel = null }, startLive = live)
    }
}

@Composable
private fun ExpandIcon(expanded: Boolean) {
    Icon(
        if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
        if (expanded) "收起" else "展开",
        Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
