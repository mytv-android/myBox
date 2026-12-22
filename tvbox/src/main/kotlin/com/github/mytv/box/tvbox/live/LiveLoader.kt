package com.github.mytv.box.tvbox.live

import com.github.mytv.box.tvbox.Http
import com.github.mytv.box.tvbox.LocalFiles
import com.github.mytv.box.tvbox.Live
import com.github.mytv.box.tvbox.LiveKind
import com.github.mytv.box.tvbox.TvBoxException
import com.github.mytv.box.tvbox.fetch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.FileNotFoundException
import java.io.IOException
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Base64

/**
 * 爬虫直播的桥（规范 §6.1 `type 3` / `api`）：由 app 的爬虫层实现（jar 的 `liveContent(url)`、py 的同名方法），
 * 返回直播列表文本（txt / m3u / JSON）；不支持时返回 null。
 */
fun interface LiveSpider {
    suspend fun liveContent(live: Live): String?
}

/**
 * 本机列表由 app 层读取：系统文件选择器授权的 `content://` 经 ContentResolver 打开，手填的 `file://` / 绝对路径
 * 按路径直读（app 层还会去找已授权的文件夹）；纯 JVM 模块不依赖 Android，只直接读 `file://`。
 */
fun interface LiveContentReader {
    @Throws(IOException::class)
    fun read(address: String): ByteArray
}

/**
 * 直播源加载：按 [Live.kind] 取得列表文本并交给 [LivePlaylistParser]。
 *
 * - 内联分组（形态 B）→ 直接解析 [Live.groups]；
 * - 爬虫直播 → [spider]；没有 spider 时抛 [TvBoxException]；
 * - 远程列表 → 先解开 `proxy://do=live&type=txt&ext=<base64>`（形态 C / type 0 代理，见 [unwrapProxy]），
 *   带上源级请求头（`header` + `ua`/`referer`/`origin`）下载；`file://`、绝对路径和 `content://` 是本机文件，
 *   有 [contentReader] 时都交给它读。
 *   字符集：BOM → `Content-Type` → 严格 UTF-8 → GB18030 兜底（老的 txt 源常见 GBK）。
 *   相对线路地址以重定向后的最终地址为基准。
 *
 * 失败抛 [TvBoxException]（中文原因）；本机文件读不了时是 [LocalFileException]，带着原因
 * （权限不够、文件不存在、授权失效），界面据此给出对应的办法。协程取消会取消请求。
 */
class LiveLoader(
    private val client: OkHttpClient,
    private val contentReader: LiveContentReader? = null,
    private val spider: LiveSpider? = null,
) {

    suspend fun load(live: Live): LivePlaylist {
        return when (live.kind) {
            LiveKind.INLINE -> LivePlaylistParser.parseGroups(live.groups!!, live)
            LiveKind.SPIDER -> {
                val bridge = spider ?: throw TvBoxException("这个直播源需要爬虫支持（type 3）")
                val text = bridge.liveContent(live) ?: throw TvBoxException("爬虫没有返回直播列表")
                LivePlaylistParser.parse(text, live, live.url)
            }
            LiveKind.REMOTE -> loadRemote(live)
        }
    }

    private suspend fun loadRemote(live: Live): LivePlaylist {
        val address = unwrapProxy(live.url.trim())
        if (address.isBlank()) throw TvBoxException("这个直播源没有地址")
        if (LocalFiles.isLocal(address)) {
            val bytes = withContext(Dispatchers.IO) { readLocal(address) }
            // 相对线路地址以列表文件自己的位置为基准：绝对路径（`/storage/…/live.m3u`）也先写成 file:// 再去解析
            val base = LocalFiles.pathOf(address)?.let { "file://$it" } ?: address
            return LivePlaylistParser.parse(decodeText(bytes, null), live, base)
        }
        val url = address.toHttpUrlOrNull() ?: throw TvBoxException("直播源地址无效：$address")
        val http = Http.withTimeout(client, live.timeout)
        val body = try {
            http.fetch(Http.request(url, live.headers))
        } catch (e: IOException) {
            throw TvBoxException("直播源下载失败：${Http.describe(e)}", e)
        }
        if (!body.isSuccessful) throw TvBoxException("直播源下载失败：服务器返回 HTTP ${body.code}")
        return LivePlaylistParser.parse(decodeText(body.bytes, body.charset), live, body.finalUrl)
    }

    private fun readLocal(address: String): ByteArray {
        val reader = contentReader
        if (reader == null && address.startsWith("content:", ignoreCase = true)) {
            throw TvBoxException("请通过系统文件选择器重新添加这个本地直播源")
        }
        val read: () -> ByteArray = if (reader != null) ({ reader.read(address) }) else ({ LocalFiles.fileOf(address).readBytes() })
        return try {
            read()
        } catch (e: FileNotFoundException) {
            // 分区存储下读不到别人放进共享存储的文件时，系统报的就是「Permission denied」，并不是文件不存在
            throw localFailure(address, if (LocalFiles.isPermissionDenied(e)) LocalFileProblem.DENIED else LocalFileProblem.NOT_FOUND, e)
        } catch (e: SecurityException) {
            throw localFailure(address, LocalFileProblem.DENIED, e)
        } catch (e: IOException) {
            throw LocalFileException("无法读取本地直播源：${LocalFiles.pathOf(address) ?: address}", LocalFileProblem.UNREADABLE, e)
        }
    }

    private fun localFailure(address: String, problem: LocalFileProblem, cause: Throwable): LocalFileException {
        val message = if (address.startsWith("content:", ignoreCase = true)) {
            when (problem) {
                // 文件选择器给的授权被系统收回后，读那个 content:// 同样报找不到
                LocalFileProblem.DENIED, LocalFileProblem.NOT_FOUND -> "本地直播源不存在或授权已失效，请重新选择文件"
                else -> "无法读取已选择的本地直播源"
            }
        } else {
            val reason = when (problem) {
                LocalFileProblem.DENIED -> "没有读取权限"
                LocalFileProblem.NOT_FOUND -> "文件不存在或路径不正确"
                else -> "读取失败"
            }
            "无法读取本地直播源：${LocalFiles.pathOf(address) ?: address}（$reason）"
        }
        return LocalFileException(message, if (problem == LocalFileProblem.DENIED && address.startsWith("content:", ignoreCase = true)) LocalFileProblem.REVOKED else problem, cause)
    }

    companion object {
        /**
         * 解开直播代理地址（规范 §6.1）：`proxy://do=live&type=txt&ext=<b64>` 与
         * `http://127.0.0.1:<port>/proxy?do=live&…&ext=<b64>`。`ext` 先按 URL-safe / 标准 Base64 解码，
         * 解出来像地址就用它，否则 `ext` 本身是地址时直接用；都不是时原样返回。
         */
        fun unwrapProxy(url: String): String {
            val query = when {
                url.startsWith("proxy://", ignoreCase = true) -> url.substring("proxy://".length)
                url.contains("/proxy?") && (url.startsWith("http://127.0.0.1") || url.startsWith("http://localhost")) ->
                    url.substringAfter("/proxy?")
                else -> return url
            }
            val params = query.split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
            if (params["do"] != "live") return url
            val ext = params["ext"]?.takeIf(String::isNotEmpty) ?: return url
            val decodedParam = try {
                URLDecoder.decode(ext, "UTF-8")
            } catch (_: Exception) {
                ext
            }
            decodeBase64(decodedParam)?.trim()?.takeIf(::looksLikeAddress)?.let { return it }
            if (looksLikeAddress(decodedParam)) return decodedParam
            return url
        }

        /** 生成 type 0 代理地址（规范 §6.1：`URL_SAFE | NO_WRAP` 的 Base64）。 */
        fun proxyUrl(url: String): String =
            "proxy://do=live&type=txt&ext=" + Base64.getUrlEncoder().encodeToString(url.toByteArray(Charsets.UTF_8))

        /** 直播列表字节 → 文本：BOM → [declared] → 严格 UTF-8 → GB18030。 */
        fun decodeText(bytes: ByteArray, declared: Charset?): String {
            bomCharset(bytes)?.let { (charset, skip) -> return String(bytes, skip, bytes.size - skip, charset) }
            if (declared != null && declared != Charsets.UTF_8) return String(bytes, declared)
            strictUtf8(bytes)?.let { return it }
            return String(bytes, Charset.forName("GB18030"))
        }

        private fun bomCharset(bytes: ByteArray): Pair<Charset, Int>? = when {
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() -> Charsets.UTF_8 to 3
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> Charsets.UTF_16LE to 2
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> Charsets.UTF_16BE to 2
            else -> null
        }

        private fun strictUtf8(bytes: ByteArray): String? = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            null
        }

        private fun decodeBase64(text: String): String? {
            val clean = text.trim()
            if (clean.isEmpty()) return null
            for (decoder in listOf(Base64.getUrlDecoder(), Base64.getDecoder(), Base64.getMimeDecoder())) {
                val bytes = try {
                    decoder.decode(clean)
                } catch (_: IllegalArgumentException) {
                    continue
                }
                return strictUtf8(bytes)
            }
            return null
        }

        private fun looksLikeAddress(text: String): Boolean {
            val lower = text.lowercase()
            return lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("file:")
        }
    }
}
