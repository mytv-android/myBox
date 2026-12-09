package com.mytv.box.ui.vod

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mytv.box.AppContainer
import com.mytv.box.data.AutoChangeMode
import com.mytv.box.data.db.VodRecord
import com.mytv.box.tvbox.VodDetail
import com.mytv.box.ui.theme.LocalIsTv
import com.mytv.box.vod.CandidateOrder
import com.mytv.box.vod.CandidateSort
import com.mytv.box.vod.ChangeSourceState
import com.mytv.box.vod.SiteKind
import com.mytv.box.vod.SourceCandidate
import com.mytv.box.vod.TitleMatcher
import kotlinx.coroutines.launch

/**
 * 同名换源面板（设计稿 S09）：边搜边出，按最快 / 集数最多 / 画质最高排序；当前站点排最上面并弱化；
 * 推荐项用主色容器高亮并写明从哪接着播。名字相近的结果单独一组，点开先进详情确认。
 * 手机是底部面板；电视与平板展开是右侧面板。
 */
@Composable
fun ChangeSourceSheet(
    container: AppContainer,
    name: String,
    year: Int?,
    siteKey: String,
    vodId: String,
    current: VodDetail?,
    record: VodRecord?,
    onPlay: (SourceCandidate) -> Unit,
    onDetail: (SourceCandidate) -> Unit,
    onDismiss: () -> Unit,
) {
    var state by remember { mutableStateOf(ChangeSourceState()) }
    var refreshKey by remember { mutableIntStateOf(0) }
    LaunchedEffect(name, year, refreshKey) {
        container.changeSource.search(name, year, siteKey, vodId, current, refresh = refreshKey > 0).collect { state = it }
    }
    val tv = LocalIsTv.current
    val wide = widthClass() == WidthClass.Expanded
    val settings by container.playerSettings.settings.collectAsStateWithLifecycle(null)
    val scope = rememberCoroutineScope()
    val autoChange = settings?.autoChangeMode != AutoChangeMode.Off
    val content: @Composable () -> Unit = {
        ChangeSourceContent(
            state, name, year, record, current, onPlay, onDetail,
            autoChange = autoChange,
            onAutoChange = { on -> scope.launch { container.playerSettings.setAutoChangeMode(if (on) AutoChangeMode.Auto else AutoChangeMode.Off) } },
            onRefresh = { refreshKey++ },
        )
    }
    if (tv || wide) {
        Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .5f)), contentAlignment = Alignment.CenterEnd) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.width(440.dp).fillMaxHeight()) {
                    Box(Modifier.padding(vertical = if (tv) 27.dp else 16.dp)) { content() }
                }
            }
        }
    } else {
        ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) { content() }
    }
}

@Composable
private fun ChangeSourceContent(
    state: ChangeSourceState,
    name: String,
    year: Int?,
    record: VodRecord?,
    current: VodDetail?,
    onPlay: (SourceCandidate) -> Unit,
    onDetail: (SourceCandidate) -> Unit,
    autoChange: Boolean,
    onAutoChange: (Boolean) -> Unit,
    onRefresh: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val tv = LocalIsTv.current
    var sort by rememberSaveable { mutableStateOf(CandidateSort.Fastest) }
    var sameYear by rememberSaveable { mutableStateOf(false) }
    /** 电视：上键回到排序行；右键在面板里展开当前站点的线路。 */
    var focused by remember { mutableStateOf<SourceCandidate?>(null) }
    var expanded by remember { mutableStateOf<String?>(null) }
    val sortFocus = remember { FocusRequester() }
    val currentEpisodes = current?.lines?.maxOfOrNull { it.episodes.size } ?: 0
    val all = state.candidates.filter { !sameYear || year == null || it.year == null || it.year == year }
    val same = CandidateOrder.sort(all.filter { it.match == TitleMatcher.Match.SAME }, sort)
    val similar = all.filter { it.match == TitleMatcher.Match.SIMILAR }
    val recommended = CandidateOrder.recommended(same, currentEpisodes)
    val found = state.candidates.count { !it.isCurrent }
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // 挑一条线路：把选中的线路放到第一行，现有调用方（详情页 / 收藏）仍按第一条线路起播
    fun playLine(cand: SourceCandidate, lineFlag: String) {
        val detail = cand.detail ?: return
        val chosen = detail.lines.firstOrNull { it.flag == lineFlag } ?: return
        val reordered = cand.copy(detail = detail.copy(lines = listOf(chosen) + detail.lines.filter { it.flag != lineFlag }))
        onPlay(reordered)
    }
    LazyColumn(
        Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
            if (!tv || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (e.key) {
                Key.DirectionUp -> {
                    // 上键进入排序行（设计稿 S09「电视排序」）
                    if (focused != null) { runCatching { sortFocus.requestFocus() }; true } else false
                }
                Key.DirectionRight -> {
                    // 右键不离开面板，展开这个站点的线路
                    val f = focused
                    if (f?.detail?.lines?.isNotEmpty() == true) { expanded = "s#${f.site.key}#${f.item.vodId}"; true } else false
                }
                else -> false
            }
        },
        contentPadding = PaddingValues(bottom = 24.dp + navBottom),
    ) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("换源", style = MaterialTheme.typography.titleLarge)
                    Text("《$name》" + (year?.let { " $it" } ?: "") + "，按片名与年份匹配", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
                IconButton(onClick = onRefresh, enabled = !state.running) { Icon(Icons.Rounded.Refresh, "重新搜索") }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text(
                    if (state.running) "已问过 ${state.asked} / ${state.total} 个站点，找到 $found 个，还剩 ${state.total - state.asked} 个"
                    else "问过 ${state.total} 个站点，找到 $found 个",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (state.running) LinearWavyProgressIndicator(progress = { if (state.total == 0) 0f else state.asked.toFloat() / state.total }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 20.dp)) {
                items(CandidateSort.entries.toList()) { s ->
                    FilterChip(
                        selected = sort == s, onClick = { sort = s; focused = null }, label = { Text(s.label) },
                        leadingIcon = if (s == CandidateSort.Fastest) ({ Icon(Icons.Rounded.Bolt, null, Modifier.size(16.dp)) }) else null,
                        modifier = Modifier
                            .tvFocus(RoundedCornerShape(8.dp))
                            .onFocusChanged { if (it.isFocused) focused = null }
                            .then(if (s == CandidateSort.Fastest) Modifier.focusRequester(sortFocus) else Modifier),
                    )
                }
                item {
                    FilterChip(selected = sameYear, onClick = { sameYear = !sameYear; focused = null }, label = { Text("只看同年") }, leadingIcon = { Icon(Icons.Rounded.FilterAlt, null, Modifier.size(16.dp)) }, modifier = Modifier.tvFocus(RoundedCornerShape(8.dp)).onFocusChanged { if (it.isFocused) focused = null })
                }
            }
        }
        if (same.isNotEmpty()) item { Label("同名同年") }
        items(same, key = { "s#${it.site.key}#${it.item.vodId}" }) { cand ->
            val key = "s#${cand.site.key}#${cand.item.vodId}"
            CandidateRow(
                cand, cand == recommended, record, currentEpisodes,
                onClick = { if (!cand.isCurrent) onPlay(cand) },
                onFocused = { focused = cand },
                expanded = expanded == key,
                onLine = { flag -> playLine(cand, flag) },
            )
        }
        if (same.isEmpty() && !state.running) item {
            Text("其他站点没有找到同名同年的这部片。", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(20.dp))
        }
        if (state.running && same.size <= 1) item {
            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                LoadingIndicator(Modifier.size(28.dp)); Spacer(Modifier.width(10.dp)); Text("正在问其他站点…", color = c.onSurfaceVariant)
            }
        }
        if (similar.isNotEmpty()) {
            item { Label("名字相近，可能不是同一部") }
            items(similar, key = { "m#${it.site.key}#${it.item.vodId}" }) { cand ->
                Surface(onClick = { onDetail(cand) }, color = Color.Transparent, modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(12.dp), 1.02f)) {
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(cand.item.vodName, style = MaterialTheme.typography.titleSmall)
                            Text(listOfNotNull(cand.site.name, cand.item.vodYear, cand.item.vodRemarks).joinToString("，"), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                        }
                        Icon(Icons.Rounded.ChevronRight, null)
                    }
                }
            }
        }
        // 设计稿 S09：面板里直接开关「播放失败时自动换源」
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).tvFocus(RoundedCornerShape(12.dp)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("播放失败时自动换源", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (autoChange) "线路坏掉或连续卡顿时自动换到别的源" else "关闭时只在播放页提示，不自动切换",
                        style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = autoChange, onCheckedChange = onAutoChange)
            }
        }
        if (tv) item {
            Text(
                "上 排序　右 看它的线路　OK 换到这里　返回 关闭",
                Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant,
            )
        }
        item {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Rounded.Info, null, Modifier.size(18.dp), tint = c.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                Text(
                    (if (state.skipped > 0) "未开启快速搜索的 ${state.skipped} 个站点已跳过；" else "") +
                        "changeable 为 0 的站点不参与换源，网盘与媒体库也不参与。换源只影响这一部片，不会切走首页的当前站点。",
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp))
}

@Composable
private fun CandidateRow(
    cand: SourceCandidate,
    recommended: Boolean,
    record: VodRecord?,
    currentEpisodes: Int,
    onClick: () -> Unit,
    onFocused: () -> Unit = {},
    expanded: Boolean = false,
    onLine: (String) -> Unit = {},
) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)) {
        Surface(
            onClick = onClick, shape = shape,
            color = when {
                recommended -> c.primaryContainer
                else -> Color.Transparent
            },
            modifier = Modifier.fillMaxWidth().tvFocus(shape, 1.03f).alpha(if (cand.isCurrent) .6f else 1f)
                .onFocusChanged { if (it.isFocused) onFocused() },
        ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                SiteAvatar(cand.site.name, cand.site.key, 40.dp, health = if (cand.detailFailed) false else null)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(cand.site.name, style = MaterialTheme.typography.titleSmall, fontWeight = if (recommended) FontWeight.Bold else FontWeight.Medium)
                        Spacer(Modifier.width(6.dp))
                        KindBadge(SiteKind.of(cand.site))
                    }
                    Text(subtitle(cand, recommended, record, currentEpisodes), style = MaterialTheme.typography.bodySmall, color = if (recommended) c.onPrimaryContainer else c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                when {
                    cand.isCurrent -> Surface(color = c.surfaceContainerHighest, shape = RoundedCornerShape(6.dp)) {
                        Text("当前", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                    cand.detail == null && !cand.detailFailed && cand.match == TitleMatcher.Match.SAME -> LoadingIndicator(Modifier.size(22.dp))
                    else -> Text(latencyText(cand.latencyMs, false), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                }
            }
        }
        // 电视右键展开的线路：点一条直接换到这条线路（不离开面板）
        if (expanded) {
            val lines = cand.detail?.lines.orEmpty()
            Column(Modifier.padding(start = 56.dp, top = 4.dp, bottom = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (lines.isEmpty()) Text("线路还没拿到", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                lines.forEach { line ->
                    Surface(
                        onClick = { onLine(line.flag) }, shape = RoundedCornerShape(10.dp),
                        color = c.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(10.dp), 1.02f),
                    ) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(line.flag.ifBlank { "线路" }, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Text("${line.episodes.size} 集", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

private fun subtitle(cand: SourceCandidate, recommended: Boolean, record: VodRecord?, currentEpisodes: Int): String {
    if (cand.isCurrent) return "${cand.episodes} 集，${cand.lineCount} 条线路，当前正在用"
    if (cand.detailFailed) return "详情没拿到，可能已失效"
    val parts = ArrayList<String>()
    if (cand.episodes > 0) parts += "${cand.episodes} 集"
    if (cand.lineCount > 0) parts += "${cand.lineCount} 条线路"
    val q = cand.detail?.lines?.map { it.flag }?.filter { TitleMatcher.qualityScore(it) >= 3 }
    if (!q.isNullOrEmpty()) parts += q.take(2).joinToString(" 与 ")
    if (currentEpisodes > 0 && cand.episodes in 1 until currentEpisodes) parts += "比当前少 ${currentEpisodes - cand.episodes} 集"
    if (recommended && record != null) {
        val pos = if (record.positionMs > 0) " " + formatClock(record.positionMs) else ""
        parts += "从第 ${record.episodeIndex + 1} 集$pos 接着播"
    }
    return parts.joinToString("，").ifEmpty { cand.item.vodRemarks.orEmpty() }
}

/** 18:42 / 1:02:15。 */
fun formatClock(ms: Long): String {
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
