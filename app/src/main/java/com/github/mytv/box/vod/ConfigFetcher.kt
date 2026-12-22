package com.github.mytv.box.vod

import com.github.mytv.box.spider.SpiderSpecs
import com.github.mytv.box.tvbox.ConfigDocument
import com.github.mytv.box.tvbox.LocalFiles
import com.github.mytv.box.tvbox.TvBoxConfigLoader
import com.github.mytv.box.tvbox.TvBoxConfigParser
import com.github.mytv.box.tvbox.TvBoxException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/** 加载配置的一步（设计稿 S01 步骤清单）。 */
data class LoadStep(val label: String, val status: Status, val detail: String = "") {
    enum class Status { WAITING, RUNNING, DONE, FAILED }
}

/** 一次加载的进度：[title] 是「仓库 线路」，[note] 是线路回退之类的说明。 */
data class LoadProgress(
    val url: String,
    val title: String,
    val steps: List<LoadStep>,
    val note: String? = null,
)

/** 加载失败的细节（设计稿 S01 错误页 / S20 诊断信息）。 */
data class LoadFailure(
    val url: String,
    val title: String,
    val message: String,
    val httpCode: Int? = null,
    val elapsedMs: Long = 0,
    /** 解密后的文本（解析失败时用来定位出错行）。 */
    val text: String? = null,
    /** 出错的行号（1 起）。 */
    val line: Int? = null,
    /** 出错的列号（1 起，解析器给不出时按错误类型估算，界面标「附近」）。 */
    val column: Int? = null,
    /** 识别出的内容形态，例如「明文 JSON」「;pk; 密钥」。 */
    val decodeKind: String? = null,
    /** 内容看起来是密文但地址里没有密钥：界面弹出密钥输入框（设计稿 S20）。 */
    val needsKey: Boolean = false,
    /** 手填的本机路径因为缺读取授权没读出来：出错页直接给「去授权」的入口，而不是让用户去用文件选择器。 */
    val localDenied: Boolean = false,
    val time: Long = System.currentTimeMillis(),
)

class ConfigLoadException(
    message: String,
    val httpCode: Int? = null,
    val text: String? = null,
    val line: Int? = null,
    val column: Int? = null,
    val decodeKind: String? = null,
    val needsKey: Boolean = false,
    cause: Throwable? = null,
    /** 手填的本机路径因为缺读取授权（「所有文件访问」/ 存储权限）没读出来。 */
    val localDenied: Boolean = false,
) : Exception(message, cause)

/**
 * 分步加载配置：下载 → 解密 → 解析 → 合并外部规则，每一步把结果报给 [onStep]，界面据此画步骤清单。
 * 解密与解析直接用 [TvBoxConfigParser]，外部规则合并用 [TvBoxConfigLoader.resolveIncludes]，行为与协议层一致；
 * 这里多做的只是计时、保留解密后的原文（源中心「原始配置」要用）和更具体的失败原因。
 */
class ConfigFetcher(
    client: OkHttpClient,
    private val assets: ((String) -> ByteArray?)? = null,
    /** 系统文档与已授权文件夹里的本机文件；null 时只支持 JVM 直接读取 file://。 */
    private val localContent: ((String) -> ByteArray)? = null,
    /** Node 源（CatVodOpen `index.js.md5`）的加载器；app 注入，null 时只走普通配置。 */
    private val nodes: NodeConfigSource? = null,
) {

    /** Node 源加载器（app 的 `NodeSourceLoader`）；返回与普通配置相同的 [Fetched]。 */
    interface NodeConfigSource {
        fun handles(url: String): Boolean
        suspend fun fetch(url: String, onStep: (index: Int, step: LoadStep) -> Unit): Fetched
    }
    // 设计稿 S01：配置下载 15 秒；爬虫 jar 的 30 秒超时在 :spider 的 JarLoader 里单独设置
    private val http = client.newBuilder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(15, TimeUnit.SECONDS).build()
    private val loader = TvBoxConfigLoader(client, localContent)

    data class Fetched(
        val doc: ConfigDocument,
        val text: String,
        val sizeBytes: Long,
        val elapsedMs: Long,
        val decodeKind: String,
    )

    suspend fun fetch(url: String, onStep: (index: Int, step: LoadStep) -> Unit = { _, _ -> }): Fetched {
        val input = url.trim()
        if (input.isEmpty()) throw ConfigLoadException("配置地址为空")
        nodes?.takeIf { it.handles(input) }?.let { return it.fetch(input, onStep) }
        val address = input.substringBefore(PK).trim()
        val key = input.substringAfter(PK, "").trim().takeIf(String::isNotEmpty)
        val start = System.currentTimeMillis()

        // 手填的绝对路径（`/storage/emulated/0/TV/config.json`）也是本机文件
        val isFile = LocalFiles.isLocal(address)
        val isAsset = address.startsWith("assets://", ignoreCase = true) || address.startsWith("assets/", ignoreCase = true)
        val isClan = address.startsWith("clan://", ignoreCase = true)
        onStep(0, LoadStep("下载配置", LoadStep.Status.RUNNING))
        val (bytes, baseUrl) = try {
            when {
                // 相对引用（`./spider.jar`）以配置文件自己的位置为基准：绝对路径也先写成 file:// 再去解析
                isFile -> readLocal(address).let { (bytes, read) -> bytes to (LocalFiles.pathOf(read)?.let { "file://$it" } ?: read) }
                // 设计稿 S01：assets:// 读 APK 内置资源（规范 §3.1.1）
                isAsset -> readAsset(address)
                // 设计稿 S01：clan:// 是 TVBox 经本地 / 局域网 HTTP 服务取文件的私有协议（规范 §3.8）
                isClan -> download(SpiderSpecs.clanToAddress(address))
                else -> download(normalize(address))
            }
        } catch (e: ConfigLoadException) {
            onStep(0, LoadStep("下载配置", LoadStep.Status.FAILED, e.message.orEmpty()))
            throw e
        }
        val elapsed = System.currentTimeMillis() - start
        val source = when {
            isAsset -> "内置资源"
            isFile -> "本机文件"
            isClan -> "局域网服务"
            else -> ""
        }
        onStep(0, LoadStep("下载配置", LoadStep.Status.DONE,
            if (source.isEmpty()) "${formatSize(bytes.size.toLong())} / ${"%.1f".format(elapsed / 1000.0)} s"
            else "$source，${formatSize(bytes.size.toLong())} / ${"%.1f".format(elapsed / 1000.0)} s"))
        if (bytes.isEmpty()) throw ConfigLoadException("配置内容为空")

        onStep(1, LoadStep("解密", LoadStep.Status.RUNNING))
        val kind = decodeKind(bytes, key)
        val text = TvBoxConfigParser.decodeText(bytes, key)
        val trimmed = text.trimStart()
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
            val raw = String(bytes, Charsets.UTF_8).trim()
            val wrongKind = wrongKindMessage(bytes, raw, address)
            if (wrongKind != null) {
                onStep(1, LoadStep("解密", LoadStep.Status.FAILED, wrongKind))
                throw ConfigLoadException(wrongKind, text = text.take(MAX_TEXT))
            }
            val looksCipher = raw.length >= 32 && raw.all { it.isLetterOrDigit() || it in "+/=_-\r\n" }
            val message = when {
                looksCipher && key == null -> "这份配置是加密的，地址里没有带密钥"
                looksCipher -> "密钥解不开这份配置，请核对大小写"
                raw.startsWith("<") -> "返回的是网页而不是配置（可能需要登录，或地址已经失效）"
                else -> "返回的内容不是有效配置"
            }
            onStep(1, LoadStep("解密", LoadStep.Status.FAILED, message))
            throw ConfigLoadException(message, text = text.take(MAX_TEXT), decodeKind = kind, needsKey = looksCipher)
        }
        onStep(1, LoadStep("解密", LoadStep.Status.DONE, kind))

        onStep(2, LoadStep("解析", LoadStep.Status.RUNNING))
        val comments = String(bytes, Charsets.UTF_8).lineSequence().count { val t = it.trimStart(); t.startsWith("//") || t.startsWith("#") }
        val doc = try {
            TvBoxConfigParser.parse(text, baseUrl)
        } catch (e: TvBoxException) {
            val message = e.message ?: "配置无法解析"
            val line = LINE.find(message)?.groupValues?.get(1)?.toIntOrNull()
            // 设计稿 S01：行列号一起给出。解析器只给行号时，按错误类型估一个列号（界面标「附近」）
            val column = columnOf(text, line, message)
            // 把「（第 N 行）」补成「（第 N 行第 M 列附近）」，错误页和诊断信息都直接用
            val detail = if (column != null && line != null) message.replace("（第 $line 行）", "（第 $line 行第 $column 列附近）") else message
            onStep(2, LoadStep("解析", LoadStep.Status.FAILED, detail))
            throw ConfigLoadException(detail, text = text.take(MAX_TEXT), line = line, column = column, decodeKind = kind, cause = e)
        }
        val parsed = when (doc) {
            is ConfigDocument.Depots -> "多仓订阅，${doc.depots.size} 条线路"
            is ConfigDocument.Single -> "${doc.config.sites.size} 个站点" + if (comments > 0) "，跳过 $comments 处注释" else ""
        }
        onStep(2, LoadStep("解析", LoadStep.Status.DONE, parsed))

        val finalDoc = if (doc is ConfigDocument.Single && doc.config.includes.isNotEmpty()) {
            onStep(3, LoadStep("合并外部规则", LoadStep.Status.RUNNING, "${doc.config.includes.size} 个文件"))
            val merged = runCatching { loader.resolveIncludes(doc.config) }.getOrDefault(doc.config.copy(includes = emptyList()))
            onStep(3, LoadStep("合并外部规则", LoadStep.Status.DONE, "${doc.config.includes.size} 个文件"))
            ConfigDocument.Single(merged)
        } else {
            doc
        }
        return Fetched(finalDoc, text, bytes.size.toLong(), elapsed, kind)
    }

    private fun decodeKind(bytes: ByteArray, key: String?): String {
        val raw = String(bytes, Charsets.ISO_8859_1).trimStart('﻿', 'ï', '»', '¿', ' ', '\n', '\r', '\t')
        return when {
            raw.startsWith("{") || raw.startsWith("[") || raw.startsWith("//") || raw.startsWith("/*") -> "明文 JSON"
            MARKER.containsMatchIn(raw) -> "图片内嵌，Base64"
            raw.startsWith("2423") -> "2423 密文，AES-CBC"
            key != null -> ";pk; 密钥，AES-ECB"
            else -> "Base64"
        }
    }

    /**
     * 爬虫包一侧的文件常被当成配置地址贴进来：`index.js.md5` 校验文件、爬虫脚本、jar。
     * md5 文件是 32 位十六进制，不先拦下来会被「密文」判断误报成缺密钥。
     */
    private fun wrongKindMessage(bytes: ByteArray, raw: String, address: String): String? {
        val zip = bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() &&
            bytes[2] == 3.toByte() && bytes[3] == 4.toByte()
        val dex = bytes.size >= 4 && String(bytes, 0, 4, Charsets.ISO_8859_1) == "dex\n"
        if (zip || dex) return "这是爬虫包（jar），不是配置地址；mybox 需要的是配置 JSON"
        if (CHECKSUM_PATH.containsMatchIn(address) && raw.length <= 128) {
            return "这是爬虫包的 md5 校验文件（JS 源地址），不是配置地址；mybox 需要的是配置 JSON"
        }
        if (SCRIPT_HEAD.containsMatchIn(raw)) return "这是爬虫脚本（JS 源），不是配置地址；mybox 需要的是配置 JSON"
        return null
    }

    private suspend fun download(address: String): Pair<ByteArray, String> {
        val httpUrl = address.toHttpUrlOrNull() ?: throw ConfigLoadException("配置地址无效：$address")
        val request = Request.Builder().url(httpUrl).header("User-Agent", "okhttp/3.12.13").build()
        return try {
            runInterruptible(Dispatchers.IO) {
                http.newCall(request).execute().use { res ->
                    if (!res.isSuccessful) throw ConfigLoadException("服务器返回 HTTP ${res.code}，地址可能已经失效", httpCode = res.code)
                    val body = res.body
                    val length = body.contentLength()
                    if (length > MAX_BYTES) throw ConfigLoadException("配置文件太大（${formatSize(length)}）")
                    body.bytes() to res.request.url.toString()
                }
            }
        } catch (e: ConfigLoadException) {
            throw e
        } catch (e: IOException) {
            throw ConfigLoadException("配置下载失败：${describe(e)}", cause = e)
        }
    }

    private fun readLocal(address: String): Pair<ByteArray, String> {
        localContent?.let { reader ->
            val bytes = try {
                reader(address)
            } catch (e: IOException) {
                // 按路径直读、再到已授权的文件夹里找，都不行时系统报「Permission denied」的是缺「所有文件访问」，不是文件不存在
                val denied = LocalFiles.isPermissionDenied(e)
                val reason = if (denied) "没有读取权限" else "文件不存在或授权已失效"
                throw ConfigLoadException("无法读取本机文件：$address（$reason）", cause = e, localDenied = denied && LocalFiles.pathOf(address) != null)
            } catch (e: SecurityException) {
                throw ConfigLoadException("无法读取本机文件：$address（没有读取权限）", cause = e, localDenied = LocalFiles.pathOf(address) != null)
            }
            return bytes to address
        }
        if (address.startsWith("content:", ignoreCase = true)) throw ConfigLoadException("这个版本不支持系统文档地址")
        val file = try {
            File(URI(address))
        } catch (_: Exception) {
            File(if (address.startsWith("file://", ignoreCase = true)) address.substring("file://".length) else address)
        }
        val bytes = try {
            file.readBytes()
        } catch (e: IOException) {
            throw ConfigLoadException("无法读取本机文件：${file.name}", cause = e)
        } catch (e: SecurityException) {
            throw ConfigLoadException("没有权限读取本机文件：${file.name}", cause = e)
        }
        return bytes to address
    }

    /** `assets://config.json` / `assets/config.json` → APK assets（设计稿 S01，规范 §3.1.1）。 */
    private fun readAsset(address: String): Pair<ByteArray, String> {
        val lower = address.lowercase()
        val path = when {
            lower.startsWith("assets://") -> address.substring("assets://".length)
            lower.startsWith("assets/") -> address.substring("assets/".length)
            else -> address
        }.trimStart('/')
        val reader = assets ?: throw ConfigLoadException("这个版本不支持内置资源地址")
        val bytes = runCatching { reader(path) }.getOrNull() ?: throw ConfigLoadException("找不到内置资源：$path")
        // 用无 authority 的绝对路径作相对路径基准，`./jar/x.jar` 会解析成 assets:///jar/x.jar
        return bytes to "assets:///$path"
    }

    /**
     * 解析器只给行号；这里按错误消息估一个列号（设计稿 S01「第 37 行第 5 列附近」）。
     * 只在能确定位置时返回，界面会加「附近」，避免把估算值说成精确位置。
     */
    private fun columnOf(text: String, line: Int?, message: String): Int? {
        if (line == null) return null
        COLUMN.find(message)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        val lineText = text.lineSequence().elementAtOrNull(line - 1) ?: return null
        val bad = UNKNOWN_CHAR.find(message)?.groupValues?.getOrNull(1)?.firstOrNull()
        return when {
            // 「无法识别的字符 'x'」：解析器停在那个字符上
            bad != null -> lineText.indexOf(bad).takeIf { it >= 0 }?.plus(1)
            // 未闭合 / 内容意外结束：停在行尾
            message.contains("未闭合") || message.contains("意外结束") -> lineText.length + 1
            // 缺少逗号 / 冒号：停在下一段的第一个非空白字符上
            message.contains("缺少逗号") || message.contains("缺少冒号") ->
                lineText.indexOfFirst { !it.isWhitespace() }.takeIf { it >= 0 }?.plus(1)
            else -> null
        }
    }

    companion object {
        private const val PK = ";pk;"
        private const val MAX_BYTES = 32L * 1024 * 1024
        private const val MAX_TEXT = 512 * 1024
        private val LINE = Regex("第\\s*(\\d+)\\s*行")
        private val COLUMN = Regex("第\\s*(\\d+)\\s*列")
        private val UNKNOWN_CHAR = Regex("无法识别的字符 '(.)'")
        private val MARKER = Regex("[A-Za-z0-9]{8}\\*\\*")
        private val CHECKSUM_PATH = Regex("(?i)\\.(md5|sha1|sha256)(?:[?#].*)?$")
        private val SCRIPT_HEAD = Regex(
            "^(?:#!|var\\s|let\\s|const\\s|function\\s|class\\s|import\\s|export\\s|async\\s+function\\b|\"use strict\"|'use strict'|!function|\\(function\\b)",
        )

        fun normalize(address: String): String =
            if (Regex("^[A-Za-z][A-Za-z0-9+.\\-]*://").containsMatchIn(address)) address else "http://$address"

        fun describe(e: IOException): String = when (e) {
            is UnknownHostException -> "无法解析域名"
            is ConnectException -> "无法连接服务器"
            is SSLException -> "SSL 握手失败"
            is InterruptedIOException -> "连接超时"
            else -> "网络错误" + (e.message?.takeIf(String::isNotBlank)?.let { "（$it）" } ?: "")
        }

        fun formatSize(bytes: Long): String = when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> "${bytes / 1024} KB"
            bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / 1048576.0)
            else -> "%.1f GB".format(bytes / 1073741824.0)
        }
    }
}
