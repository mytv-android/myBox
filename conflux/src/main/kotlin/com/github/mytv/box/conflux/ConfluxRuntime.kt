package com.github.mytv.box.conflux

import android.util.Log
import com.google.gson.Gson
import com.whl.quickjs.android.QuickJSLoader
import com.whl.quickjs.wrapper.JSCallFunction
import com.whl.quickjs.wrapper.JSFunction
import com.whl.quickjs.wrapper.JSObject
import com.whl.quickjs.wrapper.QuickJSContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * 一个已安装扩展包的 QuickJS 运行时。所有 JavaScript 调用都在本实例唯一的线程上串行执行；
 * 宿主函数（http / storage / html）在 JS 线程上同步完成，调用方线程等待结果。
 *
 * 包里的多个扩展共享同一份上下文（协议 · 架构：同一 runtime 中不会按实例重复加载）。
 */
internal class ConfluxRuntime(
    val packageId: String,
    private val script: String,
    private val store: ConfluxStore,
    private val http: ConfluxHttp,
    private val logSink: (String) -> Unit = { Log.d(TAG, it) },
) {

    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "conflux-$packageId").apply { isDaemon = true }
    }

    private var ctx: QuickJSContext? = null

    @Volatile private var closed = false

    private var manifestJson: String? = null
    private var manifest: ConfluxPackageManifest? = null
    private var html: ConfluxHtml? = null

    /** 在 JS 线程上加载脚本并返回 definePackage 清单。 */
    fun start(timeoutMs: Long = LOAD_TIMEOUT_MS): ConfluxPackageManifest {
        val future = CompletableFuture<ConfluxPackageManifest>()
        executor.execute {
            try {
                initialize()
                future.complete(manifest ?: throw ConfluxException.internal("扩展包没有调用 definePackage"))
            } catch (t: Throwable) {
                future.completeExceptionally(t)
            }
        }
        return await(future, timeoutMs)
    }

    /** 调用扩展 handler；返回脚本给出的 JSON（undefined / null 为 JsonNull）。 */
    fun invoke(
        extensionIndex: Int,
        method: String,
        input: JsonObject,
        settings: JsonObject,
        timeoutMs: Long = CALL_TIMEOUT_MS,
    ): JsonElement {
        if (closed) throw ConfluxException.internal("扩展运行时已关闭")
        if (manifest == null) throw ConfluxException.internal("扩展运行时尚未加载")
        val future = CompletableFuture<Any?>()
        future.whenComplete { _, _ -> html = null }
        executor.execute {
            try {
                val c = ctx ?: throw ConfluxException.internal("JS 引擎未初始化")
                html = ConfluxHtml()
                val source = buildString {
                    append("__conflux_invoke(")
                    append(extensionIndex)
                    append(", ").append(js(method))
                    append(", ").append(js(input.toString()))
                    append(", ").append(js(settings.toString()))
                    append(", ").append(js(Locale.getDefault().toLanguageTag()))
                    append(")")
                }
                val value = c.evaluate(source, "conflux_invoke.js")
                settle(value, future)
            } catch (t: Throwable) {
                future.completeExceptionally(t)
            }
        }
        val raw = await(future, timeoutMs) as? String ?: "null"
        return runCatching { ConfluxJson.json.parseToJsonElement(raw) }
            .getOrElse { throw ConfluxException.internal("扩展返回的不是 JSON：${raw.take(120)}") }
    }

    fun close() {
        if (closed) return
        closed = true
        executor.execute {
            runCatching { ctx?.destroy() }
            ctx = null
        }
        executor.shutdown()
        runCatching { executor.awaitTermination(2, TimeUnit.SECONDS) }
    }

    // ---- 初始化 ----

    private fun initialize() {
        QuickJSLoader.init()
        val c = QuickJSContext.create()
        ctx = c
        c.setConsole(object : QuickJSContext.Console {
            override fun log(info: String?) = logSink(info ?: "")
            override fun info(info: String?) = logSink(info ?: "")
            override fun warn(info: String?) = logSink("WARN $info")
            override fun error(info: String?) = logSink("ERROR $info")
        })
        installHost(c)
        c.evaluate(ConfluxShim.SCRIPT, "conflux_shim.js")

        var source = script
        // 文档说 ESM 的 export default 要等打包器；这里先把最常见的形式兼容掉
        if (EXPORT_DEFAULT.containsMatchIn(source)) source = source.replace(EXPORT_DEFAULT, "")
        c.evaluate(source, "$packageId.js")

        val json = manifestJson ?: throw ConfluxException.internal("扩展包没有调用 definePackage")
        val parsed = runCatching { ConfluxJson.json.decodeFromString(ConfluxPackageManifest.serializer(), json) }
            .getOrElse { throw ConfluxException.internal("扩展包清单无效：${it.message}") }
        if (parsed.engine != 1) throw ConfluxException.internal("不支持的扩展引擎版本：${parsed.engine}")
        if (parsed.extensions.isEmpty()) throw ConfluxException.internal("扩展包没有声明任何扩展")
        manifest = parsed
    }

    private fun installHost(c: QuickJSContext) {
        val g = c.globalObject
        g.setProperty("__conflux_manifest", JSCallFunction { args -> manifestJson = str(args, 0); null })

        g.setProperty("__conflux_http", JSCallFunction { args ->
            val current = manifest ?: throw ConfluxException.internal("扩展包清单尚未加载")
            val method = str(args, 0).uppercase(Locale.ROOT)
            val url = str(args, 1)
            val body = args.getOrNull(2) as? String
            val options = jsonObject(args.getOrNull(3))
            http.request(current, method, url, body, options)
        })

        g.setProperty("__conflux_storage_get", JSCallFunction { args ->
            store.storageGet(packageId, str(args, 0))?.toString()
        })
        g.setProperty("__conflux_storage_set", JSCallFunction { args ->
            val key = str(args, 0)
            val value = runCatching { ConfluxJson.json.parseToJsonElement(str(args, 1)) }.getOrNull() ?: JsonPrimitive("")
            val ttl = (args.getOrNull(2) as? Number)?.toLong()?.takeIf { it > 0 }
            store.storageSet(packageId, key, value, ttl)
            null
        })
        g.setProperty("__conflux_storage_remove", JSCallFunction { args ->
            store.storageRemove(packageId, str(args, 0))
            null
        })

        g.setProperty("__cfx_parse", JSCallFunction { args -> dom().parse(str(args, 0)) })
        g.setProperty("__cfx_select", JSCallFunction { args -> dom().select(int(args, 0), str(args, 1)) })
        g.setProperty("__cfx_filter", JSCallFunction { args -> dom().filter(int(args, 0), str(args, 1)) })
        g.setProperty("__cfx_text", JSCallFunction { args -> dom().text(int(args, 0)) })
        g.setProperty("__cfx_html", JSCallFunction { args -> dom().html(int(args, 0)) })
        g.setProperty("__cfx_attr", JSCallFunction { args -> dom().attr(int(args, 0), str(args, 1)) })
        g.setProperty("__cfx_attr_set", JSCallFunction { args ->
            dom().attrSet(int(args, 0), str(args, 1), args.getOrNull(2) as? String)
            null
        })
        g.setProperty("__cfx_val", JSCallFunction { args -> dom().value(int(args, 0)) })
        g.setProperty("__cfx_count", JSCallFunction { args -> dom().count(int(args, 0)) })
        g.setProperty("__cfx_eq", JSCallFunction { args -> dom().eq(int(args, 0), int(args, 1)) })
        g.setProperty("__cfx_children", JSCallFunction { args -> dom().children(int(args, 0), args.getOrNull(1) as? String) })
        g.setProperty("__cfx_parent", JSCallFunction { args -> dom().parent(int(args, 0)) })
        g.setProperty("__cfx_next", JSCallFunction { args -> dom().next(int(args, 0), args.getOrNull(1) as? String) })
        g.setProperty("__cfx_prev", JSCallFunction { args -> dom().prev(int(args, 0), args.getOrNull(1) as? String) })
        g.setProperty("__cfx_closest", JSCallFunction { args -> dom().closest(int(args, 0), str(args, 1)) })
        g.setProperty("__cfx_is", JSCallFunction { args -> dom().isMatch(int(args, 0), str(args, 1)) })
        g.setProperty("__cfx_has_class", JSCallFunction { args -> dom().hasClass(int(args, 0), str(args, 1)) })
        g.setProperty("__cfx_remove", JSCallFunction { args ->
            dom().remove(int(args, 0))
            null
        })
    }

    private fun dom(): ConfluxHtml = html ?: throw ConfluxException.internal("DOM 已失效")

    // ---- Promise 展平（与 JsSpider 相同） ----

    private fun settle(result: Any?, future: CompletableFuture<Any?>) {
        if (result is JSObject) {
            val then = result.getJSFunction("then")
            if (then != null) {
                val ok = JSCallFunction { args ->
                    future.complete(plain(args.getOrNull(0)))
                    null
                }
                val fail = JSCallFunction { args ->
                    future.completeExceptionally(error(args.getOrNull(0)))
                    null
                }
                try {
                    then.call(ok, fail)
                } finally {
                    then.release()
                }
                return
            }
        }
        future.complete(plain(result))
    }

    private fun plain(value: Any?): Any? = when (value) {
        null -> null
        is String, is Boolean, is Number -> value
        is JSObject -> value.stringify()
        else -> value.toString()
    }

    private fun error(value: Any?): Throwable {
        if (value !is JSObject) return ConfluxException.fromJs(null, value?.toString(), null)
        fun property(name: String): String? = runCatching { value.getString(name) }.getOrNull()
        val code = property("code")
        val message = property("message")
        val retryable = runCatching { value.getBoolean("retryable") }.getOrNull()
        return ConfluxException.fromJs(code, message, retryable)
    }

    private fun <T> await(future: CompletableFuture<T>, timeoutMs: Long): T = try {
        future.get(timeoutMs, TimeUnit.MILLISECONDS)
    } catch (e: ExecutionException) {
        when (val cause = e.cause) {
            is ConfluxException -> throw cause
            is Throwable -> throw ConfluxException.fromJs(null, cause.message, null)
            else -> throw ConfluxException.internal("扩展调用失败")
        }
    } catch (e: TimeoutException) {
        future.cancel(true)
        throw ConfluxException.unavailable("扩展执行超时", e)
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        throw ConfluxException.internal("扩展调用被中断", e)
    }

    // ---- 参数转换 ----

    private fun str(args: Array<out Any?>, index: Int): String = when (val v = args.getOrNull(index)) {
        null -> ""
        is String -> v
        is Double -> if (v % 1.0 == 0.0 && !v.isInfinite()) v.toLong().toString() else v.toString()
        is JSObject -> v.stringify()
        else -> v.toString()
    }

    private fun int(args: Array<out Any?>, index: Int): Int = when (val v = args.getOrNull(index)) {
        is Number -> v.toInt()
        is String -> v.toIntOrNull() ?: 0
        else -> 0
    }

    private fun jsonObject(value: Any?): JsonObject {
        val text = when (value) {
            null -> "{}"
            is String -> value
            is JSObject -> value.stringify()
            else -> value.toString()
        }
        return runCatching { ConfluxJson.json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: JsonObject(emptyMap())
    }

    private fun jsonObject(value: Any?, default: JsonObject): JsonObject = jsonObject(value).ifEmpty { default }

    private fun js(value: String): String = GSON.toJson(value)

    companion object {
        private const val TAG = "Conflux"
        private const val LOAD_TIMEOUT_MS = 30_000L
        private const val CALL_TIMEOUT_MS = 30_000L
        private val EXPORT_DEFAULT = Regex("export\\s+default\\s+")
        private val GSON = Gson()

        /** 安装时只执行 definePackage，不调用 handler。 */
        fun manifestOf(script: String, packageId: String, store: ConfluxStore, http: ConfluxHttp): ConfluxPackageManifest {
            val runtime = ConfluxRuntime(packageId, script, store, http) { Log.d(TAG, it) }
            return try {
                runtime.start()
            } finally {
                runtime.close()
            }
        }
    }
}
