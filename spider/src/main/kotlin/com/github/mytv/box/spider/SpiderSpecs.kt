package com.github.mytv.box.spider

import com.github.mytv.box.tvbox.LocalEndpoint
import com.github.mytv.box.tvbox.Site
import com.github.mytv.box.tvbox.UrlResolver
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.security.MessageDigest
import java.util.Locale

/** 爬虫站点的引擎类别（规范 §4.1）。 */
enum class SpiderKind {
    /** `csp_Xxx`：jar（dex）里的 Java 爬虫。 */
    JAR,

    /** `.js`：QuickJS 源（含 drpy2 引擎 + 规则文件）。 */
    JS,

    /** `.py`：Python 源（Chaquopy）。 */
    PY,

    /** type 4：HTTP API 源。 */
    REMOTE,

    /** CatVodOpen Node 源：`http://127.0.0.1:<port>/spider/<key>/<type>`，POST JSON 调用本地 Node 爬虫。 */
    NODE,
}

/**
 * 与 Android 无关的纯规则（可在 JVM 单元测试里验证）：引擎判定、类名映射、jar 描述解析、相对路径、md5。
 */
object SpiderSpecs {

    const val SPIDER_PACKAGE = "com.github.catvod.spider."
    private const val MD5_SEP = ";md5;"
    private val NODE_HTTP = Regex("^https?://(?:127\\.0\\.0\\.1|localhost|\\[::1\\]):\\d+/spider/", RegexOption.IGNORE_CASE)
    private const val WEEK_MS = 7L * 24 * 60 * 60 * 1000

    /**
     * 站点交给哪个引擎（null = 不归爬虫模块管）。
     * type 3：`api` 含 `csp_` → jar；以 `.js` 结尾（忽略查询串）或含 `drpy2` → JS；以 `.py` 结尾 → Python；
     * type 4：`api` 是 http(s) 地址。
     */
    fun kindOf(site: Site): SpiderKind? {
        val api = site.api.trim()
        if (api.isEmpty()) return null
        return when (site.type) {
            3 -> when {
                api.contains("csp_") -> SpiderKind.JAR
                isJs(api) -> SpiderKind.JS
                isPy(api) -> SpiderKind.PY
                isNodeHttp(api) -> SpiderKind.NODE
                else -> null
            }
            4 -> if (api.startsWith("http://", true) || api.startsWith("https://", true)) SpiderKind.REMOTE else null
            else -> null
        }
    }

    fun isJs(api: String): Boolean {
        val path = stripQuery(api).lowercase(Locale.ROOT)
        return path.endsWith(".js") || path.endsWith(".mjs") || path.contains("drpy2")
    }

    fun isPy(api: String): Boolean = stripQuery(api).lowercase(Locale.ROOT).endsWith(".py")

    /** CatVodOpen Node 源暴露在本机的爬虫接口；只认回环地址，避免把普通 HTTP 站点当成 Node 源。 */
    fun isNodeHttp(api: String): Boolean = NODE_HTTP.containsMatchIn(api.trim())

    /** 规范 §4.3.2.2：`api` 含 `csp_` 取其后整段（不改大小写），否则原样当类名。 */
    fun className(api: String): String {
        val name = if (api.contains("csp_")) api.split("csp_")[1] else api
        return if (name.contains('.')) name else SPIDER_PACKAGE + name
    }

    /** `路径;md5;值`：md5 段可以是 URL（取回其内容作 md5），只用于判断缓存可否复用。 */
    data class JarSpec(val source: String, val md5: String) {
        /** 缓存文件名 = md5(原始路径)，同一地址恒定同一缓存文件。 */
        val cacheName: String get() = md5Hex(source) + ".jar"
    }

    fun parseJar(jar: String): JarSpec {
        val parts = jar.trim().split(MD5_SEP)
        return JarSpec(parts[0].trim(), parts.getOrNull(1)?.trim().orEmpty())
    }

    /** jar 的实例 key（`jarKey + siteKey`）。 */
    fun jarKey(jar: String): String = md5Hex(parseJar(jar).source)

    /**
     * 缓存判定（规范 §4.3.2.1 ①②）：md5 非空 → 缓存文件 md5 相同才复用；md5 为空 → 缓存存在且不满一周才复用。
     */
    fun canReuse(file: File, md5: String, now: Long = System.currentTimeMillis()): Boolean {
        if (!file.isFile || file.length() == 0L) return false
        return if (md5.isNotEmpty()) md5Hex(file).equals(md5, ignoreCase = true) else now - file.lastModified() < WEEK_MS
    }

    /** `clan://localhost/a/b.jar` → `http://127.0.0.1:<port>/file/a/b.jar`；`clan://host/x` → `http://host/file/x`。 */
    fun clanToAddress(source: String, port: Int = LocalEndpoint.port): String {
        val rest = source.removePrefix("clan://")
        val host = rest.substringBefore('/')
        val path = rest.substringAfter('/', "")
        val target = if (host.equals("localhost", true) || host.isEmpty()) "127.0.0.1:$port" else host
        return "http://$target/file/$path"
    }

    /**
     * 交给爬虫的 `ext` 里，本机文件一律换成本地 HTTP 地址（TVBox / FongMi 都这么做）：爬虫用自己带的
     * 网络库去取规则文件，`file://`、`clan://localhost/` 它们打不开。
     */
    fun localRefsToHttp(ext: String, port: Int = LocalEndpoint.port): String =
        LOCAL_REF.replace(ext) { "http://127.0.0.1:$port/file/" }

    /**
     * 相对路径解析（规范 §3.8）：只处理 `./`、`../`、`/` 开头的值，基准是配置地址；`;md5;` 两段各自解析。
     * 不用 java.net.URI：配置里常见中文与空格。
     */
    fun resolve(base: String, value: String): String = UrlResolver.resolve(base, value.trim())

    /** 模块名解析（JS `import`）：绝对地址原样；其余相对 [base] 合并（与浏览器的 URL 解析一致）。 */
    fun resolveModule(base: String, name: String): String {
        val n = name.trim()
        if (SCHEME.containsMatchIn(n)) return n
        val b = base.trim()
        if (b.isEmpty()) return n
        if (b.startsWith("content:", ignoreCase = true)) {
            val rel = if (n.startsWith("./") || n.startsWith("../") || n.startsWith("/")) n else "./$n"
            return UrlResolver.resolve(b, rel)
        }
        if (!SCHEME.containsMatchIn(b)) {
            if (!b.startsWith("/") || b.startsWith("//")) return n
            return resolveAgainstPath(b, n)
        }
        val m = BASE.find(b) ?: return n
        val scheme = m.groupValues[1]
        val authority = m.groupValues[2]
        val basePath = m.groupValues[3]
        if (n.startsWith("//")) return scheme + n
        val cut = n.indexOfAny(charArrayOf('?', '#')).let { if (it < 0) n.length else it }
        val rel = n.substring(0, cut)
        val merged = if (rel.startsWith("/")) rel else basePath.substringBeforeLast('/', "") + "/" + rel
        return scheme + authority + removeDots(merged) + n.substring(cut)
    }

    private fun resolveAgainstPath(base: String, name: String): String {
        val b = base.substringBefore('?').substringBefore('#')
        val cut = name.indexOfAny(charArrayOf('?', '#')).let { if (it < 0) name.length else it }
        val rel = name.substring(0, cut)
        val merged = if (rel.startsWith("/")) rel else b.substringBeforeLast('/', "") + "/" + rel
        return removeDots(merged) + name.substring(cut)
    }

    /** `ext` 的文本形态：字符串原样；对象/数组序列化成 JSON；空为 ""。 */
    fun extText(site: Site): String = when (val ext = site.ext) {
        null, is JsonNull -> ""
        is JsonPrimitive -> ext.content
        else -> ext.toString()
    }

    /** 站点请求头：对象，或字符串化的 JSON 对象。 */
    fun siteHeaders(site: Site): Map<String, String> = when (val h = site.header) {
        null, is JsonNull -> emptyMap()
        is JsonPrimitive -> SpiderResultParser.headerMap(com.google.gson.JsonPrimitive(h.content))
        else -> SpiderResultParser.headerMap(SpiderResultParser.parse(h.toString()))
    }

    fun md5Hex(text: String): String = hex(MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8)))

    fun md5Hex(file: File): String = file.inputStream().use { input ->
        val digest = MessageDigest.getInstance("MD5")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
        hex(digest.digest())
    }

    /** 站点超时（秒）：配置值钳制到 5..60，未配置用 [default]。 */
    fun timeoutMillis(site: Site, default: Int = 30): Long = ((site.timeout?.takeIf { it > 0 }?.coerceIn(5, 60)) ?: default) * 1000L

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    private fun stripQuery(api: String): String = api.substringBefore('?').substringBefore('#').trim()

    private val BASE = Regex("^([A-Za-z][A-Za-z0-9+.\\-]*:)(//[^/?#]*)?([^?#]*)")
    private val LOCAL_REF = Regex("file:///?|clan://localhost/", RegexOption.IGNORE_CASE)
    private val SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.\\-]*:")

    private fun removeDots(path: String): String {
        val segments = path.split('/')
        val out = ArrayList<String>(segments.size)
        segments.forEachIndexed { index, seg ->
            val last = index == segments.lastIndex
            when {
                index == 0 -> out += seg
                seg == "." -> if (last) out += ""
                seg == ".." -> {
                    if (out.size > 1) out.removeAt(out.lastIndex)
                    if (last) out += ""
                }
                else -> out += seg
            }
        }
        return out.joinToString("/").ifEmpty { "/" }
    }
}
