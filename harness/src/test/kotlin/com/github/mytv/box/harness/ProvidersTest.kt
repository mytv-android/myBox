package com.github.mytv.box.harness

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class SseAccumulatorTest {
    @Test
    fun `parses crlf comments multiline data and event names`() {
        val acc = SseAccumulator()
        val events = ArrayList<SseEvent>()
        listOf(
            ": keep-alive",
            "",
            "event: message_start",
            "data: {\"type\":\"message_start\",",
            "data: \"n\":1}",
            "",
            "data:plain\r",
            "",
            "",
        ).forEach { line -> acc.feed(line)?.let { events += it } }
        assertEquals(2, events.size)
        assertEquals("message_start", events[0].event)
        assertEquals("{\"type\":\"message_start\",\n\"n\":1}", events[0].data)
        assertEquals("plain", events[1].data)
    }

    @Test
    fun `flush dispatches trailing data without blank line`() {
        val acc = SseAccumulator()
        acc.feed("data: tail")
        assertEquals(null, acc.feed("data: more"))
        val ev = acc.flush()
        assertNotNull(ev)
        assertEquals("tail\nmore", ev!!.data)
    }
}

class ProvidersTest {
    private val server = MockWebServer()
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    @Before fun start() = server.start()
    @After fun stop() = server.close()

    private fun enqueue(body: String, contentType: String = "text/event-stream", code: Int = 200): MockResponse =
        MockResponse.Builder().code(code).body(body).addHeader("Content-Type", contentType).build()

    private fun take(): RecordedRequest = server.takeRequest(5, TimeUnit.SECONDS) ?: error("没有收到请求")

    private fun profile(kind: ProviderKind, baseUrl: String): ProviderProfile = ProviderProfile(
        id = "test",
        name = "测试",
        kind = kind,
        baseUrl = baseUrl,
        model = "test-model",
    )

    private val image = ImageAttachment("image/png", "QUJD", "err.png")

    private fun request(
        profile: ProviderProfile,
        images: List<ImageAttachment> = emptyList(),
        stream: Boolean = true,
        tools: List<ToolSpec> = emptyList(),
    ): ProviderRequest = ProviderRequest(
        profile = profile,
        apiKey = "secret-key",
        model = "test-model",
        systemPrompt = "你是测试助手",
        messages = listOf(ChatMessage(Role.User, "你好", images = images)),
        tools = tools,
        maxTokens = 256,
        stream = stream,
    )

    private suspend fun expectHarness(block: suspend () -> Unit): HarnessException {
        try {
            block()
        } catch (e: HarnessException) {
            return e
        }
        fail("应该抛出 HarnessException")
        throw AssertionError("unreachable")
    }

    @Test
    fun `openai chat streams text and aggregates interleaved tool call deltas`() = runTest {
        val sse = listOf(
            """data: {"choices":[{"delta":{"content":"你好"}}]}""",
            "",
            """data: {"choices":[{"delta":{"reasoning_content":"先看看"}}]}""",
            "",
            """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_1","function":{"name":"vod.search","arguments":"{\"keyword\":"}}]}}]}""",
            "",
            """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"\"悬疑\"}"}}]}}]}""",
            "",
            """data: {"choices":[{"delta":{},"finish_reason":"tool_calls"}],"usage":{"prompt_tokens":10,"completion_tokens":4}}""",
            "",
            "data: [DONE]",
            "",
        ).joinToString("\n")
        server.enqueue(enqueue(sse))
        val profile = profile(ProviderKind.OpenAiChat, server.url("/v1").toString())
        val deltas = ArrayList<ProviderDelta>()
        val result = OpenAiChatProvider(client).complete(request(profile)) { deltas += it }

        assertEquals("你好", result.text)
        assertEquals("先看看", result.reasoning)
        assertEquals(listOf("你好"), deltas.filterIsInstance<ProviderDelta.Text>().map { it.text })
        assertEquals(1, result.toolCalls.size)
        assertEquals("call_1", result.toolCalls[0].id)
        assertEquals("vod.search", result.toolCalls[0].name)
        assertEquals("悬疑", parseToolArguments(result.toolCalls[0].arguments)?.str("keyword"))
        assertEquals("tool_calls", result.stopReason)
        assertEquals(10, result.usage?.inputTokens)
        assertEquals(4, result.usage?.outputTokens)

        val recorded = take()
        assertEquals("/v1/chat/completions", recorded.url.encodedPath)
        assertEquals("Bearer secret-key", recorded.headers["Authorization"])
        assertTrue(recorded.body!!.utf8().contains("\"stream\":true"))
    }

    @Test
    fun `openai chat non stream sends native image block and parses message tool calls`() = runTest {
        server.enqueue(
            enqueue(
                """{"choices":[{"message":{"role":"assistant","content":"看到了","tool_calls":[{"id":"c9","type":"function","function":{"name":"settings.get","arguments":"{\"key\":\"subtitle.size\"}"}}]},"finish_reason":"tool_calls"}]}""",
                contentType = "application/json",
            )
        )
        val profile = profile(ProviderKind.OpenAiChat, server.url("/v1").toString())
        val result = OpenAiChatProvider(client).complete(
            request(profile, images = listOf(image), stream = false, tools = listOf(sampleTool()))
        ) {}
        assertEquals("看到了", result.text)
        assertEquals("settings.get", result.toolCalls.single().name)
        assertEquals("subtitle.size", parseToolArguments(result.toolCalls.single().arguments)?.str("key"))
        val body = take().body!!.utf8()
        assertTrue(body.contains("\"image_url\""))
        assertTrue(body.contains("data:image/png;base64,QUJD"))
        assertTrue(body.contains("\"tools\""))
        assertTrue(body.contains("\"stream\":false"))
    }

    @Test
    fun `openai responses aggregates function call arguments without duplicating on item done`() = runTest {
        val sse = listOf(
            """event: response.output_text.delta""",
            """data: {"type":"response.output_text.delta","delta":"答"}""",
            "",
            """event: response.output_text.delta""",
            """data: {"type":"response.output_text.delta","delta":"案"}""",
            "",
            """event: response.output_item.added""",
            """data: {"type":"response.output_item.added","item":{"type":"function_call","id":"fc_1","call_id":"call_x","name":"vod.search","arguments":""}}""",
            "",
            """event: response.function_call_arguments.delta""",
            """data: {"type":"response.function_call_arguments.delta","item_id":"fc_1","delta":"{\"keyword\":\"地"}""",
            "",
            """event: response.function_call_arguments.delta""",
            """data: {"type":"response.function_call_arguments.delta","item_id":"fc_1","delta":"铁\"}"}""",
            "",
            """event: response.output_item.done""",
            """data: {"type":"response.output_item.done","item":{"type":"function_call","id":"fc_1","call_id":"call_x","name":"vod.search","arguments":"{\"keyword\":\"地铁\"}"}}""",
            "",
            """event: response.completed""",
            """data: {"type":"response.completed","response":{"usage":{"input_tokens":12,"output_tokens":7}}}""",
            "",
        ).joinToString("\n")
        server.enqueue(enqueue(sse))
        val profile = profile(ProviderKind.OpenAiResponses, server.url("/v1").toString())
        val deltas = ArrayList<ProviderDelta>()
        val result = OpenAiResponsesProvider(client).complete(request(profile, images = listOf(image))) { deltas += it }

        assertEquals("答案", result.text)
        assertEquals("{\"keyword\":\"地铁\"}", result.toolCalls.single().arguments)
        assertEquals("call_x", result.toolCalls.single().id)
        assertEquals("vod.search", result.toolCalls.single().name)
        assertEquals("tool_calls", result.stopReason)
        assertEquals(12, result.usage?.inputTokens)
        assertEquals(7, result.usage?.outputTokens)
        assertEquals(listOf("答", "案"), deltas.filterIsInstance<ProviderDelta.Text>().map { it.text })

        val body = take().body!!.utf8()
        assertTrue(body.contains("\"input_image\""))
        assertTrue(body.contains("data:image/png;base64,QUJD"))
    }

    @Test
    fun `anthropic streams text and tool_use input_json_delta and sends image block`() = runTest {
        val sse = listOf(
            """event: message_start""",
            """data: {"type":"message_start","message":{"usage":{"input_tokens":9,"output_tokens":1}}}""",
            "",
            """event: content_block_start""",
            """data: {"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""",
            "",
            """event: content_block_delta""",
            """data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"好的"}}""",
            "",
            """event: content_block_start""",
            """data: {"type":"content_block_start","index":1,"content_block":{"type":"tool_use","id":"toolu_1","name":"settings.get","input":{}}}""",
            "",
            """event: content_block_delta""",
            """data: {"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"{\"key\":\"subtitle.size\"}"}}""",
            "",
            """event: content_block_stop""",
            """data: {"type":"content_block_stop","index":1}""",
            "",
            """event: message_delta""",
            """data: {"type":"message_delta","delta":{"stop_reason":"tool_use"},"usage":{"output_tokens":5}}""",
            "",
            """event: message_stop""",
            """data: {"type":"message_stop"}""",
            "",
        ).joinToString("\n")
        server.enqueue(enqueue(sse))
        val profile = profile(ProviderKind.Anthropic, server.url("/").toString().trimEnd('/'))
        val result = AnthropicProvider(client).complete(request(profile, images = listOf(image))) {}

        assertEquals("好的", result.text)
        assertEquals(1, result.toolCalls.size)
        assertEquals("toolu_1", result.toolCalls[0].id)
        assertEquals("settings.get", result.toolCalls[0].name)
        assertEquals("subtitle.size", parseToolArguments(result.toolCalls[0].arguments)?.str("key"))
        assertEquals("tool_calls", result.stopReason)
        assertEquals(9, result.usage?.inputTokens)
        assertEquals(5, result.usage?.outputTokens)

        val recorded = take()
        assertEquals("/v1/messages", recorded.url.encodedPath)
        assertEquals("secret-key", recorded.headers["x-api-key"])
        assertEquals("2023-06-01", recorded.headers["anthropic-version"])
        val body = recorded.body!!.utf8()
        assertTrue(body.contains("\"type\":\"image\""))
        assertTrue(body.contains("\"media_type\":\"image/png\""))
        assertTrue(body.contains("\"data\":\"QUJD\""))
        assertTrue(body.contains("你是测试助手"))
    }

    @Test
    fun `gemini streams text and functionCall with inlineData image and generated id`() = runTest {
        val sse = listOf(
            """data: {"candidates":[{"content":{"parts":[{"text":"你好"}]}}]}""",
            "",
            """data: {"candidates":[{"content":{"parts":[{"functionCall":{"name":"vod.search","args":{"keyword":"悬疑"}}}]},"finishReason":"STOP"}],"usageMetadata":{"promptTokenCount":5,"candidatesTokenCount":3}}""",
            "",
        ).joinToString("\n")
        server.enqueue(enqueue(sse))
        val profile = profile(ProviderKind.Gemini, server.url("/v1beta").toString())
        val result = GeminiProvider(client).complete(request(profile, images = listOf(image))) {}

        assertEquals("你好", result.text)
        assertEquals(1, result.toolCalls.size)
        assertEquals("vod.search", result.toolCalls[0].name)
        assertTrue(result.toolCalls[0].id.isNotBlank())
        assertEquals("悬疑", parseToolArguments(result.toolCalls[0].arguments)?.str("keyword"))
        assertEquals("tool_calls", result.stopReason)
        assertEquals(5, result.usage?.inputTokens)
        assertEquals(3, result.usage?.outputTokens)

        val recorded = take()
        assertEquals("/v1beta/models/test-model:streamGenerateContent", recorded.url.encodedPath)
        assertEquals("sse", recorded.url.queryParameter("alt"))
        assertEquals("secret-key", recorded.headers["x-goog-api-key"])
        val body = recorded.body!!.utf8()
        assertTrue("body=$body", body.contains("\"inlineData\""))
        assertTrue(body.contains("\"mimeType\":\"image/png\""))
        assertTrue(body.contains("你是测试助手"))
    }

    @Test
    fun `ollama parses ndjson text thinking tool calls usage and images`() = runTest {
        val ndjson = listOf(
            """{"message":{"role":"assistant","thinking":"先想一下","content":"推荐"},"done":false}""",
            """{"message":{"role":"assistant","content":"这部。","tool_calls":[{"function":{"name":"vod.search","arguments":{"keyword":"悬疑"}}}]},"done":false}""",
            """{"message":{"role":"assistant","content":""},"done":true,"done_reason":"stop","prompt_eval_count":8,"eval_count":4}""",
        ).joinToString("\n")
        server.enqueue(enqueue(ndjson, contentType = "application/x-ndjson"))
        val profile = profile(ProviderKind.Ollama, server.url("/").toString().trimEnd('/'))
        val result = OllamaProvider(client).complete(request(profile, images = listOf(image))) {}

        assertEquals("推荐这部。", result.text)
        assertEquals("先想一下", result.reasoning)
        assertEquals(1, result.toolCalls.size)
        assertEquals("vod.search", result.toolCalls[0].name)
        assertEquals("悬疑", parseToolArguments(result.toolCalls[0].arguments)?.str("keyword"))
        assertEquals("tool_calls", result.stopReason)
        assertEquals(8, result.usage?.inputTokens)
        assertEquals(4, result.usage?.outputTokens)

        val recorded = take()
        assertEquals("/api/chat", recorded.url.encodedPath)
        val body = recorded.body!!.utf8()
        assertTrue(body.contains("\"images\":[\"QUJD\"]"))
    }

    @Test
    fun `openai chat reports http 200 error event as upstream failure`() = runTest {
        server.enqueue(enqueue("data: {\"error\":{\"message\":\"upstream overloaded\"}}\n\n"))
        val profile = profile(ProviderKind.OpenAiChat, server.url("/v1").toString())
        val error = expectHarness {
            OpenAiChatProvider(client).complete(request(profile)) {}
        }
        assertEquals("UPSTREAM", error.code)
        assertTrue(error.message!!.contains("upstream overloaded"))
    }

    @Test
    fun `maps http 401 to AUTH error and keeps service message`() = runTest {
        server.enqueue(
            enqueue(
                """{"error":{"message":"invalid api key"}}""",
                contentType = "application/json",
                code = 401,
            )
        )
        val profile = profile(ProviderKind.OpenAiChat, server.url("/v1").toString())
        val error = expectHarness {
            OpenAiChatProvider(client).complete(request(profile)) {}
        }
        assertEquals("AUTH", error.code)
        assertTrue(error.message!!.contains("invalid api key"))
    }

    @Test
    fun `requests carry myHarness user agent with app version and name`() = runTest {
        assertEquals("myHarness/1.2(myBox)", HarnessClientInfo.userAgent(" 1.2 ", " myBox "))
        assertEquals("myHarness/unknown(myBox)", HarnessClientInfo.userAgent("", "myBox"))
        server.enqueue(
            enqueue(
                """{"choices":[{"message":{"role":"assistant","content":"ok"},"finish_reason":"stop"}]}""",
                contentType = "application/json",
            )
        )
        val branded = client.newBuilder().build().withHarnessUserAgent("1.2", "myBox")
        OpenAiChatProvider(branded).complete(
            request(profile(ProviderKind.OpenAiChat, server.url("/v1").toString()), stream = false)
        ) {}
        val recorded = take()
        assertEquals("myHarness/1.2(myBox)", recorded.headers["User-Agent"])
    }

    @Test
    fun `openai chat sends reasoning_effort only when reasoning level selected`() = runTest {
        server.enqueue(
            enqueue(
                """{"choices":[{"message":{"role":"assistant","content":"ok"},"finish_reason":"stop"}]}""",
                contentType = "application/json",
            )
        )
        val base = profile(ProviderKind.OpenAiChat, server.url("/v1").toString())
        OpenAiChatProvider(client).complete(
            request(base.copy(reasoningLevel = ReasoningLevel.High), stream = false)
        ) {}
        val body = take().body!!.utf8()
        assertTrue("body=$body", body.contains("\"reasoning_effort\":\"high\""))
    }

    @Test
    fun `openai responses sends reasoning effort with summary`() = runTest {
        server.enqueue(
            enqueue(
                """{"output":[{"type":"message","content":[{"type":"output_text","text":"ok"}]}]}""",
                contentType = "application/json",
            )
        )
        val base = profile(ProviderKind.OpenAiResponses, server.url("/v1").toString())
        OpenAiResponsesProvider(client).complete(
            request(base.copy(reasoningLevel = ReasoningLevel.Medium), stream = false)
        ) {}
        val body = take().body!!.utf8()
        assertTrue("body=$body", body.contains("\"reasoning\":{\"effort\":\"medium\",\"summary\":\"auto\"}"))
    }

    @Test
    fun `anthropic sends budget thinking for older models and adaptive effort for new ones`() = runTest {
        val base = profile(ProviderKind.Anthropic, server.url("/").toString().trimEnd('/'))
        server.enqueue(
            enqueue(
                """{"content":[{"type":"text","text":"ok"}],"stop_reason":"end_turn"}""",
                contentType = "application/json",
            )
        )
        AnthropicProvider(client).complete(
            request(base.copy(reasoningLevel = ReasoningLevel.High), stream = false).copy(model = "claude-sonnet-4-5")
        ) {}
        val legacy = take().body!!.utf8()
        assertTrue("body=$legacy", legacy.contains("\"thinking\":{\"type\":\"enabled\",\"budget_tokens\":4096}"))
        assertTrue("body=$legacy", legacy.contains("\"max_tokens\":5120"))

        server.enqueue(
            enqueue(
                """{"content":[{"type":"text","text":"ok"}],"stop_reason":"end_turn"}""",
                contentType = "application/json",
            )
        )
        AnthropicProvider(client).complete(
            request(base.copy(reasoningLevel = ReasoningLevel.High), stream = false).copy(model = "claude-sonnet-4-6")
        ) {}
        val adaptive = take().body!!.utf8()
        assertTrue("body=$adaptive", adaptive.contains("\"thinking\":{\"type\":\"adaptive\"}"))
        assertTrue("body=$adaptive", adaptive.contains("\"output_config\":{\"effort\":\"high\"}"))
        assertTrue("body=$adaptive", adaptive.contains("\"max_tokens\":256"))
    }

    @Test
    fun `anthropic streaming preserves thinking signature for tool loop history`() = runTest {
        val sse = listOf(
            """event: content_block_start""",
            """data: {"type":"content_block_start","index":0,"content_block":{"type":"thinking","thinking":""}}""",
            "",
            """event: content_block_delta""",
            """data: {"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"先查设置"}}""",
            "",
            """event: content_block_delta""",
            """data: {"type":"content_block_delta","index":0,"delta":{"type":"signature_delta","signature":"sig-1"}}""",
            "",
            """event: content_block_start""",
            """data: {"type":"content_block_start","index":1,"content_block":{"type":"tool_use","id":"toolu_1","name":"settings.get","input":{}}}""",
            "",
            """event: content_block_delta""",
            """data: {"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"{\"key\":\"subtitle.size\"}"}}""",
            "",
            """event: message_delta""",
            """data: {"type":"message_delta","delta":{"stop_reason":"tool_use"}}""",
            "",
            """event: message_stop""",
            """data: {"type":"message_stop"}""",
            "",
        ).joinToString("\n")
        server.enqueue(enqueue(sse))
        val base = profile(ProviderKind.Anthropic, server.url("/").toString().trimEnd('/')).copy(reasoningLevel = ReasoningLevel.Medium)
        val result = AnthropicProvider(client).complete(request(base).copy(model = "claude-sonnet-4-6")) {}
        assertEquals("先查设置", result.reasoning)
        assertEquals("sig-1", result.reasoningSignature)
        assertTrue(result.toolCalls.isNotEmpty())
        take()

        server.enqueue(
            enqueue(
                """{"content":[{"type":"text","text":"ok"}],"stop_reason":"end_turn"}""",
                contentType = "application/json",
            )
        )
        val history = ChatMessage(
            Role.Assistant,
            text = "",
            toolCalls = result.toolCalls,
            reasoning = result.reasoning,
            reasoningSignature = result.reasoningSignature,
        )
        val followUp = ProviderRequest(
            profile = base,
            apiKey = "secret-key",
            model = "claude-sonnet-4-6",
            systemPrompt = "你是测试助手",
            messages = listOf(ChatMessage(Role.User, "查设置"), history, ChatMessage(Role.Tool, "{}", toolCallId = "toolu_1", toolName = "settings.get")),
            maxTokens = 256,
            stream = false,
        )
        AnthropicProvider(client).complete(followUp) {}
        val body = take().body!!.utf8()
        assertTrue("body=$body", body.contains("\"type\":\"thinking\",\"thinking\":\"先查设置\",\"signature\":\"sig-1\""))
    }

    @Test
    fun `gemini and ollama map reasoning level to native fields`() = runTest {
        server.enqueue(
            enqueue(
                """{"candidates":[{"content":{"parts":[{"text":"ok"}]},"finishReason":"STOP"}]}""",
                contentType = "application/json",
            )
        )
        val gemini = profile(ProviderKind.Gemini, server.url("/v1beta").toString()).copy(reasoningLevel = ReasoningLevel.Low)
        GeminiProvider(client).complete(
            request(gemini, stream = false).copy(model = "gemini-2.5-flash")
        ) {}
        val geminiBody = take().body!!.utf8()
        assertTrue("body=$geminiBody", geminiBody.contains("\"thinkingConfig\":{\"thinkingBudget\":1024,\"includeThoughts\":true}"))

        server.enqueue(
            enqueue(
                """{"candidates":[{"content":{"parts":[{"text":"ok"}]},"finishReason":"STOP"}]}""",
                contentType = "application/json",
            )
        )
        GeminiProvider(client).complete(
            request(gemini.copy(reasoningLevel = ReasoningLevel.High), stream = false).copy(model = "gemini-3-pro-preview")
        ) {}
        val gemini3Body = take().body!!.utf8()
        assertTrue("body=$gemini3Body", gemini3Body.contains("\"thinkingLevel\":\"HIGH\""))

        server.enqueue(
            enqueue(
                """{"message":{"role":"assistant","content":"ok"},"done":true,"done_reason":"stop"}""",
                contentType = "application/json",
            )
        )
        val ollama = profile(ProviderKind.Ollama, server.url("/").toString().trimEnd('/')).copy(reasoningLevel = ReasoningLevel.Medium)
        OllamaProvider(client).complete(request(ollama, stream = false)) {}
        val ollamaBody = take().body!!.utf8()
        assertTrue("body=$ollamaBody", ollamaBody.contains("\"think\":\"medium\""))
    }

    private fun sampleTool(): ToolSpec = ToolSpec(
        name = "settings.get",
        description = "读取设置",
        inputSchema = objectSchema(
            "key" to stringSchema("设置键"),
            required = listOf("key"),
        ),
    )
}
