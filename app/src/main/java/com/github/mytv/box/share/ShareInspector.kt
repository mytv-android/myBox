package com.github.mytv.box.share

import android.content.Context
import android.net.Uri
import com.github.mytv.box.data.LocalFileAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * 看一眼分享进来的东西（设计稿 S23「识别链接」）：链接发一个只读前 64 KB 的请求；本机文件看前 64 KB。
 * 能对回共享存储里真实路径的本机文件（文件管理器「用 myBox 打开」）以后都读用户的那份原文件；
 * 对不回路径的才复制进应用目录（配置和频道列表以后还要按 `file://` 读，系统给的 content:// 授权会过期）。
 */
class ShareInspector(
    private val context: Context,
    okHttp: OkHttpClient,
    /** 「用 myBox 打开」给的地址对应共享存储里的哪个路径；默认只认系统文档和 file:// 能对回的。 */
    private val realPathOf: (Uri) -> String? = { LocalFileAccess.sharedStoragePath(it) },
) {
    private val http = okHttp.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()
    private val importDir get() = File(context.filesDir, "imports").apply { mkdirs() }

    /** 看过之后的结果。[address] 是后续动作用的地址（链接本身，本机文件的 `file://` 路径，视频文件保留 content://）。 */
    data class Inspection(
        val title: String,
        val display: String,
        val address: String,
        val verdict: ShareVerdict,
        val actions: List<ShareAction>,
        /** 本机文件的原始 Uri（字幕要读字节、视频直接交给播放器）。 */
        val uri: Uri? = null,
        val isFile: Boolean = false,
        /** [address] 用的是原文件路径，但它现在按路径读不了（缺「所有文件访问」/ 存储权限）：面板上给出授权入口，授权后自动重新识别。 */
        val needsAccess: Boolean = false,
        /** 复制进应用目录的副本；没有副本时为 null。[needsAccess] 时它是「存一份副本」的后路，不是 [needsAccess] 时它就是 [address]。 */
        val copyAddress: String? = null,
    )

    suspend fun inspect(item: Incoming): Inspection = withContext(Dispatchers.IO) {
        when (item) {
            is Incoming.Link -> inspectLink(item)
            is Incoming.File -> inspectFile(item)
            else -> error("不需要检查：$item")
        }
    }

    private fun inspectLink(link: Incoming.Link): Inspection {
        val url = link.url
        val title = link.title ?: nameOf(url)
        val guessed = ShareClassifier.guess(url)
        // 磁力、种子、明显的视频文件不用请求：看名字就够了
        val verdict = if (guessed == ShareKind.Playable && !url.startsWith("http", true) || guessed == ShareKind.Subtitle) {
            ShareClassifier.classify("", null, url)
        } else {
            runCatching { fetchHead(url) }.fold(
                onSuccess = { (head, type) -> ShareClassifier.classify(head, type, url) },
                onFailure = { e ->
                    guessed?.let { ShareVerdict(it, "打不开这个链接（${e.message?.take(40) ?: "网络错误"}），按地址猜的") }
                        ?: ShareVerdict(ShareKind.Unknown, "打不开这个链接：${e.message?.take(60) ?: "网络错误"}")
                },
            )
        }
        return Inspection(title, url, url, verdict, ShareClassifier.actions(verdict.kind))
    }

    private fun inspectFile(file: Incoming.File): Inspection {
        val guessed = ShareClassifier.guess(file.name, file.mime)
        if (guessed == ShareKind.Playable || guessed == ShareKind.Subtitle) {
            val verdict = ShareClassifier.classify("", file.mime, file.name)
            return Inspection(file.name, file.name, file.uri.toString(), verdict, localActions(verdict.kind), file.uri, isFile = true)
        }
        // 文件管理器给的 file://、系统文档的 externalstorage 地址能对回共享存储里的真实路径：添加后读的就是用户自己那份文件，
        // 原文件改了跟着变，配置里的相对引用（./spider.jar）也在原来的目录里找，而不是指向应用数据目录里的副本
        val realPath = realPathOf(file.uri)
        val real = realPath?.let(::File)
        val readable = real != null && real.isFile && real.canRead()
        // 副本：对不回路径的文件（第三方文件管理器自己的 provider）以后只读它，系统给的 content:// 授权会过期
        val target = File(importDir, safeName(file.name))
        val copy = when {
            readable -> null
            else -> if (copyInto(file.uri, target)) "file://" + target.absolutePath else null
        }
        // 原文件按路径读不了、系统里又给不出授权入口（个别电视盒子的定制设置）：只能用副本
        val keepOriginal = real != null && (readable || copy == null || LocalFileAccess.storageGrant(context).canRequest)
        val head = when {
            real != null && readable -> real.inputStream().use { readHead(it) }
            copy != null -> target.inputStream().use { readHead(it) }
            // 原文件缺读取授权（file:// 路径），连副本都做不了：先按文件名和类型认
            real != null -> ""
            else -> throw IOException("读不了这个文件：来源应用没有给出读取授权，或者文件已经不在了")
        }
        // 内容没读到的只按文件名认：音频类型的 .m3u 没看内容分不出是频道列表还是 HLS
        val verdict = ShareClassifier.classify(head, file.mime.takeIf { head.isNotEmpty() }, file.name)
        val address = if (realPath != null && keepOriginal) "file://$realPath" else checkNotNull(copy)
        return Inspection(
            file.name, file.name, address, verdict, localActions(verdict.kind), file.uri, isFile = true,
            needsAccess = keepOriginal && !readable, copyAddress = copy,
        )
    }

    /** 把文件复制进应用目录；读不了（来源应用没给授权、文件已经不在）时返回 false，不留下半截副本。 */
    private fun copyInto(uri: Uri, target: File): Boolean = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { input.copyTo(it) } } != null
    }.onFailure { target.delete() }.getOrDefault(false)

    /** 本机文件交不给电视（电视读不到这台设备的文件）。 */
    private fun localActions(kind: ShareKind) = ShareClassifier.actions(kind).filter { it != ShareAction.SendToTv }

    /** 读前 64 KB：带 Range，服务器不支持也只读这么多就断开。 */
    private fun fetchHead(url: String): Pair<String, String?> {
        val request = Request.Builder().url(url).header("Range", "bytes=0-${ShareClassifier.HEAD_BYTES - 1}").build()
        http.newCall(request).execute().use { r ->
            if (!r.isSuccessful) error("HTTP ${r.code}")
            val type = r.header("Content-Type")
            // 视频本体不用读；audio/x-mpegurl 是 .m3u 的标准类型，频道列表和 HLS 都用它，要读内容才分得开
            val lower = type?.lowercase()
            if (lower != null && (lower.startsWith("video/") || lower.startsWith("audio/")) && !lower.contains("mpegurl")) return "" to type
            val head = r.body.byteStream().use { readHead(it) }
            return head to type
        }
    }

    private fun readHead(input: InputStream): String {
        val buf = ByteArray(ShareClassifier.HEAD_BYTES)
        var n = 0
        while (n < buf.size) {
            val r = input.read(buf, n, buf.size - n)
            if (r <= 0) break
            n += r
        }
        return String(buf, 0, n, Charsets.UTF_8)
    }

    /** 读整份字幕（分享进来的 .srt / .ass）。 */
    suspend fun readBytes(uri: Uri, limit: Int = 8 * 1024 * 1024): ByteArray = withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (true) {
                val r = input.read(buf)
                if (r <= 0) break
                out.write(buf, 0, r)
                if (out.size() > limit) error("文件太大")
            }
            out.toByteArray()
        } ?: error("读不了这个文件")
    }

    companion object {
        fun nameOf(url: String): String {
            if (url.startsWith("magnet:", true)) {
                Regex("[?&]dn=([^&]+)").find(url)?.groupValues?.get(1)?.let { return runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
                return "磁力链接"
            }
            return url.substringBefore('?').trimEnd('/').substringAfterLast('/').ifBlank { url.substringAfter("://").substringBefore('/') }.take(60)
        }

        fun safeName(name: String): String =
            name.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").take(80).ifBlank { "import" }
    }
}
