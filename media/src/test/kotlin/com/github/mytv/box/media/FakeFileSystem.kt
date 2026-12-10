package com.github.mytv.box.media

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** 内存里的文件系统：目录由文件路径推出来。测试刮削用。 */
class FakeFileSystem(override val id: String = "nas", override val supportsWrite: Boolean = true) : MediaFileSystem {
    class File(val size: Long, val modified: Long, val content: ByteArray?)

    val files = ConcurrentHashMap<String, File>()
    val listCalls = AtomicInteger()

    /** 列目录时让这些目录失败（模拟掉线）。 */
    val failing = ConcurrentHashMap.newKeySet<String>()

    override val displayName: String = "测试 NAS"

    fun add(path: String, size: Long = 1_000_000_000L, modified: Long = 1_700_000_000_000L, content: ByteArray? = null) {
        files[MediaPaths.normalize(path)] = File(content?.size?.toLong() ?: size, modified, content)
    }

    fun addText(path: String, text: String) = add(path, content = text.toByteArray(Charsets.UTF_8))

    fun text(path: String): String? = files[MediaPaths.normalize(path)]?.content?.toString(Charsets.UTF_8)

    override suspend fun list(path: String): MediaListing {
        listCalls.incrementAndGet()
        val dir = MediaPaths.normalize(path)
        if (dir in failing) throw MediaException("设备不在线", MediaErrorKind.Network)
        val depth = MediaPaths.segments(dir).size
        val children = LinkedHashMap<String, MediaEntry>()
        for ((p, f) in files.entries.sortedBy { it.key }) {
            if (p == dir || !MediaPaths.isUnder(p, dir)) continue
            val rest = MediaPaths.segments(p).drop(depth)
            val child = MediaPaths.join(dir, rest[0])
            if (rest.size == 1) children[child] = MediaEntry(child, rest[0], false, f.size, f.modified)
            else children.putIfAbsent(child, MediaEntry(child, rest[0], true))
        }
        if (children.isEmpty() && dir != "/") throw MediaException("目录不存在", MediaErrorKind.NotFound)
        return MediaListing(dir, children.values.toList())
    }

    override suspend fun stat(path: String): MediaEntry? {
        val p = MediaPaths.normalize(path)
        files[p]?.let { return MediaEntry(p, MediaPaths.name(p), false, it.size, it.modified) }
        return if (files.keys.any { MediaPaths.isUnder(it, p) }) MediaEntry(p, MediaPaths.name(p), true) else null
    }

    override suspend fun playable(path: String): Playable = Playable("file://$path")

    override suspend fun readBytes(path: String, maxBytes: Long): ByteArray =
        files[MediaPaths.normalize(path)]?.content ?: throw MediaException("文件不存在", MediaErrorKind.NotFound)

    override suspend fun writeBytes(path: String, bytes: ByteArray) {
        if (!supportsWrite) throw MediaException("只读", MediaErrorKind.Unsupported)
        files[MediaPaths.normalize(path)] = File(bytes.size.toLong(), System.currentTimeMillis(), bytes)
    }

    override suspend fun delete(path: String) {
        files.remove(MediaPaths.normalize(path))
    }
}
