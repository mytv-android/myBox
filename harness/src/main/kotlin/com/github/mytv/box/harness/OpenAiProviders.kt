package com.github.mytv.box.harness

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * OpenAI Chat Completions（含 OpenAI 兼容服务与 Azure OpenAI）。流式走 SSE，处理 [DONE]，
 * 工具参数按 index 聚合；支持图片（image_url data URL）。
 */
class OpenAiChatProvider(
    client: OkHttpClient,
    private val azure: Boolean = false,
) : BaseProvider(client) {
    override val kind: ProviderKind = if (azure) ProviderKind.AzureOpenAi else ProviderKind.OpenAiChat

    private fun endpoint(profile: ProviderProfile): String {
        val base = profile.baseUrl.trim().trimEnd('/')
        return if (azure) {
            val version = profile.apiVersion.ifBlank { "2024-10-21" }
            "$base/openai/deployments/${profile.model.trim()}/chat/completions?api-version=$version"
        } else {
            val root = when {
                base.endsWith("/chat/completions") -> base
                base.endsWith("/v1") || base.endsWith("/v1beta") || base.contains("/api/v") -> "$base/chat/completions"
                else -> "$base/v1/chat/completions"
            }
            root
        }
    }

    private fun requestBuilder(profile: ProviderProfile, apiKey: String?): Request.Builder {
        val b = Request.Builder().url(endpoint(profile))
        if (azure) {
            if (!apiKey.isNullOrBlank()) b.header("api-key", apiKey)
        } else if (!apiKey.isNullOrBlank()) {
            b.header("Authorization", "Bearer $apiKey")
        }
        profile.extraHeaders.forEach { (k, v) -> if (k.isNotBlank()) b.header(k, v) }
        return b
    }

    private fun body(request: ProviderRequest): JsonObject = buildJsonObject {
        put("model", request.model)
        put("stream", request.stream)
        if (request.stream && !azure) putJsonObject("stream_options") { put("include_usage", true) }
        put("max_tokens", request.maxTokens)
        if (request.profile.reasoningLevel != ReasoningLevel.Default) {
            put("reasoning_effort", request.profile.reasoningLevel.wire)
        }
        putJsonArray("messages") {
            if (request.systemPrompt.isNotBlank()) {
                addJsonObject {
                    put("role", "system")
                    put("content", request.systemPrompt)
                }
            }
            request.messages.forEach { m -> add(convertMessage(m)) }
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
            put("tool_choice", "auto")
        }
    }

    private fun convertMessage(m: ChatMessage): JsonObject = buildJsonObject {
        when (m.role) {
            Role.User -> {
                put("role", "user")
                if (m.images.isEmpty()) {
                    put("content", m.text)
                } else {
                    putJsonArray("content") {
                        if (m.text.isNotBlank()) addJsonObject { put("type", "text"); put("text", m.text) }
                        m.images.forEach { img ->
                            addJsonObject {
                                put("type", "image_url")
                                putJsonObject("image_url") {
                                    put("url", img.dataUrl())
                                }
                            }
                        }
                    }
                }
            }
            Role.Assistant -> {
                put("role", "assistant")
                if (m.toolCalls.isEmpty()) {
                    put("content", m.text)
                } else {
                    // OpenAI 要求 tool_calls 伴随 content 字段；无文本时用 null
                    if (m.text.isBlank()) put("content", JsonNull) else put("content", m.text)
                    putJsonArray("tool_calls") {
                        m.toolCalls.forEach { call ->
                            addJsonObject {
                                put("id", call.id)
                                put("type", "function")
                                putJsonObject("function") {
                                    put("name", call.name)
                                    put("arguments", call.arguments)
                                }
                            }
                        }
                    }
                }
            }
            Role.Tool -> {
                put("role", "tool")
                put("tool_call_id", m.toolCallId.orEmpty())
                put("content", m.text)
            }
        }
    }

    override suspend fun complete(request: ProviderRequest, onDelta: suspend (ProviderDelta) -> Unit): ProviderResult {
        val req = requestBuilder(request.profile, request.apiKey)
            .header("Accept", if (request.stream) "text/event-stream" else "application/json")
            .post(body(request).toString().mediaJson())
            .build()
        return if (request.stream) streamComplete(req, onDelta) else nonStreamComplete(req)
    }

    private suspend fun streamComplete(req: Request, onDelta: suspend (ProviderDelta) -> Unit): ProviderResult {
        val text = StringBuilder()
        val reasoning = StringBuilder()
        val acc = ToolCallAccumulator()
        var finish: String? = null
        var usage: UsageInfo? = null
        val sse = SseAccumulator()

        suspend fun handle(ev: SseEvent) {
            val data = ev.data.trim()
            if (data.isEmpty() || data == "[DONE]") return
            val root = runCatching { HarnessJson.parseToJsonElement(data) as? JsonObject }.getOrNull()
                ?: throw HarnessException("PROTOCOL", "模型服务返回了无法解析的流式数据")
            root.obj("error")?.let { err ->
                throw HarnessException("UPSTREAM", "模型服务返回错误：${err.str("message") ?: data.take(200)}")
            }
            val choice = (root.arr("choices")?.firstOrNull() as? JsonObject)
            val delta = choice?.obj("delta")
            delta?.str("content")?.takeIf { it.isNotEmpty() }?.let { text.append(it); onDelta(ProviderDelta.Text(it)) }
            // 兼容：部分服务把非流式消息放在 choices[0].message
            (choice?.obj("message"))?.str("content")?.takeIf { it.isNotEmpty() && text.isEmpty() }?.let {
                text.append(it); onDelta(ProviderDelta.Text(it))
            }
            (delta?.str("reasoning_content") ?: delta?.str("reasoning"))?.takeIf { it.isNotEmpty() }?.let {
                reasoning.append(it); onDelta(ProviderDelta.Reasoning(it))
            }
            root.readOpenAiToolCallDeltas(acc)
            root.readOpenAiFinish()?.let { finish = it }
            root.readOpenAiUsage()?.let { usage = it }
        }

        client.streamLines(req) { line ->
            sse.feed(line)?.let { handle(it) }
        }
        sse.flush()?.let { handle(it) }
        return ProviderResult(
            text = text.toString(),
            reasoning = reasoning.toString(),
            toolCalls = acc.build(),
            stopReason = normalizeFinish(finish, acc.build().isNotEmpty()),
            usage = usage,
        )
    }

    private suspend fun nonStreamComplete(req: Request): ProviderResult {
        val raw = client.jsonRequest(req)
        val root = runCatching { HarnessJson.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            ?: throw HarnessException("PROTOCOL", "模型服务返回了无法解析的 JSON")
        root.obj("error")?.let { throw HarnessException("UPSTREAM", it.str("message") ?: "模型服务返回错误") }
        val choice = root.arr("choices")?.firstOrNull() as? JsonObject
            ?: throw HarnessException("PROTOCOL", "响应里没有 choices")
        val message = choice.obj("message") ?: choice.obj("delta")
        val text = message?.str("content").orEmpty()
        val acc = ToolCallAccumulator()
        message?.arr("tool_calls")?.forEachIndexed { i, element ->
            val tc = element as? JsonObject ?: return@forEachIndexed
            val fn = tc.obj("function") ?: return@forEachIndexed
            acc.append("index:$i", tc.str("id"), fn.str("name"), fn.str("arguments"), i)
        }
        val finish = choice.str("finish_reason")
        return ProviderResult(
            text = text,
            reasoning = message?.str("reasoning_content") ?: message?.str("reasoning") ?: "",
            toolCalls = acc.build(),
            stopReason = normalizeFinish(finish, acc.build().isNotEmpty()),
            usage = root.readOpenAiUsage(),
        )
    }

    private fun normalizeFinish(raw: String?, hasTools: Boolean): String {
        val value = raw?.trim()?.lowercase()
        return when (value) {
            "tool_calls", "function_call" -> "tool_calls"
            "length", "max_tokens" -> "length"
            "content_filter" -> "content_filter"
            "stop", "end_turn", "eos", null, "" -> if (hasTools) "tool_calls" else "stop"
            else -> if (hasTools) "tool_calls" else "stop"
        }
    }

    override suspend fun listModels(profile: ProviderProfile, apiKey: String?): List<String> {
        if (azure) return emptyList()
        val base = profile.baseUrl.trim().trimEnd('/')
        val root = when {
            base.endsWith("/models") -> base
            base.endsWith("/v1") -> "$base/models"
            else -> "$base/v1/models"
        }
        val b = Request.Builder().url(root).get()
        if (!apiKey.isNullOrBlank()) b.header("Authorization", "Bearer $apiKey")
        profile.extraHeaders.forEach { (k, v) -> if (k.isNotBlank()) b.header(k, v) }
        val raw = client.jsonRequest(b.build())
        val obj = runCatching { HarnessJson.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyList()
        val data = obj.arr("data") ?: obj.arr("models") ?: return emptyList()
        return data.mapNotNull { (it as? JsonObject)?.str("id") ?: (it as? JsonObject)?.str("name") }
            .filter { it.isNotBlank() }
    }
}

/**
 * OpenAI Responses API：input 数组里可以是普通消息，也可以是 function_call / function_call_output 项。
 * 流式事件线程：response.output_text.delta 与 response.function_call_arguments.delta。
 */
class OpenAiResponsesProvider(client: OkHttpClient) : BaseProvider(client) {
    override val kind: ProviderKind = ProviderKind.OpenAiResponses

    private fun endpoint(profile: ProviderProfile): String {
        val base = profile.baseUrl.trim().trimEnd('/')
        return when {
            base.endsWith("/responses") -> base
            base.endsWith("/v1") -> "$base/responses"
            else -> "$base/v1/responses"
        }
    }

    private fun requestBuilder(profile: ProviderProfile, apiKey: String?): Request.Builder {
        val b = Request.Builder().url(endpoint(profile))
        if (!apiKey.isNullOrBlank()) b.header("Authorization", "Bearer $apiKey")
        profile.extraHeaders.forEach { (k, v) -> if (k.isNotBlank()) b.header(k, v) }
        return b
    }

    private fun inputArray(request: ProviderRequest): JsonArray = buildJsonArray {
        request.messages.forEach { m ->
            when (m.role) {
                Role.User -> addJsonObject {
                    put("role", "user")
                    putJsonArray("content") {
                        if (m.text.isNotBlank()) addJsonObject { put("type", "input_text"); put("text", m.text) }
                        m.images.forEach { img ->
                            addJsonObject {
                                put("type", "input_image")
                                put("image_url", img.dataUrl())
                            }
                        }
                    }
                }
                Role.Assistant -> {
                    if (m.text.isNotBlank()) {
                        addJsonObject {
                            put("role", "assistant")
                            put("content", m.text)
                        }
                    }
                    m.toolCalls.forEach { call ->
                        addJsonObject {
                            put("type", "function_call")
                            put("call_id", call.id)
                            put("name", call.name)
                            put("arguments", call.arguments)
                        }
                    }
                }
                Role.Tool -> addJsonObject {
                    put("type", "function_call_output")
                    put("call_id", m.toolCallId.orEmpty())
                    put("output", m.text)
                }
            }
        }
    }

    private fun body(request: ProviderRequest): JsonObject = buildJsonObject {
        put("model", request.model)
        put("instructions", request.systemPrompt)
        put("input", inputArray(request))
        put("stream", request.stream)
        put("store", false)
        put("max_output_tokens", request.maxTokens)
        if (request.profile.reasoningLevel != ReasoningLevel.Default) {
            putJsonObject("reasoning") {
                put("effort", request.profile.reasoningLevel.wire)
                put("summary", "auto")
            }
        }
        if (request.profile.toolsEnabled && request.tools.isNotEmpty()) {
            putJsonArray("tools") {
                request.tools.forEach { tool ->
                    addJsonObject {
                        put("type", "function")
                        put("name", tool.name)
                        put("description", tool.description)
                        put("parameters", tool.inputSchema)
                    }
                }
            }
        }
    }

    override suspend fun complete(request: ProviderRequest, onDelta: suspend (ProviderDelta) -> Unit): ProviderResult {
        val req = requestBuilder(request.profile, request.apiKey)
            .header("Accept", if (request.stream) "text/event-stream" else "application/json")
            .post(body(request).toString().mediaJson())
            .build()
        return if (request.stream) streamComplete(req, onDelta) else nonStreamComplete(req)
    }

    private suspend fun streamComplete(req: Request, onDelta: suspend (ProviderDelta) -> Unit): ProviderResult {
        val text = StringBuilder()
        val reasoning = StringBuilder()
        val toolByItem = LinkedHashMap<String, ToolCallAccumulator>()
        val callOrder = ArrayList<String>()
        val callNames = HashMap<String, String>()
        val argDeltaItems = HashSet<String>()
        val argFullItems = HashSet<String>()
        var finish = "stop"
        var usage: UsageInfo? = null
        val sse = SseAccumulator()

        suspend fun handle(ev: SseEvent) {
            val data = ev.data.trim()
            if (data.isEmpty() || data == "[DONE]") return
            val root = runCatching { HarnessJson.parseToJsonElement(data) as? JsonObject }.getOrNull() ?: return
            val type = root.str("type") ?: ev.event ?: return
            when {
                type == "response.output_text.delta" -> {
                    root.str("delta")?.takeIf { it.isNotEmpty() }?.let { text.append(it); onDelta(ProviderDelta.Text(it)) }
                }
                type == "response.reasoning_summary_text.delta" || type == "response.reasoning_text.delta" -> {
                    root.str("delta")?.takeIf { it.isNotEmpty() }?.let { reasoning.append(it); onDelta(ProviderDelta.Reasoning(it)) }
                }
                type == "response.output_item.added" -> {
                    val item = root.obj("item")
                    if (item?.str("type") == "function_call") {
                        val itemId = item.str("id") ?: item.str("call_id") ?: "item_${callOrder.size}"
                        callOrder += itemId
                        callNames[itemId] = item.str("name").orEmpty()
                        val initialArgs = item.str("arguments").orEmpty()
                        if (initialArgs.isNotEmpty()) argFullItems += itemId
                        toolByItem.getOrPut(itemId) { ToolCallAccumulator() }.append(
                            "index:0", item.str("call_id"), item.str("name"), initialArgs, 0,
                        )
                    }
                }
                type == "response.function_call_arguments.delta" -> {
                    val itemId = root.str("item_id") ?: return
                    argDeltaItems += itemId
                    val acc = toolByItem.getOrPut(itemId) {
                        callOrder += itemId
                        ToolCallAccumulator()
                    }
                    acc.append("index:0", null, callNames[itemId], root.str("delta"), 0)
                }
                type == "response.output_item.done" -> {
                    val item = root.obj("item")
                    if (item?.str("type") == "function_call") {
                        val itemId = item.str("id") ?: item.str("call_id") ?: ""
                        val acc = toolByItem.getOrPut(itemId) {
                            callOrder += itemId
                            ToolCallAccumulator()
                        }
                        if (item.str("name") != null) callNames[itemId] = item.str("name").orEmpty()
                        val fullArgs = item.str("arguments")
                        val args = if (itemId in argDeltaItems || itemId in argFullItems) null else fullArgs
                        if (args != null) argFullItems += itemId
                        acc.append("index:0", item.str("call_id"), item.str("name"), args, 0)
                    }
                }
                type == "response.completed" || type == "response.incomplete" -> {
                    val resp = root.obj("response")
                    resp?.obj("usage")?.let { u ->
                        usage = UsageInfo(u.int("input_tokens"), u.int("output_tokens"))
                    }
                    val output = resp?.arr("output")
                    if (output != null) {
                        output.forEach { element ->
                            val item = element as? JsonObject ?: return@forEach
                            if (item.str("type") == "function_call") {
                                val itemId = item.str("id") ?: item.str("call_id") ?: ""
                                val acc = toolByItem.getOrPut(itemId) {
                                    callOrder += itemId
                                    ToolCallAccumulator()
                                }
                                val fullArgs = item.str("arguments")
                                val args = if (itemId in argDeltaItems || itemId in argFullItems) null else fullArgs
                                if (args != null) argFullItems += itemId
                                acc.append("index:0", item.str("call_id"), item.str("name"), args, 0)
                            }
                        }
                    }
                    finish = if (type == "response.incomplete") "length" else "stop"
                }
                type == "response.failed" || type == "error" -> {
                    val msg = root.str("message")
                        ?: root.obj("response")?.obj("error")?.str("message")
                        ?: root.obj("error")?.str("message")
                        ?: "模型服务返回失败事件"
                    throw HarnessException("UPSTREAM", msg)
                }
            }
        }

        client.streamLines(req) { line -> sse.feed(line)?.let { handle(it) } }
        sse.flush()?.let { handle(it) }

        val calls = ArrayList<ToolCall>()
        callOrder.forEach { itemId ->
            val acc = toolByItem[itemId] ?: return@forEach
            acc.build().forEach { c ->
                // Responses 的 call_id 与 item id 是分开的；这里统一用 call_id 作为工具回传 ID
                calls += c.copy(id = c.id.ifBlank { itemId })
            }
        }
        return ProviderResult(
            text = text.toString(),
            reasoning = reasoning.toString(),
            toolCalls = calls,
            stopReason = if (calls.isNotEmpty()) "tool_calls" else normalizeResponsesStop(finish),
            usage = usage,
        )
    }

    private suspend fun nonStreamComplete(req: Request): ProviderResult {
        val raw = client.jsonRequest(req)
        val root = runCatching { HarnessJson.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            ?: throw HarnessException("PROTOCOL", "模型服务返回了无法解析的 JSON")
        root.obj("error")?.let { throw HarnessException("UPSTREAM", it.str("message") ?: "模型服务返回错误") }
        val text = StringBuilder()
        val calls = ArrayList<ToolCall>()
        (root.arr("output") ?: JsonArray(emptyList())).forEach { element ->
            val item = element as? JsonObject ?: return@forEach
            when (item.str("type")) {
                "message" -> {
                    item.arr("content")?.forEach { c ->
                        val part = c as? JsonObject ?: return@forEach
                        if (part.str("type") == "output_text" || part.str("type") == "text") text.append(part.str("text").orEmpty())
                    }
                }
                "function_call" -> {
                    val name = item.str("name").orEmpty()
                    if (name.isNotBlank()) {
                        calls += ToolCall(
                            id = item.str("call_id") ?: item.str("id") ?: "call_${calls.size}",
                            name = name,
                            arguments = item.str("arguments") ?: "{}",
                        )
                    }
                }
            }
        }
        val usage = root.obj("usage")?.let { UsageInfo(it.int("input_tokens"), it.int("output_tokens")) }
        return ProviderResult(
            text = text.toString(),
            toolCalls = calls,
            stopReason = if (calls.isNotEmpty()) "tool_calls" else "stop",
            usage = usage,
        )
    }

    private fun normalizeResponsesStop(stop: String): String = when (stop) {
        "length", "content_filter" -> stop
        else -> "stop"
    }

    override suspend fun listModels(profile: ProviderProfile, apiKey: String?): List<String> {
        val base = profile.baseUrl.trim().trimEnd('/')
        val root = when {
            base.endsWith("/models") -> base
            base.endsWith("/v1") -> "$base/models"
            else -> "$base/v1/models"
        }
        val b = Request.Builder().url(root).get()
        if (!apiKey.isNullOrBlank()) b.header("Authorization", "Bearer $apiKey")
        profile.extraHeaders.forEach { (k, v) -> if (k.isNotBlank()) b.header(k, v) }
        val raw = client.jsonRequest(b.build())
        val obj = runCatching { HarnessJson.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyList()
        return (obj.arr("data") ?: return emptyList())
            .mapNotNull { (it as? JsonObject)?.str("id")?.takeIf { id -> id.isNotBlank() } }
    }
}
