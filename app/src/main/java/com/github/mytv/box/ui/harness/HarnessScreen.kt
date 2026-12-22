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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.harness.AgentRegistry
import com.github.mytv.box.harness.DefaultAgents
import com.github.mytv.box.harness.HarnessChatState
import com.github.mytv.box.harness.HarnessItem
import com.github.mytv.box.harness.HarnessManager
import com.github.mytv.box.harness.HarnessPrefs
import com.github.mytv.box.harness.HarnessSession
import com.github.mytv.box.harness.NextAction
import com.github.mytv.box.harness.Skills
import com.github.mytv.box.ui.components.AmbientScaffold
import com.github.mytv.box.ui.components.GlassPanel
import com.github.mytv.box.ui.components.PageAction
import com.github.mytv.box.ui.components.PanelDivider
import com.github.mytv.box.ui.components.SectionTitle
import com.github.mytv.box.ui.navigation.SettingsRoute
import com.github.mytv.box.ui.theme.GlassLevel
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.glass
import com.github.mytv.box.ui.vod.WidthClass
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.ui.vod.widthClass
import kotlinx.coroutines.launch

/**
 * myHarness 全屏页：手机顶部 Agent Chip + 单列对话；平板左右两栏；超宽屏再加右侧上下文栏；
 * 电视保持不透明 + 左侧 Agent 列表 + 中间对话 + 右侧上下文，全部可用方向键聚焦。
 */
@Composable
fun HarnessScreen(container: AppContainer, open: (NavKey) -> Unit, back: () -> Unit) {
    val manager = container.harness
    val chat by manager.session.state.collectAsStateWithLifecycle()
    val prefs by manager.store.state.collectAsStateWithLifecycle()
    val pageContext by manager.pageContext.collectAsStateWithLifecycle()
    val providerRequest by manager.providerRequest.collectAsStateWithLifecycle()
    val tv = LocalIsTv.current
    val width = widthClass()
    var showProviders by rememberSaveable { mutableStateOf(prefs.profiles.isEmpty()) }
    androidx.compose.runtime.LaunchedEffect(providerRequest) {
        if (providerRequest > 0) {
            showProviders = true
            manager.consumeProviderRequest()
        }
    }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun handleAction(item: HarnessItem, action: NextAction) {
        when (action.type) {
            "app.open" -> openHarnessTarget(open, action.target)
            "harness.undo_settings", "harness.undo_history" -> scope.launch {
                val msg = manager.session.runUndo(action)
                snackbar.showSnackbar(msg)
            }
        }
    }

    val leaveProviders: () -> Unit = {
        if (prefs.activeProfile == null) back() else showProviders = false
    }
    Box(Modifier.fillMaxSize()) {
        if (showProviders) {
            BackHandler(onBack = leaveProviders)
            HarnessProviderSetup(manager, onBack = leaveProviders)
        } else {
            val active = prefs.activeProfile
            val subtitle = when {
                chat.running -> "正在回答 · ${chat.agentName.orEmpty()}"
                active != null -> "${active.name.ifBlank { active.kind.label }} · ${active.model.ifBlank { "未选模型" }}"
                else -> "尚未配置模型服务"
            }
            val onNew = { manager.session.newConversation() }
            AmbientScaffold(
                title = "myHarness",
                subtitle = subtitle,
                back = back,
                actions = {
                    PageAction(Icons.Rounded.AddComment, "新对话", onClick = onNew)
                    PageAction(Icons.Rounded.Settings, "模型服务", onClick = { showProviders = true })
                    Spacer(Modifier.width(4.dp))
                },
            ) { padding ->
                when {
                    tv -> HarnessTvLayout(
                        manager = manager,
                        chat = chat,
                        prefs = prefs,
                        pageContext = pageContext,
                        onAction = ::handleAction,
                        onOpenProviders = { showProviders = true },
                        onOpenHistory = { open(SettingsRoute(group = "subtitle")) },
                        modifier = Modifier.fillMaxSize().padding(padding),
                    )
                    width == WidthClass.Compact -> HarnessPhoneLayout(
                        manager = manager,
                        chat = chat,
                        prefs = prefs,
                        pageContext = pageContext,
                        onAction = ::handleAction,
                        onOpenProviders = { showProviders = true },
                        modifier = Modifier.fillMaxSize().padding(padding),
                    )
                    else -> HarnessWideLayout(
                        manager = manager,
                        chat = chat,
                        prefs = prefs,
                        pageContext = pageContext,
                        showContext = width == WidthClass.Expanded,
                        onAction = ::handleAction,
                        onOpenProviders = { showProviders = true },
                        modifier = Modifier.fillMaxSize().padding(padding),
                    )
                }
            }
        }
        HarnessApprovalHost(
            approval = chat.approval,
            session = manager.session,
            onOpenSettings = {
                if (showProviders) showProviders = false
                open(SettingsRoute())
            },
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }
}

@Composable
private fun HarnessPhoneLayout(
    manager: HarnessManager,
    chat: HarnessChatState,
    prefs: HarnessPrefs,
    pageContext: String,
    onAction: (HarnessItem, NextAction) -> Unit,
    onOpenProviders: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        HarnessContextStrip(pageContext, prefs, chat, Modifier.padding(bottom = 8.dp))
        HarnessAgentChips(chat.agentId, enabled = !chat.running, onSelect = manager.session::setAgent, modifier = Modifier.padding(bottom = 8.dp))
        HarnessChatList(
            chat = chat,
            session = manager.session,
            onAction = onAction,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        )
        HarnessComposer(
            manager = manager,
            chat = chat,
            compact = true,
            onOpenProviders = onOpenProviders,
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 12.dp),
        )
    }
}

@Composable
private fun HarnessWideLayout(
    manager: HarnessManager,
    chat: HarnessChatState,
    prefs: HarnessPrefs,
    pageContext: String,
    showContext: Boolean,
    onAction: (HarnessItem, NextAction) -> Unit,
    onOpenProviders: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tv = LocalIsTv.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(0.dp)) {
        if (tv) {
            HarnessAgentRail(manager, chat, prefs, onOpenProviders, Modifier.width(236.dp).fillMaxHeight())
        } else {
            HarnessAgentRail(manager, chat, prefs, onOpenProviders, Modifier.width(212.dp).fillMaxHeight().padding(start = 12.dp, top = 4.dp, bottom = 12.dp))
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            HarnessContextStrip(pageContext, prefs, chat, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            HarnessChatList(
                chat = chat,
                session = manager.session,
                onAction = onAction,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            )
            HarnessComposer(
                manager = manager,
                chat = chat,
                onOpenProviders = onOpenProviders,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp),
            )
        }
        if (showContext) {
            Spacer(Modifier.width(8.dp))
            HarnessContextPanel(
                manager = manager,
                prefs = prefs,
                chat = chat,
                pageContext = pageContext,
                onOpenProviders = onOpenProviders,
                modifier = Modifier.width(286.dp).fillMaxHeight().padding(end = 12.dp, top = 4.dp, bottom = 12.dp),
            )
        }
    }
}

@Composable
private fun HarnessTvLayout(
    manager: HarnessManager,
    chat: HarnessChatState,
    prefs: HarnessPrefs,
    pageContext: String,
    onAction: (HarnessItem, NextAction) -> Unit,
    onOpenProviders: () -> Unit,
    onOpenHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.background(MaterialTheme.colorScheme.surface)) {
        HarnessAgentRail(manager, chat, prefs, onOpenProviders, Modifier.width(248.dp).fillMaxHeight(), tvOpaque = true)
        Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HarnessContextStrip(pageContext, prefs, chat, Modifier.padding(top = 8.dp))
            HarnessChatList(
                chat = chat,
                session = manager.session,
                onAction = onAction,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
            )
            HarnessComposer(
                manager = manager,
                chat = chat,
                onOpenProviders = onOpenProviders,
                modifier = Modifier.padding(bottom = 16.dp),
            )
        }
        HarnessContextPanel(
            manager = manager,
            prefs = prefs,
            chat = chat,
            pageContext = pageContext,
            onOpenProviders = onOpenProviders,
            modifier = Modifier.width(280.dp).fillMaxHeight().padding(top = 12.dp, bottom = 16.dp, end = 12.dp),
            tvOpaque = true,
        )
    }
}

/** 当前页面 / 模型 / 运行状态的小标签条，可横向滚动，窄屏不挤压输入框。 */
@Composable
private fun HarnessContextStrip(pageContext: String, prefs: HarnessPrefs, chat: HarnessChatState, modifier: Modifier = Modifier) {
    val active = prefs.activeProfile
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .68f)) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primary.copy(alpha = .22f), modifier = Modifier.size(7.dp)) {}
                Text("当前页面：$pageContext", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .68f)) {
            Text(
                if (active == null) "未配置模型" else "${active.name.ifBlank { active.kind.label }} · ${active.model.ifBlank { "未选模型" }}" + if (active.supportsVision) " · 视觉" else " · 纯文本",
                style = MaterialTheme.typography.labelSmall,
                color = if (active?.supportsVision == false) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
        if (chat.usageIn != null || chat.usageOut != null) {
            Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .68f)) {
                Text(
                    "用量 入 ${chat.usageIn ?: "—"} / 出 ${chat.usageOut ?: "—"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
    }
}

@Composable
private fun HarnessAgentRail(
    manager: HarnessManager,
    chat: HarnessChatState,
    prefs: HarnessPrefs,
    onOpenProviders: () -> Unit,
    modifier: Modifier = Modifier,
    tvOpaque: Boolean = false,
) {
    val agents = remember { AgentRegistry().all }
    val panelModifier = if (tvOpaque) modifier.background(MaterialTheme.colorScheme.surfaceContainerLow)
    else modifier.glass(RoundedCornerShape(28.dp), GlassLevel.Regular)
    Column(panelModifier.padding(horizontal = 10.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(30.dp)) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp)) }
            }
            Column {
                Text("助手", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("模型可自动转交", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.size(4.dp))
        agents.forEach { agent ->
            val selected = agent.id == chat.agentId
            val shape = RoundedCornerShape(16.dp)
            Surface(
                onClick = { if (!chat.running) manager.session.setAgent(agent.id) },
                enabled = !chat.running,
                shape = shape,
                color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.fillMaxWidth().tvFocus(shape, 1.03f),
            ) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Icon(agentIcon(agent.id), null, Modifier.size(19.dp))
                    Column(Modifier.weight(1f)) {
                        Text(agent.name, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 19.sp), fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
                        Text(agent.description, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 13.sp), color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = .78f) else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        if (chat.running) {
            Text(
                "回答中，停止后可切换助手",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        Surface(
            onClick = { manager.session.newConversation() },
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (tvOpaque) 1f else .6f),
            modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(16.dp), 1.03f),
        ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.AddComment, null, Modifier.size(17.dp))
                Text("新对话", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
            }
        }
        Surface(
            onClick = onOpenProviders,
            shape = RoundedCornerShape(16.dp),
            color = Color.Transparent,
            modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(16.dp), 1.03f),
        ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Settings, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    prefs.activeProfile?.let { it.name.ifBlank { it.kind.label } } ?: "配置模型服务",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 宽屏 / 电视右侧上下文栏：端点、视觉能力、当前助手工具与本地偏好。 */
@Composable
private fun HarnessContextPanel(
    manager: HarnessManager,
    prefs: HarnessPrefs,
    chat: HarnessChatState,
    pageContext: String,
    onOpenProviders: () -> Unit,
    modifier: Modifier = Modifier,
    tvOpaque: Boolean = false,
) {
    val panelModifier = if (tvOpaque) modifier.background(MaterialTheme.colorScheme.surfaceContainerLow)
    else modifier.glass(RoundedCornerShape(28.dp), GlassLevel.Regular)
    val activeAgent = remember(chat.agentId) { AgentRegistry().find(chat.agentId) }
    val skillCount = remember(chat.agentId) { Skills.builtIn.count { it.id in activeAgent.skillIds } }
    Column(
        panelModifier.padding(horizontal = 14.dp, vertical = 16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("上下文", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        ContextLine("当前页面", pageContext)
        ContextLine("当前助手", chat.agentName ?: activeAgent.name)
        ContextLine("开放工具", "${activeAgent.toolNames.size} 个" + if (skillCount > 0) " · $skillCount 个 Skill" else "")
        ContextLine("模型服务", prefs.activeProfile?.let { "${it.kind.label} · ${it.model.ifBlank { "未选模型" }}" } ?: "未配置")
        ContextLine("图片理解", if (prefs.activeProfile?.supportsVision == true) "已开启（最多 4 张，本地压缩去 EXIF）" else "未开启：带图发送会被拦住")
        PanelDivider(inset = false)
        Text("本机偏好", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (!LocalIsTv.current) {
            PreferenceSwitchRow(
                title = "全局悬浮入口",
                subtitle = "配置好模型后，在其它页面以悬浮按钮呼出迷你面板；未配置模型或视频播放时不显示，不申请悬浮窗权限，不运行后台服务。",
                checked = prefs.overlayEnabled,
                onChange = manager.store::setOverlayEnabled,
            )
        }
        PreferenceSwitchRow(
            title = "朗读回答",
            subtitle = "用系统 TTS 读出回答，默认关闭；只在本机朗读，不发送音频。",
            checked = prefs.ttsEnabled,
            onChange = manager.store::setTtsEnabled,
        )
        Spacer(Modifier.size(2.dp))
        Surface(
            onClick = onOpenProviders,
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (tvOpaque) 1f else .78f),
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(14.dp), 1.02f),
        ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Settings, null, Modifier.size(17.dp))
                Text("模型服务设置", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            }
        }
        Text(
            "密钥只加密保存在这台设备；对话里的工具结果只包含脱敏后的摘要。图片与语音只在你确认发送后进入请求。",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, lineHeight = 15.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ContextLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp), fontWeight = FontWeight.Medium)
    }
}

@Composable
fun PreferenceSwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(14.dp), 1.01f).clickable { onChange(!checked) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp), fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, lineHeight = 14.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** 悬浮 / 朗读 / 新对话的偏好开关：在模型服务页底部也能找到（手机没有右侧上下文栏时）。 */
@Composable
fun HarnessPreferenceToggles(manager: HarnessManager, prefs: HarnessPrefs, modifier: Modifier = Modifier) {
    GlassPanel(modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("myHarness 偏好", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (!LocalIsTv.current) {
                PreferenceSwitchRow(
                    title = "全局悬浮入口",
                    subtitle = "配置好模型后，在其它页面以悬浮按钮呼出迷你面板；未配置模型或视频播放时不显示，不申请悬浮窗权限，不运行后台服务。",
                    checked = prefs.overlayEnabled,
                    onChange = manager.store::setOverlayEnabled,
                )
            }
            PreferenceSwitchRow(
                title = "朗读回答",
                subtitle = "用系统 TTS 读出回答，默认关闭；只在本机朗读。",
                checked = prefs.ttsEnabled,
                onChange = manager.store::setTtsEnabled,
            )
        }
    }
}
