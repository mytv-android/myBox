package com.mytv.box.media.stream

import java.io.Closeable
import java.io.IOException
import java.io.InputStream

/** 可随机读取的文件（SMB 文件、测试里的字节数组）。实现需线程安全地支持「单线程顺序调用」即可。 */
interface RandomAccessSource : Closeable {
    /** 文件总长度（字节）。 */
    val length: Long

    /** 从 [position] 读最多 [length] 字节到 [buffer]；返回读到的字节数，文件尾返回 -1。 */
    @Throws(IOException::class)
    fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int
}

/** 打开一个 [RandomAccessSource]；每个 HTTP 请求打开一次、响应写完后关闭。 */
fun interface RandomAccessOpener {
    @Throws(IOException::class)
    fun open(): RandomAccessSource
}

/** 内存里的字节数组（测试、小文件）。 */
class ByteArraySource(private val bytes: ByteArray) : RandomAccessSource {
    override val length: Long get() = bytes.size.toLong()

    override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        if (position >= bytes.size) return -1
        val n = minOf(length.toLong(), bytes.size - position).toInt()
        System.arraycopy(bytes, position.toInt(), buffer, offset, n)
        return n
    }

    override fun close() {}
}

/**
 * 把 [source] 的 `[start, endInclusive]` 变成 InputStream；关闭流时关闭 [source]。
 * 每次向底层要 [chunkSize] 字节（SMB 按协商到的最大读取块）。
 */
class RangeInputStream(
    private val source: RandomAccessSource,
    start: Long,
    private val endInclusive: Long,
    private val chunkSize: Int = 1 shl 20,
) : InputStream() {
    private var position = start
    private val chunk = ByteArray(chunkSize.coerceIn(4096, 8 shl 20))
    private var chunkLen = 0
    private var chunkPos = 0
    private var closed = false

    private fun fill(): Boolean {
        if (position > endInclusive) return false
        val want = minOf(chunk.size.toLong(), endInclusive - position + 1).toInt()
        var n = source.read(position, chunk, 0, want)
        // 底层偶尔返回 0（SMB 读到边界），再读一次
        if (n == 0) n = source.read(position, chunk, 0, want)
        if (n <= 0) return false
        position += n
        chunkLen = n
        chunkPos = 0
        return true
    }

    override fun read(): Int {
        if (chunkPos >= chunkLen && !fill()) return -1
        return chunk[chunkPos++].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (closed) throw IOException("流已关闭")
        if (chunkPos >= chunkLen && !fill()) return -1
        val n = minOf(len, chunkLen - chunkPos)
        System.arraycopy(chunk, chunkPos, b, off, n)
        chunkPos += n
        return n
    }

    override fun available(): Int = chunkLen - chunkPos

    override fun close() {
        if (closed) return
        closed = true
        source.close()
    }
}
