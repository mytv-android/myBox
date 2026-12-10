package com.github.mytv.box.media.smb

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.share.File
import com.github.mytv.box.media.MediaEntry
import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.MediaFileSystem
import com.github.mytv.box.media.MediaFiles
import com.github.mytv.box.media.MediaListing
import com.github.mytv.box.media.MediaPaths
import com.github.mytv.box.media.Playable
import com.github.mytv.box.media.stream.RandomAccessSource
import com.github.mytv.box.media.stream.RangeStreamRoute
import java.util.EnumSet

/**
 * SMB 文件服务的本地路由，前缀 `/smb`。由 app 注册到本地 HTTP 服务（与 `/proxy` 同一个端口）：
 * `localServer.addRoute(smbStreamRoute)`；播放地址形如 `http://127.0.0.1:9978/smb/<令牌>/<文件名>`。
 * 地址里只有随机令牌，账号密码留在进程内的 [SmbConnector] 里。
 */
class SmbStreamRoute(prefix: String = "/smb", capacity: Int = 1024) : RangeStreamRoute(prefix, capacity)

/**
 * 一个 SMB 共享（或共享里的子目录）作为 [MediaFileSystem]。
 * 播放经 [streamRoute] 变成本地 http 地址（支持 Range）；外部播放器与投屏直接可用。
 */
class SmbFileSystem(
    override val id: String,
    override val displayName: String,
    val connector: SmbConnector,
    private val streamRoute: SmbStreamRoute?,
    val share: String = connector.location.share,
    /** 共享内的根目录（位置路径 `/` 对应这里）。 */
    private val root: String = connector.location.path,
    /** 单次列目录的条目上限（S16：超过 2000 项只显示前 2000 项）。 */
    private val maxEntries: Int = 2000,
) : MediaFileSystem {

    init {
        require(share.isNotBlank()) { "SmbFileSystem 需要共享名" }
    }

    /** 位置路径 → smbj 路径（反斜杠、无前导分隔符）。 */
    internal fun smbPath(path: String): String {
        val full = MediaPaths.normalize(root.trim('/') + "/" + MediaPaths.normalize(path))
        return full.trim('/').replace('/', '\\')
    }

    override suspend fun list(path: String): MediaListing {
        val dir = MediaPaths.normalize(path)
        val infos = connector.withShare(share) { it.list(smbPath(dir)) }
        val entries = infos.asSequence()
            .filter { it.fileName != "." && it.fileName != ".." }
            .map { info ->
                val attrs = info.fileAttributes
                val isDir = attrs and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L
                MediaEntry(
                    path = MediaPaths.join(dir, info.fileName),
                    name = info.fileName,
                    isDirectory = isDir,
                    size = if (isDir) -1 else info.endOfFile,
                    modified = runCatching { info.lastWriteTime.toEpochMillis() }.getOrNull()?.takeIf { it > 0 },
                    mimeType = if (isDir) null else MediaFiles.mimeType(info.fileName),
                    isHidden = info.fileName.startsWith('.') || attrs and FileAttributes.FILE_ATTRIBUTE_HIDDEN.value != 0L,
                )
            }
            .toList()
        return MediaListing(dir, entries.take(maxEntries), truncated = entries.size > maxEntries)
    }

    override suspend fun stat(path: String): MediaEntry? {
        val p = MediaPaths.normalize(path)
        return try {
            connector.withShare(share) { s ->
                val info = s.getFileInformation(smbPath(p))
                val isDir = info.standardInformation.isDirectory
                val name = if (p == "/") share else MediaPaths.name(p)
                MediaEntry(
                    path = p,
                    name = name,
                    isDirectory = isDir,
                    size = if (isDir) -1 else info.standardInformation.endOfFile,
                    modified = runCatching { info.basicInformation.lastWriteTime.toEpochMillis() }.getOrNull()?.takeIf { it > 0 },
                    mimeType = if (isDir) null else MediaFiles.mimeType(name),
                    isHidden = info.basicInformation.fileAttributes and FileAttributes.FILE_ATTRIBUTE_HIDDEN.value != 0L,
                )
            }
        } catch (e: MediaException) {
            if (e.kind == MediaErrorKind.NotFound) null else throw e
        }
    }

    override suspend fun playable(path: String): Playable {
        val route = streamRoute ?: throw MediaException("本地服务未启动，无法播放 SMB 文件", MediaErrorKind.Unsupported)
        val p = MediaPaths.normalize(path)
        val name = MediaPaths.name(p)
        val chunk = runCatching { connector.maxReadSize }.getOrDefault(1 shl 20)
        val registered = route.register(fileName = name, key = "$id\u0000$share\u0000${smbPath(p)}", chunkSize = chunk) {
            SmbRandomAccessSource(connector, share, smbPath(p))
        }
        return Playable(url = route.urlOf(registered), mimeType = MediaFiles.mimeType(name))
    }

    override suspend fun readBytes(path: String, maxBytes: Long): ByteArray = connector.withShare(share) { s ->
        openRead(s, smbPath(path)).use { file ->
            val length = file.fileInformation.standardInformation.endOfFile
            if (length > maxBytes) throw MediaException("文件过大（${length / 1024} KB）", MediaErrorKind.TooLarge)
            val out = ByteArray(length.toInt())
            var pos = 0
            while (pos < out.size) {
                val n = file.read(out, pos.toLong(), pos, out.size - pos)
                if (n <= 0) break
                pos += n
            }
            if (pos == out.size) out else out.copyOf(pos)
        }
    }

    /** 分段读取（S21 文件指纹取头尾各 64 KB）。 */
    override suspend fun readAt(path: String, position: Long, length: Int): ByteArray = connector.withShare(share) { s ->
        openRead(s, smbPath(path)).use { file ->
            val total = file.fileInformation.standardInformation.endOfFile
            if (position >= total || length <= 0) return@withShare ByteArray(0)
            val want = minOf(length.toLong(), total - position).toInt()
            val out = ByteArray(want)
            var read = 0
            while (read < want) {
                val n = file.read(out, position + read, read, want - read)
                if (n <= 0) break
                read += n
            }
            if (read == want) out else out.copyOf(read)
        }
    }

    override val supportsWrite: Boolean get() = true

    override suspend fun writeBytes(path: String, bytes: ByteArray) {
        connector.withShare(share) { s ->
            s.openFile(
                smbPath(path),
                EnumSet.of(AccessMask.GENERIC_WRITE),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OVERWRITE_IF,
                null,
            ).use { it.write(bytes, 0L) }
        }
    }

    override suspend fun delete(path: String) {
        connector.withShare(share) { it.rm(smbPath(path)) }
    }

    override suspend fun move(from: String, to: String) {
        connector.withShare(share) { s ->
            s.open(
                smbPath(from),
                EnumSet.of(AccessMask.DELETE, AccessMask.GENERIC_READ),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN,
                null,
            ).use { it.rename(smbPath(to), true) }
        }
    }

    companion object {
        internal fun openRead(share: com.hierynomus.smbj.share.DiskShare, path: String): File = share.openFile(
            path,
            EnumSet.of(AccessMask.GENERIC_READ),
            null,
            SMB2ShareAccess.ALL, // 不锁文件：别的设备同时在播也能读
            SMB2CreateDisposition.FILE_OPEN,
            null,
        )
    }
}

/**
 * 一个打开的 SMB 文件；读失败（NAS 休眠、Wi-Fi 切换）时重连并从同一位置继续，最多 3 次、共约 10 秒内
 * （S16「断线续读」）。
 */
internal class SmbRandomAccessSource(
    private val connector: SmbConnector,
    private val share: String,
    private val path: String,
) : RandomAccessSource {
    private var generation = connector.currentGeneration
    private var file: File = connector.withShareBlocking(share) { SmbFileSystem.openRead(it, path) }

    override val length: Long = connector.withRetry { file.fileInformation.standardInformation.endOfFile }

    override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        var attempt = 0
        while (true) {
            try {
                return file.read(buffer, position, offset, length)
            } catch (e: Exception) {
                if (attempt >= 3 || !SmbConnector.isConnectionError(e)) throw e.toSmbException()
                attempt++
                Thread.sleep(1000L * attempt)
                runCatching { file.closeNoWait() }
                connector.resetIf(generation)
                generation = connector.currentGeneration
                file = connector.withShareBlocking(share) { SmbFileSystem.openRead(it, path) }
            }
        }
    }

    override fun close() {
        runCatching { file.close() }
    }
}
