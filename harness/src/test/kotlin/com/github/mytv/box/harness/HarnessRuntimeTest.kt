package com.github.mytv.box.harness

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HarnessRuntimeTest {
    private class FakeProvider : ModelProvider {
        override val kind: ProviderKind = ProviderKind.OpenAiChat
        val requests = ArrayList<ProviderRequest>()
        val results = ArrayDeque<ProviderResult>()

        override suspend fun complete(request: ProviderRequest, onDelta: suspend (ProviderDelta) -> Unit): ProviderResult {
            requests += request
            val result = results.removeFirst()
            if (request.stream && result.text.isNotEmpty()) onDelta(ProviderDelta.Text(result.text))
            if (request.stream && result.reasoning.isNotEmpty()) onDelta(ProviderDelta.Reasoning(result.reasoning))
            return result
        }

        override suspend fun listModels(profile: ProviderProfile, apiKey: String?): List<String> = emptyList()
        override suspend fun testConnection(profile: ProviderProfile, apiKey: String?): ConnectionTest =
            ConnectionTest(true, "ok", 0)
    }

    private fun profile(
        kind: ProviderKind = ProviderKind.OpenAiChat,
        stream: Boolean = true,
        supportsVision: Boolean = true,
    ) = ProviderProfile(
        id = "p1",
        name = "测试模型",
        kind = kind,
        model = "m1",
        stream = stream,
        supportsVision = supportsVision,
    )

    private fun runtime(
        provider: FakeProvider,
        tools: ToolRegistry,
        maxModelRequests: Int = 4,
        maxToolCalls: Int = 4,
    ): HarnessRuntime = HarnessRuntime(
        providers = ProviderRegistry(OkHttpClient(), mapOf(ProviderKind.OpenAiChat to provider)),
        tools = tools,
        maxModelRequests = maxModelRequests,
        maxToolCalls = maxToolCalls,
    )

    private fun readTool(
        name: String,
        result: () -> ToolResult = { ToolResult.ok("读取成功") },
    ): ToolHandler = object : ToolHandler {
        override val spec = ToolSpec(name, "测试读工具", objectSchema(), RiskLevel.ReadApp, "读工具")
        override suspend fun execute(args: kotlinx.serialization.json.JsonObject, ctx: ToolContext): ToolResult = result()
    }

    @Test
    fun `streams text then history and completes`() = runTest {
        val provider = FakeProvider()
        provider.results += ProviderResult(text = "完成", reasoning = "思考", usage = UsageInfo(3, 5))
        val events = ArrayList<HarnessEvent>()
        runtime(provider, ToolRegistry()).run(HarnessRunRequest(profile(), "key", "你好")).collect { events += it }

        assertTrue(events.first() is HarnessEvent.RunStarted)
        assertEquals(1, events.filterIsInstance<HarnessEvent.TextDelta>().size)
        assertEquals("完成", events.filterIsInstance<HarnessEvent.TextDelta>().joinToString("") { it.text })
        assertEquals("思考", events.filterIsInstance<HarnessEvent.ReasoningDelta>().joinToString("") { it.text })
        assertTrue(events.any { it is HarnessEvent.Usage && it.inputTokens == 3 && it.outputTokens == 5 })
        assertTrue(events.any { it is HarnessEvent.MessageCompleted && it.stopReason == "stop" })
        val history = events.filterIsInstance<HarnessEvent.RunHistory>().last().messages
        assertEquals(Role.User, history[0].role)
        assertEquals(Role.Assistant, history[1].role)
        assertEquals("完成", history[1].text)
        assertEquals("你是", provider.requests.single().systemPrompt.take(2))
    }

    @Test
    fun `non stream response emits full text once`() = runTest {
        val provider = FakeProvider()
        provider.results += ProviderResult(text = "完整回答")
        val events = ArrayList<HarnessEvent>()
        runtime(provider, ToolRegistry()).run(HarnessRunRequest(profile(stream = false), "key", "你好")).collect { events += it }
        val texts = events.filterIsInstance<HarnessEvent.TextDelta>()
        assertEquals(1, texts.size)
        assertEquals("完整回答", texts.single().text)
        assertFalse(provider.requests.single().stream)
    }

    @Test
    fun `rejects images when profile vision is disabled`() = runTest {
        val provider = FakeProvider()
        val events = ArrayList<HarnessEvent>()
        runtime(provider, ToolRegistry()).run(
            HarnessRunRequest(
                profile = profile(supportsVision = false),
                apiKey = "key",
                userText = "看图",
                images = listOf(ImageAttachment("image/jpeg", "QUJD")),
            )
        ).collect { events += it }
        assertTrue(provider.requests.isEmpty())
        assertTrue(events.any { it is HarnessEvent.RunFailed && it.code == "VISION_UNSUPPORTED" })
    }

    @Test
    fun `invalid or truncated tool arguments are never executed`() = runTest {
        val provider = FakeProvider()
        provider.results += ProviderResult(
            toolCalls = listOf(ToolCall("c1", ToolNames.SETTINGS_GET, "{\"key\":\"sub")),
            stopReason = "tool_calls",
        )
        provider.results += ProviderResult(text = "抱歉，参数不完整")
        var executed = 0
        val tool = object : ToolHandler {
            override val spec = ToolSpec(
                ToolNames.SETTINGS_GET,
                "读设置",
                objectSchema("key" to stringSchema("设置键"), required = listOf("key")),
                RiskLevel.ReadApp,
                "读取设置",
            )
            override suspend fun execute(args: kotlinx.serialization.json.JsonObject, ctx: ToolContext): ToolResult {
                executed++
                return ToolResult.ok("ok")
            }
        }
        val events = ArrayList<HarnessEvent>()
        runtime(provider, ToolRegistry().register(tool)).run(
            HarnessRunRequest(profile(), "key", "字幕多大", agentId = DefaultAgents.SETTINGS)
        ).collect { events += it }

        assertEquals(0, executed)
        assertTrue(events.any { it is HarnessEvent.ToolFailed && it.code == "INVALID_ARGUMENTS" })
        assertTrue(events.any { it is HarnessEvent.MessageCompleted })
        val toolMessage = provider.requests[1].messages.last { it.role == Role.Tool }
        assertTrue(toolMessage.text.contains("INVALID_ARGUMENTS"))
        assertTrue(toolMessage.toolError)
    }

    @Test
    fun `risky tool waits for approval and executes after approve`() = runTest {
        val provider = FakeProvider()
        provider.results += ProviderResult(
            toolCalls = listOf(ToolCall("c1", ToolNames.SETTINGS_APPLY, "{}")),
            stopReason = "tool_calls",
        )
        provider.results += ProviderResult(text = "已修改")
        var executed = 0
        val risky = object : ToolHandler {
            override val spec = ToolSpec(
                ToolNames.SETTINGS_APPLY,
                "应用设置修改",
                objectSchema(),
                RiskLevel.Controlled,
                "应用修改",
            )
            override suspend fun execute(args: kotlinx.serialization.json.JsonObject, ctx: ToolContext): ToolResult {
                executed++
                assertTrue(ctx.approved)
                return ToolResult.ok(
                    summary = "字幕偏移已修改",
                    data = buildJsonObject { put("revision", 2) },
                    nextActions = listOf(NextAction("undo", "撤销修改", expiresInSec = 10)),
                )
            }
            override fun approvalPreview(args: kotlinx.serialization.json.JsonObject): ApprovalPreview =
                ApprovalPreview("允许修改这项设置？", "字幕偏移 0 → 500")
        }
        val approvals = HarnessApprovals()
        val events = ArrayList<HarnessEvent>()
        runtime(provider, ToolRegistry().register(risky)).run(
            HarnessRunRequest(profile(), "key", "帮我改字幕", agentId = DefaultAgents.SETTINGS),
            approvals,
        ).collect { event ->
            events += event
            if (event is HarnessEvent.ToolApprovalRequired) approvals.approve(event.callId)
        }

        assertEquals(1, executed)
        assertTrue(events.any { it is HarnessEvent.ToolApprovalRequired && it.title == "允许修改这项设置？" && it.detail == "字幕偏移 0 → 500" })
        val completed = events.filterIsInstance<HarnessEvent.ToolCompleted>().single()
        assertEquals("字幕偏移已修改", completed.summary)
        assertEquals("undo", completed.nextActions.single().type)
        assertTrue(events.any { it is HarnessEvent.MessageCompleted })
        assertEquals(2, provider.requests.size)
        val toolMessage = provider.requests[1].messages.last { it.role == Role.Tool }
        assertTrue(toolMessage.text.contains("字幕偏移已修改"))
        assertFalse(toolMessage.toolError)
    }

    @Test
    fun `declined risky tool is not executed and decline reaches model`() = runTest {
        val provider = FakeProvider()
        provider.results += ProviderResult(
            toolCalls = listOf(ToolCall("c1", ToolNames.SETTINGS_APPLY, "{}")),
            stopReason = "tool_calls",
        )
        provider.results += ProviderResult(text = "已取消修改")
        var executed = 0
        val risky = object : ToolHandler {
            override val spec = ToolSpec(ToolNames.SETTINGS_APPLY, "应用设置修改", objectSchema(), RiskLevel.Controlled, "应用修改")
            override suspend fun execute(args: kotlinx.serialization.json.JsonObject, ctx: ToolContext): ToolResult {
                executed++
                return ToolResult.ok("不该执行")
            }
        }
        val approvals = HarnessApprovals()
        val events = ArrayList<HarnessEvent>()
        runtime(provider, ToolRegistry().register(risky)).run(
            HarnessRunRequest(profile(), "key", "帮我改字幕", agentId = DefaultAgents.SETTINGS),
            approvals,
        ).collect { event ->
            events += event
            if (event is HarnessEvent.ToolApprovalRequired) approvals.decline(event.callId)
        }

        assertEquals(0, executed)
        assertTrue(events.any { it is HarnessEvent.ToolFailed && it.code == "USER_DECLINED" })
        assertTrue(events.any { it is HarnessEvent.MessageCompleted })
        val toolMessage = provider.requests[1].messages.last { it.role == Role.Tool }
        assertTrue(toolMessage.text.contains("USER_DECLINED"))
        assertTrue(toolMessage.toolError)
    }

    @Test
    fun `auto agent activates another agent and next request uses new tools and prompt`() = runTest {
        val provider = FakeProvider()
        provider.results += ProviderResult(
            toolCalls = listOf(ToolCall("c1", ToolNames.ACTIVATE_AGENT, "{\"agentId\":\"doctor\"}")),
            stopReason = "tool_calls",
        )
        provider.results += ProviderResult(text = "我来看看播放问题")
        val tools = ToolRegistry()
            .register(readTool(ToolNames.APP_CONTEXT))
            .register(readTool(ToolNames.PLAYBACK_SNAPSHOT))
            .register(readTool(ToolNames.SETTINGS_GET))
        val events = ArrayList<HarnessEvent>()
        runtime(provider, tools).run(
            HarnessRunRequest(profile(), "key", "为什么播放失败", agentId = DefaultAgents.AUTO)
        ).collect { events += it }

        val started = events.filterIsInstance<HarnessEvent.RunStarted>().single()
        assertEquals(DefaultAgents.AUTO, started.agentId)
        assertTrue(events.any { it is HarnessEvent.AgentChanged && it.agentId == DefaultAgents.DOCTOR && it.agentName == "播放医生" })
        val firstTools = provider.requests[0].tools.map { it.name }.toSet()
        assertTrue(ToolNames.ACTIVATE_AGENT in firstTools)
        assertTrue(ToolNames.APP_CONTEXT in firstTools)
        assertFalse(ToolNames.PLAYBACK_SNAPSHOT in firstTools)
        assertTrue(provider.requests[0].systemPrompt.contains("本地规则预判"))

        val secondTools = provider.requests[1].tools.map { it.name }.toSet()
        assertTrue(ToolNames.PLAYBACK_SNAPSHOT in secondTools)
        assertFalse(ToolNames.ACTIVATE_AGENT in secondTools)
        assertTrue(provider.requests[1].systemPrompt.contains(DefaultAgents.DOCTOR_PROMPT))
        assertTrue(events.any { it is HarnessEvent.MessageCompleted })
    }

    @Test
    fun `tool call budget stops the run`() = runTest {
        val provider = FakeProvider()
        provider.results += ProviderResult(
            text = "准备读取",
            toolCalls = listOf(
                ToolCall("c1", ToolNames.APP_CONTEXT, "{}"),
                ToolCall("c2", ToolNames.APP_CONTEXT, "{}"),
            ),
            stopReason = "tool_calls",
        )
        val events = ArrayList<HarnessEvent>()
        runtime(provider, ToolRegistry().register(readTool(ToolNames.APP_CONTEXT)), maxModelRequests = 4, maxToolCalls = 1)
            .run(HarnessRunRequest(profile(), "key", "看看当前状态", agentId = DefaultAgents.DOCTOR))
            .collect { events += it }
        assertEquals(1, provider.requests.size)
        assertTrue(events.any { it is HarnessEvent.ToolCompleted && it.callId == "c1" })
        assertTrue(events.any { it is HarnessEvent.ToolFailed && it.callId == "c2" && it.code == "TOOL_BUDGET" })
        assertTrue(events.any { it is HarnessEvent.RunFailed && it.code == "TOOL_BUDGET" })
    }

    @Test
    fun `model step limit stops repeated tool loops`() = runTest {
        val provider = FakeProvider()
        provider.results += ProviderResult(
            toolCalls = listOf(ToolCall("c1", ToolNames.APP_CONTEXT, "{}")),
            stopReason = "tool_calls",
        )
        provider.results += ProviderResult(
            toolCalls = listOf(ToolCall("c2", ToolNames.APP_CONTEXT, "{}")),
            stopReason = "tool_calls",
        )
        val events = ArrayList<HarnessEvent>()
        runtime(provider, ToolRegistry().register(readTool(ToolNames.APP_CONTEXT)), maxModelRequests = 2, maxToolCalls = 5)
            .run(HarnessRunRequest(profile(), "key", "看看当前状态", agentId = DefaultAgents.DOCTOR))
            .collect { events += it }
        assertEquals(2, provider.requests.size)
        assertTrue(events.any { it is HarnessEvent.RunFailed && it.code == "STEP_LIMIT" })
    }
}
