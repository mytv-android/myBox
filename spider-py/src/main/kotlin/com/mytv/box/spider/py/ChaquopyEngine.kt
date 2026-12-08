package com.mytv.box.spider.py

import android.content.Context
import android.util.Base64
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.github.catvod.Proxy
import com.github.catvod.Runtime
import com.github.catvod.crawler.Spider
import com.github.catvod.crawler.SpiderDebug
import com.github.catvod.net.OkHttp
import com.google.gson.Gson
import com.mytv.box.spider.SpiderSpecs
import com.mytv.box.tvbox.TvBoxException
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException

/**
 * Chaquopy 实现的 [PythonEngine]（pyramid 契约，规范 §7.13）。
 *
 * 加载流程对齐 TVBoxOS-M3 `PythonSpider.init`（AGPL-3.0）：
 * 1. `Python.start(AndroidPlatform)`（进程内一次），取 `app.py` 模块；
 * 2. 宿主用 OkHttp 下载插件到 `<cacheDir>/py/<名字>.py`（失败沿用旧缓存；`file://` 直接用本地文件）；
 * 3. `loadFromDisk` 实例化 `Spider`（单例），写入 `siteKey`；
 * 4. `getDependence()` 列出的依赖插件按「相对当前插件地址、补 `.py`」下载并以别名登记；
 * 5. `init(ext)`：ext 为空时取插件 URL 查询串里的 `extend`；有依赖时 init 收到依赖实例列表（§7.13.3）。
 *
 * 用法：`SpiderVodSourceProvider(context, client, pythonEngine = ChaquopyEngine())`。
 */
class ChaquopyEngine : PythonEngine {

    override fun create(context: Context, siteKey: String, api: String, ext: String): Spider {
        val app = PyRuntime.app(context)
        val dir = File(context.cacheDir, "py").apply { mkdirs() }
        val path = fetch(context, api, dir)
        app.callAttr("registerPlugin", path, api)
        val spider = app.callAttr("loadFromDisk", path) ?: throw TvBoxException("Python 爬虫里没有 Spider 类")
        runCatching { spider.put("siteKey", PyObject.fromJava(siteKey)) }
        for (dep in app.callAttr("getDependence", spider)?.asList().orEmpty()) {
            val name = dep.toString()
            val depUrl = dependencyUrl(api, name) ?: continue
            val depPath = try {
                fetch(context, depUrl, dir)
            } catch (e: Exception) {
                throw TvBoxException("Python 依赖插件「$name」加载失败：${e.message}", e)
            }
            app.callAttr("registerPlugin", depPath, depUrl)
            app.callAttr("registerPluginAlias", name, depPath)
        }
        val extInfo = ext.ifEmpty { queryParam(api, "extend") }
        app.callAttr("init", spider, extInfo)
        return PythonSpider(siteKey, app, spider)
    }

    /** 下载（或定位）插件文件，返回本地路径。 */
    private fun fetch(context: Context, url: String, dir: File): String {
        if (url.startsWith("file://")) {
            val raw = url.removePrefix("file://").substringBefore('?')
            val file = if (raw.startsWith("/")) File(raw) else File(context.getExternalFilesDir(null) ?: context.filesDir, raw)
            if (!file.isFile) throw TvBoxException("找不到本地 Python 爬虫：${file.path}")
            return file.absolutePath
        }
        val target = File(dir, pluginName(url) + ".py")
        try {
            val request = Request.Builder().url(url).header("User-Agent", "okhttp/3.12.13").build()
            OkHttp.client(true, DOWNLOAD_TIMEOUT_MS).newCall(request).execute().use { res ->
                if (!res.isSuccessful) throw IOException("HTTP ${res.code}")
                val bytes = res.body.bytes()
                val head = String(bytes, 0, minOf(bytes.size, 64), Charsets.UTF_8).trimStart()
                if (bytes.isEmpty() || head.startsWith("<")) throw IOException("返回的不是 Python 源码")
                val tmp = File(dir, target.name + ".tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(target)) {
                    target.delete()
                    if (!tmp.renameTo(target)) throw IOException("无法写入 ${target.path}")
                }
            }
        } catch (e: Exception) {
            if (target.isFile && target.length() > 0) {
                SpiderDebug.log("Python 插件下载失败，沿用缓存：$url（${e.message}）")
            } else {
                throw TvBoxException("Python 爬虫下载失败：${e.message ?: e.javaClass.simpleName}", e)
            }
        }
        return target.absolutePath
    }

    private fun dependencyUrl(api: String, name: String): String? {
        if (name.isBlank()) return null
        if (name.startsWith("http://") || name.startsWith("https://") || name.startsWith("file://")) return name
        val file = if (name.endsWith(".py")) name else "$name.py"
        return SpiderSpecs.resolveModule(api.substringBefore('?'), "./$file")
    }

    private fun pluginName(url: String): String = url.substringBefore('?').substringAfterLast('/').substringBefore('.')

    private fun queryParam(url: String, name: String): String {
        val query = url.substringAfter('?', "")
        if (query.isEmpty()) return ""
        return query.split('&').firstNotNullOfOrNull { part ->
            val k = part.substringBefore('=')
            if (k == name) java.net.URLDecoder.decode(part.substringAfter('=', ""), "UTF-8") else null
        }.orEmpty()
    }

    private companion object {
        const val DOWNLOAD_TIMEOUT_MS = 20_000L
    }
}

/** 进程内唯一的 Python 运行时与 `app.py` 模块。 */
internal object PyRuntime {
    @Volatile
    private var module: PyObject? = null

    @Synchronized
    fun app(context: Context): PyObject {
        module?.let { return it }
        if (Runtime.contextOrNull() == null) Runtime.set(context)
        if (!Python.isStarted()) Python.start(AndroidPlatform(context.applicationContext ?: context))
        return Python.getInstance().getModule("app").also { module = it }
    }
}

/**
 * pyramid 源的 [Spider] 适配（规范 §7.13.9.4 的调用映射）。Python 侧返回 dict/list，`app.py` 统一 `json.dumps`；
 * `playerContent` 的 `http://127.0.0.1:UndCover/proxy` 占位符替换成真实代理地址（§7.13.9.6）。
 */
internal class PythonSpider(private val key: String, private val app: PyObject, private val spider: PyObject) : Spider() {

    override fun init(context: Context?, extend: String?) = Unit // 已在 ChaquopyEngine.create 里 init

    override fun homeContent(filter: Boolean): String = text(app.callAttr("homeContent", spider, filter))

    override fun homeVideoContent(): String = text(app.callAttr("homeVideoContent", spider))

    override fun categoryContent(tid: String?, pg: String?, filter: Boolean, extend: HashMap<String, String>?): String =
        text(app.callAttr("categoryContent", spider, tid.orEmpty(), pg ?: "1", filter, GSON.toJson(extend ?: emptyMap<String, String>())))

    override fun detailContent(ids: List<String>?): String = text(app.callAttr("detailContent", spider, GSON.toJson(ids.orEmpty())))

    override fun searchContent(key: String?, quick: Boolean): String = text(app.callAttr("searchContent", spider, key.orEmpty(), quick))

    override fun searchContent(key: String?, quick: Boolean, pg: String?): String =
        text(app.callAttr("searchContentPage", spider, key.orEmpty(), quick, pg ?: "1"))

    override fun playerContent(flag: String?, id: String?, vipFlags: List<String>?): String =
        local(text(app.callAttr("playerContent", spider, flag.orEmpty(), id.orEmpty(), GSON.toJson(vipFlags.orEmpty()))))

    override fun liveContent(url: String?): String = local(text(app.callAttr("liveContent", spider, url.orEmpty())))

    override fun isVideoFormat(url: String?): Boolean = app.callAttr("isVideoFormat", spider, url.orEmpty())?.toBoolean() ?: false

    override fun manualVideoCheck(): Boolean = app.callAttr("manualVideoCheck", spider)?.toBoolean() ?: false

    override fun action(action: String?): String? = app.callAttr("action", spider, action.orEmpty())?.toString()

    override fun proxy(params: Map<String, String>?): Array<Any?>? = proxyLocal(params)

    /** `localProxy` 的 5 元组 `[status, mime, body, headers?, base64Flag?]` → `[status, mime, InputStream, headers]`。 */
    override fun proxyLocal(params: Map<String, String>?): Array<Any?>? {
        val result = app.callAttr("localProxy", spider, GSON.toJson(params.orEmpty())) ?: return null
        val list = result.asList()
        if (list.size < 3) return null
        val base64 = list.size > 4 && list[4] != null && list[4].toInt() == 1
        val headers = list.getOrNull(3)?.let { h ->
            runCatching { h.asMap().entries.associate { (k, v) -> k.toString() to v.toString() } }.getOrNull()
        }
        return arrayOf(list[0]?.toInt() ?: 200, list[1]?.toString() ?: "application/octet-stream", stream(list[2], base64), headers)
    }

    override fun destroy() {
        runCatching { app.callAttr("destroy", spider) }
    }

    private fun stream(body: PyObject?, base64: Boolean): ByteArrayInputStream {
        if (body == null) return ByteArrayInputStream(ByteArray(0))
        val type = body.type().toString()
        if (type.contains("bytes")) return ByteArrayInputStream(body.toJava(ByteArray::class.java))
        var content = body.toString()
        if (!base64) return ByteArrayInputStream(content.toByteArray(Charsets.UTF_8))
        if (content.contains("base64,")) content = content.substringAfter("base64,")
        return ByteArrayInputStream(Base64.decode(content, Base64.DEFAULT))
    }

    private fun text(value: PyObject?): String = value?.toString().orEmpty()

    private fun local(content: String): String = content.replace(PLACEHOLDER, Proxy.getUrl(true))

    override fun toString(): String = "PythonSpider($key)"

    private companion object {
        val GSON = Gson()
        const val PLACEHOLDER = "http://127.0.0.1:UndCover/proxy"
    }
}
