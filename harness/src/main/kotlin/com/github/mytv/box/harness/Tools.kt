package com.github.mytv.box.harness

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/** 工具执行上下文：只带调用标识与进度回调，不暴露平台对象。 */
class ToolContext(
    val runId: String,
    val callId: String,
    val approved: Boolean = false,
    val progress: (String) -> Unit = {},
)

/** 写操作确认弹层要展示的预览。 */
data class ApprovalPreview(val title: String, val detail: String)

/** 每个工具的实现：描述、参数校验之外的业务执行、可选确认预览。 */
interface ToolHandler {
    val spec: ToolSpec

    /** 参数已通过基础 schema 校验；返回结构化结果，不要抛普通异常（网关也会兜底）。 */
    suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult

    /** 需要用户确认的工具返回确认标题与说明（例如设置前后 diff）。 */
    fun approvalPreview(args: JsonObject): ApprovalPreview? = null
}

/** 注册后的工具：handler + 单次超时。 */
class RegisteredTool(
    val handler: ToolHandler,
    val timeoutMs: Long = 20_000,
) {
    val spec: ToolSpec get() = handler.spec
}

/**
 * 工具注册表 + 网关。网关只做与业务无关的通用防线：
 * - schema 必填与类型校验；
 * - 每次只允许 Agent 白名单内的工具；
 * - 写操作由运行时弹出确认（[RiskLevel.needsApproval]），拒绝的结果也会返回给模型；
 * - 超时、异常都转成结构化 ToolFailed / error 结果，不让一次工具失败打断整个流。
 */
class ToolRegistry {
    private val map = LinkedHashMap<String, RegisteredTool>()

    fun register(handler: ToolHandler, timeoutMs: Long = 20_000): ToolRegistry {
        map[handler.spec.name] = RegisteredTool(handler, timeoutMs)
        return this
    }

    fun registerAll(vararg handlers: ToolHandler): ToolRegistry {
        handlers.forEach { register(it) }
        return this
    }

    fun find(name: String): RegisteredTool? = map[name]

    fun specs(names: Collection<String>): List<ToolSpec> =
        names.mapNotNull { map[it]?.spec }.distinctBy { it.name }

    fun all(): List<RegisteredTool> = map.values.toList()

    /** 执行一次已授权的工具调用；参数校验失败返回结构化错误。 */
    suspend fun execute(
        name: String,
        args: JsonObject,
        ctx: ToolContext,
    ): ToolResult {
        val tool = map[name] ?: return ToolResult.error("UNKNOWN_TOOL", "工具 $name 不存在")
        ToolSchemaValidator.validate(tool.spec.inputSchema, args)?.let { return ToolResult.error("INVALID_ARGUMENTS", it) }
        return try {
            withTimeout(tool.timeoutMs) { tool.handler.execute(args, ctx) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: TimeoutCancellationException) {
            ToolResult.error("TIMEOUT", "工具「${tool.spec.label}」超过 ${tool.timeoutMs / 1000} 秒仍未完成")
        } catch (e: HarnessException) {
            ToolResult.error(e.code, e.message ?: "工具执行失败")
        } catch (e: Exception) {
            ToolResult.error("TOOL_FAILED", "工具「${tool.spec.label}」执行失败：${e.message ?: e.javaClass.simpleName}")
        }
    }
}

/** 极简 JSON Schema 校验：只校验工具定义实际用到的 type / required / enum / 上下界 / additionalProperties。 */
object ToolSchemaValidator {
    fun validate(schema: JsonObject, args: JsonObject): String? {
        if (schema.str("type") != "object") return null
        val required = (schema["required"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
        required.forEach { name ->
            if (name !in args || args[name] is JsonNull) return "缺少必填参数 $name"
        }
        val props = schema.obj("properties")
        if (schema.bool("additionalProperties") == false && props != null) {
            args.keys.firstOrNull { it !in props }?.let { return "不支持的参数 $it" }
        }
        if (props != null) {
            for ((key, value) in args) {
                val propSchema = props.obj(key) ?: continue
                validateValue(key, value, propSchema)?.let { return it }
            }
        }
        return null
    }

    private fun validateValue(key: String, value: JsonElement, schema: JsonObject): String? {
        if (value is JsonNull) return null
        val type = schema.str("type") ?: return null
        val primitive = value as? JsonPrimitive ?: run {
            if (type == "object" || type == "array") return null
            return "参数 $key 应为 $type"
        }
        when (type) {
            "string" -> {
                if (!primitive.isString) return "参数 $key 应为字符串"
                val text = primitive.content
                val enumValues = (schema["enum"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                if (enumValues != null && text !in enumValues) return "参数 $key 只能是 ${enumValues.joinToString(" / ")}"
                schema.int("minLength")?.let { if (text.length < it) return "参数 $key 太短" }
            }
            "boolean" -> if (primitive.booleanOrNull == null) return "参数 $key 应为布尔值"
            "integer" -> {
                if (!primitive.isString) {
                    val intValue = primitive.intOrNull
                    if (intValue == null) {
                        // 有些模型会把整数写成 1.0；只有小数部分为 0 才接受
                        val d = primitive.doubleOrNull
                        if (d == null || d % 1.0 != 0.0) return "参数 $key 应为整数"
                        return checkRange(key, d, schema)
                    }
                    return checkRange(key, intValue.toDouble(), schema)
                }
                val parsed = primitive.content.toLongOrNull() ?: return "参数 $key 应为整数"
                return checkRange(key, parsed.toDouble(), schema)
            }
            "number" -> {
                val d = primitive.doubleOrNull ?: primitive.content.toDoubleOrNull() ?: return "参数 $key 应为数字"
                return checkRange(key, d, schema)
            }
        }
        return null
    }

    private fun checkRange(key: String, value: Double, schema: JsonObject): String? {
        val minimum = (schema["minimum"] as? JsonPrimitive)?.doubleOrNull
        val maximum = (schema["maximum"] as? JsonPrimitive)?.doubleOrNull
        if (minimum != null && value < minimum) return "参数 $key 不能小于 ${formatNumber(minimum)}"
        if (maximum != null && value > maximum) return "参数 $key 不能大于 ${formatNumber(maximum)}"
        return null
    }

    private fun formatNumber(value: Double): String = if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
}

/** 便捷：schema 校验。 */
fun validateToolArgs(schema: JsonObject, args: JsonObject): String? = ToolSchemaValidator.validate(schema, args)
