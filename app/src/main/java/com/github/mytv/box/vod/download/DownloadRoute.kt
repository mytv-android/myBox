package com.github.mytv.box.vod.download

import com.github.mytv.box.server.MimeTypes
import com.github.mytv.box.server.RangeResponse
import com.github.mytv.box.tvbox.LocalRequest
import com.github.mytv.box.tvbox.LocalResponse
import com.github.mytv.box.tvbox.LocalRoute
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * `/download/<任务 id>/<文件名>`：把缓存的视频交给播放器（Range 读取）。
 * - 完成的文件直接给；
 * - 普通文件还在下载时给 `.part`（已下载的部分可以先播）；
 * - HLS 还没下到的分片 302 到源地址，于是下载中的列表也能从头播到尾。
 * 文件名只认单段名字，不允许 `..` 与子目录。
 */
class DownloadRoute(private val root: () -> File) : LocalRoute {
    override val prefix: String = "/download"
    private val json = Json { ignoreUnknownKeys = true }

    override fun handle(request: LocalRequest): LocalResponse? {
        val parts = request.path.removePrefix(prefix).trim('/').split('/')
        if (parts.size != 2) return null
        val (id, name) = parts
        if (!SAFE.matches(id) || !SAFE.matches(name) || name.startsWith(".")) return LocalResponse.text(400, "bad path")
        val dir = File(root(), id)
        if (!dir.isDirectory) return LocalResponse.text(404, "not found")
        val file = File(dir, name)
        if (file.isFile) {
            val mime = if (name.endsWith(".m3u8")) "application/vnd.apple.mpegurl" else MimeTypes.of(name)
            return RangeResponse.file(request, file, mime)
        }
        val part = File(dir, name + DownloadRepository.PART)
        if (part.isFile && !name.startsWith("seg_")) return RangeResponse.file(request, part, MimeTypes.of(name))
        val sources = File(dir, DownloadRepository.SOURCES)
        if (sources.isFile) {
            val map = runCatching { json.decodeFromString(MapSerializer(String.serializer(), String.serializer()), sources.readText()) }.getOrNull()
            map?.get(name)?.let { return LocalResponse.redirect(it) }
        }
        return LocalResponse.text(404, "not found")
    }

    private companion object {
        val SAFE = Regex("^[A-Za-z0-9._-]{1,128}$")
    }
}
