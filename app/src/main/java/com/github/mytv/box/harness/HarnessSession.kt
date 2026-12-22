package com.github.mytv.box.harness

import android.content.Context
import android.speech.tts.TextToSpeech
import com.github.mytv.box.AppContainer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import java.util.Locale

enum class HarnessItemKind { User, Assistant, Tool, Notice, Error }

enum class HarnessToolStatus { Running, PendingApproval, Completed, Failed }

/** 对话时间线中的一条：用户消息、助手回答（可流式）、工具卡片、提示或错误。 */
data class HarnessItem(
    val id: String,
    val kind: HarnessItemKind,
    val text: String = "",
    val reasoning: String = "",
    val images: List<ImageAttachment> = emptyList(),
    val agentName: String? = null,
    val streaming: Boolean = false,
    val toolCallId: String? = null,
    val toolName: String? = null,
    val toolLabel: String? = null,
    val toolStatus: HarnessToolStatus? = null,
    val toolSummary: String = "",
    val toolData: JsonElement? = null,
    val nextActions: List<NextAction> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
)

data class HarnessApproval(
    val callId: String,
    val name: String,
    val title: String,
    val detail: String,
)

data class HarnessChatState(
    val items: List<HarnessItem> = emptyList(),
    val running: Boolean = false,
    val agentId: String = DefaultAgents.AUTO,
    val agentName: String? = DefaultAgents.all.first().name,
    val providerName: String = "",
    val model: String = "",
    val usageIn: Int? = null,
    val usageOut: Int? = null,
    val error: String? = null,
    val approval: HarnessApproval? = null,
    val history: List<ChatMessage> = emptyList(),
    val draft: String = "",
    val images: List<ImageAttachment> = emptyList(),
    val imageBusy: Boolean = false,
    val imageError: String? = null,
)

/**
 * 一个进程内共享的 myHarness 会话：悬浮迷你面板、全屏 myHarness 页面和「我的」入口读写同一份状态，
 * 所以从迷你面板展开不会丢失对话、草稿或附件。模型密钥只在这里发请求的瞬间从加密存储取出。
 */
class HarnessSession(
    private val context: Context,
    private val container: AppContainer,
    private val manager: HarnessManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val agents = AgentRegistry()
    private val approvals = HarnessApprovals()
    private var job: Job? = null
    private var assistantId: String? = null
    private var seq = 0L

    private val initialAgent = manager.store.state.value.lastAgentId.takeIf { id -> agents.all.any { it.id == id } } ?: DefaultAgents.AUTO
    private val _state = MutableStateFlow(
        HarnessChatState(
            agentId = initialAgent,
            agentName = agents.find(initialAgent).name,
        )
    )
    val state: StateFlow<HarnessChatState> = _state.asStateFlow()

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingSpeech: String? = null

    private fun nextId(prefix: String): String = "${prefix}_${++seq}_${System.currentTimeMillis()}"

    private fun updateItem(id: String, transform: (HarnessItem) -> HarnessItem) {
        _state.update { s -> s.copy(items = s.items.map { if (it.id == id) transform(it) else it }) }
    }

    private fun append(item: HarnessItem) = _state.update { it.copy(items = it.items + item) }

    private fun ensureAssistant(): String {
        assistantId?.let { return it }
        val id = nextId("assistant")
        assistantId = id
        _state.update { s ->
            s.copy(items = s.items + HarnessItem(id = id, kind = HarnessItemKind.Assistant, agentName = s.agentName, streaming = true))
        }
        return id
    }

    private fun finishAssistant() {
        assistantId?.let { id -> updateItem(id) { it.copy(streaming = false) } }
        assistantId = null
    }

    private fun finishRun(notice: String? = null) {
        finishAssistant()
        _state.update { s ->
            s.copy(
                running = false,
                approval = null,
                items = if (notice != null) s.items + HarnessItem(id = nextId("notice"), kind = HarnessItemKind.Notice, text = notice) else s.items,
            )
        }
    }

    fun setDraft(text: String) = _state.update { it.copy(draft = text, error = null) }

    fun appendDraft(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        _state.update { s ->
            val next = if (s.draft.isBlank()) clean else s.draft.trimEnd() + " " + clean
            s.copy(draft = next, error = null)
        }
    }

    fun setImagesBusy(busy: Boolean) = _state.update { it.copy(imageBusy = busy) }

    fun setImageError(message: String?) = _state.update { it.copy(imageError = message) }

    fun addImages(newImages: List<ImageAttachment>) {
        if (newImages.isEmpty()) return
        _state.update { s ->
            val room = (MAX_IMAGES - s.images.size).coerceAtLeast(0)
            if (room == 0) s.copy(imageError = "每条消息最多附 $MAX_IMAGES 张图片")
            else s.copy(
                images = s.images + newImages.take(room),
                imageError = if (newImages.size > room) "每条消息最多附 $MAX_IMAGES 张图片，多余的已忽略" else null,
                error = null,
            )
        }
    }

    fun removeImage(index: Int) = _state.update { s ->
        if (index !in s.images.indices) s else s.copy(images = s.images.filterIndexed { i, _ -> i != index }, imageError = null)
    }

    fun clearError() = _state.update { it.copy(error = null, imageError = null) }

    fun setAgent(id: String) {
        if (_state.value.running) return
        val agent = agents.find(id)
        manager.store.setLastAgent(agent.id)
        _state.update { it.copy(agentId = agent.id, agentName = agent.name, error = null) }
    }

    fun send() {
        val current = _state.value
        if (current.running) return
        val profile = manager.store.state.value.activeProfile
        if (profile == null) {
            _state.update { it.copy(error = "还没有配置模型服务。先到「模型服务」里接入一个端点。") }
            return
        }
        if (profile.model.isBlank()) {
            _state.update { it.copy(error = "还没有为「${profile.name}」选择模型。先到「模型服务」里填写或获取模型列表。") }
            return
        }
        if (current.images.isNotEmpty() && !profile.supportsVision) {
            _state.update { it.copy(error = "当前模型「${profile.model}」未开启图片理解。请切换支持视觉的模型，或移除图片后发送。") }
            return
        }
        val text = current.draft.trim()
        if (text.isEmpty() && current.images.isEmpty()) return
        val userText = text.ifBlank { "请结合图片分析。" }
        val images = current.images
        val userItem = HarnessItem(id = nextId("user"), kind = HarnessItemKind.User, text = userText, images = images)
        _state.update {
            it.copy(
                items = it.items + userItem,
                draft = "",
                images = emptyList(),
                imageError = null,
                error = null,
                approval = null,
                running = true,
            )
        }
        assistantId = null
        val request = HarnessRunRequest(
            profile = profile,
            apiKey = manager.store.apiKey(profile.id),
            userText = userText,
            agentId = current.agentId,
            images = images,
            history = current.history,
        )
        job = scope.launch {
            try {
                manager.run(request, approvals).collect { event -> handleEvent(event) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                finishRun()
                append(HarnessItem(id = nextId("error"), kind = HarnessItemKind.Error, text = "运行失败：${e.message ?: e.javaClass.simpleName}"))
            } finally {
                if (_state.value.running) finishRun()
            }
        }
    }

    fun stop() {
        approvals.clear()
        job?.cancel()
        job = null
        finishRun("已停止生成")
    }

    fun approve() {
        val approval = _state.value.approval ?: return
        approvals.approve(approval.callId)
        _state.update { s ->
            s.copy(
                approval = null,
                items = s.items.map { if (it.kind == HarnessItemKind.Tool && it.toolCallId == approval.callId) it.copy(toolStatus = HarnessToolStatus.Running) else it },
            )
        }
    }

    fun decline() {
        val approval = _state.value.approval ?: return
        approvals.decline(approval.callId)
        _state.update { it.copy(approval = null) }
    }

    fun newConversation() {
        if (_state.value.running) stop()
        val auto = agents.find(DefaultAgents.AUTO)
        manager.store.setLastAgent(auto.id)
        _state.value = HarnessChatState(
            agentId = auto.id,
            agentName = auto.name,
            draft = "",
            images = emptyList(),
        )
    }

    fun addNotice(text: String) {
        append(HarnessItem(id = nextId("notice"), kind = HarnessItemKind.Notice, text = text))
    }

    /** 撤销类 nextAction 的本地执行（不经过模型）。 */
    suspend fun runUndo(action: NextAction): String {
        val result = when (action.type) {
            "harness.undo_settings" -> manager.tools.gateway.undo(action.target).fold(
                onSuccess = { "已撤销 $it 项设置修改" },
                onFailure = { it.message ?: "撤销失败" },
            )
            "harness.undo_history" -> {
                val restored = manager.tools.undoHistory(action.target)
                if (restored > 0) "已恢复 $restored 条观看历史" else "这条历史已经恢复或撤销已过期"
            }
            else -> "这一步没有可执行的撤销"
        }
        addNotice(result)
        return result
    }

    private fun handleEvent(event: HarnessEvent) {
        when (event) {
            is HarnessEvent.RunStarted -> {
                assistantId = null
                _state.update {
                    it.copy(
                        agentId = event.agentId,
                        agentName = event.agentName,
                        providerName = event.providerName,
                        model = event.model,
                        error = null,
                    )
                }
            }
            is HarnessEvent.AgentChanged -> {
                finishAssistant()
                _state.update {
                    it.copy(
                        agentId = event.agentId,
                        agentName = event.agentName,
                        items = it.items + HarnessItem(id = nextId("notice"), kind = HarnessItemKind.Notice, text = "已转交给「${event.agentName}」"),
                    )
                }
            }
            is HarnessEvent.TextDelta -> {
                val id = ensureAssistant()
                updateItem(id) { it.copy(text = it.text + event.text) }
            }
            is HarnessEvent.ReasoningDelta -> {
                val id = ensureAssistant()
                updateItem(id) { it.copy(reasoning = it.reasoning + event.text) }
            }
            is HarnessEvent.ToolCallStarted -> {
                finishAssistant()
                _state.update { s ->
                    val exists = s.items.any { it.kind == HarnessItemKind.Tool && it.toolCallId == event.callId }
                    if (exists) s.copy(items = s.items.map {
                        if (it.kind == HarnessItemKind.Tool && it.toolCallId == event.callId)
                            it.copy(toolName = event.name, toolLabel = event.label, toolStatus = HarnessToolStatus.Running)
                        else it
                    }) else s.copy(
                        items = s.items + HarnessItem(
                            id = nextId("tool"), kind = HarnessItemKind.Tool,
                            toolCallId = event.callId, toolName = event.name, toolLabel = event.label,
                            toolStatus = HarnessToolStatus.Running, toolSummary = "正在执行…",
                        ),
                    )
                }
            }
            is HarnessEvent.ToolApprovalRequired -> {
                _state.update { s ->
                    s.copy(
                        approval = HarnessApproval(event.callId, event.name, event.title, event.detail),
                        items = s.items.map {
                            if (it.kind == HarnessItemKind.Tool && it.toolCallId == event.callId)
                                it.copy(toolStatus = HarnessToolStatus.PendingApproval, toolSummary = event.title)
                            else it
                        },
                    )
                }
            }
            is HarnessEvent.ToolCompleted -> {
                _state.update { s ->
                    val mapped = s.items.map {
                        if (it.kind == HarnessItemKind.Tool && it.toolCallId == event.callId)
                            it.copy(
                                toolStatus = HarnessToolStatus.Completed,
                                toolSummary = event.summary,
                                toolData = event.data,
                                nextActions = event.nextActions,
                            )
                        else it
                    }
                    s.copy(
                        approval = if (s.approval?.callId == event.callId) null else s.approval,
                        items = mapped,
                    )
                }
            }
            is HarnessEvent.ToolFailed -> {
                _state.update { s ->
                    s.copy(
                        approval = if (s.approval?.callId == event.callId) null else s.approval,
                        items = s.items.map {
                            if (it.kind == HarnessItemKind.Tool && it.toolCallId == event.callId)
                                it.copy(toolStatus = HarnessToolStatus.Failed, toolSummary = "${event.code}：${event.message}")
                            else it
                        },
                    )
                }
            }
            is HarnessEvent.Usage -> _state.update { it.copy(usageIn = event.inputTokens ?: it.usageIn, usageOut = event.outputTokens ?: it.usageOut) }
            is HarnessEvent.MessageCompleted -> {
                finishAssistant()
                _state.update { it.copy(running = false, approval = null) }
                _state.value.items.lastOrNull { it.kind == HarnessItemKind.Assistant && it.text.isNotBlank() }?.text?.let(::speakIfEnabled)
            }
            is HarnessEvent.RunHistory -> _state.update { it.copy(history = event.messages) }
            is HarnessEvent.RunFailed -> {
                finishRun()
                append(HarnessItem(id = nextId("error"), kind = HarnessItemKind.Error, text = event.message, toolData = null))
            }
            HarnessEvent.RunCancelled -> if (_state.value.running) finishRun("已停止生成")
        }
    }

    // ---- 可选系统朗读（默认关闭；只在本机 TextToSpeech 引擎中读回答）----

    private fun speakIfEnabled(text: String) {
        if (!manager.store.state.value.ttsEnabled) return
        val clean = text.replace(Regex("[#*`>_~\\[\\]()]"), " ").replace(Regex("\\s+"), " ").trim().take(600)
        if (clean.isEmpty()) return
        val engine = tts
        if (engine != null && ttsReady) {
            runCatching { engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "harness") }
            return
        }
        pendingSpeech = clean
        if (engine == null) {
            runCatching {
                tts = TextToSpeech(context.applicationContext) { status ->
                    ttsReady = status == TextToSpeech.SUCCESS
                    if (ttsReady) {
                        runCatching { tts?.language = Locale.getDefault() }
                        pendingSpeech?.let { p ->
                            pendingSpeech = null
                            runCatching { tts?.speak(p, TextToSpeech.QUEUE_FLUSH, null, "harness") }
                        }
                    }
                }
            }.onFailure { pendingSpeech = null }
        }
    }

    companion object {
        const val MAX_IMAGES = 4
    }
}
