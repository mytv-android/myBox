package com.github.mytv.box.harness

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request

/** Anthropic Messages API：流式 input_json_delta 聚合工具入参，图片用 base64 source 块。 */
class AnthropicProvider(client: OkHttpClient) : BaseProvider(client) {
    override val kind: ProviderKind = ProviderKind.Anthropic

    private fun endpoint(profile: ProviderProfile, path: String): String {
        val base = profile.baseUrl.trim().trimEnd('/')
        return when {
            base.endsWith(path) -> base
            base.endsWith("/v1") -> "$base${path.removePrefix("/v1")}"
            else -> "$base$path"
        }
    }

    private fun requestBuilder(profile: ProviderProfile, apiKey: String?, url: String): Request.Builder {
        val b = Request.Builder().url(url)
        if (!apiKey.isNullOrBlank()) {
            b.header("x-api-key", apiKey)
            if (!profile.baseUrl.contains("anthropic.com")) b.header("Authorization", "Bearer $apiKey")
        }
        b.header("anthropic-version", profile.apiVersion.ifBlank { "2023-06-01" })
        profile.extraHeaders.forEach { (k, v) -> if (k.isNotBlank()) b.header(k, v) }
        return b
    }

    private class Msg(val role: String, val blocks: MutableList<JsonElement>)

    private fun convertMessages(messages: List<ChatMessage>): List<JsonObject> {
        val out = ArrayList<Msg>()
        fun add(role: String, block: JsonElement) {
            val last = out.lastOrNull()
            if (last != null && last.role == role) last.blocks += block
            else out += Msg(role, mutableListOf(block))
        }
        messages.forEach { m ->
            when (m.role) {
                Role.User -> {
                    if (m.text.isNotBlank()) {
                        add("user", buildJsonObject {
                            put("type", "text")
                            put("text", m.text)
                        })
                    }
                    m.images.forEach { img ->
                        add("user", buildJsonObject {
                            put("type", "image")
                            putJsonObject("source") {
                                put("type", "base64")
                                put("media_type", img.mimeType)
                                put("data", img.base64)
                            }
                        })
                    }
                    if (m.text.isBlank() && m.images.isEmpty()) {
                        add("user", buildJsonObject {
                            put("type", "text")
                            put("text", "（空消息）")
                        })
                    }
                }
                Role.Assistant -> {
                    if (m.reasoning.isNotBlank() && m.reasoningSignature.isNotBlank()) {
                        add("assistant", buildJsonObject {
                            put("type", "thinking")
                            put("thinking", m.reasoning)
                            put("signature", m.reasoningSignature)
                        })
                    }
                    if (m.text.isNotBlank()) {
                        add("assistant", buildJsonObject {
                            put("type", "text")
                            put("text", m.text)
                        })
                    }
                    m.toolCalls.forEach { call ->
                        add("assistant", buildJsonObject {
                            put("type", "tool_use")
                            put("id", call.id)
                            put("name", call.name)
                            put("input", parseToolArguments(call.arguments) ?: JsonObject(emptyMap()))
                        })
                    }
                }
                Role.Tool -> {
                    add("user", buildJsonObject {
                        put("type", "tool_result")
                        put("tool_use_id", m.toolCallId.orEmpty())
                        put("content", m.text)
                        if (m.toolError) put("is_error", true)
                    })
                }
            }
        }
        return out.map { msg ->
            buildJsonObject {
                put("role", msg.role)
                putJsonArray("content") { msg.blocks.forEach { add(it) } }
            }
        }
    }

    /** 4.6 及更新的模型用 adaptive thinking + output_config.effort；旧模型仍用 budget_tokens。 */
    private fun usesAdaptiveThinking(model: String): Boolean =
        Regex("""claude-(?:opus|sonnet|fable|haiku)-(?:[5-9](?:[.-]|$)|4[.-][6-9])""")
            .containsMatchIn(model.trim().lowercase())

    private fun body(request: ProviderRequest): JsonObject {
        val converted = convertMessages(request.messages)
        val level = request.profile.reasoningLevel
        val adaptive = level != ReasoningLevel.Default && usesAdaptiveThinking(request.model)
        val maxTokens = if (level != ReasoningLevel.Default && !adaptive) {
            maxOf(request.maxTokens, level.anthropicBudget + 1024)
        } else request.maxTokens
        return buildJsonObject {
            put("model", request.model)
            put("max_tokens", maxTokens)
            put("stream", request.stream)
            if (level != ReasoningLevel.Default) {
                if (adaptive) {
                    putJsonObject("thinking") { put("type", "adaptive") }
                    putJsonObject("output_config") { put("effort", level.wire) }
                } else {
                    putJsonObject("thinking") {
                        put("type", "enabled")
                        put("budget_tokens", level.anthropicBudget)
                    }
                }
            }
            if (request.systemPrompt.isNotBlank()) put("system", request.systemPrompt)
            put("messages", JsonArray(converted))
            if (request.profile.toolsEnabled && request.tools.isNotEmpty()) {
                putJsonArray("tools") {
                    request.tools.forEach { tool ->
                        addJsonObject {
                            put("name", tool.name)
                            put("description", tool.description)
                            put("input_schema", tool.inputSchema)
                        }
                    }
                }
                putJsonObject("tool_choice") { put("type", "auto") }
            }
        }
    }

    override suspend fun complete(request: ProviderRequest, onDelta: suspend (ProviderDelta) -> Unit): ProviderResult {
        val req = requestBuilder(request.profile, request.apiKey, endpoint(request.profile, "/v1/messages"))
            .header("Accept", if (request.stream) "text/event-stream" else "application/json")
            .post(body(request).toString().mediaJson())
            .build()
        return if (request.stream) streamComplete(req, onDelta) else nonStreamComplete(req)
    }

    private suspend fun streamComplete(req: Request, onDelta: suspend (ProviderDelta) -> Unit): ProviderResult {
        val text = StringBuilder()
        val reasoning = StringBuilder()
        val reasoningSignature = StringBuilder()
        val acc = ToolCallAccumulator()
        var stopReason: String? = null
        var inputTokens: Int? = null
        var outputTokens: Int? = null
        val sse = SseAccumulator()

        suspend fun handle(ev: SseEvent) {
            val data = ev.data.trim()
            if (data.isEmpty()) return
            val root = runCatching { HarnessJson.parseToJsonElement(data) as? JsonObject }.getOrNull() ?: return
            when (val type = root.str("type") ?: ev.event) {
                "message_start" -> {
                    root.obj("message")?.obj("usage")?.let { u ->
                        inputTokens = u.int("input_tokens")
                        outputTokens = u.int("output_tokens")
                    }
                }
                "content_block_start" -> {
                    val index = root.int("index") ?: 0
                    val block = root.obj("content_block")
                    when (block?.str("type")) {
                        "tool_use" -> acc.append(
                            "index:$index", block.str("id"), block.str("name"), null, index,
                        )
                        "text" -> block.str("text")?.takeIf { it.isNotEmpty() }?.let {
                            text.append(it); onDelta(ProviderDelta.Text(it))
                        }
                        "thinking" -> {
                            block.str("thinking")?.takeIf { it.isNotEmpty() }?.let {
                                reasoning.append(it); onDelta(ProviderDelta.Reasoning(it))
                            }
                            block.str("signature")?.takeIf { it.isNotEmpty() }?.let { reasoningSignature.append(it) }
                        }
                    }
                }
                "content_block_delta" -> {
                    val index = root.int("index") ?: 0
                    val delta = root.obj("delta")
                    when (delta?.str("type")) {
                        "text_delta" -> delta.str("text")?.takeIf { it.isNotEmpty() }?.let {
                            text.append(it); onDelta(ProviderDelta.Text(it))
                        }
                        "thinking_delta" -> delta.str("thinking")?.takeIf { it.isNotEmpty() }?.let {
                            reasoning.append(it); onDelta(ProviderDelta.Reasoning(it))
                        }
                        "input_json_delta" -> {
                            val partial = delta.str("partial_json").orEmpty()
                            if (partial.isNotEmpty()) acc.append("index:$index", null, null, partial, index)
                        }
                        "signature_delta" -> delta.str("signature")?.takeIf { it.isNotEmpty() }?.let { reasoningSignature.append(it) }
                    }
                }
                "message_delta" -> {
                    root.obj("delta")?.str("stop_reason")?.let { stopReason = it }
                    root.obj("usage")?.let { u -> u.int("output_tokens")?.let { outputTokens = it } }
                }
                "message_stop" -> Unit
                "error" -> {
                    val err = root.obj("error")
                    throw HarnessException(
                        "UPSTREAM",
                        "模型服务返回错误：${err?.str("message") ?: root.str("message") ?: "未知错误"}",
                    )
                }
                else -> {
                    // ping 等事件忽略；未知类型不参与内容聚合
                    if (type != null && type.startsWith("error")) {
                        throw HarnessException("UPSTREAM", root.str("message") ?: "模型服务返回错误")
                    }
                }
            }
        }

        client.streamLines(req) { line -> sse.feed(line)?.let { handle(it) } }
        sse.flush()?.let { handle(it) }

        val calls = acc.build()
        val stop = when (stopReason) {
            "max_tokens" -> "length"
            "refusal" -> "content_filter"
            "tool_use" -> "tool_calls"
            else -> if (calls.isNotEmpty()) "tool_calls" else "stop"
        }
        val usage = if (inputTokens != null || outputTokens != null) UsageInfo(inputTokens, outputTokens) else null
        return ProviderResult(
            text = text.toString(),
            reasoning = reasoning.toString(),
            reasoningSignature = reasoningSignature.toString(),
            toolCalls = calls,
            stopReason = stop,
            usage = usage,
        )
    }

    private suspend fun nonStreamComplete(req: Request): ProviderResult {
        val raw = client.jsonRequest(req)
        val root = runCatching { HarnessJson.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            ?: throw HarnessException("PROTOCOL", "模型服务返回了无法解析的 JSON")
        root.obj("error")?.let { throw HarnessException("UPSTREAM", it.str("message") ?: "模型服务返回错误") }
        val text = StringBuilder()
        val reasoning = StringBuilder()
        val reasoningSignature = StringBuilder()
        val calls = ArrayList<ToolCall>()
        (root.arr("content") ?: JsonArray(emptyList())).forEach { element ->
            val block = element as? JsonObject ?: return@forEach
            when (block.str("type")) {
                "text" -> text.append(block.str("text").orEmpty())
                "thinking" -> {
                    reasoning.append(block.str("thinking").orEmpty())
                    reasoningSignature.append(block.str("signature").orEmpty())
                }
                "tool_use" -> {
                    val name = block.str("name").orEmpty()
                    if (name.isNotBlank()) {
                        calls += ToolCall(
                            id = block.str("id") ?: "call_${calls.size}",
                            name = name,
                            arguments = block["input"]?.toString() ?: "{}",
                        )
                    }
                }
            }
        }
        val stop = when (root.str("stop_reason")) {
            "max_tokens" -> "length"
            "refusal" -> "content_filter"
            "tool_use" -> "tool_calls"
            else -> if (calls.isNotEmpty()) "tool_calls" else "stop"
        }
        val usage = root.obj("usage")?.let { UsageInfo(it.int("input_tokens"), it.int("output_tokens")) }
        return ProviderResult(
            text = text.toString(),
            reasoning = reasoning.toString(),
            reasoningSignature = reasoningSignature.toString(),
            toolCalls = calls,
            stopReason = stop,
            usage = usage,
        )
    }

    override suspend fun listModels(profile: ProviderProfile, apiKey: String?): List<String> {
        val url = endpoint(profile, "/v1/models")
        val req = requestBuilder(profile, apiKey, url).get().build()
        val raw = client.jsonRequest(req)
        val obj = runCatching { HarnessJson.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyList()
        return (obj.arr("data") ?: return emptyList())
            .mapNotNull { (it as? JsonObject)?.str("id")?.takeIf { id -> id.isNotBlank() } }
    }
}

/** Gemini generateContent / streamGenerateContent?alt=sse 适配器。 */
class GeminiProvider(client: OkHttpClient) : BaseProvider(client) {
    override val kind: ProviderKind = ProviderKind.Gemini

    private fun endpoint(profile: ProviderProfile, model: String, stream: Boolean): String {
        val base = profile.baseUrl.trim().trimEnd('/')
        val action = if (stream) "streamGenerateContent?alt=sse" else "generateContent"
        val modelPath = if (model.startsWith("models/")) model else "models/$model"
        return when {
            base.endsWith(":generateContent") || base.contains(":streamGenerateContent") ->
                if (stream) base.substringBefore(":generateContent").let { b ->
                    if (b.contains(":streamGenerateContent")) base else "$b:streamGenerateContent?alt=sse"
                } else base
            else -> "$base/$modelPath:$action"
        }
    }

    private fun requestBuilder(profile: ProviderProfile, apiKey: String?, url: String): Request.Builder {
        val b = Request.Builder().url(url)
        if (!apiKey.isNullOrBlank()) b.header("x-goog-api-key", apiKey)
        profile.extraHeaders.forEach { (k, v) -> if (k.isNotBlank()) b.header(k, v) }
        return b
    }

    private fun partsOf(m: ChatMessage): JsonArray = buildJsonArray {
        if (m.text.isNotBlank()) addJsonObject { put("text", m.text) }
        m.images.forEach { img ->
            addJsonObject {
                putJsonObject("inlineData") {
                    put("mimeType", img.mimeType)
                    put("data", img.base64)
                }
            }
        }
    }

    private fun body(request: ProviderRequest): JsonObject {
        val contents = ArrayList<JsonObject>()
        request.messages.forEach { m ->
            when (m.role) {
                Role.User -> contents += buildJsonObject {
                    put("role", "user")
                    put("parts", partsOf(m))
                }
                Role.Assistant -> {
                    if (m.text.isNotBlank() || m.toolCalls.isNotEmpty()) {
                        contents += buildJsonObject {
                            put("role", "model")
                            putJsonArray("parts") {
                                if (m.text.isNotBlank()) addJsonObject { put("text", m.text) }
                                m.toolCalls.forEach { call ->
                                    addJsonObject {
                                        putJsonObject("functionCall") {
                                            put("name", call.name)
                                            put("args", parseToolArguments(call.arguments) ?: JsonObject(emptyMap()))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Role.Tool -> {
                    // Gemini 的 functionResponse 以 user 角色回传，名称必须是函数名
                    val response = buildJsonObject {
                        val text = m.text
                        val parsed = parseToolArguments(text)
                        if (parsed != null) {
                            put("name", m.toolName.orEmpty())
                            put("response", parsed)
                        } else {
                            put("name", m.toolName.orEmpty())
                            putJsonObject("response") {
                                put("result", text)
                                if (m.toolError) put("error", true)
                            }
                        }
                    }
                    contents += buildJsonObject {
                        put("role", "user")
                        putJsonArray("parts") { addJsonObject { put("functionResponse", response) } }
                    }
                }
            }
        }
        val sys = if (request.systemPrompt.isNotBlank()) buildJsonObject {
            putJsonArray("parts") { addJsonObject { put("text", request.systemPrompt) } }
        } else null
        return buildJsonObject {
            if (sys != null) put("systemInstruction", sys)
            put("contents", JsonArray(contents))
            putJsonObject("generationConfig") {
                put("maxOutputTokens", request.maxTokens)
                val level = request.profile.reasoningLevel
                if (level != ReasoningLevel.Default) {
                    putJsonObject("thinkingConfig") {
                        if (request.model.trim().lowercase().startsWith("gemini-3")) {
                            put("thinkingLevel", level.wire.uppercase())
                        } else {
                            put("thinkingBudget", level.geminiBudget)
                        }
                        put("includeThoughts", true)
                    }
                }
            }
            if (request.profile.toolsEnabled && request.tools.isNotEmpty()) {
                putJsonArray("tools") {
                    addJsonObject {
                        putJsonArray("functionDeclarations") {
                            request.tools.forEach { tool ->
                                addJsonObject {
                                    put("name", tool.name)
                                    put("description", tool.description)
                                    put("parameters", tool.inputSchema)
                                }
                            }
                        }
                    }
                }
                putJsonObject("toolConfig") {
                    putJsonObject("functionCallingConfig") { put("mode", "AUTO") }
                }
            }
        }
    }

    override suspend fun complete(request: ProviderRequest, onDelta: suspend (ProviderDelta) -> Unit): ProviderResult {
        val url = endpoint(request.profile, request.model, request.stream)
        val req = requestBuilder(request.profile, request.apiKey, url)
            .header("Accept", if (request.stream) "text/event-stream" else "application/json")
            .post(body(request).toString().mediaJson())
            .build()
        return if (request.stream) streamComplete(req, onDelta) else nonStreamComplete(req)
    }

    private suspend fun streamComplete(req: Request, onDelta: suspend (ProviderDelta) -> Unit): ProviderResult {
        val text = StringBuilder()
        val reasoning = StringBuilder()
        val acc = ToolCallAccumulator()
        var finish = "stop"
        var usage: UsageInfo? = null
        var sawFunctionCall = false
        val sse = SseAccumulator()

        suspend fun handle(ev: SseEvent) {
            val data = ev.data.trim()
            if (data.isEmpty() || data == "[DONE]") return
            val root = runCatching { HarnessJson.parseToJsonElement(data) as? JsonObject }.getOrNull() ?: return
            root.obj("error")?.let { err ->
                throw HarnessException("UPSTREAM", "模型服务返回错误：${err.str("message") ?: "未知错误"}")
            }
            root.obj("promptFeedback")?.str("blockReason")?.let { reason ->
                throw HarnessException("CONTENT_BLOCKED", "请求被模型安全策略拦截：$reason")
            }
            root.obj("usageMetadata")?.let { u ->
                usage = UsageInfo(u.int("promptTokenCount"), u.int("candidatesTokenCount"))
            }
            val candidate = root.arr("candidates")?.firstOrNull() as? JsonObject ?: return
            candidate.str("finishReason")?.let { reason ->
                finish = when (reason) {
                    "MAX_TOKENS" -> "length"
                    "SAFETY", "RECITATION", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII" -> "content_filter"
                    else -> finish
                }
            }
            val parts = candidate.obj("content")?.arr("parts") ?: return
            parts.forEachIndexed { partIndex, element ->
                val part = element as? JsonObject ?: return@forEachIndexed
                part.str("text")?.let { chunk ->
                    if (chunk.isNotEmpty() && part.bool("thought") != true) {
                        text.append(chunk); onDelta(ProviderDelta.Text(chunk))
                    } else if (chunk.isNotEmpty()) {
                        reasoning.append(chunk); onDelta(ProviderDelta.Reasoning(chunk))
                    }
                }
                part.obj("functionCall")?.let { fc ->
                    sawFunctionCall = true
                    val name = fc.str("name").orEmpty()
                    if (name.isNotBlank()) {
                        acc.append(
                            "index:$partIndex",
                            fc.str("id") ?: "call_${name}_${acc.build().size}",
                            name,
                            fc["args"]?.toString() ?: "{}",
                            partIndex,
                        )
                    }
                }
            }
        }

        client.streamLines(req) { line -> sse.feed(line)?.let { handle(it) } }
        sse.flush()?.let { handle(it) }
        val calls = acc.build()
        val stop = when {
            calls.isNotEmpty() || sawFunctionCall -> "tool_calls"
            else -> finish
        }
        return ProviderResult(
            text = text.toString(),
            reasoning = reasoning.toString(),
            toolCalls = calls,
            stopReason = stop,
            usage = usage,
        )
    }

    private suspend fun nonStreamComplete(req: Request): ProviderResult {
        val raw = client.jsonRequest(req)
        val root = runCatching { HarnessJson.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            ?: throw HarnessException("PROTOCOL", "模型服务返回了无法解析的 JSON")
        root.obj("error")?.let { throw HarnessException("UPSTREAM", it.str("message") ?: "模型服务返回错误") }
        root.obj("promptFeedback")?.str("blockReason")?.let { reason ->
            throw HarnessException("CONTENT_BLOCKED", "请求被模型安全策略拦截：$reason")
        }
        val text = StringBuilder()
        val reasoning = StringBuilder()
        val calls = ArrayList<ToolCall>()
        val candidate = root.arr("candidates")?.firstOrNull() as? JsonObject
        candidate?.obj("content")?.arr("parts")?.forEach { element ->
            val part = element as? JsonObject ?: return@forEach
            part.str("text")?.let { chunk ->
                if (part.bool("thought") == true) reasoning.append(chunk) else text.append(chunk)
            }
            part.obj("functionCall")?.let { fc ->
                val name = fc.str("name").orEmpty()
                if (name.isNotBlank()) {
                    calls += ToolCall(
                        id = fc.str("id") ?: "call_${name}_${calls.size}",
                        name = name,
                        arguments = fc["args"]?.toString() ?: "{}",
                    )
                }
            }
        }
        val finishReason = candidate?.str("finishReason")
        val stop = when {
            calls.isNotEmpty() -> "tool_calls"
            finishReason == "MAX_TOKENS" -> "length"
            finishReason == "SAFETY" || finishReason == "RECITATION" -> "content_filter"
            else -> "stop"
        }
        val usage = root.obj("usageMetadata")?.let {
            UsageInfo(it.int("promptTokenCount"), it.int("candidatesTokenCount"))
        }
        return ProviderResult(
            text = text.toString(),
            reasoning = reasoning.toString(),
            toolCalls = calls,
            stopReason = stop,
            usage = usage,
        )
    }

    override suspend fun listModels(profile: ProviderProfile, apiKey: String?): List<String> {
        val base = profile.baseUrl.trim().trimEnd('/')
        val url = if (base.endsWith("/models")) base else "$base/models"
        val req = requestBuilder(profile, apiKey, url).get().build()
        val raw = client.jsonRequest(req)
        val obj = runCatching { HarnessJson.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyList()
        return (obj.arr("models") ?: return emptyList())
            .mapNotNull { m ->
                (m as? JsonObject)?.str("name")?.removePrefix("models/")?.takeIf { it.isNotBlank() }
            }
    }
}
