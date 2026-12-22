package com.github.mytv.box.harness

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** 所有模型协议共用的宽松 JSON。 */
val HarnessJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    encodeDefaults = true
    explicitNulls = false
}

/** 用户接入的模型服务类型。 */
@Serializable
enum class ProviderKind(val label: String, val defaultBaseUrl: String) {
    OpenAiChat("OpenAI 兼容", "https://api.openai.com/v1"),
    OpenAiResponses("OpenAI Responses", "https://api.openai.com/v1"),
    Anthropic("Anthropic", "https://api.anthropic.com"),
    Gemini("Gemini", "https://generativelanguage.googleapis.com/v1beta"),
    Ollama("Ollama", "http://localhost:11434"),
    AzureOpenAi("Azure OpenAI", "https://example.openai.azure.com"),
}

/** 用户主动选择的推理级别；默认不发送任何厂商推理参数，避免不支持的服务报错。 */
@Serializable
enum class ReasoningLevel(
    val label: String,
    val wire: String,
    val anthropicBudget: Int = 0,
    val geminiBudget: Int = 0,
) {
    Default("模型默认", ""),
    Low("低", "low", anthropicBudget = 1024, geminiBudget = 1024),
    Medium("中", "medium", anthropicBudget = 2048, geminiBudget = 4096),
    High("高", "high", anthropicBudget = 4096, geminiBudget = 8192),
}

/** 一个模型配置；API Key 不在其中，存在平台的加密存储里，只在发请求时解密。 */
@Serializable
data class ProviderProfile(
    val id: String,
    val name: String,
    val kind: ProviderKind = ProviderKind.OpenAiChat,
    val baseUrl: String = ProviderKind.OpenAiChat.defaultBaseUrl,
    val model: String = "",
    /** Azure OpenAI 的 api-version；其它协议留空。 */
    val apiVersion: String = "",
    val stream: Boolean = true,
    val toolsEnabled: Boolean = true,
    /** 该模型支持图片输入。不支持时界面会在发送前拦住带图消息。 */
    val supportsVision: Boolean = true,
    /** 推理级别：默认不传；低 / 中 / 高按各协议原生参数发送。 */
    val reasoningLevel: ReasoningLevel = ReasoningLevel.Default,
    val extraHeaders: Map<String, String> = emptyMap(),
    /** 给设置页显示的模型列表缓存，逗号分隔。 */
    val availableModels: List<String> = emptyList(),
    /** 上次连接测试的结果，空 = 还没测过。 */
    val lastTest: String = "",
)

/** 随消息一起发送的图片（Base64，不含 data: 前缀）。 */
@Serializable
data class ImageAttachment(val mimeType: String, val base64: String, val name: String = "")

@Serializable
data class ToolCall(val id: String, val name: String, val arguments: String = "{}")

@Serializable
enum class Role { User, Assistant, Tool }

/**
 * 内部统一消息。工具结果作为 [Role.Tool] 消息保留在历史里，三个协议各自转换：
 * OpenAI 的 role=tool、Anthropic 的 tool_result 块、Gemini / Ollama 的 functionResponse / tool。
 */
@Serializable
data class ChatMessage(
    val role: Role,
    val text: String = "",
    val images: List<ImageAttachment> = emptyList(),
    val toolCalls: List<ToolCall> = emptyList(),
    val toolCallId: String? = null,
    val toolName: String? = null,
    val toolError: Boolean = false,
    /** 仅界面与历史解析用：这条消息来自哪个工具（数据卡片渲染）。 */
    val toolSummary: String = "",
    /** 保留模型推理内容与签名，Anthropic 开启 thinking 的工具循环需要原样回传。 */
    val reasoning: String = "",
    val reasoningSignature: String = "",
)

/** 工具的数据权限级别：界面和网关据此决定提示或确认。 */
enum class RiskLevel(val label: String) {
    ReadApp("应用状态"),
    ReadPersonal("个人记录"),
    Controlled("受控操作"),
    Write("写入 / 删除"),
    ;
    val needsApproval: Boolean get() = this == Controlled || this == Write
}

/** 工具定义：name / description / JSON Schema。 */
data class ToolSpec(
    val name: String,
    val description: String,
    val inputSchema: JsonObject,
    val risk: RiskLevel = RiskLevel.ReadApp,
    /** 用户界面上显示的短名。 */
    val label: String = name,
)

data class NextAction(
    val type: String,
    val label: String,
    val target: String = "",
    val expiresInSec: Int? = null,
)

/** 工具执行结果信封。 */
data class ToolResult(
    val ok: Boolean,
    val summary: String,
    val data: JsonElement? = null,
    val errorCode: String? = null,
    val nextActions: List<NextAction> = emptyList(),
) {
    fun toEnvelope(): JsonObject = buildJsonObject {
        put("ok", ok)
        put("summary", summary)
        if (errorCode != null) put("errorCode", errorCode)
        if (data != null) put("data", data)
        putJsonArray("nextActions") {
            nextActions.forEach { a ->
                addJsonObject {
                    put("type", a.type)
                    put("label", a.label)
                    if (a.target.isNotBlank()) put("target", a.target)
                    a.expiresInSec?.let { put("expiresInSec", it) }
                }
            }
        }
    }

    fun encode(): String = HarnessJson.encodeToString(JsonObject.serializer(), toEnvelope())

    companion object {
        fun error(code: String, message: String) = ToolResult(false, message, errorCode = code)
        fun ok(summary: String, data: JsonElement? = null, nextActions: List<NextAction> = emptyList()) =
            ToolResult(true, summary, data = data, nextActions = nextActions)
    }
}

/** Provider 层的增量：只包含模型生成的文本与可公开的推理摘要。 */
sealed interface ProviderDelta {
    data class Text(val text: String) : ProviderDelta
    data class Reasoning(val text: String) : ProviderDelta
}

data class UsageInfo(val inputTokens: Int? = null, val outputTokens: Int? = null)

/** 一次模型调用的结果（工具参数已经按 index / item 聚合成完整字符串）。 */
data class ProviderResult(
    val text: String = "",
    val reasoning: String = "",
    val reasoningSignature: String = "",
    val toolCalls: List<ToolCall> = emptyList(),
    val stopReason: String = "stop",
    val usage: UsageInfo? = null,
)

data class ConnectionTest(
    val ok: Boolean,
    val message: String,
    val latencyMs: Long,
    val streamOk: Boolean = false,
    val models: List<String> = emptyList(),
)

/** Provider 请求：系统提示、历史消息与可选工具。 */
data class ProviderRequest(
    val profile: ProviderProfile,
    val apiKey: String?,
    val model: String,
    val systemPrompt: String,
    val messages: List<ChatMessage>,
    val tools: List<ToolSpec> = emptyList(),
    val maxTokens: Int = 4096,
    val stream: Boolean = true,
)

/** 运行期间推送给界面的统一事件。界面不依赖任何厂商的原始字段。 */
sealed interface HarnessEvent {
    data class RunStarted(
        val runId: String,
        val agentId: String,
        val agentName: String,
        val providerName: String,
        val model: String,
    ) : HarnessEvent

    data class AgentChanged(val agentId: String, val agentName: String) : HarnessEvent
    data class TextDelta(val text: String) : HarnessEvent
    data class ReasoningDelta(val text: String) : HarnessEvent
    data class ToolCallStarted(val callId: String, val name: String, val label: String) : HarnessEvent
    data class ToolApprovalRequired(
        val callId: String,
        val name: String,
        val title: String,
        val detail: String,
    ) : HarnessEvent

    data class ToolCompleted(
        val callId: String,
        val name: String,
        val summary: String,
        val data: JsonElement? = null,
        val nextActions: List<NextAction> = emptyList(),
    ) : HarnessEvent

    data class ToolFailed(val callId: String, val name: String, val code: String, val message: String) : HarnessEvent
    data class Usage(val inputTokens: Int? = null, val outputTokens: Int? = null) : HarnessEvent
    data class MessageCompleted(val stopReason: String) : HarnessEvent
    /** 本轮结束后完整的多轮上下文（含工具调用与工具结果），界面保存后用于下一轮请求。 */
    data class RunHistory(val messages: List<ChatMessage>) : HarnessEvent
    data class RunFailed(val code: String, val message: String) : HarnessEvent
    data object RunCancelled : HarnessEvent
}

/** 统一的 harness 异常：code 供界面与测试区分鉴权、网络、协议错误。 */
class HarnessException(
    val code: String,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.contentOrNull

fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()

fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray

/** 宽松解析工具参数：模型偶尔会给空串或空白，统一下成 "{}"。 */
fun parseToolArguments(raw: String): JsonObject? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return buildJsonObject { }
    return runCatching { HarnessJson.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
}

/** 构造一个标准 JSON Schema 对象的小工具。 */
fun objectSchema(vararg properties: Pair<String, JsonElement>, required: List<String> = emptyList()): JsonObject = buildJsonObject {
    put("type", "object")
    put("additionalProperties", false)
    putJsonObject("properties") {
        properties.forEach { (name, schema) -> put(name, schema) }
    }
    if (required.isNotEmpty()) putJsonArray("required") { required.forEach { add(it) } }
}

fun stringSchema(description: String, enum: List<String>? = null): JsonElement = buildJsonObject {
    put("type", "string")
    put("description", description)
    if (enum != null) putJsonArray("enum") { enum.forEach { add(it) } }
}

fun intSchema(description: String, minimum: Int? = null, maximum: Int? = null): JsonElement = buildJsonObject {
    put("type", "integer")
    put("description", description)
    if (minimum != null) put("minimum", minimum)
    if (maximum != null) put("maximum", maximum)
}

fun numberSchema(description: String, minimum: Double? = null, maximum: Double? = null): JsonElement = buildJsonObject {
    put("type", "number")
    put("description", description)
    if (minimum != null) put("minimum", minimum)
    if (maximum != null) put("maximum", maximum)
}

fun boolSchema(description: String): JsonElement = buildJsonObject {
    put("type", "boolean")
    put("description", description)
}

fun stringArraySchema(description: String): JsonElement = buildJsonObject {
    put("type", "array")
    put("description", description)
    putJsonObject("items") { put("type", "string") }
}
