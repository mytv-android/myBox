package com.github.mytv.box.media.smb

import com.github.mytv.box.media.MediaEntry
import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.MediaFileSystem
import com.github.mytv.box.media.MediaFiles
import com.github.mytv.box.media.MediaListing
import com.github.mytv.box.media.MediaPaths
import com.github.mytv.box.media.Playable
import com.github.mytv.box.media.stream.RandomAccessSource
import jcifs.CIFSContext
import jcifs.config.PropertyConfiguration
import jcifs.context.BaseContext
import jcifs.smb.NtlmPasswordAuthenticator
import jcifs.smb.SmbAuthException
import jcifs.smb.SmbException
import jcifs.smb.SmbFile
import jcifs.smb.SmbFileOutputStream
import jcifs.smb.SmbRandomAccessFile
import java.io.Closeable
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.Properties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * SMB1 老设备（路由器 USB、旧 NAS）：设计稿 S16「只支持 SMB1」——用户确认风险后才用这个连接器。
 * 库是 jcifs-ng（LGPL-2.1）；SMB2 起用 [SmbConnector]（smbj）。
 *
 * 445 不通时会按 `jcifs.smb.client.port139.enabled` 回落到 NetBIOS 139；文件名编码按位置设置
 * （旧中文设备常用 GBK）。
 */
class Smb1Connector(
    val location: SmbLocation,
    private val timeoutSeconds: Long = 20,
) : Closeable {
    internal val context: CIFSContext = run {
        val props = Properties().apply {
            setProperty("jcifs.smb.client.enableSMB2", "false")
            setProperty("jcifs.smb.client.minVersion", "SMB1")
            setProperty("jcifs.smb.client.maxVersion", "SMB1")
            setProperty("jcifs.smb.client.port139.enabled", "true")
            setProperty("jcifs.smb.client.dfs.disabled", "true")
            setProperty("jcifs.smb.client.responseTimeout", (timeoutSeconds * 1000).toString())
            setProperty("jcifs.smb.client.connTimeout", (timeoutSeconds * 1000).toString())
            setProperty("jcifs.smb.client.soTimeout", (timeoutSeconds * 1000).toString())
            setProperty("jcifs.netbios.cachePolicy", "0")
            setProperty("jcifs.resolveOrder", "DNS")
            setProperty("jcifs.encoding", location.encoding.ifBlank { "UTF-8" })
        }
        val base = BaseContext(PropertyConfiguration(props))
        if (location.isGuest) base.withAnonymousCredentials()
        else base.withCredentials(NtlmPasswordAuthenticator(location.domain.ifBlank { null }, location.username, location.password))
    }

    /** 服务器根（列共享用）。 */
    internal fun serverUrl(): String = buildString {
        append("smb://").append(location.host)
        if (location.port != SmbLocation.DEFAULT_PORT) append(':').append(location.port)
        append('/')
    }

    /** 位置路径 → jcifs URL；[directory] 时补结尾斜杠。 */
    internal fun urlOf(path: String, directory: Boolean): String {
        val root = location.path.trim('/')
        val full = MediaPaths.normalize("/" + root + "/" + MediaPaths.normalize(path))
        val segments = MediaPaths.segments(full)
        return buildString {
            append("smb://").append(location.host)
            if (location.port != SmbLocation.DEFAULT_PORT) append(':').append(location.port)
            append('/')
            if (location.share.isNotEmpty()) {
                append(encode(location.share))
                if (segments.isNotEmpty()) append('/')
            }
            segments.forEachIndexed { i, s ->
                if (i > 0) append('/')
                append(encode(s))
            }
            if (directory && (segments.isNotEmpty() || location.share.isNotEmpty())) append('/')
        }
    }

    private fun encode(segment: String): String = URLEncoder.encode(segment, "UTF-8").replace("+", "%20")

    internal fun file(path: String, directory: Boolean = false): SmbFile = SmbFile(urlOf(path, directory), context)

    internal fun randomAccess(path: String): SmbRandomAccessFile = SmbRandomAccessFile(
        urlOf(path, directory = false), "r",
        SmbFile.FILE_SHARE_READ or SmbFile.FILE_SHARE_WRITE or SmbFile.FILE_SHARE_DELETE,
        context,
    )

    /** 连接并确认账号可用（登录页在列共享之前调用）。 */
    suspend fun connect(): SmbServerInfo = io {
        val root = if (location.share.isNotEmpty()) file("/", directory = true) else SmbFile(serverUrl(), context)
        try {
            root.exists()
        } catch (e: Exception) {
            throw e.toSmb1Exception()
        }
        SmbServerInfo(
            dialect = "SMB1", isSmb3 = false, encrypted = false, signingRequired = false,
            guest = location.isGuest, serverName = location.host,
            // SMB1 单次读取上限 64 KiB
            maxReadSize = 64 * 1024,
        )
    }

    /** 列出这台设备的共享（管理共享和 IPC$ 过滤掉）。 */
    suspend fun listShares(includeSpace: Boolean = false, includeHidden: Boolean = false): List<SmbShare> = io {
        val shares = try {
            SmbFile(serverUrl(), context).listFiles().map { f ->
                val name = f.name.trimEnd('/')
                SmbShare(
                    name = name,
                    isDisk = f.type == SmbFile.TYPE_SHARE || f.isDirectory,
                    isSpecial = name.endsWith("$") || name.uppercase() in setOf("IPC$", "PRINT$"),
                )
            }
        } catch (e: Exception) {
            throw e.toSmb1Exception()
        }
        shares.filter { includeHidden || (it.isDisk && !it.isSpecial) }
    }

    override fun close() {
        runCatching { context.close() }
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    companion object {
        /** 缓存路径 / 单次读取块（SMB1 协商上限 64 KiB）。 */
        const val MAX_READ_SIZE = 64 * 1024
    }
}

/** 一个 SMB1 共享（或共享里的子目录）作为 [MediaFileSystem]。 */
class Smb1FileSystem(
    override val id: String,
    override val displayName: String,
    private val connector: Smb1Connector,
    private val streamRoute: SmbStreamRoute?,
    private val share: String = connector.location.share,
    private val maxEntries: Int = 2000,
) : MediaFileSystem {

    override suspend fun list(path: String): MediaListing = withContext(Dispatchers.IO) {
        val dir = MediaPaths.normalize(path)
        val files = try {
            connector.file(dir, directory = true).listFiles()
        } catch (e: Exception) {
            throw e.toSmb1Exception()
        }
        val entries = files.asSequence()
            .map { it.name.trimEnd('/') }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
            .map { name ->
                val childPath = MediaPaths.join(dir, name)
                val f = try {
                    connector.file(childPath, directory = false)
                } catch (e: Exception) {
                    return@map MediaEntry(childPath, name, isDirectory = false)
                }
                val isDir = runCatching { f.isDirectory }.getOrDefault(false)
                val attrs = runCatching { f.attributes }.getOrDefault(0)
                MediaEntry(
                    path = childPath, name = name, isDirectory = isDir,
                    size = if (isDir) -1 else runCatching { f.length() }.getOrDefault(-1L),
                    modified = runCatching { f.lastModified() }.getOrNull()?.takeIf { it > 0 },
                    mimeType = if (isDir) null else MediaFiles.mimeType(name),
                    isHidden = name.startsWith('.') || (attrs and ATTR_HIDDEN) != 0,
                )
            }
            .toList()
        MediaListing(dir, entries.take(maxEntries), truncated = entries.size > maxEntries)
    }

    override suspend fun stat(path: String): MediaEntry? = withContext(Dispatchers.IO) {
        val p = MediaPaths.normalize(path)
        try {
            val f = connector.file(p, directory = p == "/")
            if (!f.exists()) return@withContext null
            val isDir = f.isDirectory
            MediaEntry(
                path = p, name = if (p == "/") share else MediaPaths.name(p), isDirectory = isDir,
                size = if (isDir) -1 else f.length(),
                modified = runCatching { f.lastModified() }.getOrNull()?.takeIf { it > 0 },
                mimeType = if (isDir) null else MediaFiles.mimeType(p),
                isHidden = runCatching { (f.attributes and ATTR_HIDDEN) != 0 }.getOrDefault(false),
            )
        } catch (e: SmbException) {
            if (e.ntStatus == STATUS_OBJECT_NAME_NOT_FOUND || e.ntStatus == STATUS_OBJECT_PATH_NOT_FOUND) null
            else throw e.toSmb1Exception()
        }
    }

    override suspend fun playable(path: String): Playable {
        val route = streamRoute ?: throw MediaException("本地服务未启动，无法播放 SMB 文件", MediaErrorKind.Unsupported)
        val p = MediaPaths.normalize(path)
        val name = MediaPaths.name(p)
        val registered = route.register(fileName = name, key = "$id\u0000$share\u0000$p", chunkSize = Smb1Connector.MAX_READ_SIZE) {
            Smb1RandomAccessSource(connector, p)
        }
        return Playable(url = route.urlOf(registered), mimeType = MediaFiles.mimeType(name))
    }

    override suspend fun readBytes(path: String, maxBytes: Long): ByteArray = withContext(Dispatchers.IO) {
        val f = connector.file(MediaPaths.normalize(path), directory = false)
        val length = f.length()
        if (length > maxBytes) throw MediaException("文件过大（${length / 1024} KB）", MediaErrorKind.TooLarge)
        f.openInputStream().use { it.readBytes() }
    }

    override suspend fun readAt(path: String, position: Long, length: Int): ByteArray = withContext(Dispatchers.IO) {
        val p = MediaPaths.normalize(path)
        val total = connector.file(p, directory = false).length()
        if (position >= total || length <= 0) return@withContext ByteArray(0)
        val want = minOf(length.toLong(), total - position).toInt()
        connector.randomAccess(p).use { raf ->
            raf.seek(position)
            val out = ByteArray(want)
            var read = 0
            while (read < want) {
                val n = raf.read(out, read, want - read)
                if (n <= 0) break
                read += n
            }
            if (read == want) out else out.copyOf(read)
        }
    }

    override val supportsWrite: Boolean get() = true

    override suspend fun writeBytes(path: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        SmbFileOutputStream(connector.file(MediaPaths.normalize(path), directory = false)).use { it.write(bytes) }
    }

    override suspend fun delete(path: String) = withContext(Dispatchers.IO) {
        try {
            connector.file(MediaPaths.normalize(path), directory = false).delete()
        } catch (e: Exception) {
            throw e.toSmb1Exception()
        }
    }

    override suspend fun move(from: String, to: String) = withContext(Dispatchers.IO) {
        try {
            val target = connector.file(MediaPaths.normalize(to), directory = false)
            connector.file(MediaPaths.normalize(from), directory = false).renameTo(target)
        } catch (e: Exception) {
            throw e.toSmb1Exception()
        }
    }

    companion object {
        private const val ATTR_HIDDEN = 0x2
        private const val STATUS_OBJECT_NAME_NOT_FOUND = 0xC0000034.toInt()
        private const val STATUS_OBJECT_PATH_NOT_FOUND = 0xC000003A.toInt()
    }
}

/** SMB1 文件的随机读取（本地代理的 Range 请求、拖动进度）。 */
private class Smb1RandomAccessSource(private val connector: Smb1Connector, path: String) : RandomAccessSource {
    private val file = connector.randomAccess(path)
    override val length: Long = file.length()

    override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        file.seek(position)
        val n = file.read(buffer, offset, length)
        return if (n <= 0) -1 else n
    }

    override fun close() {
        runCatching { file.close() }
    }
}

/** jcifs 异常 → 人话（S16「错误提示说人话」）。 */
internal fun Throwable.toSmb1Exception(): MediaException {
    if (this is MediaException) return this
    var t: Throwable? = this
    while (t != null) {
        when (t) {
            is SmbAuthException -> return MediaException("用户名或密码错误", MediaErrorKind.Unauthorized, cause = this)
            is SmbException -> {
                return when (t.ntStatus) {
                    0xC000006D.toInt(), 0xC000006A.toInt(), 0xC0000064.toInt() ->
                        MediaException("用户名或密码错误", MediaErrorKind.Unauthorized, cause = this)
                    0xC0000022.toInt() -> MediaException("没有这个共享的读取权限", MediaErrorKind.Forbidden, cause = this)
                    0xC00000CC.toInt() -> MediaException("共享名不存在", MediaErrorKind.NotFound, cause = this)
                    0xC0000034.toInt(), 0xC000003A.toInt(), 0xC000000F.toInt() ->
                        MediaException("文件或目录不存在", MediaErrorKind.NotFound, cause = this)
                    else -> MediaException("SMB1 错误：${t.message ?: "连接失败"}", MediaErrorKind.Server, cause = this)
                }
            }
            is UnknownHostException -> return MediaException("找不到这台设备（无法解析主机名）", MediaErrorKind.Network, cause = this)
            is ConnectException, is NoRouteToHostException ->
                return MediaException("设备不在线，或 445 / 139 端口都没有开放", MediaErrorKind.Network, cause = this)
            is SocketTimeoutException -> return MediaException("连接超时", MediaErrorKind.Timeout, cause = this)
            is IOException -> return MediaException("读取失败：${t.message ?: "网络中断"}", MediaErrorKind.Network, cause = this)
        }
        t = t.cause
    }
    return MediaException("SMB1 操作失败：${message ?: "未知原因"}", MediaErrorKind.Other, cause = this)
}
