package com.github.mytv.box.spider

import android.content.Context
import com.github.catvod.crawler.Spider
import com.github.catvod.crawler.SpiderDebug
import com.github.mytv.box.spider.jar.JarLoader
import com.github.mytv.box.spider.js.JsSpider
import com.github.mytv.box.spider.js.ModuleSource
import com.github.mytv.box.spider.py.PreparableEngine
import com.github.mytv.box.spider.py.PythonEngine
import com.github.mytv.box.tvbox.Site
import com.github.mytv.box.tvbox.SourceEnv
import com.github.mytv.box.tvbox.TvBoxException
import okio.ByteString.Companion.decodeBase64
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * 爬虫实例登记处：创建 / 销毁实例，并为本地 `/proxy` 路由找到该处理请求的爬虫。
 *
 * 代理分发（规范 §5.9，对齐 FongMi `BaseLoader.proxyLocal`）：
 * 1. 带 `siteKey` 且能找到该站点实例 → 该实例的 `proxy(params)`；
 * 2. `do=js` → 最近使用的 JS 爬虫；`do=py` → 最近使用的 Python 爬虫；
 * 3. 其余 → jar 的静态 `com.github.catvod.spider.Proxy.proxy(Map)`（最近使用的 jar 优先）。
 */
class SpiderRegistry internal constructor(private val context: Context, private val python: PythonEngine?) {

    internal val jars = JarLoader(context)
    private val pyScripts = LocalPyScripts(context)
    private class Entry(val kind: SpiderKind, val spider: Spider)

    private val instances = ConcurrentHashMap<String, Entry>()

    @Volatile
    private var recentJs: Spider? = null

    @Volatile
    private var recentPy: Spider? = null

    /** 阻塞：第一次用到 Python 时下载运行时组件；其它引擎没有这一步。 */
    internal fun prepare(kind: SpiderKind) {
        if (kind == SpiderKind.PY) (python as? PreparableEngine)?.prepare()
    }

    /** 阻塞：下载 / 编译 / init，调用方保证在 IO 线程。 */
    internal fun create(site: Site, env: SourceEnv, kind: SpiderKind): Spider {
        val api = SpiderSpecs.resolve(env.configUrl, site.api.trim())
        val ext = extOf(site, env)
        val spider = when (kind) {
            SpiderKind.JAR -> jars.spider(site.key, api, ext, jarOf(site, env))
            SpiderKind.JS -> {
                val js = JsSpider(site.key, api, ModuleSource(context, env.configUrl), SpiderSpecs.timeoutMillis(site))
                try {
                    js.prepare(site.key)
                    js.start(SpiderVodSource.LOAD_TIMEOUT_MS)
                    js.init(context, ext)
                } catch (t: Throwable) {
                    runCatching { js.destroy() }
                    runCatching { js.close() }
                    throw TvBoxException("JS 爬虫加载失败：${t.message ?: t.javaClass.simpleName}", t)
                }
                recentJs = js
                js
            }
            SpiderKind.PY -> {
                val engine = python ?: throw TvBoxException("当前版本未包含 Python 运行时，无法加载 .py 爬虫")
                engine.create(context, site.key, pyScripts.locate(api), ext).also { recentPy = it }
            }
            SpiderKind.REMOTE, SpiderKind.NODE -> throw IllegalArgumentException("${site.name} 不需要爬虫实例")
        }
        instances.put(site.key, Entry(kind, spider))?.let { old ->
            // 同一 key 的旧实例（换配置后重建）：非 jar 的直接销毁，jar 的由 JarLoader 按 jarKey+siteKey 复用
            if (old.kind != SpiderKind.JAR && old.spider !== spider) dispose(old.spider)
        }
        return spider
    }

    internal fun release(site: Site, env: SourceEnv, kind: SpiderKind, spider: Spider) {
        instances.computeIfPresent(site.key) { _, e -> if (e.spider === spider) null else e }
        if (recentJs === spider) recentJs = null
        if (recentPy === spider) recentPy = null
        if (kind == SpiderKind.JAR) {
            runCatching { jars.destroy(site.key, jarOf(site, env)) }
        } else {
            dispose(spider)
        }
    }

    /** 销毁全部实例（切换配置时）。 */
    fun destroyAll() {
        instances.values.filter { it.kind != SpiderKind.JAR }.forEach { dispose(it.spider) }
        instances.clear()
        jars.destroyAll()
        recentJs = null
        recentPy = null
    }

    /** `/proxy` 分发；返回 `[status, mime, body, headers?, base64Flag?]` 或 null（无人处理）。 */
    fun proxy(params: Map<String, String>): Array<Any?>? {
        val siteKey = params["siteKey"]
        if (!siteKey.isNullOrEmpty()) instances[siteKey]?.spider?.proxy(params)?.let { return it } // 旧 jar 的实例 proxy 返回 null，继续走静态 Proxy
        return when (params["do"]) {
            "js" -> recentJs?.proxy(params)
            "py" -> recentPy?.proxy(params)
            else -> jars.proxy(params)
        }
    }

    /** `parses[].type = 2`：jar 里的 `Json<key>` 解析扩展（阻塞）。 */
    fun jsonExt(key: String, jxs: LinkedHashMap<String, String>, url: String): String? = jars.jsonExt(key, jxs, url)

    /** `parses[].type = 3`：jar 里的 `Mix<key>` 聚合解析（阻塞）。 */
    fun jsonExtMix(key: String, jxs: LinkedHashMap<String, String>, url: String, name: String, flag: String): String? =
        jars.jsonExtMix(key, jxs, url, name, flag)

    private fun dispose(spider: Spider) {
        runCatching { spider.destroy() }
        runCatching { spider.close() }
    }

    private fun jarOf(site: Site, env: SourceEnv): String {
        val jar = site.jar?.trim()?.takeIf(String::isNotEmpty) ?: env.config.spider?.trim()?.takeIf(String::isNotEmpty)
            ?: throw TvBoxException("配置没有提供爬虫 jar（spider 字段）")
        return SpiderSpecs.resolve(env.configUrl, jar)
    }

    private fun extOf(site: Site, env: SourceEnv): String {
        val ext = SpiderSpecs.extText(site)
        return SpiderSpecs.localRefsToHttp(if (ext.startsWith("./") || ext.startsWith("../")) SpiderSpecs.resolve(env.configUrl, ext) else ext)
    }

    internal companion object {
        /** base64 正文（可带 `data:...;base64,` 前缀）；用 okio 解码，JVM 单测里也能跑。 */
        fun decodeBase64(value: String): ByteArray =
            value.substringAfter("base64,").decodeBase64()?.toByteArray() ?: ByteArray(0)

        /** 把 proxy 返回的 body（InputStream / byte[] / String）统一成字节流。 */
        fun body(value: Any?, base64: Boolean): InputStream? = when (value) {
            null -> null
            is InputStream -> value
            is ByteArray -> value.inputStream()
            is String -> (if (base64) decodeBase64(value) else value.toByteArray(Charsets.UTF_8)).inputStream()
            else -> value.toString().toByteArray(Charsets.UTF_8).inputStream().also { SpiderDebug.log("proxy body 类型未知：${value.javaClass.name}") }
        }
    }
}
