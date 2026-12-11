package com.github.mytv.box.vod

import android.content.Context
import com.github.mytv.box.spider.node.NodeEngine
import com.github.mytv.box.tvbox.ConfigDocument
import com.github.mytv.box.tvbox.TvBoxConfigParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.ByteString.Companion.encodeUtf8
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * CatVodOpen 的「JS 源」：地址是 `.../index.js.md5`，内容是同一目录 `index.js` 的 md5。
 * 源跑在本机 Node 进程里（运行组件 `node`），由它暴露 `/config` 与 `/spider/<key>/<type>`；
 * 这里负责下载、校验、缓存 `index.js`，启动/切换 Node 源，并把 `/config` 转成 myBox 用的配置 JSON。
 *
 * [engine] 是懒取的：运行组件没装/加载失败时，只有真正添加 Node 源才报错，不影响其它配置。
 */
class NodeSourceLoader internal constructor(
    private val root: File,
    private val hostScript: File,
    private val hostScriptBytes: () -> ByteArray,
    template: OkHttpClient,
    private val engine: () -> NodeEngine?,
) : ConfigFetcher.NodeConfigSource {

    constructor(context: Context, template: OkHttpClient, engine: () -> NodeEngine?) : this(
        File(context.applicationContext.filesDir, "node_sources"),
        File(context.applicationContext.filesDir, "node/host.js"),
        { context.applicationContext.assets.open("node/host.js").use { it.readBytes() } },
        template,
        engine,
    )

    private val http = template.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS)
        .build()

    /** 本机 Node 服务（`127.0.0.1`）不能走系统/配置里的 HTTP 代理；远程的 md5/js 才用 [http]。 */
    private val localHttp = http.newBuilder().proxy(java.net.Proxy.NO_PROXY).build()
    @Volatile
    private var loaded: NodeEngine? = null

    override fun handles(url: String): Boolean = NodeSourceUrl.isSource(url)

    override suspend fun fetch(url: String, onStep: (Int, LoadStep) -> Unit): ConfigFetcher.Fetched {
        val start = System.currentTimeMillis()
        val address = NodeSourceUrl.normalize(url)
        if (address == null) {
            val message = "gitee:// / github:// 形式的 Node 源暂不支持，请换成 https 直链（仍以 .md5 结尾）"
            onStep(0, LoadStep("下载配置", LoadStep.Status.FAILED, message))
            throw ConfigLoadException(message)
        }

        onStep(0, LoadStep("下载配置", LoadStep.Status.RUNNING))
        val md5 = try {
            downloadText(address, MAX_MD5_BYTES).trim().lowercase()
        } catch (e: ConfigLoadException) {
            onStep(0, LoadStep("下载配置", LoadStep.Status.FAILED, e.message.orEmpty()))
            throw e
        }
        if (!MD5.matches(md5)) {
            val message = "返回的内容不是 md5 校验文件，这个地址可能不是 Node 源"
            onStep(0, LoadStep("下载配置", LoadStep.Status.FAILED, message))
            throw ConfigLoadException(message)
        }
        onStep(0, LoadStep("下载配置", LoadStep.Status.DONE, "Node 源校验文件 / ${"%.1f".format((System.currentTimeMillis() - start) / 1000.0)} s"))

        onStep(1, LoadStep("解密", LoadStep.Status.RUNNING))
        val dir = sourceDir(address)
        val source = File(dir, "index.js")
        val jsUrl = NodeSourceUrl.withoutMd5(address)
        val fetched = if (source.isFile && md5Of(source) == md5) {
            null
        } else {
            try {
                downloadBytes(jsUrl, MAX_SOURCE_BYTES)
            } catch (e: ConfigLoadException) {
                onStep(1, LoadStep("解密", LoadStep.Status.FAILED, e.message.orEmpty()))
                throw e
            }
        }
        if (fetched != null) {
            val actual = md5Hex(fetched)
            if (actual != md5) {
                val message = "源文件与 md5 不一致（$actual ≠ $md5），源可能正在更新，请稍后重试"
                onStep(1, LoadStep("解密", LoadStep.Status.FAILED, message))
                throw ConfigLoadException(message)
            }
            writeAtomic(source, fetched)
        }
        // CatVodOpen 的 index.config.js：源的配置模块（账号、开关等），导出对象会传给 start(config)。
        // 有的源没有这个文件（md5 也 404），这时不传配置。
        val config = File(dir, "index.config.js")
        val configMd5Url = NodeSourceUrl.companion(address, "index.config.js.md5")
        val configMd5 = downloadOptionalText(configMd5Url, MAX_MD5_BYTES)?.trim()?.lowercase()
            ?.takeIf(MD5::matches)
        if (configMd5 != null) {
            if (!(config.isFile && md5Of(config) == configMd5)) {
                try {
                    val bytes = downloadBytes(NodeSourceUrl.companion(address, "index.config.js"), MAX_BUNDLE_CONFIG_BYTES)
                    val actual = md5Hex(bytes)
                    if (actual != configMd5) {
                        val message = "配置文件与 md5 不一致（$actual ≠ $configMd5），源可能正在更新，请稍后重试"
                        onStep(1, LoadStep("解密", LoadStep.Status.FAILED, message))
                        throw ConfigLoadException(message)
                    }
                    writeAtomic(config, bytes)
                } catch (e: ConfigLoadException) {
                    onStep(1, LoadStep("解密", LoadStep.Status.FAILED, e.message.orEmpty()))
                    throw e
                }
            }
        } else {
            config.delete()
        }
        onStep(1, LoadStep("解密", LoadStep.Status.DONE,
            (if (fetched == null) "md5 一致，用缓存" else "${formatSize(fetched.size.toLong())}，md5 校验通过") +
                if (config.isFile) "（含配置）" else ""))

        onStep(2, LoadStep("解析", LoadStep.Status.RUNNING))
        ensureHostScript()
        val base = try {
            withContext(Dispatchers.IO) {
                val node = loaded ?: (engine() ?: throw ConfigLoadException("Node 运行时组件不可用")).also { loaded = it }
                node.load(hostScript, dir, NodeSourceUrl.preferredPort(address))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = "Node 源启动失败：${e.message ?: e.javaClass.simpleName}"
            onStep(2, LoadStep("解析", LoadStep.Status.FAILED, message))
            throw if (e is ConfigLoadException) e else ConfigLoadException(message, cause = e)
        }
        val configText = try {
            fetchConfig(base)
        } catch (e: ConfigLoadException) {
            onStep(2, LoadStep("解析", LoadStep.Status.FAILED, e.message.orEmpty()))
            throw e
        }
        val doc = try {
            TvBoxConfigParser.parse(configText, "$base/config")
        } catch (e: Exception) {
            val message = "Node 源返回的配置无法解析：${e.message ?: e.javaClass.simpleName}"
            onStep(2, LoadStep("解析", LoadStep.Status.FAILED, message))
            throw ConfigLoadException(message, cause = e)
        }
        val count = (doc as? ConfigDocument.Single)?.config?.sites?.size ?: 0
        onStep(2, LoadStep("解析", LoadStep.Status.DONE, "Node 源，$count 个站点"))
        return ConfigFetcher.Fetched(doc, configText, configText.toByteArray().size.toLong(), System.currentTimeMillis() - start, "Node 源")
    }

    /** 换到非 Node 源时停掉本机 Node 里正在跑的源；Node 进程保留，不会为了卸载去下载组件。 */
    fun unload() {
        loaded?.let { runCatching { it.unload() } }
    }

    private fun ensureHostScript() {
        val text = hostScriptBytes()
        if (hostScript.isFile && hostScript.readBytes().contentEquals(text)) return
        hostScript.parentFile?.mkdirs()
        hostScript.writeBytes(text)
    }

    /** `GET <base>/config`：把 CatVodOpen 的 `{video:{sites:[...]}}` 摊平成 myBox 的 `{sites:[...]}`。 */
    private suspend fun fetchConfig(base: String): String {
        var last: Exception? = null
        repeat(20) {
            try {
                val text = downloadText("$base/config", MAX_CONFIG_BYTES, localHttp)
                return flattenConfig(text)
            } catch (e: ConfigLoadException) {
                last = e
                delay(300)
            }
        }
        throw ConfigLoadException("连不上本机 Node 源：${last?.message ?: "没有响应"}", cause = last)
    }

    private fun flattenConfig(text: String): String {
        val root = runCatching { JSON.parseToJsonElement(text).jsonObject }.getOrElse {
            throw ConfigLoadException("Node 源返回的不是配置 JSON")
        }
        val video = runCatching { root["video"]?.jsonObject }.getOrNull() ?: root
        val sites = video["sites"] as? JsonArray ?: JsonArray(emptyList())
        val merged = buildJsonObject {
            video.forEach { (k, v) -> if (k != "sites") put(k, v) }
            put("sites", sites)
        }
        return merged.toString()
    }

    private fun sourceDir(address: String): File = File(root, sha256Hex(address).take(24)).apply { mkdirs() }

    private suspend fun downloadText(url: String, limit: Long, client: OkHttpClient = http): String =
        String(downloadBytes(url, limit, client), Charsets.UTF_8)

    /** 伴生文件可能不存在（例如没有 index.config.js 的源），404 当作 null，其它错误照常抛。 */
    private suspend fun downloadOptionalText(url: String, limit: Long): String? = try {
        downloadText(url, limit)
    } catch (e: ConfigLoadException) {
        if (e.httpCode == 404 || e.httpCode == 410) null else throw e
    }

    private fun writeAtomic(target: File, bytes: ByteArray) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }

    private suspend fun downloadBytes(url: String, limit: Long, client: OkHttpClient = http): ByteArray {
        val parsed = url.toHttpUrlOrNull() ?: throw ConfigLoadException("地址无效：$url")
        // `https://user:pass@host/...` 是 Basic 认证：OkHttp 不会把账号发出去，这里转成 Authorization 头，
        // 请求 URL 本身去掉账号（也避免账号出现在日志/缓存里）。md5 与 index.js 都要带。
        val authorization = parsed.username.takeIf(String::isNotEmpty)?.let {
            "Basic " + "$it:${parsed.password}".encodeUtf8().base64()
        }
        val target = if (authorization == null) parsed else parsed.newBuilder().username("").password("").build()
        val request = Request.Builder().url(target)
            .header("User-Agent", "okhttp/3.12.13")
            .apply { authorization?.let { header("Authorization", it) } }
            .build()
        return try {
            runInterruptible(Dispatchers.IO) {
                client.newCall(request).execute().use { res ->
                    if (!res.isSuccessful) throw ConfigLoadException("服务器返回 HTTP ${res.code}，地址可能已经失效", httpCode = res.code)
                    val length = res.body.contentLength()
                    if (length > limit) throw ConfigLoadException("文件太大（${formatSize(length)}）")
                    val bytes = res.body.bytes()
                    if (bytes.size > limit) throw ConfigLoadException("文件太大（${formatSize(bytes.size.toLong())}）")
                    bytes
                }
            }
        } catch (e: ConfigLoadException) {
            throw e
        } catch (e: IOException) {
            throw ConfigLoadException("下载失败：${ConfigFetcher.describe(e)}", cause = e)
        }
    }

    private fun md5Of(file: File): String = md5Hex(file.readBytes())

    private fun md5Hex(bytes: ByteArray): String = hex(MessageDigest.getInstance("MD5").digest(bytes))

    private fun sha256Hex(text: String): String = hex(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()))

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    private fun formatSize(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
        bytes >= 1024 -> "%.0f KB".format(bytes / 1024.0)
        else -> "$bytes B"
    }

    private companion object {
        const val MAX_MD5_BYTES = 4L * 1024
        const val MAX_SOURCE_BYTES = 32L * 1024 * 1024
        const val MAX_BUNDLE_CONFIG_BYTES = 16L * 1024 * 1024
        const val MAX_CONFIG_BYTES = 4L * 1024 * 1024
        val MD5 = Regex("[0-9a-f]{32}")
        val JSON = Json { ignoreUnknownKeys = true; explicitNulls = false }
    }
}

/** Node 源地址的识别：`index.js.md5`（CatVodOpen 的「源」）。 */
object NodeSourceUrl {
    private val HOST = Regex("^[A-Za-z][A-Za-z0-9+.\\-]*://")

    fun isSource(url: String): Boolean {
        val u = url.trim().substringBefore(';').substringBefore('?').substringBefore('#')
        return u.endsWith(".md5", ignoreCase = true) && (HOST.containsMatchIn(u) || '.' in u.substringBefore('/'))
    }

    /** 支持 http(s) 与缺 scheme 的直链；gitee:// / github:// 需要 token 访问，暂不支持（返回 null）。 */
    fun normalize(url: String): String? {
        val u = url.trim()
        val lower = u.lowercase()
        return when {
            lower.startsWith("http://") || lower.startsWith("https://") -> u
            lower.startsWith("gitee://") || lower.startsWith("github://") -> null
            HOST.containsMatchIn(u) -> null
            else -> "http://$u"
        }
    }

    /** 同目录下的伴生文件：`.../index.js.md5` → `.../index.config.js`（保留查询串）。 */
    fun companion(url: String, name: String): String {
        val hash = url.indexOf('#').let { if (it < 0) url.length else it }
        val beforeHash = url.substring(0, hash)
        val suffix = url.substring(hash)
        val q = beforeHash.indexOf('?').let { if (it < 0) beforeHash.length else it }
        val path = beforeHash.substring(0, q)
        val slash = path.lastIndexOf('/')
        val replaced = if (slash < 0) name else path.substring(0, slash + 1) + name
        return replaced + beforeHash.substring(q) + suffix
    }

    /** `.../index.js.md5?x=1` → `.../index.js?x=1`。 */
    fun withoutMd5(url: String): String {
        val hash = url.indexOf('#').let { if (it < 0) url.length else it }
        val beforeHash = url.substring(0, hash)
        val suffix = url.substring(hash)
        val q = beforeHash.indexOf('?').let { if (it < 0) beforeHash.length else it }
        val path = beforeHash.substring(0, q)
        val stripped = if (path.endsWith(".md5", ignoreCase = true)) path.dropLast(4) else path
        return stripped + beforeHash.substring(q) + suffix
    }

    /**
     * 每条源固定一个端口（19000–22999），缓存里的站点地址重启后大概率还能用；
     * 被占用时 Node 会自己往后找，实际端口以启动结果为准。
     */
    fun preferredPort(url: String): Int {
        val digest = MessageDigest.getInstance("SHA-1").digest(url.toByteArray())
        val n = ((digest[0].toInt() and 0xFF) shl 8 or (digest[1].toInt() and 0xFF)) % 4000
        return 19000 + n
    }
}
