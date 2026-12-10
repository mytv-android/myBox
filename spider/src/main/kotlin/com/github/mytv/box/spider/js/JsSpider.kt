package com.github.mytv.box.spider.js

import android.content.Context
import android.util.Base64
import com.github.catvod.crawler.Spider
import com.github.catvod.crawler.SpiderDebug
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.github.mytv.box.spider.SpiderRegistry
import com.github.mytv.box.spider.SpiderResultParser
import com.github.mytv.box.spider.SpiderSpecs
import com.whl.quickjs.android.QuickJSLoader
import com.whl.quickjs.wrapper.JSArray
import com.whl.quickjs.wrapper.JSCallFunction
import com.whl.quickjs.wrapper.JSFunction
import com.whl.quickjs.wrapper.JSObject
import com.whl.quickjs.wrapper.QuickJSContext
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * QuickJS 爬虫（规范 §4.4 / §4.5 / §7.1）。思路移植自 TVBoxOS-M3 `crawler/js/JsSpider.java`（AGPL-3.0）：
 * - 每个实例一个 QuickJS 上下文，**所有 JS 调用都在本实例唯一的线程上串行执行**；
 * - 调用方线程等待结果（Promise 用 then/catch 回调展平），JS 线程本身从不阻塞 ——
 *   所以 `await http(...)` 这类异步请求的回调能回到 JS 线程继续执行（M3 在 JS 线程上等待会死锁）；
 * - 入口兼容 ES 默认导出（对象 / 函数 / class）、`__jsEvalReturn`（cat 模式）、`__JS_SPIDER__ =` 文本替换；
 * - init 入参：cat 模式 `{stype:3, skey, ext}`，否则 ext 是 JSON 就传对象、不是就传原字符串（§4.4.5）。
 */
internal class JsSpider(
    private val key: String,
    private val api: String,
    private val modules: ModuleSource,
    private val callTimeoutMs: Long,
) : Spider() {

    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "js-spider-$key").apply { isDaemon = true }
    }
    private val timer: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "js-timer-$key").apply { isDaemon = true }
    }
    private val globalKey = "__mybox_spider_" + SpiderSpecs.md5Hex(key)
    private var ctx: QuickJSContext? = null
    private var adapter: JSObject? = null
    private var cat = false
    private var emptyModule: ByteArray = ByteArray(0)

    @Volatile
    private var destroyed = false

    /** 在 JS 线程上创建上下文并加载模块；失败抛异常（调用方据此报「爬虫加载失败」）。 */
    fun start(timeoutMs: Long) {
        val future = CompletableFuture<Unit>()
        executor.execute {
            try {
                initializeJs()
                future.complete(Unit)
            } catch (t: Throwable) {
                future.completeExceptionally(t)
            }
        }
        await(future, timeoutMs)
    }

    internal fun isDestroyed() = destroyed

    internal fun post(task: Runnable) {
        if (!destroyed) executor.execute(task)
    }

    internal fun schedule(task: Runnable, delayMs: Long) = timer.schedule({ post(task) }, delayMs.coerceAtLeast(0), TimeUnit.MILLISECONDS)

    private fun initializeJs() {
        QuickJs.ensureLoaded()
        val c = QuickJSContext.create()
        ctx = c
        c.setConsole(object : QuickJSContext.Console {
            override fun log(info: String?) = SpiderDebug.log("JS[$key] $info")
            override fun info(info: String?) = SpiderDebug.log("JS[$key] $info")
            override fun warn(info: String?) = SpiderDebug.log("JS[$key] WARN $info")
            override fun error(info: String?) = SpiderDebug.log("JS[$key] ERROR $info")
        })
        emptyModule = c.compileModule(JsScripts.EMPTY_MODULE, "empty.js")
        c.setModuleLoader(object : QuickJSContext.BytecodeModuleLoader() {
            override fun getModuleBytecode(moduleName: String): ByteArray = moduleBytecode(c, moduleName)
            override fun moduleNormalizeName(moduleBaseName: String, moduleName: String): String = normalize(moduleBaseName, moduleName)
        })
        JsHost(this, c, net, local).install()
        c.evaluate("globalThis.__mybox_siteKey = ${Gson().toJson(siteKey ?: key)};", "mybox_init.js")
        c.evaluate(JsScripts.NET, "net.js")

        var content = modules.load(api) ?: throw IOException("无法加载 JS 源：$api")
        if (content.startsWith("//bb")) throw IOException("不支持字节码形式的 JS 源（//bb）")
        if (content.contains("__JS_SPIDER__")) content = content.replace(Regex("__JS_SPIDER__\\s*="), "export default ")
        c.evaluateModule(content, api)
        c.evaluateModule(JsScripts.bootstrap(Gson().toJson(api), Gson().toJson(globalKey)), "mybox_spider_root.js")
        val obj = c.globalObject.getJSObject(globalKey) ?: throw IOException("JS 源没有导出爬虫对象")
        obj.hold()
        if (obj.getBoolean("ok") != true) throw IOException("JS 源没有导出爬虫对象（需要 export default 或 __jsEvalReturn）")
        adapter = obj
        cat = c.globalObject.getBoolean("__mybox_cat") == true
    }

    private fun normalize(base: String, name: String): String {
        if (name == "catvod" || name.startsWith("catvod:")) return name
        return SpiderSpecs.resolveModule(base, name)
    }

    private fun moduleBytecode(c: QuickJSContext, name: String): ByteArray {
        val content = modules.load(name)
        if (content == null) {
            SpiderDebug.log("JS[$key] 模块不可用，按空模块处理：$name")
            return emptyModule
        }
        return try {
            when {
                content.startsWith("//DRPY") -> {
                    val bytes = Base64.decode(content.removePrefix("//DRPY"), Base64.URL_SAFE)
                    // 字节码与引擎版本强绑定（§7.1.3）：版本号不一致回退空模块
                    if (bytes.isNotEmpty() && emptyModule.isNotEmpty() && bytes[0] == emptyModule[0]) bytes else emptyModule
                }
                content.startsWith("//bb") -> emptyModule
                else -> c.compileModule(content, name)
            }
        } catch (t: Throwable) {
            SpiderDebug.log("JS[$key] 模块编译失败：$name（${t.message}）")
            emptyModule
        }
    }

    // ---- 调用 ----

    /** 在 JS 线程上调用适配器方法；返回 String / Boolean / null。 */
    private fun call(name: String, timeoutMs: Long = callTimeoutMs, args: (QuickJSContext) -> Array<Any?> = { emptyArray() }): Any? {
        if (destroyed) throw IllegalStateException("爬虫已销毁")
        val future = CompletableFuture<Any?>()
        executor.execute {
            try {
                val c = ctx ?: throw IllegalStateException("JS 引擎未初始化")
                val obj = adapter ?: throw IllegalStateException("JS 爬虫未加载")
                val fn: JSFunction = obj.getJSFunction(name) ?: run {
                    future.complete(null)
                    return@execute
                }
                val result = try {
                    fn.call(*args(c))
                } finally {
                    fn.release()
                }
                settle(result, future)
            } catch (t: Throwable) {
                future.completeExceptionally(t)
            }
        }
        return await(future, timeoutMs)
    }

    private fun settle(result: Any?, future: CompletableFuture<Any?>) {
        if (result is JSObject && result !is JSArray) {
            val then = result.getJSFunction("then")
            if (then != null) {
                val ok = JSCallFunction { a -> future.complete(plain(a.getOrNull(0))); null }
                val fail = JSCallFunction { a -> future.completeExceptionally(IOException("JS 异常：" + describe(a.getOrNull(0)))); null }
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

    private fun describe(value: Any?): String = when (value) {
        is JSObject -> runCatching { value.getString("message") ?: value.stringify() }.getOrDefault("未知错误")
        else -> value.toString()
    }

    private fun <T> await(future: CompletableFuture<T>, timeoutMs: Long): T = try {
        future.get(timeoutMs, TimeUnit.MILLISECONDS)
    } catch (e: ExecutionException) {
        throw (e.cause as? Exception) ?: RuntimeException(e.cause)
    } catch (e: TimeoutException) {
        future.cancel(true)
        throw IOException("JS 爬虫执行超时", e)
    }

    private fun json(c: QuickJSContext, value: Any?): Any? = c.parse(GSON.toJson(value))

    private fun text(value: Any?): String = value as? String ?: ""

    // ---- Spider ----

    override fun init(context: Context?, extend: String?) {
        val ext = extend.orEmpty()
        call("init") { c -> arrayOf(if (cat) cfg(c, ext) else extArg(c, ext)) }
    }

    private fun extArg(c: QuickJSContext, ext: String): Any? {
        val t = ext.trim()
        return if ((t.startsWith("{") || t.startsWith("[")) && SpiderResultParser.parse(t) != null) c.parse(t) else ext
    }

    private fun cfg(c: QuickJSContext, ext: String): Any? {
        val cfg = JsonObject()
        cfg.addProperty("stype", 3)
        cfg.addProperty("skey", siteKey ?: key)
        val parsed = ext.trim().takeIf { it.startsWith("{") || it.startsWith("[") }?.let(SpiderResultParser::parse)
        if (parsed != null) cfg.add("ext", parsed) else cfg.addProperty("ext", ext)
        return c.parse(cfg.toString())
    }

    override fun homeContent(filter: Boolean): String = text(call("home") { arrayOf(filter) })

    override fun homeVideoContent(): String = text(call("homeVod"))

    override fun categoryContent(tid: String?, pg: String?, filter: Boolean, extend: HashMap<String, String>?): String =
        text(call("category") { c -> arrayOf(tid, pg, filter, json(c, extend ?: HashMap<String, String>())) })

    override fun detailContent(ids: List<String>?): String = text(call("detail") { arrayOf(ids?.firstOrNull().orEmpty()) })

    override fun searchContent(key: String?, quick: Boolean): String = searchContent(key, quick, "1")

    override fun searchContent(key: String?, quick: Boolean, pg: String?): String = text(call("search") { arrayOf(key, quick, pg ?: "1") })

    override fun playerContent(flag: String?, id: String?, vipFlags: List<String>?): String =
        text(call("play") { c -> arrayOf(flag, id, json(c, vipFlags ?: emptyList<String>())) })

    override fun liveContent(url: String?): String = text(call("live") { arrayOf(url) })

    override fun action(action: String?): String = text(call("action") { arrayOf(action) })

    override fun manualVideoCheck(): Boolean = call("sniffer") == true

    override fun isVideoFormat(url: String?): Boolean = call("isVideo") { arrayOf(url) } == true

    /**
     * 代理双通道（§4.4.4 / §7.1.4）：`from=catvod` → `proxy(pathArray, headerObject)` 返回 `{code, headers, content, buffer}`；
     * 否则 `proxy(params)` 返回 `[status, mime, body, headers?, base64Flag?]`。
     */
    override fun proxy(params: Map<String, String>?): Array<Any?>? {
        val p = params ?: emptyMap()
        return if (p["from"] == "catvod") proxyCatvod(p) else proxyPlain(p)
    }

    override fun proxyLocal(params: Map<String, String>?): Array<Any?>? = proxy(params)

    private fun proxyPlain(params: Map<String, String>): Array<Any?>? {
        val text = text(call("proxy") { c -> arrayOf(json(c, params)) })
        val array = SpiderResultParser.parse(text) as? JsonArray ?: return null
        return ProxyResults.fromArray(array)
    }

    private fun proxyCatvod(params: Map<String, String>): Array<Any?>? {
        val url = params["url"].orEmpty()
        val header = params["header"].orEmpty().ifEmpty { "{}" }
        val text = text(call("proxy") { c -> arrayOf(json(c, url.split("/")), c.parse(header.takeIf { SpiderResultParser.parse(it) != null } ?: "{}")) })
        val obj = SpiderResultParser.parse(text) as? JsonObject ?: return null
        return ProxyResults.fromObject(obj)
    }

    override fun destroy() {
        if (destroyed) return
        runCatching { call("destroy", 3000) }
        destroyed = true
        executor.execute {
            try {
                adapter?.release()
                adapter = null
                ctx?.destroy()
            } catch (t: Throwable) {
                SpiderDebug.log("JS[$key] 销毁失败：${t.message}")
            } finally {
                ctx = null
            }
        }
        executor.shutdown()
        timer.shutdownNow()
    }

    companion object {
        private val GSON = Gson()
    }
}

/** QuickJS 原生库只加载一次。 */
internal object QuickJs {
    @Volatile
    private var loaded = false

    @Synchronized
    fun ensureLoaded() {
        if (loaded) return
        QuickJSLoader.init()
        loaded = true
    }
}

/** 把各引擎 proxy 的返回值统一成 `[status, mime, InputStream, headers]`。 */
internal object ProxyResults {

    /** `[status, mime, body, headers?, base64Flag?]`；body 是文本或字节数组（数字数组）。 */
    fun fromArray(array: JsonArray): Array<Any?> {
        val status = runCatching { array[0].asInt }.getOrDefault(200)
        val mime = runCatching { array[1].asString }.getOrDefault("application/octet-stream")
        val bodyElement = if (array.size() > 2) array[2] else null
        val base64 = array.size() > 4 && runCatching { array[4].asInt == 1 }.getOrDefault(false)
        val bytes: ByteArray = when {
            bodyElement == null || bodyElement.isJsonNull -> ByteArray(0)
            bodyElement.isJsonArray -> bodyElement.asJsonArray.map { it.asInt.toByte() }.toByteArray()
            base64 -> SpiderRegistry.decodeBase64(bodyElement.asString)
            bodyElement.isJsonPrimitive -> bodyElement.asString.toByteArray(Charsets.UTF_8)
            else -> bodyElement.toString().toByteArray(Charsets.UTF_8)
        }
        val headers = if (array.size() > 3) SpiderResultParser.headerMap(array[3]) else emptyMap()
        return arrayOf(status, mime, ByteArrayInputStream(bytes), headers)
    }

    /** `{code, headers, content, buffer}`：buffer 2 = content 是 base64。 */
    fun fromObject(obj: JsonObject): Array<Any?> {
        val code = runCatching { obj["code"].asInt }.getOrDefault(200)
        val headers = SpiderResultParser.headerMap(obj["headers"])
        val buffer = runCatching { obj["buffer"].asInt }.getOrDefault(0)
        val content = obj["content"]
        val bytes = when {
            content == null || content.isJsonNull -> ByteArray(0)
            content.isJsonArray -> content.asJsonArray.map { it.asInt.toByte() }.toByteArray()
            buffer == 2 -> SpiderRegistry.decodeBase64(content.asString)
            else -> content.asString.toByteArray(Charsets.UTF_8)
        }
        val mime = headers.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value ?: "application/octet-stream"
        return arrayOf(code, mime, ByteArrayInputStream(bytes), headers)
    }
}
