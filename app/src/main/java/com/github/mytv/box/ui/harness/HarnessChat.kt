package com.github.mytv.box.ui.harness

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.box.harness.AgentRegistry
import com.github.mytv.box.harness.DefaultAgents
import com.github.mytv.box.harness.HarnessApproval
import com.github.mytv.box.harness.HarnessChatState
import com.github.mytv.box.harness.HarnessItem
import com.github.mytv.box.harness.HarnessItemKind
import com.github.mytv.box.harness.HarnessSession
import com.github.mytv.box.harness.HarnessToolStatus
import com.github.mytv.box.harness.NextAction
import com.github.mytv.box.ui.components.GlassAlertDialog
import com.github.mytv.box.ui.components.GlassPanel
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.vod.tvFocus

fun agentIcon(id: String): ImageVector = when (id) {
    DefaultAgents.SCOUT -> Icons.Rounded.Search
    DefaultAgents.DOCTOR -> Icons.Rounded.Build
    DefaultAgents.SETTINGS -> Icons.Rounded.Settings
    DefaultAgents.INSIGHTS -> Icons.Rounded.BarChart
    DefaultAgents.LIBRARY -> Icons.Rounded.VideoLibrary
    else -> Icons.Rounded.AutoAwesome
}

private val STARTERS = listOf(
    "播放失败了，帮我看看原因" to "先读取播放快照和解析轨迹",
    "字幕总是慢半拍，怎么调" to "查找字幕偏移并预览修改",
    "最近看了什么" to "本地聚合观看记录",
    "帮我找一部电影" to "跨站点与媒体库找片",
    "媒体库有哪些待确认" to "体检媒体库与下载",
)

/** 对话时间线：欢迎页、用户 / 助手消息、工具卡片、可点击的下一步动作。 */
@Composable
fun HarnessChatList(
    chat: HarnessChatState,
    session: HarnessSession,
    onAction: (HarnessItem, NextAction) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    showWelcome: Boolean = true,
) {
    val listState = rememberLazyListState()
    val last = chat.items.lastOrNull()
    LaunchedEffect(
        chat.items.size,
        last?.text?.length,
        last?.reasoning?.length,
        last?.toolSummary,
        last?.streaming,
    ) {
        if (chat.items.isNotEmpty()) {
            // 滚到底部锚点：长 Markdown 回复（表格、代码块）要跟随增长显示到结尾
            runCatching { listState.scrollToItem(chat.items.size) }
        }
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (chat.items.isEmpty() && showWelcome) {
            item("welcome") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "有什么可以帮你？",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "myHarness 是你的应用内操作层：查设置、看播放问题、总结观看记录、跨源找片，再回到对应页面。模型接在你自己的端点上，凭据只保存在本机。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    STARTERS.forEach { (prompt, hint) ->
                        Surface(
                            onClick = { session.setDraft(prompt) },
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .55f),
                            modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(18.dp), 1.02f),
                        ) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                Column(Modifier.weight(1f)) {
                                    Text(prompt, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
        items(chat.items, key = { it.id }) { item ->
            HarnessItemRow(item, onAction)
        }
        if (chat.items.isNotEmpty()) {
            item("bottom-anchor") { Spacer(Modifier.height(1.dp)) }
        }
    }
}

@Composable
fun HarnessItemRow(item: HarnessItem, onAction: (HarnessItem, NextAction) -> Unit) {
    val tv = LocalIsTv.current
    when (item.kind) {
        HarnessItemKind.User -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Column(
                Modifier.widthIn(max = if (tv) 600.dp else 340.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (item.images.isNotEmpty()) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        item.images.forEach { ImageAttachmentThumb(it, Modifier.size(64.dp)) }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    SelectionContainer {
                        Text(
                            item.text,
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 22.sp),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        }

        HarnessItemKind.Assistant -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(28.dp)) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(15.dp)) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "myHarness${item.agentName?.let { " · $it" }.orEmpty()}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold,
                )
                if (item.reasoning.isNotBlank()) ReasoningBlock(item.reasoning, item.streaming && item.text.isBlank())
                if (item.text.isNotBlank()) {
                    SelectionContainer {
                        HarnessMarkdown(
                            text = item.text,
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 23.sp),
                            streaming = item.streaming,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                } else if (item.streaming) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp)
                        Text("正在思考…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        HarnessItemKind.Tool -> ToolCard(item, onAction)

        HarnessItemKind.Notice -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .72f)) {
                Text(
                    item.text,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
        }

        HarnessItemKind.Error -> Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.errorContainer.copy(alpha = .55f)).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
            Text(item.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
        }
    }
}

@Composable
private fun ReasoningBlock(text: String, thinking: Boolean) {
    var expanded by remember(text) { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .5f),
        modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(14.dp), 1.01f).clickable { expanded = !expanded },
    ) {
        Column(Modifier.padding(horizontal = 11.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (thinking) "思考中…" else if (expanded) "思考过程（点按收起）" else "思考过程（点按展开）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium,
                )
            }
            Text(
                text,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (expanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ToolCard(item: HarnessItem, onAction: (HarnessItem, NextAction) -> Unit) {
    val tv = LocalIsTv.current
    val shape = RoundedCornerShape(18.dp)
    val content: @Composable () -> Unit = {
        Column(Modifier.padding(horizontal = 13.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val icon = when {
                    item.toolName?.startsWith("settings") == true -> Icons.Rounded.Settings
                    item.toolName?.startsWith("playback") == true -> Icons.Rounded.Build
                    item.toolName?.startsWith("vod") == true || item.toolName?.startsWith("live") == true -> Icons.Rounded.Search
                    item.toolName?.startsWith("library") == true || item.toolName?.startsWith("favorites") == true -> Icons.Rounded.VideoLibrary
                    else -> Icons.Rounded.AutoAwesome
                }
                Icon(icon, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.weight(1f)) {
                    Text(
                        item.toolLabel ?: item.toolName ?: "工具",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    item.toolName?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                ToolStatusMark(item.toolStatus)
            }
            if (item.toolSummary.isNotBlank()) {
                Text(
                    item.toolSummary,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 19.sp),
                    color = if (item.toolStatus == HarnessToolStatus.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (item.nextActions.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    item.nextActions.forEach { action ->
                        when (action.type) {
                            "app.open" -> FilledTonalButton(
                                onClick = { onAction(item, action) },
                                modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(50)),
                            ) {
                                Text(action.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            "harness.undo_settings", "harness.undo_history" -> FilledTonalButton(
                                onClick = { onAction(item, action) },
                                modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(50)),
                            ) {
                                Icon(Icons.Rounded.Undo, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(action.label)
                            }
                        }
                    }
                }
            }
        }
    }
    if (tv) {
        Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) { content() }
    } else {
        GlassPanel(Modifier.fillMaxWidth().tvFocus(shape, 1.01f)) { content() }
    }
}

@Composable
private fun ToolStatusMark(status: HarnessToolStatus?) {
    when (status) {
        HarnessToolStatus.Running -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        HarnessToolStatus.PendingApproval -> Icon(Icons.Rounded.Lock, "等待确认", Modifier.size(17.dp), tint = MaterialTheme.colorScheme.primary)
        HarnessToolStatus.Completed -> Icon(Icons.Rounded.CheckCircle, "已完成", Modifier.size(17.dp), tint = MaterialTheme.colorScheme.primary)
        HarnessToolStatus.Failed -> Icon(Icons.Rounded.ErrorOutline, "失败", Modifier.size(17.dp), tint = MaterialTheme.colorScheme.error)
        null -> {}
    }
}

/** 写操作确认：手机使用厚玻璃对话框；电视使用整页焦点层，默认焦点停在「取消」，返回键等同拒绝。 */
@Composable
fun HarnessApprovalHost(
    approval: HarnessApproval?,
    session: HarnessSession,
    onOpenSettings: (() -> Unit)? = null,
) {
    if (approval == null) return
    val tv = LocalIsTv.current
    val isSettingsTool = approval.name.startsWith("settings.")
    if (tv) {
        val cancelFocus = remember(approval.callId) { FocusRequester() }
        LaunchedEffect(approval.callId) { runCatching { cancelFocus.requestFocus() } }
        BackHandler(enabled = true) { session.decline() }
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = .72f)).padding(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 8.dp,
                modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth(),
            ) {
                Column(Modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.Lock, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(approval.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    }
                    Text(approval.detail, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 24.sp))
                    if (isSettingsTool) {
                        Text(
                            "修改只影响当前设备；应用后可以在结果卡片撤销一次。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                        if (isSettingsTool && onOpenSettings != null) {
                            TextButton(
                                onClick = { session.decline(); onOpenSettings() },
                                modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                            ) { Text("打开设置") }
                        }
                        TextButton(
                            onClick = { session.decline() },
                            modifier = Modifier.focusRequester(cancelFocus).tvFocus(RoundedCornerShape(50)),
                        ) { Text("取消") }
                        Button(
                            onClick = { session.approve() },
                            modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                        ) { Text("允许一次") }
                    }
                    Text(
                        "高风险操作默认焦点在「取消」；按返回键同样视为拒绝。本次授权只执行这一项操作。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    } else {
        GlassAlertDialog(
            onDismissRequest = { session.decline() },
            icon = { Icon(Icons.Rounded.Lock, null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text(approval.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(approval.detail, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "本次授权只执行这一项操作，不会保存长期授权；模型不能伪造确认。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(onClick = { session.approve() }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("允许一次") }
            },
            dismissButton = {
                Row {
                    if (isSettingsTool && onOpenSettings != null) {
                        TextButton(onClick = { session.decline(); onOpenSettings() }) { Text("打开设置") }
                    }
                    TextButton(onClick = { session.decline() }) { Text("取消") }
                }
            },
        )
    }
}

/** 横向 Agent 选择条（手机 / 平板顶部）。 */
@Composable
fun HarnessAgentChips(currentId: String, enabled: Boolean, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val agents = remember { AgentRegistry().all }
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        agents.forEach { a ->
            val selected = a.id == currentId
            Surface(
                onClick = { if (enabled) onSelect(a.id) },
                enabled = enabled,
                shape = RoundedCornerShape(50),
                color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .55f),
                contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.tvFocus(RoundedCornerShape(50), 1.05f),
            ) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(agentIcon(a.id), null, Modifier.size(15.dp))
                    Text(a.name, style = MaterialTheme.typography.labelMedium, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
                }
            }
        }
    }
}
