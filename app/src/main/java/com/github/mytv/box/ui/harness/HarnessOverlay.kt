package com.github.mytv.box.ui.harness

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.harness.HarnessChatState
import com.github.mytv.box.harness.HarnessItem
import com.github.mytv.box.harness.HarnessItemKind
import com.github.mytv.box.harness.HarnessManager
import com.github.mytv.box.harness.HarnessToolStatus
import com.github.mytv.box.ui.navigation.HarnessRoute
import com.github.mytv.box.ui.navigation.LivePlayerRoute
import com.github.mytv.box.ui.navigation.SettingsRoute
import com.github.mytv.box.ui.navigation.UrlPlayerRoute
import com.github.mytv.box.ui.navigation.VodPlayerRoute
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.vod.tvFocus
import kotlin.math.roundToInt

/**
 * 应用内全局悬浮入口（只在 myBox 自己的窗口里，不申请 SYSTEM_ALERT_WINDOW、不启动后台服务）：
 * - 手机 / 平板 / 折叠屏：可拖拽并自动吸附到左右边缘的圆形按钮，点开迷你面板，可展开到全屏同一会话；
 * - 电视：始终可用方向键聚焦的「✦ myHarness」屏幕按钮（有菜单键的遥控器仍保留原来的切源用途，不抢占）；
 *   播放页收起悬浮按钮，避免遮挡画面。
 */
@Composable
fun HarnessOverlayHost(
    container: AppContainer,
    open: (NavKey) -> Unit,
    top: NavKey?,
    bottomInset: Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    val manager = container.harness
    val prefs by manager.store.state.collectAsStateWithLifecycle()
    val chat by manager.session.state.collectAsStateWithLifecycle()
    val page by manager.pageContext.collectAsStateWithLifecycle()
    val tv = LocalIsTv.current
    var miniOpen by rememberSaveable { mutableStateOf(false) }
    var lastTop by remember { mutableStateOf(top) }
    LaunchedEffect(top) {
        if (top != lastTop) {
            lastTop = top
            miniOpen = false
        }
    }
    val visible = prefs.overlayEnabled && top !is HarnessRoute
    if (!visible) return
    val player = top is VodPlayerRoute || top is UrlPlayerRoute || top is LivePlayerRoute
    BackHandler(enabled = miniOpen && chat.approval == null) { miniOpen = false }

    val expand: () -> Unit = {
        miniOpen = false
        open(HarnessRoute)
    }
    val openProvidersFromMini: () -> Unit = {
        miniOpen = false
        manager.requestProviders()
        open(HarnessRoute)
    }

    Box(modifier.fillMaxSize()) {
        if (tv) {
            if (!player) {
                Surface(
                    onClick = { miniOpen = true },
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    tonalElevation = 6.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 72.dp, end = 16.dp)
                        .tvFocus(RoundedCornerShape(50), 1.05f)
                        .semantics { contentDescription = "打开 myHarness，当前页面 $page" },
                ) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(19.dp))
                        Text("✦ myHarness", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        if (chat.running) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                    }
                }
            }
        } else {
            DraggableHarnessButton(
                page = page,
                running = chat.running,
                player = player,
                onClick = { miniOpen = true },
            )
        }

        if (miniOpen) {
            if (tv) {
                TvMiniPanel(
                    manager = manager,
                    chat = chat,
                    page = page,
                    onExpand = expand,
                    onOpenProviders = openProvidersFromMini,
                    onDismiss = { miniOpen = false },
                )
            } else {
                PhoneMiniPanel(
                    manager = manager,
                    chat = chat,
                    page = page,
                    bottomInset = bottomInset,
                    onExpand = expand,
                    onOpenProviders = openProvidersFromMini,
                    onDismiss = { miniOpen = false },
                )
            }
        }

        // 迷你面板触发的写操作确认也必须能弹出来；全屏页自己会渲染确认层，此时这里不可见。
        HarnessApprovalHost(
            approval = chat.approval,
            session = manager.session,
            onOpenSettings = {
                miniOpen = false
                open(SettingsRoute())
            },
        )
    }
}

/** 可拖拽的圆形悬浮按钮：拖动结束后吸附到最近的左右边缘，记住在本页内的位置。 */
@Composable
private fun DraggableHarnessButton(
    page: String,
    running: Boolean,
    player: Boolean,
    onClick: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val sizeDp = if (player) 42.dp else 52.dp
        val marginPx = with(density) { 8.dp.toPx() }
        val maxW = with(density) { maxWidth.toPx() }
        val maxH = with(density) { maxHeight.toPx() }
        val buttonPx = with(density) { sizeDp.toPx() }
        val maxX = (maxW - buttonPx - marginPx).coerceAtLeast(0f)
        val maxY = (maxH - buttonPx - marginPx - with(density) { 72.dp.toPx() }).coerceAtLeast(0f)
        var pos by remember(player) { mutableStateOf<Offset?>(null) }
        val default = Offset(maxX, maxY * if (player) .28f else .64f)
        val current = pos ?: default
        val latest by rememberUpdatedState(current)
        var dragging by remember { mutableStateOf(false) }

        Box(
            Modifier
                .offset { IntOffset(current.x.roundToInt(), current.y.roundToInt()) }
                .size(sizeDp)
                .alpha(if (player) .82f else 1f)
                .pointerInput(maxX, maxY, sizeDp) {
                    detectDragGestures(
                        onDragStart = { dragging = true },
                        onDrag = { change, drag ->
                            change.consume()
                            val p = latest
                            pos = Offset((p.x + drag.x).coerceIn(0f, maxX), (p.y + drag.y).coerceIn(0f, maxY))
                        },
                        onDragEnd = {
                            dragging = false
                            val p = latest
                            pos = Offset(if (p.x < maxX / 2f) 0f else maxX, p.y.coerceIn(0f, maxY))
                        },
                        onDragCancel = { dragging = false },
                    )
                }
                .clip(CircleShape)
                .background(if (player) MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .9f) else MaterialTheme.colorScheme.primaryContainer)
                .clickable { if (!dragging) onClick() }
                .semantics { contentDescription = "呼出 myHarness，当前页面 $page" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = if (player) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(if (player) 19.dp else 23.dp),
            )
            if (running) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 5.dp).size(9.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error),
                )
            }
        }
    }
}

/** 手机 / 平板迷你面板：底部浮层，不离开当前页面，展开后进入全屏同一会话。 */
@Composable
private fun PhoneMiniPanel(
    manager: HarnessManager,
    chat: HarnessChatState,
    page: String,
    bottomInset: Dp,
    onExpand: () -> Unit,
    onOpenProviders: () -> Unit,
    onDismiss: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = .28f)).clickable(onClick = onDismiss))
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .98f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 8.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 10.dp)
                .padding(bottom = bottomInset + 10.dp)
                .fillMaxWidth()
                .widthIn(max = 540.dp),
        ) {
            Column(Modifier.padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MiniHeader(manager, chat, page, onExpand, onDismiss, Modifier.padding(end = 6.dp))
                if (chat.items.isEmpty()) {
                    Text(
                        "直接提问，或先展开查看完整工具卡片。模型服务：${manager.store.state.value.activeProfile?.let { "${it.name.ifBlank { it.kind.label }} · ${it.model.ifBlank { "未选模型" }}" } ?: "未配置"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                } else {
                    MiniTranscript(chat, Modifier.heightIn(max = 180.dp).padding(end = 6.dp))
                }
                HarnessComposer(
                    manager = manager,
                    chat = chat,
                    compact = true,
                    onOpenProviders = onOpenProviders,
                    modifier = Modifier.padding(end = 6.dp),
                )
            }
        }
    }
}

/** 电视迷你面板：居中厚实面板，可聚焦输入框与按钮；返回键收起。 */
@Composable
private fun TvMiniPanel(
    manager: HarnessManager,
    chat: HarnessChatState,
    page: String,
    onExpand: () -> Unit,
    onOpenProviders: () -> Unit,
    onDismiss: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .62f)).padding(28.dp), contentAlignment = Alignment.Center) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 8.dp,
            modifier = Modifier.widthIn(max = 780.dp).fillMaxWidth().heightIn(max = 560.dp),
        ) {
            Column(Modifier.padding(horizontal = 22.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MiniHeader(manager, chat, page, onExpand, onDismiss)
                if (chat.items.isEmpty()) {
                    Text(
                        "在当前页面直接提问；展开后左侧用方向键切换助手，右侧可看工具与上下文。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    MiniTranscript(chat, Modifier.heightIn(max = 250.dp))
                }
                HarnessComposer(
                    manager = manager,
                    chat = chat,
                    compact = true,
                    onOpenProviders = onOpenProviders,
                )
                Text(
                    "返回 收起 · 方向键选择按钮 · 系统语音识别结果只进入草稿，确认后再发送",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun MiniHeader(
    manager: HarnessManager,
    chat: HarnessChatState,
    page: String,
    onExpand: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(32.dp)) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(17.dp)) }
        }
        Column(Modifier.weight(1f)) {
            Text("✦ myHarness", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(
                "当前：$page" + (chat.agentName?.let { " · $it" }.orEmpty()) + if (chat.running) " · 回答中" else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        FilledTonalButton(
            onClick = onExpand,
            modifier = Modifier.tvFocus(RoundedCornerShape(50)),
        ) { Text("展开全屏", maxLines = 1) }
        IconButton(onClick = onDismiss, modifier = Modifier.tvFocus(CircleShape)) {
            Icon(Icons.Rounded.Close, "收起 myHarness")
        }
    }
}

@Composable
private fun MiniTranscript(chat: HarnessChatState, modifier: Modifier = Modifier) {
    val scroll = rememberScrollState()
    val last = chat.items.lastOrNull()
    LaunchedEffect(
        chat.items.size,
        last?.text?.length,
        last?.reasoning?.length,
        last?.toolSummary?.length,
        chat.running,
    ) {
        withFrameNanos { }
        scroll.scrollTo(scroll.maxValue)
    }
    Column(
        modifier.fillMaxWidth().verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        chat.items.takeLast(5).forEach { item ->
            when (item.kind) {
                HarnessItemKind.User -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Surface(
                        shape = RoundedCornerShape(14.dp, 14.dp, 4.dp, 14.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Text(
                            item.text + if (item.images.isNotEmpty()) "（${item.images.size} 张图片）" else "",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                            maxLines = 3, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                        )
                    }
                }
                HarnessItemKind.Assistant -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "myHarness" + item.agentName?.let { " · $it" }.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (item.text.isNotBlank()) {
                        HarnessMarkdown(
                            text = item.text,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 19.sp),
                            streaming = item.streaming,
                            compact = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else if (item.streaming) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            CircularProgressIndicator(Modifier.size(13.dp), strokeWidth = 2.dp)
                            Text("正在思考…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                HarnessItemKind.Tool -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    when (item.toolStatus) {
                        HarnessToolStatus.Running -> CircularProgressIndicator(Modifier.size(13.dp), strokeWidth = 2.dp)
                        HarnessToolStatus.Completed -> Text("✓", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        HarnessToolStatus.Failed -> Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.error)
                        HarnessToolStatus.PendingApproval -> Text("🔒", style = MaterialTheme.typography.labelSmall)
                        null -> {}
                    }
                    Text(
                        "${item.toolLabel ?: item.toolName}：${item.toolSummary}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (item.nextActions.any { it.type == "app.open" }) {
                        Text("展开可用", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
                HarnessItemKind.Notice -> Text(
                    item.text,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
                HarnessItemKind.Error -> Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.error)
                    Text(item.text, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
