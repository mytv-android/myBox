package com.github.mytv.box.media.stream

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
 * 每次向底层要 [chunkSize] 字节（SMB 按协商到的最大读取块），并**预读下一块**：
 * 消费者在用当前块时，后台线程把下一块读进另一个缓冲区，4K 原盘在千兆局域网上不会卡在读取上（S16「高码率」）。
 *
 * 底层 [RandomAccessSource] 只要求「单线程顺序调用」：预读始终在同一个后台线程里串行执行，
 * 消费者只交换缓冲区，不直接并发读底层。
 */
class RangeInputStream(
    private val source: RandomAccessSource,
    start: Long,
    private val endInclusive: Long,
    chunkSize: Int = 1 shl 20,
) : InputStream() {
    private val chunkSize = chunkSize.coerceIn(4096, 8 shl 20)

    /** 下一个要读的位置（已交给预读但还没交给消费者的也算在内）。 */
    private var readPos = start

    /** 当前块。 */
    private var current = ByteArray(this.chunkSize)
    private var chunkLen = 0
    private var chunkPos = 0

    /** 预读中的块。 */
    private var pendingBuffer = ByteArray(this.chunkSize)
    private var pending: java.util.concurrent.Future<Int>? = null
    private val prefetcher = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "range-prefetch").apply { isDaemon = true }
    }

    private var closed = false

    /** 在后台读「下一块」；同一时间只有一个预读任务。 */
    private fun prefetch() {
        if (closed || pending != null || readPos > endInclusive) return
        val pos = readPos
        val want = minOf(chunkSize.toLong(), endInclusive - pos + 1).toInt()
        val buffer = pendingBuffer
        pending = prefetcher.submit<Int> {
            var n = source.read(pos, buffer, 0, want)
            // 底层偶尔返回 0（SMB 读到边界），再读一次
            if (n == 0) n = source.read(pos, buffer, 0, want)
            n
        }
    }

    /** 把预读好的块变成当前块；没有预读时同步读一次。 */
    private fun fill(): Boolean {
        if (chunkPos < chunkLen) return true
        if (readPos > endInclusive && pending == null) return false
        val task = pending
        val n: Int = try {
            if (task != null) {
                task.get()
            } else {
                val want = minOf(chunkSize.toLong(), endInclusive - readPos + 1).toInt()
                var r = source.read(readPos, pendingBuffer, 0, want)
                if (r == 0) r = source.read(readPos, pendingBuffer, 0, want)
                r
            }
        } catch (e: java.util.concurrent.ExecutionException) {
            (e.cause as? IOException)?.let { throw it }
            throw IOException(e.cause?.message ?: "读取失败", e.cause)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("读取被中断", e)
        } finally {
            pending = null
        }
        if (n <= 0) return false
        // 交换缓冲：预读好的那块成为当前块，旧块留给下一次预读复用
        val swap = current
        current = pendingBuffer
        pendingBuffer = swap
        chunkLen = n
        chunkPos = 0
        readPos += n
        prefetch()
        return true
    }

    override fun read(): Int {
        if (chunkPos >= chunkLen && !fill()) return -1
        return current[chunkPos++].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (closed) throw IOException("流已关闭")
        if (chunkPos >= chunkLen && !fill()) return -1
        val n = minOf(len, chunkLen - chunkPos)
        System.arraycopy(current, chunkPos, b, off, n)
        chunkPos += n
        return n
    }

    override fun available(): Int = chunkLen - chunkPos

    override fun close() {
        if (closed) return
        closed = true
        pending?.cancel(true)
        pending = null
        prefetcher.shutdownNow()
        source.close()
    }
}
