package com.github.mytv.box.data

import com.github.mytv.box.tvbox.TvBoxConfig
import com.github.mytv.box.tvbox.danmaku.DanmakuApi
import com.github.mytv.box.tvbox.danmaku.DanmakuItem
import com.github.mytv.box.tvbox.danmaku.DanmakuParser
import com.github.mytv.box.tvbox.danmaku.DanmakuSettings
import com.github.mytv.box.tvbox.danmaku.DefaultDanmakuApi
import com.github.mytv.box.tvbox.net.NetworkOptions
import com.github.mytv.box.tvbox.net.TvBoxNetwork
import com.github.mytv.box.tvbox.subtitle.SubtitleCharset
import com.github.mytv.box.tvbox.subtitle.SubtitleFormats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

/**
 * 播放相关请求用的 OkHttp：在基础客户端上装配当前配置的 hosts、按域名请求头、代理与广告拦截（规范 §8.3–§8.6，
 * [TvBoxNetwork.client]），并去掉 HTTP 磁盘缓存（视频分片不该写进 64 MB 的通用缓存）。按配置实例缓存，换配置后重建。
 */
class MediaHttp(
    private val base: OkHttpClient,
    private val sources: SourceRepository,
    /** 用户的网络设置（DoH、hosts、是否按配置走代理，设计稿 S18「网络」）。 */
    private val options: () -> NetworkOptions = { NetworkOptions() },
) {
    private class Cached(val config: TvBoxConfig?, val options: NetworkOptions, val client: OkHttpClient)

    @Volatile private var cached: Cached? = null

    val config: TvBoxConfig? get() = (sources.state.value as? ConfigState.Ready)?.config

    fun client(): OkHttpClient {
        val current = config
        val opts = options()
        cached?.let { c -> if (c.config === current && c.options == opts) return c.client }
        val client = TvBoxNetwork.client(base.newBuilder().cache(null).build(), current, opts)
        cached = Cached(current, opts, client)
        return client
    }
}

/** 一条准备好交给播放器的外挂字幕：[uri] 已转成 UTF-8 的本地文件（失败时是原始地址）。 */
data class PreparedSubtitle(val uri: String, val name: String, val mimeType: String, val lang: String? = null, val flag: Int = 0)

/**
 * 外挂字幕与文件型弹幕的下载（规范 §5.12）：
 * - 字幕先下载（≤ 8 MiB）、按 [SubtitleCharset] 转成 UTF-8、按内容判格式，写进缓存目录再交给 ExoPlayer ——
 *   老字幕站大量 GBK / Big5 文件，ExoPlayer 自己只认 UTF-8；
 * - 弹幕直接下载解析（[DanmakuParser] 自带编码识别与脏 XML 修复），或按片名走弹幕搜索接口（[DefaultDanmakuApi]）。
 */
class MediaExtras(cacheRoot: File, private val http: MediaHttp) {
    private val subtitleDir = File(cacheRoot, "subtitles")

    suspend fun prepareSubtitle(url: String, name: String, mimeType: String?, lang: String?, flag: Int, headers: Map<String, String> = emptyMap()): PreparedSubtitle =
        withContext(Dispatchers.IO) {
            val fallbackMime = SubtitleFormats.normalize(mimeType) ?: SubtitleFormats.mimeType(url) ?: SubtitleFormats.mimeType(name) ?: SubtitleFormats.SUBRIP
            val bytes = runCatching { download(url, headers) }.getOrNull()
                ?: return@withContext PreparedSubtitle(url, name, fallbackMime, lang, flag)
            store(bytes, url, name, lang, flag, mimeType)
        }

    /** 本地选择的字幕文件（系统选择器的 content:// 内容，由界面读成字节）。 */
    suspend fun prepareLocalSubtitle(bytes: ByteArray, displayName: String): PreparedSubtitle = withContext(Dispatchers.IO) {
        store(bytes, displayName, displayName, null, 1, null)
    }

    private fun store(bytes: ByteArray, url: String, name: String, lang: String?, flag: Int, mimeType: String?): PreparedSubtitle {
        val mime = SubtitleFormats.resolve(url, bytes) ?: SubtitleFormats.normalize(mimeType) ?: SubtitleFormats.mimeType(name) ?: SubtitleFormats.SUBRIP
        // 位图字幕（PGS / VobSub）不能转码，原样写
        val text = mime != SubtitleFormats.PGS && mime != SubtitleFormats.VOBSUB
        val data = if (text) SubtitleCharset.toUtf8(bytes) else bytes
        subtitleDir.mkdirs()
        val file = File(subtitleDir, md5(url + "|" + bytes.size) + "." + extension(mime))
        file.writeBytes(data)
        return PreparedSubtitle(android.net.Uri.fromFile(file).toString(), name.ifBlank { file.name }, mime, lang, flag)
    }

    /** 下载并解析弹幕文件（XML / JSON）。 */
    suspend fun loadDanmaku(url: String, headers: Map<String, String> = emptyMap()): List<DanmakuItem> = withContext(Dispatchers.IO) {
        val bytes = runCatching { download(url, headers, MAX_DANMAKU_BYTES) }.getOrNull() ?: return@withContext emptyList()
        DanmakuParser.parse(bytes)
    }

    /** 弹幕搜索接口：用户设置 → 配置 `danmaku` → 内置默认源（[DanmakuSettings.effectiveApi]）。 */
    fun danmakuApi(userApi: String): DanmakuApi =
        DefaultDanmakuApi(http.client(), DanmakuSettings.effectiveApi(userApi, http.config?.danmaku))

    private fun download(url: String, headers: Map<String, String>, limit: Int = MAX_SUBTITLE_BYTES): ByteArray {
        val request = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        http.client().newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            val body = resp.body
            val length = body.contentLength()
            if (length > limit) error("文件太大")
            val bytes = body.source().use { src ->
                src.request(limit.toLong() + 1)
                src.buffer.readByteArray(minOf(src.buffer.size, limit.toLong() + 1))
            }
            if (bytes.size > limit) error("文件太大")
            return bytes
        }
    }

    private fun extension(mime: String) = when (mime) {
        SubtitleFormats.SSA -> "ass"
        SubtitleFormats.VTT -> "vtt"
        SubtitleFormats.TTML -> "ttml"
        SubtitleFormats.PGS -> "sup"
        SubtitleFormats.VOBSUB -> "sub"
        else -> "srt"
    }

    companion object {
        /** 规范 §5.12.1.1：本地字幕文件上限 8 MiB。 */
        const val MAX_SUBTITLE_BYTES = 8 * 1024 * 1024
        const val MAX_DANMAKU_BYTES = 32 * 1024 * 1024

        private fun md5(s: String): String =
            MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
