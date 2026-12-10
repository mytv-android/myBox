package com.github.mytv.box.remote.files

import java.io.IOException
import java.io.InputStream

/** multipart/form-data 的一段。[body] 只能在下一次 [MultipartReader.next] 之前读。 */
class MultipartPart(val headers: Map<String, String>, val body: InputStream) {
    private val disposition: Map<String, String> by lazy { parseDisposition(headers["content-disposition"].orEmpty()) }

    val name: String? get() = disposition["name"]

    /** 文件名（去掉浏览器可能带的路径）；普通字段为 null。 */
    val fileName: String? get() = (disposition["filename*"]?.let(::decodeExtended) ?: disposition["filename"])
        ?.replace('\\', '/')?.substringAfterLast('/')
        ?.takeIf { it.isNotBlank() }

    val contentType: String? get() = headers["content-type"]

    companion object {
        internal fun parseDisposition(value: String): Map<String, String> {
            val out = HashMap<String, String>()
            var i = value.indexOf(';')
            if (i < 0) return out
            i++
            while (i < value.length) {
                while (i < value.length && (value[i] == ' ' || value[i] == ';')) i++
                val eq = value.indexOf('=', i)
                if (eq < 0) break
                val key = value.substring(i, eq).trim().lowercase()
                i = eq + 1
                val v: String
                if (i < value.length && value[i] == '"') {
                    val sb = StringBuilder()
                    i++
                    while (i < value.length && value[i] != '"') {
                        if (value[i] == '\\' && i + 1 < value.length) i++
                        sb.append(value[i]); i++
                    }
                    i++
                    v = sb.toString()
                } else {
                    val end = value.indexOf(';', i).let { if (it < 0) value.length else it }
                    v = value.substring(i, end).trim()
                    i = end
                }
                out[key] = v
            }
            return out
        }

        /** RFC 5987：`UTF-8''%E5%8C%97…`。 */
        private fun decodeExtended(v: String): String? {
            val idx = v.indexOf("''")
            if (idx < 0) return null
            val charset = runCatching { charset(v.substring(0, idx)) }.getOrDefault(Charsets.UTF_8)
            return runCatching { java.net.URLDecoder.decode(v.substring(idx + 2).replace("+", "%2B"), charset.name()) }.getOrNull()
        }
    }
}

/**
 * 流式解析 multipart/form-data（远程管理的文件上传，S19「上传」）。一次只把一小块放内存，
 * 上 GB 的视频也能直接写盘。
 */
class MultipartReader(private val input: InputStream, boundary: String) {
    private val delimiter = ("\r\n--$boundary").toByteArray(Charsets.ISO_8859_1)
    private val buf = ByteArray(maxOf(64 * 1024, delimiter.size * 4))
    private var pos = 0
    private var lim = 0
    private var eof = false
    private var finished = false
    private var current: PartStream? = null

    init {
        // 在流前面虚拟一个 CRLF：第一个分隔符 `--boundary` 前面没有换行，这样能用同一个模式匹配
        buf[0] = '\r'.code.toByte(); buf[1] = '\n'.code.toByte(); lim = 2
        // 跳过前导内容，直到第一个分隔符
        PartStream().drain()
    }

    /** 下一段；没有了返回 null。 */
    fun next(): MultipartPart? {
        current?.drain()
        current = null
        if (finished) return null
        if (!fill(2)) { finished = true; return null }
        if (buf[pos] == '-'.code.toByte() && buf[pos + 1] == '-'.code.toByte()) {
            finished = true
            return null
        }
        // 分隔符后到行尾（可能有空白）
        readLine() ?: run { finished = true; return null }
        val headers = HashMap<String, String>()
        while (true) {
            val line = readLine() ?: throw IOException("multipart 头不完整")
            if (line.isEmpty()) break
            val idx = line.indexOf(':')
            if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
        }
        val stream = PartStream()
        current = stream
        return MultipartPart(headers, stream)
    }

    /** 读一行（UTF-8，去掉 CRLF）；流结束返回 null。 */
    private fun readLine(): String? {
        val out = java.io.ByteArrayOutputStream()
        while (true) {
            if (!fill(1)) return if (out.size() == 0) null else out.toString(Charsets.UTF_8.name())
            val b = buf[pos++]
            if (b == '\n'.code.toByte()) break
            if (b != '\r'.code.toByte()) out.write(b.toInt())
            if (out.size() > 16 * 1024) throw IOException("multipart 头过长")
        }
        return out.toString(Charsets.UTF_8.name())
    }

    /** 保证缓冲区里至少有 [min] 个字节（除非流已结束）。 */
    private fun fill(min: Int): Boolean {
        if (lim - pos >= min) return true
        if (pos > 0) {
            System.arraycopy(buf, pos, buf, 0, lim - pos)
            lim -= pos
            pos = 0
        }
        while (lim - pos < min && !eof) {
            val n = input.read(buf, lim, buf.size - lim)
            if (n < 0) eof = true else lim += n
        }
        return lim - pos >= min
    }

    private fun indexOfDelimiter(): Int {
        val last = lim - delimiter.size
        var i = pos
        outer@ while (i <= last) {
            for (j in delimiter.indices) {
                if (buf[i + j] != delimiter[j]) { i++; continue@outer }
            }
            return i
        }
        return -1
    }

    private inner class PartStream : InputStream() {
        private var done = false

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (done) return -1
            if (len == 0) return 0
            fill(delimiter.size)
            val idx = indexOfDelimiter()
            if (idx == pos) {
                pos += delimiter.size
                done = true
                return -1
            }
            val safeEnd = when {
                idx >= 0 -> idx
                eof -> lim
                // 末尾可能是分隔符的前半截，留着等下一批数据
                else -> lim - (delimiter.size - 1)
            }
            if (safeEnd <= pos) {
                if (eof) { done = true; return -1 }
                return 0
            }
            val n = minOf(len, safeEnd - pos)
            System.arraycopy(buf, pos, b, off, n)
            pos += n
            return n
        }

        fun drain() {
            val tmp = ByteArray(8192)
            while (read(tmp, 0, tmp.size) >= 0) { /* 丢弃 */ }
        }
    }

    companion object {
        fun boundary(contentType: String?): String? {
            val ct = contentType ?: return null
            if (!ct.startsWith("multipart/", ignoreCase = true)) return null
            return ct.split(';').map { it.trim() }.firstOrNull { it.startsWith("boundary=", ignoreCase = true) }
                ?.substring(9)?.trim()?.trim('"')?.takeIf { it.isNotEmpty() }
        }
    }
}
