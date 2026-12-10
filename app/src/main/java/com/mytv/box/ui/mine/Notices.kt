package com.mytv.box.ui.mine

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mytv.box.AppContainer
import com.mytv.box.data.ConfigState
import com.mytv.box.data.db.VodCollect
import com.mytv.box.ui.components.GlassPanel
import com.mytv.box.ui.components.PanelDivider
import com.mytv.box.ui.components.PanelRow
import com.mytv.box.ui.theme.LocalIsTv
import com.mytv.box.ui.theme.SectionTitleStyle
import com.mytv.box.ui.vod.tvFocus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/*
 * 配置公告（`notice`）与「我的」右上角的铃铛（设计稿 S14 标注 1）：v0.7 起首页海报上不再放公告，
 * 公告与追更更新都收进「我的」，有未读时底部「我的」出红点。「不再提示」按内容指纹记住，内容变了会重新出现（S20）。
 */

/** 公告内容的指纹：内容 hashCode + 长度，与首页原来的算法一致，以前点过的「不再提示」继续有效。 */
fun noticeHash(text: String): String = text.hashCode().toUInt().toString(16) + ":" + text.length

/** 这次打开 App 期间点过「关闭」的公告指纹：只在本次运行里不再出现，下次启动仍会提示。 */
private val closedNotice = MutableStateFlow<String?>(null)

/** 还没关掉的配置公告，多行拆成多条；没有公告或已关掉时为空列表。 */
fun pendingNotices(container: AppContainer): Flow<List<String>> =
    combine(container.sources.state, container.vodPrefs.dismissedNotice, closedNotice) { s, dismissed, closed ->
        val raw = (s as? ConfigState.Ready)?.config?.notice ?: return@combine emptyList()
        val text = raw.trim()
        if (text.isEmpty()) return@combine emptyList()
        // 旧版本按未去空白的原文记指纹，两种都认
        val hashes = setOf(noticeHash(text), noticeHash(raw))
        if (dismissed in hashes || closed in hashes) emptyList() else text.lines().map(String::trim).filter(String::isNotEmpty)
    }.distinctUntilChanged()

/** 关掉当前公告；[never] 为真时写入「不再提示」，否则只在本次运行里隐藏。 */
fun closeNotice(container: AppContainer, scope: CoroutineScope, never: Boolean) {
    val raw = (container.sources.state.value as? ConfigState.Ready)?.config?.notice ?: return
    val hash = noticeHash(raw.trim())
    closedNotice.value = hash
    if (never) scope.launch { container.vodPrefs.dismissNotice(hash) }
}

/**
 * 「我的」页里的公告卡片：玻璃面板，喇叭图标 + 全文，底部「不再提示」「关闭」（设计稿 S14 / S20）。
 * 电视上玻璃退成实心面板。
 */
@Composable
fun NoticeGlassCard(notices: List<String>, onNever: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    if (notices.isEmpty()) return
    val c = MaterialTheme.colorScheme
    GlassPanel(modifier) {
        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Rounded.Campaign, null, Modifier.size(24.dp), tint = c.primary)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("配置公告", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                notices.forEach { line ->
                    Text(line, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 22.sp), color = c.onSurfaceVariant)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onNever, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("不再提示") }
            TextButton(onClick = onClose, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("关闭") }
        }
    }
}

/**
 * 铃铛里的消息（设计稿 S14 标注 1 / 5）：配置公告、追更更新、应用新版本，放在一张厚玻璃底部面板里。
 * 追更只在打开 App 时以角标提示，不发系统通知。
 */
@Composable
fun MessagesSheet(
    notices: List<String>,
    updates: List<VodCollect>,
    appUpdate: Boolean,
    onNever: () -> Unit,
    onClose: () -> Unit,
    onUpdate: (VodCollect) -> Unit,
    onAllUpdates: () -> Unit,
    onAppUpdate: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val tv = LocalIsTv.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = if (tv) c.surfaceContainer else sheetGlassColor(),
        scrimColor = Color.Black.copy(alpha = .36f),
    ) {
        LazyColumn(Modifier.fillMaxWidth().fillMaxHeight(.8f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp)) {
            item {
                Text("消息", style = SectionTitleStyle.copy(fontSize = 26.sp, lineHeight = 32.sp), modifier = Modifier.padding(start = 8.dp, bottom = 16.dp))
            }
            val empty = notices.isEmpty() && updates.isEmpty() && !appUpdate
            if (empty) item {
                Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.NotificationsNone, null, Modifier.size(40.dp), tint = c.onSurfaceVariant)
                    Spacer(Modifier.size(12.dp))
                    Text("没有新消息", style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
                }
            }
            if (notices.isNotEmpty()) item { NoticeGlassCard(notices, onNever, onClose, Modifier.padding(bottom = 16.dp)) }
            if (appUpdate) item {
                GlassPanel(Modifier.padding(bottom = 16.dp)) {
                    PanelRow("myBox 有新版本", icon = Icons.Rounded.SystemUpdate, subtitle = "打开「关于」查看更新内容并安装", onClick = onAppUpdate)
                }
            }
            if (updates.isNotEmpty()) {
                item { GroupLabel("追更：${updates.size} 部有更新", Modifier.padding(top = 0.dp)) }
                item {
                    GlassPanel {
                        updates.forEachIndexed { i, col ->
                            if (i > 0) PanelDivider(inset = false)
                            UpdateMessageRow(col) { onUpdate(col) }
                        }
                        PanelDivider(inset = false)
                        PanelRow("管理追更", onClick = onAllUpdates)
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateMessageRow(col: VodCollect, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    PanelRow(
        col.name,
        subtitle = listOfNotNull(col.remarks?.takeIf(String::isNotBlank), col.siteName.takeIf(String::isNotBlank)).joinToString("，").ifEmpty { null },
        trailing = {
            Box(Modifier.width(36.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(c.surfaceContainerHighest)) {
                if (!col.pic.isNullOrBlank()) {
                    AsyncImage(col.pic, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(Icons.Rounded.Movie, null, Modifier.align(Alignment.Center).size(18.dp), tint = c.onSurfaceVariant)
                }
            }
        },
        badge = "新",
        onClick = onClick,
    )
}

/**
 * 底部面板的厚玻璃色（设计稿 2.2 浮层：底部面板用 thick）。面板在独立窗口里，Haze 取不到下面的内容，
 * 这里只铺 88% 的着色层，透出压暗后的页面。
 */
@Composable
fun sheetGlassColor(): Color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .88f)

