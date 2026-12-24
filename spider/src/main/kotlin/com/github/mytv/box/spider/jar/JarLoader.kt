package com.github.mytv.box.spider.jar

import android.content.Context
import com.github.catvod.crawler.Spider
import com.github.catvod.crawler.SpiderApi
import com.github.catvod.crawler.SpiderDebug
import com.github.catvod.net.OkHttp
import com.github.mytv.box.spider.AndroidLocalContentReader
import com.github.mytv.box.spider.SharedStorageAccess
import com.github.mytv.box.spider.SpiderSpecs
import com.github.mytv.box.spider.sharedStorageAccess
import com.github.mytv.box.tvbox.LocalEndpoint
import com.github.mytv.box.tvbox.LocalFiles
import com.github.mytv.box.tvbox.TvBoxException
import dalvik.system.DexClassLoader
import okhttp3.Request
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.lang.reflect.Method
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * jar（dex）爬虫加载器（规范 §4.3.2）。流程对齐 TVBoxOS-M3 `crawler/JarLoader.java`（AGPL-3.0）：
 *
 * 1. `路径;md5;值` 拆分，md5 段可以是 URL；缓存文件 = `filesDir/spider/jar/<md5(路径)>.jar`；
 * 2. 缓存判定：md5 命中 → 复用；无 md5 且缓存不满一周 → 复用；否则按来源取：http(s) 下载、`assets` 拷贝、
 *    `file:`、`clan://localhost/` 本地拷贝，`clan://<其它主机>/` 经局域网服务下载；
 * 3. Android 14+ 要求动态加载的 dex 只读：写完即 `setReadOnly()`，重新下载前先删除；
 * 4. 加载后调用 jar 内可选静态入口：`com.github.catvod.spider.Init.init(Context)`、登记
 *    `com.github.catvod.spider.Proxy.proxy(Map)`，并把本地服务端口注入 `com.github.catvod.Proxy.set(int)`（§4.3.2.4）；
 * 5. 实例 key = jarKey + siteKey，同站点复用；创建顺序 `prepare(key)` → `initApi(SpiderApi)` → `init(context, ext)`。
 *
 * 不做 `ProtectedInitJar` 那类绕过：按包名授权的 jar 会自行退出，规范 §4.3.2.4 明确不应绕过。
 */
internal class JarLoader(private val context: Context) {

    private class Loaded(val key: String, val loader: ClassLoader, val proxy: Method?)

    private val dir = File(context.filesDir, "spider/jar").apply { mkdirs() }
    private val localContent = AndroidLocalContentReader(context)
    private val loaders = ConcurrentHashMap<String, Loaded>()
    private val spiders = ConcurrentHashMap<String, Spider>()

    @Volatile
    private var recent: String? = null

    /** 取（或创建）站点的爬虫实例；阻塞调用，需在 IO 线程。 */
    fun spider(siteKey: String, api: String, ext: String, jar: String): Spider {
        val loaded = load(jar)
        recent = loaded.key
        val instanceKey = loaded.key + siteKey
        spiders[instanceKey]?.let { return it }
        synchronized(this) {
            spiders[instanceKey]?.let { return it }
            val className = SpiderSpecs.className(api)
            val spider = try {
                loaded.loader.loadClass(className).getDeclaredConstructor().newInstance() as Spider
            } catch (e: ClassNotFoundException) {
                throw TvBoxException("爬虫 jar 里没有 $className（注意 csp_ 后的类名区分大小写）", e)
            } catch (e: ClassCastException) {
                throw TvBoxException("$className 不是 com.github.catvod.crawler.Spider 的子类", e)
            } catch (t: Throwable) {
                // 构造器 / 静态初始化抛错（常见：加固 jar 自带的 .so 与设备 ABI 不符 → UnsatisfiedLinkError）
                var cause: Throwable = t
                while ((cause is java.lang.reflect.InvocationTargetException || cause is ExceptionInInitializerError) && cause.cause != null) cause = cause.cause!!
                throw TvBoxException("$className 实例化失败：${cause.javaClass.simpleName}: ${cause.message.orEmpty().take(200)}", t)
            }
            try {
                spider.prepare(siteKey)
                spider.initApi(SpiderApi())
                spider.init(context, ext)
            } catch (t: Throwable) {
                runCatching { spider.destroy() }
                runCatching { spider.close() }
                throw TvBoxException("爬虫初始化失败：${t.message ?: t.javaClass.simpleName}", t)
            }
            spiders[instanceKey] = spider
            return spider
        }
    }

    /** 销毁某站点的实例（切换配置时）。 */
    fun destroy(siteKey: String, jar: String) {
        val key = SpiderSpecs.jarKey(jar)
        spiders.remove(key + siteKey)?.let(::release)
    }

    fun destroyAll() {
        spiders.values.forEach(::release)
        spiders.clear()
    }

    /** jar 静态代理 `Proxy.proxy(Map)`：最近使用的 jar 优先，再依次试其它 jar。 */
    fun proxy(params: Map<String, String>): Array<Any?>? {
        val ordered = buildList {
            recent?.let { loaders[it] }?.let(::add)
            loaders.values.filter { it.key != recent }.forEach(::add)
        }
        for (loaded in ordered) {
            val method = loaded.proxy ?: continue
            try {
                @Suppress("UNCHECKED_CAST")
                val result = method.invoke(null, params) as? Array<Any?>
                if (result != null) return result
            } catch (t: Throwable) {
                SpiderDebug.log(t)
            }
        }
        return null
    }

    /** `parses[].type = 2` 的 JSON 扩展：`com.github.catvod.parser.Json<key>.parse(LinkedHashMap, url)`（§4.3.2.3）。 */
    fun jsonExt(key: String, jxs: LinkedHashMap<String, String>, url: String): String? =
        invokeParser("com.github.catvod.parser.Json$key", jxs, url)

    /** `parses[].type = 3` 的聚合扩展：`com.github.catvod.parser.Mix<key>.parse(LinkedHashMap, url, name, flag)`。 */
    fun jsonExtMix(key: String, jxs: LinkedHashMap<String, String>, url: String, name: String, flag: String): String? =
        invokeParser("com.github.catvod.parser.Mix$key", jxs, url, name, flag)

    private fun invokeParser(className: String, vararg args: Any): String? {
        val ordered = buildList {
            recent?.let { loaders[it] }?.let(::add)
            loaders.values.filter { it.key != recent }.forEach(::add)
        }
        for (loaded in ordered) {
            val clz = runCatching { loaded.loader.loadClass(className) }.getOrNull() ?: continue
            val method = clz.methods.firstOrNull { it.name == "parse" && it.parameterTypes.size == args.size } ?: continue
            return runCatching { method.invoke(null, *args)?.toString() }.getOrNull()
        }
        return null
    }

    private fun release(spider: Spider) {
        runCatching { spider.destroy() }
        runCatching { spider.close() }
    }

    // ---- 加载 ----

    private fun load(jar: String): Loaded {
        val spec = SpiderSpecs.parseJar(jar)
        val key = SpiderSpecs.md5Hex(spec.source)
        loaders[key]?.let { return it }
        synchronized(this) {
            loaders[key]?.let { return it }
            val file = File(dir, spec.cacheName)
            val md5 = if (spec.md5.startsWith("http")) fetchText(spec.md5).trim() else spec.md5
            val source = spec.source
            val dex = when {
                SpiderSpecs.canReuse(file, md5) && !isStaleCopy(source, md5, file) -> file
                source.startsWith("http://", true) || source.startsWith("https://", true) -> download(source, file)
                source.startsWith("assets") -> copy(file) { context.assets.open(source.removePrefix("assets://").removePrefix("assets/")) }
                LocalFiles.isLocal(source) -> copy(file) { openLocal(source) }
                source.startsWith("clan://", true) -> download(SpiderSpecs.clanToAddress(source), file)
                file.isFile -> file
                source.startsWith("./") || source.startsWith("../") -> throw TvBoxException("相对 jar 需要配置所在文件夹授权，请重新导入本机配置")
                else -> throw TvBoxException("不支持的 jar 地址：$source")
            }
            val loaded = open(key, dex)
            loaders[key] = loaded
            return loaded
        }
    }

    /** 本机的 jar 没写 md5 时：原文件换过（大小或时间不同）就重新拷一份，不等缓存一周过期。 */
    private fun isStaleCopy(source: String, md5: String, cache: File): Boolean {
        if (md5.isNotEmpty()) return false
        val origin = LocalFiles.pathOf(source)?.let(::File)?.takeIf { it.isFile } ?: return false
        return origin.length() != cache.length() || origin.lastModified() > cache.lastModified()
    }

    private fun open(key: String, file: File): Loaded {
        file.setReadOnly()
        val opt = File(dir, "opt").apply { mkdirs() }
        val loader = SpiderClassLoader(file.absolutePath, opt.absolutePath, javaClass.classLoader!!)
        invokeInit(loader)
        injectPort(loader)
        val proxy = runCatching {
            loader.loadClass("com.github.catvod.spider.Proxy").getMethod("proxy", Map::class.java)
        }.getOrNull()
        return Loaded(key, loader, proxy)
    }

    private fun invokeInit(loader: ClassLoader) {
        try {
            loader.loadClass("com.github.catvod.spider.Init").getMethod("init", Context::class.java).invoke(null, context)
        } catch (_: ClassNotFoundException) {
        } catch (_: NoSuchMethodException) {
        } catch (t: Throwable) {
            SpiderDebug.log(t)
        }
    }

    /** 宿主与 jar 内同名的 `com.github.catvod.Proxy` 都要设端口（jar 若自带该类，子优先加载器会用 jar 的）。 */
    private fun injectPort(loader: ClassLoader) {
        val port = LocalEndpoint.port
        com.github.catvod.Proxy.set(port)
        runCatching { loader.loadClass("com.github.catvod.Proxy").getMethod("set", Int::class.javaPrimitiveType).invoke(null, port) }
    }

    private fun download(url: String, file: File): File {
        val request = Request.Builder().url(url).build()
        try {
            // 设计稿 S01：爬虫 jar 下载超时 30 秒（配置下载是 15 秒）
            OkHttp.client(true, 30_000).newCall(request).execute().use { res ->
                if (!res.isSuccessful) throw IOException("HTTP ${res.code}")
                return copy(file) { res.body.byteStream() }
            }
        } catch (e: IOException) {
            // 下载失败但有旧缓存：用旧的（离线可用），否则报错
            if (file.isFile && file.length() > 0) return file
            throw TvBoxException("爬虫 jar 下载失败：${e.message}", e)
        }
    }

    /** 写到临时文件再替换：旧文件是只读的，先删除（§4.3.2 Android 14+ 只读要求）。 */
    private fun copy(file: File, open: () -> InputStream): File {
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.delete()
        open().use { input -> temp.outputStream().use { input.copyTo(it, 16 * 1024) } }
        if (temp.length() == 0L) {
            temp.delete()
            throw IOException("jar 文件为空")
        }
        if (file.exists()) {
            file.setWritable(true)
            file.delete()
        }
        if (!temp.renameTo(file)) throw IOException("无法写入 ${file.name}")
        return file
    }

    private fun openLocal(source: String): InputStream {
        try {
            return localContent.read(source).inputStream()
        } catch (e: FileNotFoundException) {
            val reason = when {
                source.contains("/local_configs/") -> "旧版导入没有包含同目录 jar，请重新导入原配置并授权所在文件夹"
                LocalFiles.isPermissionDenied(e) -> when (sharedStorageAccess(context)) {
                    // 电视没有文件选择器，说「授权所在文件夹」等于让人去点一个不存在的页面
                    SharedStorageAccess.STORAGE_PERMISSION -> "缺少存储权限，请在系统设置里给 myBox 打开存储权限"
                    else -> "没有读取权限，请在系统设置里打开 myBox 的「所有文件访问」；手机也可以重新导入配置并授权所在文件夹"
                }
                else -> "文件不存在或授权已失效，请重新选择配置所在文件夹"
            }
            throw TvBoxException("无法读取本地 jar：$source（$reason）", e)
        } catch (e: SecurityException) {
            throw TvBoxException("没有读取本地 jar 的授权，请在系统设置里打开 myBox 的「所有文件访问」或存储权限：$source", e)
        } catch (e: IOException) {
            throw TvBoxException("无法读取本地 jar：$source", e)
        }
    }

    private fun fetchText(url: String): String = runCatching {
        OkHttp.client().newCall(Request.Builder().url(url).build()).execute().use { it.body.string() }
    }.getOrDefault("")
}

/**
 * 子优先的 dex 加载器：jar 自带的类（含它自己打包的 `com.github.catvod.net.OkHttp` 等工具类）优先，
 * 只有宿主契约类（`com.github.catvod.crawler.*`）与公共库（Android / Java / Kotlin / OkHttp / Okio / Gson / Jsoup / org.json）
 * 强制用宿主的 —— 这样宿主能把 jar 的实例当 `Spider` 用，jar 也不会因宿主工具类版本不同而崩。
 * jar 里没有的类（如只编译期依赖的 `com.github.catvod.utils.*`）自然回落到宿主。
 */
internal class SpiderClassLoader(dexPath: String, optDir: String, parent: ClassLoader) :
    DexClassLoader(dexPath, optDir, null, parent) {

    override fun loadClass(name: String, resolve: Boolean): Class<*> {
        if (PARENT_FIRST.any(name::startsWith)) return super.loadClass(name, resolve)
        synchronized(this) {
            findLoadedClass(name)?.let { return it }
            return try {
                findClass(name)
            } catch (_: ClassNotFoundException) {
                super.loadClass(name, resolve)
            }
        }
    }

    companion object {
        private val PARENT_FIRST = listOf(
            "java.", "javax.", "android.", "androidx.", "dalvik.", "kotlin.", "kotlinx.", "org.json.", "org.w3c.", "org.xml.",
            "com.github.catvod.crawler.", "okhttp3.", "okio.", "com.google.gson.", "org.jsoup.", "com.whl.quickjs.",
        )
    }
}
