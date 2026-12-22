package com.github.mytv.box.ui.harness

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.mytv.box.harness.HarnessManager
import com.github.mytv.box.harness.ProviderKind
import com.github.mytv.box.harness.ProviderProfile
import com.github.mytv.box.harness.ReasoningLevel
import com.github.mytv.box.ui.components.AmbientScaffold
import com.github.mytv.box.ui.components.GlassAlertDialog
import com.github.mytv.box.ui.components.GlassPanel
import com.github.mytv.box.ui.components.GlassFieldShape
import com.github.mytv.box.ui.components.PanelDivider
import com.github.mytv.box.ui.components.PanelRow
import com.github.mytv.box.ui.components.SectionTitle
import com.github.mytv.box.ui.components.glassFieldColors
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.vod.tvFocus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * 模型服务配置（myHarness › 模型服务）：支持 OpenAI 兼容、OpenAI Responses、Anthropic、Gemini、Ollama、Azure OpenAI；
 * API Key 只写入 Keystore 加密存储，界面不会回显。宽屏左侧端点列表、右侧表单；手机单列。
 */
@Composable
fun HarnessProviderSetup(manager: HarnessManager, onBack: () -> Unit) {
    val prefs by manager.store.state.collectAsStateWithLifecycle()
    var newDraft by remember { mutableStateOf<ProviderProfile?>(null) }
    var editingId by rememberSaveable { mutableStateOf<String?>(prefs.activeProfileId ?: prefs.profiles.firstOrNull()?.id) }
    if (newDraft == null && editingId == null && prefs.profiles.isNotEmpty()) editingId = prefs.activeProfileId ?: prefs.profiles.first().id
    val selected = newDraft ?: prefs.profiles.firstOrNull { it.id == editingId } ?: prefs.activeProfile
    val activeId = prefs.activeProfileId ?: prefs.profiles.firstOrNull()?.id

    AmbientScaffold(
        title = "模型服务",
        subtitle = "接入你自己的 LLM；密钥只加密保存在这台设备",
        back = onBack,
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val wide = maxWidth >= 760.dp
            val list: @Composable (Modifier) -> Unit = { m ->
                ProfileListPane(
                    manager = manager,
                    prefs = prefs,
                    activeId = activeId,
                    selectedId = newDraft?.id ?: selected?.id,
                    modifier = m,
                    onSelect = { p ->
                        newDraft = null
                        editingId = p.id
                        manager.store.setActive(p.id)
                    },
                    onNew = {
                        val p = ProviderProfile(id = "p_" + UUID.randomUUID().toString().replace("-", "").take(10), name = "", kind = ProviderKind.OpenAiChat)
                        newDraft = p
                        editingId = null
                    },
                )
            }
            val form: @Composable (Modifier) -> Unit = { m ->
                if (selected == null) {
                    Column(m.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        GlassPanel {
                            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Rounded.Key, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary)
                                Text("还没有接入模型服务", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                Text("点左上角的「新建模型服务」，选择服务类型并填写地址、模型和 API Key。所有请求由本机直接发到你填写的端点。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                } else {
                    ProviderForm(
                        profileKey = selected.id,
                        manager = manager,
                        profile = selected,
                        isNew = newDraft != null,
                        isActive = selected.id == activeId,
                        hasStoredKey = manager.store.hasKey(selected.id),
                        modifier = m,
                        onSetActive = { manager.store.setActive(selected.id) },
                        onSaved = { p, key ->
                            manager.store.saveProfile(p, key)
                            manager.store.setLastAgent(manager.store.state.value.lastAgentId)
                            newDraft = null
                            editingId = p.id
                        },
                        onDelete = {
                            manager.store.deleteProfile(selected.id)
                            newDraft = null
                            editingId = manager.store.state.value.activeProfileId ?: manager.store.state.value.profiles.firstOrNull()?.id
                        },
                        onCancelNew = if (newDraft != null) ({ newDraft = null; editingId = activeId }) else null,
                    )
                }
            }
            if (wide) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Column(Modifier.width(290.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        list(Modifier.fillMaxWidth())
                        HarnessPreferenceToggles(manager, prefs)
                    }
                    form(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()))
                }
            } else {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    list(Modifier.fillMaxWidth())
                    form(Modifier.fillMaxWidth())
                    HarnessPreferenceToggles(manager, prefs)
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun ProfileListPane(
    manager: HarnessManager,
    prefs: com.github.mytv.box.harness.HarnessPrefs,
    activeId: String?,
    selectedId: String?,
    modifier: Modifier,
    onSelect: (ProviderProfile) -> Unit,
    onNew: () -> Unit,
) {
    GlassPanel(modifier) {
        PanelRow(
            "新建模型服务",
            icon = Icons.Rounded.Add,
            subtitle = "OpenAI 兼容 · Responses · Anthropic · Gemini · Ollama · Azure",
            chevron = false,
            onClick = onNew,
        )
        PanelDivider()
        if (prefs.profiles.isEmpty()) {
            Text(
                "还没有端点。新建后才能发送对话；也可以先只浏览设置与历史工具能力。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            )
        }
        prefs.profiles.forEachIndexed { i, p ->
            if (i > 0 || prefs.profiles.isNotEmpty()) PanelDivider()
            PanelRow(
                title = p.name.ifBlank { "未命名端点" },
                subtitle = "${p.kind.label} · ${p.model.ifBlank { "未选模型" }}" + if (p.reasoningLevel != ReasoningLevel.Default) " · 推理${p.reasoningLevel.label}" else "",
                value = when {
                    p.id == activeId && !manager.store.hasKey(p.id) -> "当前 · 未存密钥"
                    p.id == activeId -> "当前"
                    manager.store.hasKey(p.id) -> "有密钥"
                    else -> null
                },
                badge = if (p.lastTest.startsWith("连接成功")) "已连通" else null,
                trailing = if (p.id == selectedId) {
                    { Icon(Icons.Rounded.CheckCircle, "已选中", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary) }
                } else null,
                onClick = { onSelect(p) },
            )
        }
    }
}

@Composable
private fun ProviderForm(
    manager: HarnessManager,
    profileKey: String,
    profile: ProviderProfile,
    isNew: Boolean,
    isActive: Boolean,
    hasStoredKey: Boolean,
    modifier: Modifier,
    onSetActive: () -> Unit,
    onSaved: (ProviderProfile, String?) -> Unit,
    onDelete: () -> Unit,
    onCancelNew: (() -> Unit)?,
) {
    val scope = rememberCoroutineScope()
    val tv = LocalIsTv.current
    var name by remember(profile.id) { mutableStateOf(profile.name) }
    var kind by remember(profile.id) { mutableStateOf(profile.kind) }
    var baseUrl by remember(profile.id) { mutableStateOf(profile.baseUrl) }
    var model by remember(profile.id) { mutableStateOf(profile.model) }
    var apiVersion by remember(profile.id) { mutableStateOf(profile.apiVersion) }
    var stream by remember(profile.id) { mutableStateOf(profile.stream) }
    var toolsEnabled by remember(profile.id) { mutableStateOf(profile.toolsEnabled) }
    var vision by remember(profile.id) { mutableStateOf(profile.supportsVision) }
    var reasoningLevel by remember(profile.id) { mutableStateOf(profile.reasoningLevel) }
    var keyInput by remember(profile.id) { mutableStateOf("") }
    var availableModels by remember(profile.id) { mutableStateOf(profile.availableModels) }
    var status by remember(profile.id) { mutableStateOf(profile.lastTest) }
    var statusOk by remember(profile.id) { mutableStateOf(profile.lastTest.startsWith("连接成功").takeIf { profile.lastTest.isNotBlank() }) }
    var busy by remember(profile.id) { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var savedHint by remember(profile.id) { mutableStateOf(false) }

    fun currentProfile() = profile.copy(
        name = name.trim(),
        kind = kind,
        baseUrl = baseUrl.trim(),
        model = model.trim(),
        apiVersion = apiVersion.trim(),
        stream = stream,
        toolsEnabled = toolsEnabled,
        supportsVision = vision,
        reasoningLevel = reasoningLevel,
        availableModels = availableModels,
    )

    fun save() {
        val p = currentProfile()
        onSaved(p, keyInput.takeIf { it.isNotBlank() })
        keyInput = ""
        savedHint = true
        status = if (p.model.isNotBlank()) "已保存到本机" else "已保存到本机，还需要填写模型"
        statusOk = null
    }

    fun test() {
        val p = currentProfile()
        if (p.model.isBlank()) {
            status = "先在下面选择或填写模型 ID，再测试连接"
            statusOk = false
            return
        }
        busy = "connect"
        status = "正在连接并测试流式响应…"
        statusOk = null
        scope.launch {
            val result = try {
                manager.testConnection(p, keyInput.takeIf { it.isNotBlank() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                com.github.mytv.box.harness.ConnectionTest(false, "连接失败：${e.message ?: e.javaClass.simpleName}", 0)
            }
            busy = null
            status = result.message + if (result.ok && p.stream) (if (result.streamOk) " · 流式增量正常" else " · 未观察到流式增量（可能返回了整段）") else ""
            statusOk = result.ok
            if (result.models.isNotEmpty()) {
                availableModels = result.models
                manager.store.updateProfile(profile.id) { it.copy(availableModels = result.models, lastTest = result.message) }
            }
        }
    }

    fun fetchModels() {
        val p = currentProfile()
        if (p.baseUrl.isBlank()) {
            status = "先填写服务地址"
            statusOk = false
            return
        }
        busy = "models"
        status = "正在获取模型列表…"
        statusOk = null
        scope.launch {
            val result = try {
                manager.fetchModels(p, keyInput.takeIf { it.isNotBlank() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            busy = null
            result.fold(
                onSuccess = { models ->
                    availableModels = models
                    if (models.isEmpty()) {
                        status = "服务没有返回模型列表；可以手动填写模型 ID"
                        statusOk = null
                    } else {
                        status = "获取到 ${models.size} 个模型，点下方模型名可选中"
                        statusOk = true
                    }
                },
                onFailure = { e ->
                    status = "获取模型失败：${e.message ?: e.javaClass.simpleName}"
                    statusOk = false
                },
            )
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassPanel {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (isNew) "新建模型服务" else profile.name.ifBlank { "模型服务" },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            if (isNew) "填写后保存；第一次保存会设成当前端点" else if (isActive) "正在使用这个端点" else "点右侧设为当前端点后使用",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!isNew && !isActive) {
                        TextButton(onClick = onSetActive, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("设为当前") }
                    }
                    if (onCancelNew != null) {
                        TextButton(onClick = onCancelNew, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("取消") }
                    }
                }
                ProviderField("名称", name, { name = it }, "例如 DeepSeek / OpenAI / 家里的 Ollama")
                ProviderField("服务地址 Base URL", baseUrl, {
                    baseUrl = it
                }, kind.defaultBaseUrl, keyboardType = KeyboardType.Uri)
                if (kind == ProviderKind.AzureOpenAi) {
                    ProviderField("api-version", apiVersion, { apiVersion = it }, "2024-10-21")
                }
            }
        }

        GlassPanel {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("协议", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ProviderKind.entries.forEach { k ->
                        FilterChip(
                            selected = kind == k,
                            onClick = {
                                if (kind != k) {
                                    if (baseUrl.isBlank() || baseUrl == kind.defaultBaseUrl) baseUrl = k.defaultBaseUrl
                                    kind = k
                                    availableModels = emptyList()
                                }
                            },
                            label = { Text(k.label) },
                            modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                        )
                    }
                }
                Text(
                    when (kind) {
                        ProviderKind.OpenAiChat -> "POST /chat/completions，兼容 DeepSeek、通义、OpenRouter、LM Studio 等 OpenAI 风格端点。"
                        ProviderKind.OpenAiResponses -> "POST /responses（OpenAI Responses API），按事件流读取文本、推理与函数调用。"
                        ProviderKind.Anthropic -> "POST /v1/messages，按 content_block 事件流读取文本与 tool_use。"
                        ProviderKind.Gemini -> "streamGenerateContent?alt=sse，读取 candidates[].content.parts 与 functionCall。"
                        ProviderKind.Ollama -> "POST /api/chat（NDJSON 行流）；本地 Ollama 不需要 API Key，手机访问电脑请把 localhost 换成电脑局域网地址。"
                        ProviderKind.AzureOpenAi -> "Azure OpenAI 部署地址：…/openai/deployments/<部署名>/chat/completions?api-version=…；模型字段填写部署名。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        GlassPanel {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("模型与密钥", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ProviderField(
                        "模型 ID", model, { model = it },
                        if (kind == ProviderKind.AzureOpenAi) "部署名（例如 my-gpt-deployment）" else "例如 gpt-4.1 / claude-sonnet-5-5 / gemini-2.5-pro",
                        Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = ::fetchModels,
                        enabled = busy == null,
                        modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                    ) {
                        if (busy == "models") CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Rounded.CloudDownload, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("获取模型")
                    }
                }
                if (availableModels.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        availableModels.forEach { m ->
                            FilterChip(
                                selected = model == m,
                                onClick = { model = m },
                                label = { Text(m, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = keyInput,
                    onValueChange = { keyInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("API Key") },
                    placeholder = {
                        Text(
                            when {
                                hasStoredKey -> "已用 Keystore 加密保存；留空不修改"
                                kind == ProviderKind.Ollama -> "本地 Ollama 通常留空"
                                else -> "粘贴 API Key；保存后只加密存放在本机"
                            }
                        )
                    },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    colors = glassFieldColors(),
                    shape = GlassFieldShape,
                )
                Text(
                    "密钥用 Android Keystore 的 AES-GCM 加密保存在私有存储，不进入日志、工具结果、诊断、备份或同步；界面不会回显已保存的密钥。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("推理级别（选择即保存）", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ReasoningLevel.entries.forEach { level ->
                        FilterChip(
                            selected = reasoningLevel == level,
                            onClick = {
                                reasoningLevel = level
                                // 已保存的端点选中后立即写入本机，避免只改界面状态、对话仍用旧级别
                                if (!isNew) {
                                    manager.store.updateProfile(profile.id) { it.copy(reasoningLevel = level) }
                                    status = "推理级别已设为「${level.label}」并立即生效"
                                    statusOk = null
                                }
                            },
                            label = { Text(level.label) },
                            modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                        )
                    }
                }
                Text(
                    if (reasoningLevel == ReasoningLevel.Default) {
                        "不发送推理参数，按模型默认行为；选择低 / 中 / 高后会映射为该协议的原生推理设置（OpenAI reasoning_effort、Responses reasoning.effort、Anthropic thinking、Gemini thinkingConfig、Ollama think）。已保存的端点选择后立即保存，新端点需先点「保存」；模型不支持时切回「模型默认」。"
                    } else {
                        "将按「${reasoningLevel.label}」发送推理参数：${when (kind) {
                            ProviderKind.OpenAiChat, ProviderKind.AzureOpenAi -> "reasoning_effort=\"${reasoningLevel.wire}\""
                            ProviderKind.OpenAiResponses -> "reasoning.effort=\"${reasoningLevel.wire}\"（附摘要）"
                            ProviderKind.Anthropic -> if (reasoningLevel == ReasoningLevel.Default) "" else "thinking + 推理预算 ${reasoningLevel.anthropicBudget}（4.6 及更新模型用 adaptive + output_config.effort=\"${reasoningLevel.wire}\"）"
                            ProviderKind.Gemini -> if (reasoningLevel == ReasoningLevel.Default) "" else "thinkingConfig（2.5 预算 ${reasoningLevel.geminiBudget}；Gemini 3 用 thinkingLevel=${reasoningLevel.wire.uppercase()}）"
                            ProviderKind.Ollama -> "think=\"${reasoningLevel.wire}\"（需模型支持）"
                        }}；模型不支持时请切回「模型默认」。"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ProviderSwitch("流式请求", "SSE / NDJSON 增量显示回答、推理与工具调用；关闭后一次性返回整段。", stream, { stream = it })
                ProviderSwitch("允许工具调用", "把白名单工具交给模型；写操作仍需你在应用内确认。", toolsEnabled, { toolsEnabled = it })
                ProviderSwitch("支持图片理解（视觉）", "关闭时，带图片的消息会在发送前被拦住，提示切换模型或移除图片。", vision, { vision = it })
            }
        }

        GlassPanel {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = ::save,
                        modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                    ) {
                        Icon(Icons.Rounded.CheckCircle, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (savedHint) "已保存" else "保存")
                    }
                    TextButton(
                        onClick = ::test,
                        enabled = busy == null,
                        modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                    ) {
                        if (busy == "connect") CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("测试连接")
                    }
                    if (!isNew && hasStoredKey) {
                        TextButton(
                            onClick = {
                                manager.store.saveProfile(currentProfile(), "")
                                status = "已清除保存的 API Key"
                                statusOk = null
                            },
                            modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                        ) { Text("清除密钥") }
                    }
                    Spacer(Modifier.weight(1f))
                    if (!isNew) {
                        IconButton(onClick = { confirmDelete = true }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                            Icon(Icons.Rounded.Delete, "删除端点", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                if (status.isNotBlank()) {
                    Text(
                        status,
                        style = MaterialTheme.typography.bodySmall,
                        color = when (statusOk) {
                            true -> MaterialTheme.colorScheme.primary
                            false -> MaterialTheme.colorScheme.error
                            null -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
        Spacer(Modifier.height(if (tv) 28.dp else 12.dp))
    }

    if (confirmDelete) {
        GlassAlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除这个模型服务？") },
            text = { Text("会同时清除「${profile.name.ifBlank { "未命名端点" }}」在本机加密保存的 API Key；对话记录中已有的内容不会自动删除。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun ProviderField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = { Text(label) },
        placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        colors = glassFieldColors(),
        shape = GlassFieldShape,
    )
}

@Composable
private fun ProviderSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(16.dp)).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp), fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
