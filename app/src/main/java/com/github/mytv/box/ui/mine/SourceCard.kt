package com.github.mytv.box.ui.mine

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.data.Subscription
import com.github.mytv.box.tvbox.Depot
import com.github.mytv.box.ui.navigation.AddSourceRoute
import com.github.mytv.box.ui.navigation.LiveRoute
import com.github.mytv.box.ui.navigation.SourcesRoute
import com.github.mytv.box.ui.scan.QrScanRoute
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.PanelShape
import com.github.mytv.box.ui.theme.glass
import com.github.mytv.box.ui.vod.SiteAvatar
import com.github.mytv.box.ui.vod.SourceSwitchPanel
import com.github.mytv.box.ui.vod.latencyText
import com.github.mytv.box.ui.vod.recentSites
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.vod.SiteDirectoryState
import com.github.mytv.box.vod.SiteEntry
import com.github.mytv.box.vod.db.ConfigMeta
import com.github.mytv.box.vod.db.Health
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** 片源卡片与「我的 › 片源」页要的数据（设计稿 S14 标注 2 / S04 标注 8）。 */
data class SourceInfo(
    val state: ConfigState,
    val subs: List<Subscription>,
    /** 当前仓库（订阅）地址。 */
    val currentSub: String?,
    /** 当前线路地址（多仓订阅时与 [currentSub] 不同）。 */
    val currentLine: String?,
    val lines: List<Depot>,
    val lineHealth: Map<String, Health>,
    val metas: Map<String, ConfigMeta>,
    val dir: SiteDirectoryState,
    /** 当前站点在站点目录里的条目；配置没加载好时为空。 */
    val site: SiteEntry?,
    val siteName: String?,
    val siteKey: String?,
    val logo: String?,
    /** 最近用过的 3 个站点（当前站点在前）。 */
    val recent: List<SiteEntry>,
) {
    val ready: ConfigState.Ready? get() = state as? ConfigState.Ready
    val subName: String? get() = subs.firstOrNull { it.url == currentSub }?.name
    val lineName: String? get() = lines.firstOrNull { it.url == currentLine }?.name

    /** 「星河仓 · 线路一 · 86 ms」。 */
    val detail: String
        get() = listOfNotNull(
            subName,
            lineName,
            site?.health?.let { h -> latencyText(h.latencyMs, !h.ok).takeIf(String::isNotEmpty) },
        ).joinToString(" · ")
}

@Composable
fun rememberSourceInfo(container: AppContainer): SourceInfo {
    val state by container.sources.state.collectAsStateWithLifecycle()
    val subs by container.sources.subscriptions.collectAsStateWithLifecycle(emptyList())
    val activeSub by container.sources.activeSubscription.collectAsStateWithLifecycle(null)
    val activeSite by container.sources.activeSiteKey.collectAsStateWithLifecycle(null)
    val metas by container.sources.metas.collectAsStateWithLifecycle(emptyMap())
    val lineHealth by container.sources.lineHealth.collectAsStateWithLifecycle(emptyMap())
    val dir by container.sites.collectAsStateWithLifecycle()
    val recentKeys by container.vodPrefs.recentSites.collectAsStateWithLifecycle(emptyList())
    val ready = state as? ConfigState.Ready
    val site = ready?.let { container.sources.pickSite(it.config, activeSite) }
    val entry = site?.let { s -> dir.entries.firstOrNull { it.key == s.key } }
    return SourceInfo(
        state = state, subs = subs,
        currentSub = ready?.subscriptionUrl ?: activeSub,
        currentLine = ready?.url,
        lines = ready?.lines.orEmpty(),
        lineHealth = lineHealth, metas = metas, dir = dir,
        site = entry, siteName = site?.name, siteKey = site?.key, logo = ready?.config?.logo,
        recent = recentSites(dir.entries, recentKeys, site?.key),
    )
}

/**
 * 切站点，并在 [snackbar] 上给 4 秒撤销（设计稿 S04 标注 9）：「已切换到『长风资源』，首页已刷新」。
 * 撤销回到上一个站点；首页各分类频道的滚动位置由首页自己的站点快照恢复。
 */
fun switchSiteWithUndo(container: AppContainer, scope: CoroutineScope, snackbar: SnackbarHostState, key: String, previous: String?) {
    if (key == previous) return
    scope.launch {
        container.sources.setActiveSite(key)
        val name = container.sites.value.entries.firstOrNull { it.key == key }?.site?.name ?: key
        if (previous == null) return@launch
        snackbar.currentSnackbarData?.dismiss()
        val r = snackbar.showSnackbar("已切换到「$name」，首页已刷新", actionLabel = "撤销", duration = SnackbarDuration.Short)
        if (r == SnackbarResult.ActionPerformed) container.sources.setActiveSite(previous)
    }
}

/**
 * 从「我的」打开切源面板（设计稿 S04）：手机是厚玻璃底部面板，平板三栏，电视全屏。
 * [startLive] 时停在「直播」页签；选中直播源后切到直播页。
 */
@Composable
fun MineSourcePanel(
    container: AppContainer,
    open: (NavKey) -> Unit,
    switchTo: (NavKey) -> Unit,
    onSite: (String) -> Unit,
    onDismiss: () -> Unit,
    startLive: Boolean = false,
) {
    SourceSwitchPanel(
        container, onDismiss = onDismiss,
        onSite = onSite,
        onManage = { open(SourcesRoute) },
        onAdd = { open(AddSourceRoute()) },
        startLive = startLive,
        onLive = { index -> container.live.rememberLiveIndex(index); switchTo(LiveRoute) },
        onScan = { open(QrScanRoute) },
    )
}

/** 测速圆点的颜色：成功绿色，超过 1 秒琥珀色，失败红色（设计稿 `.dot-ok / .dot-warn / .dot-bad`）。 */
@Composable
fun healthColor(health: Health?): Color? = when {
    health == null -> null
    !health.ok -> MaterialTheme.colorScheme.error
    health.latencyMs > 1000 -> Color(0xFFE0A030)
    else -> Color(0xFF3FB26B)
}

/**
 * 片源卡片（设计稿 S14 `.src-card.glass`）：站点头像 52 dp、「片源 · 点播」、站点名 19 sp、
 * 「仓库 · 线路 · 延迟」带测速点；右边 tonal「切换」打开切源面板。下面一行是最近用过的站点，点一下直接切换。
 * 点卡片其余部分进入「我的 › 片源」（[onOpen] 为空时卡片本身不可点）。
 */
@Composable
fun SourceCard(
    info: SourceInfo,
    onSwitch: () -> Unit,
    onRecent: (String) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
    label: String = "片源 · 点播",
    onOpen: (() -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    val noSource = info.subs.isEmpty() && info.ready == null
    CompositionLocalProvider(LocalContentColor provides c.onSurface) {
        Column(
            modifier.fillMaxWidth()
                .then(if (onOpen != null) Modifier.tvFocus(PanelShape, 1.02f) else Modifier)
                .glass(PanelShape)
                .then(if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier)
                .padding(start = 18.dp, end = 16.dp, top = 16.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (info.siteKey != null) {
                    SiteAvatar(
                        name = info.siteName.orEmpty(), key = info.siteKey, size = 52.dp, image = info.logo,
                        kind = info.site?.kind,
                    )
                } else {
                    Box(Modifier.size(52.dp).background(c.surfaceContainerHighest.copy(alpha = .6f), RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Inventory2, null, tint = c.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(label, style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, letterSpacing = .4.sp), color = c.onSurfaceVariant)
                    val (title, sub) = when {
                        noSource -> "还没有片源" to "添加一个 TVBox 配置就能看片"
                        info.state is ConfigState.Loading -> (info.subName ?: "正在加载配置") to "正在加载…"
                        info.state is ConfigState.Failed -> (info.subName ?: "配置加载失败") to "加载失败，点「切换」换个仓库或线路"
                        info.siteName == null -> (info.subName ?: "片源") to "选一个仓库开始"
                        else -> info.siteName to info.detail
                    }
                    Text(
                        title, style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, lineHeight = 26.sp),
                        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        healthColor(info.site?.health)?.takeIf { info.siteName != null }?.let { dot ->
                            Box(Modifier.size(8.dp).background(dot, CircleShape))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            sub, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                            color = if (info.state is ConfigState.Failed) c.error else c.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(
                    onClick = if (noSource) onAdd else onSwitch,
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    modifier = Modifier.height(40.dp).tvFocus(RoundedCornerShape(50)),
                ) {
                    Icon(if (noSource) Icons.Rounded.Add else Icons.Rounded.SwapHoriz, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (noSource) "添加" else "切换")
                }
            }
            if (info.recent.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("最近", style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp), color = c.onSurfaceVariant, modifier = Modifier.padding(end = 2.dp))
                    info.recent.forEach { e -> RecentSiteChip(e, e.key == info.siteKey) { onRecent(e.key) } }
                }
            }
        }
    }
}

/** 最近站点 Chip（设计稿 `.sc-chip`）：小号形状头像 + 名称；当前站点用容器色标出。 */
@Composable
private fun RecentSiteChip(e: SiteEntry, current: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val tv = LocalIsTv.current
    Surface(
        onClick = onClick, shape = CircleShape,
        color = when {
            current -> c.secondaryContainer
            tv -> c.surfaceContainerHighest
            else -> c.surfaceContainerHighest.copy(alpha = .5f)
        },
        contentColor = if (current) c.onSecondaryContainer else c.onSurface,
        modifier = Modifier.height(34.dp).tvFocus(CircleShape)
            .semantics(mergeDescendants = true) { contentDescription = if (current) "当前站点 ${e.site.name}" else "切换到 ${e.site.name}" },
    ) {
        Row(Modifier.padding(start = 5.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            SiteAvatar(e.site.name, e.key, 24.dp, kind = e.kind)
            Spacer(Modifier.width(6.dp))
            Text(e.site.name, style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp), fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

/**
 * 电视「我的」最上面的片源入口（设计稿 S14：电视上「我的」的第一项是片源，按确认打开全屏切源面板）。
 * 不透明，焦点放大与其它入口一致。
 */
@Composable
fun TvSourceEntry(info: SourceInfo, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    Surface(
        onClick = onClick, shape = shape, color = c.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth().tvFocus(shape, 1.03f)
            .semantics(mergeDescendants = true) { contentDescription = "片源 ${info.siteName.orEmpty()}，打开切源面板" },
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (info.siteKey != null) {
                SiteAvatar(info.siteName.orEmpty(), info.siteKey, 40.dp, image = info.logo, kind = info.site?.kind)
            } else {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Inventory2, null, tint = c.primary) }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("片源", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                Text(info.siteName ?: info.subName ?: "还没有片源", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (info.detail.isNotEmpty()) {
                    Text(info.detail, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            healthColor(info.site?.health)?.let { dot -> Box(Modifier.size(10.dp).background(dot, CircleShape)) }
        }
    }
}

