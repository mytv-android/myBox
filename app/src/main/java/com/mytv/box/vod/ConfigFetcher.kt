package com.mytv.box.vod

import com.mytv.box.tvbox.ConfigDocument
import com.mytv.box.tvbox.TvBoxConfigLoader
import com.mytv.box.tvbox.TvBoxConfigParser
import com.mytv.box.tvbox.TvBoxException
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
    /** 识别出的内容形态，例如「明文 JSON」「;pk; 密钥」。 */
    val decodeKind: String? = null,
    /** 内容看起来是密文但地址里没有密钥：界面弹出密钥输入框（设计稿 S20）。 */
    val needsKey: Boolean = false,
    val time: Long = System.currentTimeMillis(),
)

class ConfigLoadException(
    message: String,
    val httpCode: Int? = null,
    val text: String? = null,
    val line: Int? = null,
    val decodeKind: String? = null,
    val needsKey: Boolean = false,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * 分步加载配置：下载 → 解密 → 解析 → 合并外部规则，每一步把结果报给 [onStep]，界面据此画步骤清单。
 * 解密与解析直接用 [TvBoxConfigParser]，外部规则合并用 [TvBoxConfigLoader.resolveIncludes]，行为与协议层一致；
 * 这里多做的只是计时、保留解密后的原文（源中心「原始配置」要用）和更具体的失败原因。
 */
class ConfigFetcher(client: OkHttpClient) {
    private val http = client.newBuilder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(30, TimeUnit.SECONDS).build()
    private val loader = TvBoxConfigLoader(client)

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
        val address = input.substringBefore(PK).trim()
        val key = input.substringAfter(PK, "").trim().takeIf(String::isNotEmpty)
        val start = System.currentTimeMillis()

        onStep(0, LoadStep("下载配置", LoadStep.Status.RUNNING))
        val (bytes, baseUrl) = try {
            if (address.startsWith("file://", ignoreCase = true)) readLocal(address) else download(normalize(address))
        } catch (e: ConfigLoadException) {
            onStep(0, LoadStep("下载配置", LoadStep.Status.FAILED, e.message.orEmpty()))
            throw e
        }
        val elapsed = System.currentTimeMillis() - start
        val local = address.startsWith("file://", ignoreCase = true)
        onStep(0, LoadStep("下载配置", LoadStep.Status.DONE, if (local) "本机文件，${formatSize(bytes.size.toLong())}" else "${formatSize(bytes.size.toLong())} / ${"%.1f".format(elapsed / 1000.0)} s"))
        if (bytes.isEmpty()) throw ConfigLoadException("配置内容为空")

        onStep(1, LoadStep("解密", LoadStep.Status.RUNNING))
        val kind = decodeKind(bytes, key)
        val text = TvBoxConfigParser.decodeText(bytes, key)
        val trimmed = text.trimStart()
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
            val raw = String(bytes, Charsets.UTF_8).trim()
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
            val line = LINE.find(e.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
            onStep(2, LoadStep("解析", LoadStep.Status.FAILED, e.message.orEmpty()))
            throw ConfigLoadException(e.message ?: "配置无法解析", text = text.take(MAX_TEXT), line = line, decodeKind = kind, cause = e)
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
        val file = try {
            File(URI(address))
        } catch (_: Exception) {
            File(address.substring("file://".length))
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

    companion object {
        private const val PK = ";pk;"
        private const val MAX_BYTES = 32L * 1024 * 1024
        private const val MAX_TEXT = 512 * 1024
        private val LINE = Regex("第\\s*(\\d+)\\s*行")
        private val MARKER = Regex("[A-Za-z0-9]{8}\\*\\*")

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
