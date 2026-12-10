package com.github.mytv.box.share

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * 看一眼分享进来的东西（设计稿 S23「识别链接」）：链接发一个只读前 64 KB 的请求；本机文件先复制进应用目录
 * （配置和频道列表以后还要按 `file://` 读，系统给的 content:// 授权会过期）再看前 64 KB。
 */
class ShareInspector(private val context: Context, okHttp: OkHttpClient) {
    private val http = okHttp.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()
    private val importDir get() = File(context.filesDir, "imports").apply { mkdirs() }

    /** 看过之后的结果。[address] 是后续动作用的地址（链接本身，或复制后的 `file://` 路径，视频文件保留 content://）。 */
    data class Inspection(
        val title: String,
        val display: String,
        val address: String,
        val verdict: ShareVerdict,
        val actions: List<ShareAction>,
        /** 本机文件的原始 Uri（字幕要读字节、视频直接交给播放器）。 */
        val uri: Uri? = null,
        val isFile: Boolean = false,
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
        // 配置、频道列表：复制进应用目录，后面按 file:// 读
        val target = File(importDir, safeName(file.name))
        context.contentResolver.openInputStream(file.uri)?.use { input -> target.outputStream().use { input.copyTo(it) } }
            ?: error("读不了这个文件")
        val head = target.inputStream().use { readHead(it) }
        val verdict = ShareClassifier.classify(head, file.mime, file.name)
        return Inspection(file.name, file.name, "file://" + target.absolutePath, verdict, localActions(verdict.kind), file.uri, isFile = true)
    }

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
