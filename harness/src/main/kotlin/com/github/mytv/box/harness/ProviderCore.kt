package com.github.mytv.box.harness

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** myHarness 请求标识：固定为 `myHarness/应用版本号(应用名称)`。 */
object HarnessClientInfo {
    const val PRODUCT = "myHarness"

    fun userAgent(appVersion: String, appName: String): String {
        val version = appVersion.trim().ifBlank { "unknown" }
        val name = appName.trim().ifBlank { "myBox" }
        return "$PRODUCT/$version($name)"
    }
}

/** 给模型请求客户端统一加 User-Agent；覆盖用户额外配置里的同名头，保证标识一致。 */
fun OkHttpClient.withHarnessUserAgent(appVersion: String, appName: String): OkHttpClient {
    val ua = HarnessClientInfo.userAgent(appVersion, appName)
    return newBuilder().addInterceptor { chain ->
        chain.proceed(chain.request().newBuilder().header("User-Agent", ua).build())
    }.build()
}

/** 厂商适配器：负责请求构建、流式解析与工具参数聚合，不接触权限和运行循环。 */
interface ModelProvider {
    val kind: ProviderKind

    suspend fun complete(request: ProviderRequest, onDelta: suspend (ProviderDelta) -> Unit): ProviderResult

    suspend fun listModels(profile: ProviderProfile, apiKey: String?): List<String>

    suspend fun testConnection(profile: ProviderProfile, apiKey: String?): ConnectionTest
}

/** 流式连接的通用底座：SSE 行解析 + OkHttp 协程取消。 */
data class SseEvent(val event: String?, val data: String)

/** SSE 解析：多行 data、CRLF、注释心跳、空行派发；末尾无空行时调用 flush。 */
class SseAccumulator {
    private val data = StringBuilder()
    private var event: String? = null

    fun feed(rawLine: String): SseEvent? {
        val line = rawLine.trimEnd('\r')
        if (line.isEmpty()) return dispatch()
        if (line.startsWith(":")) return null
        val idx = line.indexOf(':')
        val field = if (idx < 0) line else line.substring(0, idx)
        val value = if (idx < 0) "" else line.substring(idx + 1).removePrefix(" ")
        when (field) {
            "event" -> event = value
            "data" -> {
                if (data.isNotEmpty()) data.append('\n')
                data.append(value)
            }
        }
        return null
    }

    fun flush(): SseEvent? = dispatch()

    private fun dispatch(): SseEvent? {
        if (data.isEmpty()) {
            event = null
            return null
        }
        val out = SseEvent(event, data.toString())
        data.setLength(0)
        event = null
        return out
    }
}

/** 取消时同时取消底层 OkHttp Call，断流不会继续占连接。 */
internal suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(
                HarnessException("NETWORK", "连接模型服务失败：${e.message ?: e.javaClass.simpleName}", e)
            )
        }

        override fun onResponse(call: Call, response: Response) {
            if (cont.isActive) cont.resume(response) else response.close()
        }
    })
}

private fun httpCodeFor(status: Int): String = when (status) {
    401, 403 -> "AUTH"
    429 -> "RATE_LIMIT"
    404 -> "NOT_FOUND"
    else -> if (status >= 500) "SERVER" else "HTTP"
}

internal fun extractApiError(body: String): String {
    val parsed = runCatching { HarnessJson.parseToJsonElement(body) as? JsonObject }.getOrNull()
    val message = parsed?.obj("error")?.str("message")
        ?: parsed?.str("message")
        ?: parsed?.str("detail")
        ?: body.take(240)
    return message.replace(Regex("\\s+"), " ").take(300)
}

internal suspend fun checkResponse(response: Response): Response {
    if (response.isSuccessful) return response
    val body = withContext(Dispatchers.IO) {
        runCatching { response.use { it.body.string() }.take(2000) }.getOrDefault("")
    }
    throw HarnessException(httpCodeFor(response.code), "模型服务返回 HTTP ${response.code}：${extractApiError(body)}")
}

internal suspend fun OkHttpClient.jsonRequest(request: Request): String {
    val call = newCall(request)
    val response = checkResponse(call.await())
    return withContext(Dispatchers.IO) {
        response.use { it.body.string() }
    }
}

/**
 * 逐行读取流式响应体。[onLine] 在 IO 线程上按顺序调用；如果用户停止、页面销毁或取消，
 * 外层协程取消会让 [Call.await] 的取消回调关闭连接，读取循环抛出的 IOException 被识别为取消。
 */
internal suspend fun OkHttpClient.streamLines(request: Request, onLine: suspend (String) -> Unit) {
    val call = newCall(request)
    val response = checkResponse(call.await())
    try {
        withContext(Dispatchers.IO) {
            response.use { resp ->
                val source = resp.body.source()
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val line = source.readUtf8Line() ?: break
                    onLine(line)
                }
            }
        }
    } catch (e: IOException) {
        currentCoroutineContext().ensureActive()
        throw HarnessException("STREAM", "流式连接中断：${e.message ?: "连接被关闭"}", e)
    }
}

internal fun String.mediaJson(): okhttp3.RequestBody =
    toRequestBody("application/json; charset=utf-8".toMediaType())

internal fun ImageAttachment.dataUrl(): String = "data:$mimeType;base64,$base64"

internal fun ProviderProfile.requireModel(): String =
    model.trim().ifEmpty { throw HarnessException("NO_MODEL", "还没有为「$name」选择模型") }

/** 工具调用参数聚合：部分服务的 index / id / name 分片在流式里可能穿插到达，统一按 Key 收集。 */
internal class ToolCallAccumulator {
    private class Builder {
        var id: String = ""
        var name: String = ""
        val arguments = StringBuilder()
    }

    private val builders = LinkedHashMap<String, Builder>()
    private var autoSeq = 0

    fun append(key: String, id: String?, name: String?, arguments: String?, indexFallback: Int? = null) {
        val mapKey = key.ifBlank { "index:${indexFallback ?: autoSeq++}" }
        val b = builders.getOrPut(mapKey) { Builder() }
        if (!id.isNullOrBlank()) b.id = id
        if (!name.isNullOrBlank()) {
            // 有的兼容服务把名字分两片发；只拼新的片段，避免已完整时重复
            if (b.name.isEmpty()) b.name = name else if (name != b.name && !b.name.endsWith(name)) b.name += name
        }
        if (!arguments.isNullOrEmpty()) b.arguments.append(arguments)
    }

    fun build(): List<ToolCall> = builders.values
        .filter { it.name.isNotBlank() }
        .mapIndexed { i, b ->
            ToolCall(
                id = b.id.ifBlank { "call_${b.name}_$i" },
                name = b.name,
                arguments = b.arguments.toString().ifBlank { "{}" },
            )
        }
}

/** 所有 Provider 的公共连接测试：发一个极短的请求并检查流式增量。 */
abstract class BaseProvider(protected val client: OkHttpClient) : ModelProvider {
    override suspend fun listModels(profile: ProviderProfile, apiKey: String?): List<String> = emptyList()

    override suspend fun testConnection(profile: ProviderProfile, apiKey: String?): ConnectionTest {
        val started = System.currentTimeMillis()
        return try {
            val model = profile.requireModel()
            var sawDelta = false
            val result = complete(
                ProviderRequest(
                    profile = profile,
                    apiKey = apiKey,
                    model = model,
                    systemPrompt = "这是连接测试。只回复 OK。",
                    messages = listOf(ChatMessage(Role.User, "OK")),
                    tools = emptyList(),
                    maxTokens = 64,
                    stream = profile.stream,
                )
            ) { delta ->
                if (delta is ProviderDelta.Text && delta.text.isNotEmpty()) sawDelta = true
            }
            val latency = System.currentTimeMillis() - started
            val summary = result.text.trim().take(80).ifBlank { "已收到响应" }
            val models = runCatching { listModels(profile, apiKey) }.getOrDefault(emptyList())
            ConnectionTest(
                ok = true,
                message = "连接成功 · ${latency} ms · 响应「$summary」",
                latencyMs = latency,
                streamOk = profile.stream && sawDelta,
                models = models,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: HarnessException) {
            ConnectionTest(false, "${e.code}：${e.message ?: "连接失败"}", System.currentTimeMillis() - started)
        } catch (e: Exception) {
            ConnectionTest(false, "连接失败：${e.message ?: e.javaClass.simpleName}", System.currentTimeMillis() - started)
        }
    }
}

/** 按服务类型分发到适配器。 */
class ProviderRegistry(
    client: OkHttpClient,
    overrides: Map<ProviderKind, ModelProvider> = emptyMap(),
) {
    private val providers: Map<ProviderKind, ModelProvider> = mapOf(
        ProviderKind.OpenAiChat to OpenAiChatProvider(client),
        ProviderKind.OpenAiResponses to OpenAiResponsesProvider(client),
        ProviderKind.Anthropic to AnthropicProvider(client),
        ProviderKind.Gemini to GeminiProvider(client),
        ProviderKind.Ollama to OllamaProvider(client),
        ProviderKind.AzureOpenAi to OpenAiChatProvider(client, azure = true),
    ) + overrides

    fun provider(kind: ProviderKind): ModelProvider = providers.getValue(kind)

    fun all(): List<ModelProvider> = providers.values.distinct()
}

/** 读取 OpenAI 风格 choices[0].delta 的增量工具调用（Chat Completions 与兼容服务共用）。 */
internal fun JsonObject.readOpenAiToolCallDeltas(acc: ToolCallAccumulator) {
    val choices = arr("choices") ?: return
    val first = choices.firstOrNull() as? JsonObject ?: return
    val delta = first.obj("delta") ?: first.obj("message") ?: return
    val calls = delta.arr("tool_calls") ?: return
    calls.forEachIndexed { i, element ->
        val tc = element as? JsonObject ?: return@forEachIndexed
        val fn = tc.obj("function") ?: return@forEachIndexed
        val index = tc.int("index") ?: i
        acc.append("index:$index", tc.str("id"), fn.str("name"), fn.str("arguments"), index)
    }
}

internal fun JsonObject.readOpenAiFinish(): String? {
    val choice = (arr("choices")?.firstOrNull() as? JsonObject) ?: return null
    return choice.str("finish_reason")?.takeIf { it.isNotBlank() && it != "null" }
}

internal fun JsonObject.readOpenAiUsage(): UsageInfo? {
    val usage = obj("usage") ?: return null
    val input = usage.int("prompt_tokens") ?: usage.int("input_tokens")
    val output = usage.int("completion_tokens") ?: usage.int("output_tokens")
    if (input == null && output == null) return null
    return UsageInfo(input, output)
}

/** 从 JSON 对象里读字符串元素（JsonPrimitive 非字符串也接受，兼容宽松接口）。 */
internal fun JsonPrimitive.textOrNull(): String? = contentOrNull
