package com.github.mytv.box.server

import com.github.mytv.box.tvbox.LocalRequest
import com.github.mytv.box.tvbox.LocalResponse
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile

/**
 * 按 `Range` 请求头生成 200 / 206 / 416 响应（只支持单段，播放器只会发单段）。
 *
 * [open] 按起点和长度打开数据流；文件、SMB、远端代理都走这个入口，所以拖进度时只读需要的那一段。
 */
object RangeResponse {
    data class Span(val start: Long, val endInclusive: Long) {
        val length: Long get() = endInclusive - start + 1
    }

    /**
     * 解析 `bytes=a-b` / `bytes=a-` / `bytes=-n`。返回 null 表示没有 Range（或格式不认识，按整段处理）；
     * 起点超出 [total] 时返回 [Span] 的 start >= total，由调用方回 416。
     */
    fun parse(header: String?, total: Long): Span? {
        if (header.isNullOrBlank() || total < 0) return null
        val spec = header.trim()
        if (!spec.startsWith("bytes=", ignoreCase = true)) return null
        val first = spec.substring(6).split(',').first().trim()
        val dash = first.indexOf('-')
        if (dash < 0) return null
        val a = first.substring(0, dash).trim()
        val b = first.substring(dash + 1).trim()
        return when {
            a.isEmpty() && b.isEmpty() -> null
            a.isEmpty() -> {
                val suffix = b.toLongOrNull() ?: return null
                if (suffix <= 0) return Span(total, total)
                Span(maxOf(0, total - suffix), total - 1)
            }
            else -> {
                val start = a.toLongOrNull() ?: return null
                val end = b.toLongOrNull()?.coerceAtMost(total - 1) ?: (total - 1)
                if (end < start && start < total) return null
                Span(start, end)
            }
        }
    }

    fun of(
        request: LocalRequest,
        total: Long,
        mimeType: String,
        headers: Map<String, String> = emptyMap(),
        open: (start: Long, length: Long) -> InputStream,
    ): LocalResponse {
        val base = headers + ("Accept-Ranges" to "bytes")
        val rangeHeader = LocalHttpServer.header(request.headers, "Range")
        if (total < 0) {
            // 总长未知：只能整段给出，分块传输
            return LocalResponse(200, mimeType, open(0, -1), -1, base)
        }
        val span = parse(rangeHeader, total)
            ?: return LocalResponse(200, mimeType, if (request.method == "HEAD") null else open(0, total), total, base)
        if (span.start >= total) {
            return LocalResponse(416, mimeType, null, 0, base + ("Content-Range" to "bytes */$total"))
        }
        val body = if (request.method == "HEAD") null else open(span.start, span.length)
        return LocalResponse(
            206, mimeType, body, span.length,
            base + ("Content-Range" to "bytes ${span.start}-${span.endInclusive}/$total"),
        )
    }

    /** 本地文件（下载完成的视频、本地字幕）。 */
    fun file(request: LocalRequest, file: File, mimeType: String = MimeTypes.of(file.name)): LocalResponse =
        of(request, file.length(), mimeType) { start, length -> FileSlice(file, start, length) }

    private class FileSlice(file: File, start: Long, length: Long) : InputStream() {
        private val raf = RandomAccessFile(file, "r").also { it.seek(start) }
        private var remaining = if (length < 0) Long.MAX_VALUE else length

        override fun read(): Int {
            if (remaining <= 0) return -1
            val b = raf.read()
            if (b >= 0) remaining--
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) return -1
            val n = raf.read(b, off, minOf(len.toLong(), remaining).toInt())
            if (n > 0) remaining -= n
            return n
        }

        override fun close() = raf.close()
    }
}

/** 按扩展名猜 MIME；只收播放、字幕、图片和远程管理页会用到的。 */
object MimeTypes {
    private val map = mapOf(
        "mp4" to "video/mp4", "m4v" to "video/mp4", "mkv" to "video/x-matroska", "webm" to "video/webm",
        "avi" to "video/x-msvideo", "mov" to "video/quicktime", "flv" to "video/x-flv", "ts" to "video/mp2t",
        "m2ts" to "video/mp2t", "wmv" to "video/x-ms-wmv", "rmvb" to "application/vnd.rn-realmedia-vbr",
        "m3u8" to "application/vnd.apple.mpegurl", "mpd" to "application/dash+xml",
        "mp3" to "audio/mpeg", "flac" to "audio/flac", "m4a" to "audio/mp4", "aac" to "audio/aac", "ogg" to "audio/ogg",
        "wav" to "audio/wav",
        "srt" to "application/x-subrip", "ass" to "text/x-ssa", "ssa" to "text/x-ssa", "vtt" to "text/vtt",
        "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "webp" to "image/webp", "gif" to "image/gif",
        "svg" to "image/svg+xml", "ico" to "image/x-icon",
        "html" to "text/html; charset=utf-8", "htm" to "text/html; charset=utf-8", "css" to "text/css; charset=utf-8",
        "js" to "application/javascript; charset=utf-8", "json" to "application/json; charset=utf-8",
        "txt" to "text/plain; charset=utf-8", "xml" to "application/xml; charset=utf-8",
        "jar" to "application/java-archive", "zip" to "application/zip", "apk" to "application/vnd.android.package-archive",
    )

    fun of(name: String): String = map[name.substringAfterLast('.', "").lowercase()] ?: "application/octet-stream"
}
