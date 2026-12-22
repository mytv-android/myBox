package com.github.mytv.box.harness

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request

/** Ollama /api/chat：NDJSON 逐行流，工具调用参数是完整对象；图片放在 images 数组里。 */
class OllamaProvider(client: OkHttpClient) : BaseProvider(client) {
    override val kind: ProviderKind = ProviderKind.Ollama

    private fun endpoint(profile: ProviderProfile): String {
        val base = profile.baseUrl.trim().trimEnd('/')
        return when {
            base.endsWith("/api/chat") -> base
            base.endsWith("/api") -> "$base/chat"
            else -> "$base/api/chat"
        }
    }

    private fun requestBuilder(profile: ProviderProfile, apiKey: String?, url: String): Request.Builder {
        val b = Request.Builder().url(url)
        if (!apiKey.isNullOrBlank()) b.header("Authorization", "Bearer $apiKey")
        profile.extraHeaders.forEach { (k, v) -> if (k.isNotBlank()) b.header(k, v) }
        return b
    }

    private fun convertMessage(m: ChatMessage): JsonObject = buildJsonObject {
        when (m.role) {
            Role.User -> {
                put("role", "user")
                put("content", m.text)
                if (m.images.isNotEmpty()) {
                    putJsonArray("images") { m.images.forEach { add(it.base64) } }
                }
            }
            Role.Assistant -> {
                put("role", "assistant")
                put("content", m.text)
                if (m.toolCalls.isNotEmpty()) {
                    putJsonArray("tool_calls") {
                        m.toolCalls.forEach { call ->
                            addJsonObject {
                                putJsonObject("function") {
                                    put("name", call.name)
                                    put("arguments", parseToolArguments(call.arguments) ?: JsonObject(emptyMap()))
                                }
                            }
                        }
                    }
                }
            }
            Role.Tool -> {
                put("role", "tool")
                put("content", m.text)
                m.toolName?.takeIf { it.isNotBlank() }?.let { put("tool_name", it) }
            }
        }
    }

    private fun body(request: ProviderRequest): JsonObject = buildJsonObject {
        put("model", request.model)
        put("stream", request.stream)
        putJsonArray("messages") {
            if (request.systemPrompt.isNotBlank()) {
                addJsonObject {
                    put("role", "system")
                    put("content", request.systemPrompt)
                }
            }
            request.messages.forEach { add(convertMessage(it)) }
        }
        putJsonObject("options") { put("num_predict", request.maxTokens) }
        if (request.profile.reasoningLevel != ReasoningLevel.Default) {
            put("think", request.profile.reasoningLevel.wire)
        }
        if (request.profile.toolsEnabled && request.tools.isNotEmpty()) {
            putJsonArray("tools") {
                request.tools.forEach { tool ->
                    addJsonObject {
                        put("type", "function")
                        putJsonObject("function") {
                            put("name", tool.name)
                            put("description", tool.description)
                            put("parameters", tool.inputSchema)
                        }
                    }
                }
            }
        }
    }

    override suspend fun complete(request: ProviderRequest, onDelta: suspend (ProviderDelta) -> Unit): ProviderResult {
        val req = requestBuilder(request.profile, request.apiKey, endpoint(request.profile))
            .header("Accept", if (request.stream) "application/x-ndjson" else "application/json")
            .post(body(request).toString().mediaJson())
            .build()
        return if (request.stream) streamComplete(req, onDelta) else nonStreamComplete(req)
    }

    private suspend fun streamComplete(req: Request, onDelta: suspend (ProviderDelta) -> Unit): ProviderResult {
        val text = StringBuilder()
        val reasoning = StringBuilder()
        val calls = LinkedHashMap<Int, ToolCall>()
        var finish = "stop"
        var usage: UsageInfo? = null

        suspend fun handle(root: JsonObject) {
            root.obj("error")?.let { err ->
                throw HarnessException("UPSTREAM", "模型服务返回错误：${err.str("message") ?: "未知错误"}")
            }
            val msg = root.obj("message")
            msg?.str("thinking")?.takeIf { it.isNotEmpty() }?.let {
                reasoning.append(it); onDelta(ProviderDelta.Reasoning(it))
            }
            msg?.str("content")?.takeIf { it.isNotEmpty() }?.let {
                text.append(it); onDelta(ProviderDelta.Text(it))
            }
            msg?.arr("tool_calls")?.forEachIndexed { i, element ->
                val tc = element as? JsonObject ?: return@forEachIndexed
                val fn = tc.obj("function") ?: return@forEachIndexed
                val name = fn.str("name").orEmpty()
                if (name.isNotBlank()) {
                    val args = fn["arguments"]?.let {
                        if (it is JsonObject) it.toString() else it.toString()
                    } ?: "{}"
                    calls[i] = ToolCall(
                        id = tc.str("id") ?: "call_${name}_$i",
                        name = name,
                        arguments = args,
                    )
                }
            }
            if (root.bool("done") == true) {
                finish = when (root.str("done_reason")?.lowercase()) {
                    "length" -> "length"
                    else -> if (calls.isNotEmpty()) "tool_calls" else "stop"
                }
                val input = root.int("prompt_eval_count")
                val output = root.int("eval_count")
                if (input != null || output != null) usage = UsageInfo(input, output)
            }
        }

        client.streamLines(req) { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return@streamLines
            val root = runCatching { HarnessJson.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
                ?: throw HarnessException("PROTOCOL", "模型服务返回了无法解析的 NDJSON 行")
            handle(root)
        }
        val result = calls.values.toList()
        return ProviderResult(
            text = text.toString(),
            reasoning = reasoning.toString(),
            toolCalls = result,
            stopReason = if (result.isNotEmpty()) "tool_calls" else finish,
            usage = usage,
        )
    }

    private suspend fun nonStreamComplete(req: Request): ProviderResult {
        val raw = client.jsonRequest(req)
        val root = runCatching { HarnessJson.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            ?: throw HarnessException("PROTOCOL", "模型服务返回了无法解析的 JSON")
        root.obj("error")?.let { throw HarnessException("UPSTREAM", it.str("message") ?: "模型服务返回错误") }
        val msg = root.obj("message")
        val calls = ArrayList<ToolCall>()
        msg?.arr("tool_calls")?.forEachIndexed { i, element ->
            val tc = element as? JsonObject ?: return@forEachIndexed
            val fn = tc.obj("function") ?: return@forEachIndexed
            val name = fn.str("name").orEmpty()
            if (name.isNotBlank()) {
                calls += ToolCall(
                    id = tc.str("id") ?: "call_${name}_$i",
                    name = name,
                    arguments = fn["arguments"]?.toString() ?: "{}",
                )
            }
        }
        val stop = when {
            calls.isNotEmpty() -> "tool_calls"
            root.str("done_reason")?.lowercase() == "length" -> "length"
            else -> "stop"
        }
        val usage = UsageInfo(root.int("prompt_eval_count"), root.int("eval_count"))
            .takeIf { it.inputTokens != null || it.outputTokens != null }
        return ProviderResult(
            text = msg?.str("content").orEmpty(),
            reasoning = msg?.str("thinking").orEmpty(),
            toolCalls = calls,
            stopReason = stop,
            usage = usage,
        )
    }

    override suspend fun listModels(profile: ProviderProfile, apiKey: String?): List<String> {
        val base = profile.baseUrl.trim().trimEnd('/')
        val url = when {
            base.endsWith("/api/tags") -> base
            base.endsWith("/api") -> "$base/tags"
            else -> "$base/api/tags"
        }
        val req = requestBuilder(profile, apiKey, url).get().build()
        val raw = client.jsonRequest(req)
        val obj = runCatching { HarnessJson.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyList()
        return (obj.arr("models") ?: return emptyList())
            .mapNotNull { (it as? JsonObject)?.str("name")?.takeIf { n -> n.isNotBlank() } }
    }
}
