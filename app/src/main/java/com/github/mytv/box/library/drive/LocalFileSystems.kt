package com.github.mytv.box.library.drive

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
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
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 本机文件经本地服务变成 http 地址（`/local/<令牌>/<文件名>`）：播放器只认 http，外部播放器、投屏也能用。 */
class LocalStreamRoute : RangeStreamRoute("/local")

/** content:// 文件的随机读取（播放、拖动进度）。 */
class ContentRandomAccessSource(resolver: ContentResolver, uri: Uri) : RandomAccessSource {
    private val pfd = resolver.openFileDescriptor(uri, "r") ?: throw IOException("打不开 $uri")
    private val stream = FileInputStream(pfd.fileDescriptor)
    private val channel = stream.channel
    override val length: Long = pfd.statSize.takeIf { it >= 0 } ?: runCatching { channel.size() }.getOrDefault(-1L)

    override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        if (this.length in 0..position) return -1
        val n = channel.read(ByteBuffer.wrap(buffer, offset, length), position)
        return if (n <= 0) -1 else n
    }

    override fun close() {
        runCatching { channel.close() }
        runCatching { stream.close() }
        runCatching { pfd.close() }
    }
}

private fun readLimited(resolver: ContentResolver, uri: Uri, maxBytes: Long): ByteArray {
    val input = resolver.openInputStream(uri) ?: throw MediaException("打不开文件", MediaErrorKind.NotFound)
    input.use {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = it.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) throw MediaException("文件太大", MediaErrorKind.TooLarge)
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}

private inline fun <T> mapErrors(block: () -> T): T = try {
    block()
} catch (e: MediaException) {
    throw e
} catch (e: SecurityException) {
    throw MediaException("没有访问这个文件夹的权限，请重新选择文件夹", MediaErrorKind.Forbidden, cause = e)
} catch (e: FileNotFoundException) {
    throw MediaException("文件或目录不存在", MediaErrorKind.NotFound, cause = e)
} catch (e: IllegalArgumentException) {
    throw MediaException("文件或目录不存在", MediaErrorKind.NotFound, cause = e)
} catch (e: IOException) {
    throw MediaException(e.message ?: "读取失败", MediaErrorKind.Other, cause = e)
}

/**
 * 系统文件选择器授权的文件夹（SAF 文档树）。路径按显示名拼（`/电影/北纬零度.mkv`），
 * 内部缓存路径 → documentId；重启后按路径逐级列目录找回来。支持新建、删除、改名、移动。
 */
class SafFileSystem(
    override val id: String,
    override val displayName: String,
    context: Context,
    private val treeUri: Uri,
    private val route: RangeStreamRoute,
) : MediaFileSystem {
    private val resolver = context.applicationContext.contentResolver
    private val rootDocId: String = DocumentsContract.getTreeDocumentId(treeUri)
    private val docIds = ConcurrentHashMap<String, String>().apply { put("/", rootDocId) }

    private data class Child(val docId: String, val name: String, val mime: String?, val size: Long, val modified: Long?)

    private fun children(docId: String): List<Child> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val result = mutableListOf<Child>()
        resolver.query(uri, projection, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                result += Child(
                    docId = c.getString(0),
                    name = c.getString(1) ?: continue,
                    mime = c.getString(2),
                    size = if (c.isNull(3)) -1 else c.getLong(3),
                    modified = if (c.isNull(4)) null else c.getLong(4).takeIf { it > 0 },
                )
            }
        } ?: throw MediaException("无法读取这个文件夹", MediaErrorKind.Forbidden)
        return result
    }

    private fun Child.isDir() = mime == DocumentsContract.Document.MIME_TYPE_DIR

    private fun docIdOf(path: String): String? {
        val p = MediaPaths.normalize(path)
        docIds[p]?.let { return it }
        var current = rootDocId
        var currentPath = "/"
        for (segment in MediaPaths.segments(p)) {
            val next = MediaPaths.join(currentPath, segment)
            val cached = docIds[next]
            current = cached ?: children(current).also { list ->
                list.forEach { docIds[MediaPaths.join(currentPath, it.name)] = it.docId }
            }.firstOrNull { it.name == segment }?.docId ?: return null
            currentPath = next
        }
        return current
    }

    private fun docUri(docId: String) = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)

    private fun requireDoc(path: String): String = docIdOf(path) ?: throw MediaException("文件或目录不存在", MediaErrorKind.NotFound)

    override suspend fun list(path: String): MediaListing = withContext(Dispatchers.IO) {
        mapErrors {
            val p = MediaPaths.normalize(path)
            val entries = children(requireDoc(p)).map { c ->
                val childPath = MediaPaths.join(p, c.name)
                docIds[childPath] = c.docId
                MediaEntry(childPath, c.name, c.isDir(), if (c.isDir()) -1 else c.size, c.modified, if (c.isDir()) null else c.mime, isHidden = c.name.startsWith("."))
            }
            MediaListing(p, entries)
        }
    }

    override suspend fun stat(path: String): MediaEntry? = withContext(Dispatchers.IO) {
        mapErrors {
            val p = MediaPaths.normalize(path)
            if (p == "/") return@mapErrors MediaEntry("/", displayName, true)
            val parent = docIdOf(MediaPaths.parent(p)) ?: return@mapErrors null
            children(parent).firstOrNull { it.name == MediaPaths.name(p) }?.let { c ->
                docIds[p] = c.docId
                MediaEntry(p, c.name, c.isDir(), if (c.isDir()) -1 else c.size, c.modified, c.mime)
            }
        }
    }

    override suspend fun playable(path: String): Playable = withContext(Dispatchers.IO) {
        mapErrors {
            val p = MediaPaths.normalize(path)
            val uri = docUri(requireDoc(p))
            val name = MediaPaths.name(p)
            val registered = route.register(fileName = name, key = "$id\u0000$p") { ContentRandomAccessSource(resolver, uri) }
            Playable(url = route.urlOf(registered), mimeType = MediaFiles.mimeType(name))
        }
    }

    override suspend fun readBytes(path: String, maxBytes: Long): ByteArray = withContext(Dispatchers.IO) {
        mapErrors { readLimited(resolver, docUri(requireDoc(path)), maxBytes) }
    }

    override suspend fun readAt(path: String, position: Long, length: Int): ByteArray = withContext(Dispatchers.IO) {
        mapErrors {
            if (position < 0 || length <= 0) return@mapErrors ByteArray(0)
            ContentRandomAccessSource(resolver, docUri(requireDoc(path))).use { source ->
                if (source.length >= 0 && position >= source.length) return@use ByteArray(0)
                val want = if (source.length > 0) minOf(length.toLong(), source.length - position).toInt() else length
                val out = ByteArray(want)
                val n = source.read(position, out, 0, want)
                if (n <= 0) ByteArray(0) else if (n == want) out else out.copyOf(n)
            }
        }
    }

    override val supportsWrite: Boolean get() = true

    override suspend fun writeBytes(path: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        mapErrors {
            val p = MediaPaths.normalize(path)
            val existing = docIdOf(p)
            val uri = if (existing != null) {
                docUri(existing)
            } else {
                val parent = requireDoc(MediaPaths.parent(p))
                val name = MediaPaths.name(p)
                val mime = MediaFiles.mimeType(name) ?: "application/octet-stream"
                DocumentsContract.createDocument(resolver, docUri(parent), mime, name)
                    ?.also { docIds[p] = DocumentsContract.getDocumentId(it) }
                    ?: throw MediaException("不能在这里新建文件", MediaErrorKind.Forbidden)
            }
            (resolver.openOutputStream(uri, "wt") ?: throw MediaException("不能写入", MediaErrorKind.Forbidden)).use { it.write(bytes) }
        }
    }

    override suspend fun delete(path: String) = withContext(Dispatchers.IO) {
        mapErrors {
            val p = MediaPaths.normalize(path)
            if (!DocumentsContract.deleteDocument(resolver, docUri(requireDoc(p)))) throw MediaException("删除失败", MediaErrorKind.Other)
            docIds.keys.filter { it == p || it.startsWith("$p/") }.forEach(docIds::remove)
        }
    }

    override suspend fun move(from: String, to: String) = withContext(Dispatchers.IO) {
        mapErrors {
            val src = MediaPaths.normalize(from)
            val dst = MediaPaths.normalize(to)
            var uri = docUri(requireDoc(src))
            if (MediaPaths.parent(src) != MediaPaths.parent(dst)) {
                val sourceParent = docUri(requireDoc(MediaPaths.parent(src)))
                val targetParent = docUri(requireDoc(MediaPaths.parent(dst)))
                uri = DocumentsContract.moveDocument(resolver, uri, sourceParent, targetParent)
                    ?: throw MediaException("这个文件夹不支持移动", MediaErrorKind.Unsupported)
            }
            if (MediaPaths.name(src) != MediaPaths.name(dst)) {
                uri = DocumentsContract.renameDocument(resolver, uri, MediaPaths.name(dst))
                    ?: throw MediaException("改名失败", MediaErrorKind.Other)
            }
            docIds.keys.filter { it == src || it.startsWith("$src/") }.forEach(docIds::remove)
            docIds[dst] = DocumentsContract.getDocumentId(uri)
        }
    }
}

// S16：手机存储默认只列常见媒体目录；其余视频放在「浏览全部」里。
private const val ALL_MARKER = "#all"
private const val ALL_BUCKETS_PATH = "/#all"

private val COMMON_BUCKETS = setOf(
    "movies", "movie", "download", "downloads", "dcim", "camera", "video", "videos", "pictures",
    "screenshot", "screenshots", "screenrecord", "weixin", "wechat", "micromsg", "tencent", "telegram",
    "qq", "bilibili", "douyin",
    "电影", "下载", "相机", "视频", "相册", "照片", "微信", "腾讯", "录屏", "抖音", "快手",
)

private fun isCommonBucket(name: String): Boolean {
    val n = name.lowercase().replace(" ", "")
    if (n.isEmpty()) return false
    return COMMON_BUCKETS.any { n == it || (it.length >= 4 && n.contains(it)) }
}

/** 手机存储的概览（S16「显示视频数量和存储占用」）。 */
data class MediaStoreSummary(
    val count: Int,
    /** 视频文件总大小。 */
    val videoBytes: Long,
    /** 设备存储总容量、剩余容量（StatFs；取不到为 -1）。 */
    val totalBytes: Long,
    val freeBytes: Long,
    /** 视频最多的文件夹（Movies、Download……）。 */
    val buckets: List<String>,
)

/**
 * 手机存储里的全部视频（MediaStore）：根目录按所在文件夹（Movies、Download、Camera……）分组，
 * 第二层是视频。只读；字幕、NFO 这些不是媒体文件，MediaStore 看不到。
 *
 * S16：默认只列常见媒体目录，其余放在「浏览全部」里；并给出视频数量与占用 / 容量。
 */
class MediaStoreFileSystem(
    override val id: String,
    override val displayName: String,
    private val context: Context,
    private val route: RangeStreamRoute,
) : MediaFileSystem {
    private val resolver = context.applicationContext.contentResolver
    private val collection: Uri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI

    private data class Video(val id: Long, val bucket: String, val name: String, val size: Long, val modified: Long?, val mime: String?)

    private fun checkPermission() {
        if (!hasPermission(context)) throw MediaException("需要「照片和视频」权限才能列出手机里的视频", MediaErrorKind.Forbidden)
    }

    private fun query(selection: String? = null, args: Array<String>? = null): List<Video> {
        checkPermission()
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_MODIFIED,
            MediaStore.Video.Media.MIME_TYPE,
        )
        val result = mutableListOf<Video>()
        resolver.query(collection, projection, selection, args, null)?.use { c ->
            while (c.moveToNext()) {
                result += Video(
                    id = c.getLong(0),
                    bucket = c.getString(1)?.takeIf(String::isNotBlank) ?: "其他",
                    name = c.getString(2) ?: continue,
                    size = if (c.isNull(3)) -1 else c.getLong(3),
                    modified = if (c.isNull(4)) null else c.getLong(4) * 1000,
                    mime = c.getString(5),
                )
            }
        }
        return result
    }

    private fun byPath(path: String): Video? {
        val segments = MediaPaths.segments(path)
        if (segments.size != 2) return null
        return query("${MediaStore.Video.Media.DISPLAY_NAME} = ?", arrayOf(segments[1])).firstOrNull { it.bucket == segments[0] }
    }

    /** 位置列表上的说明：视频总数、占用容量和最多的几个文件夹（S16「23 个视频，占用 / 容量」）。 */
    suspend fun summary(): MediaStoreSummary = withContext(Dispatchers.IO) {
        val all = runCatching { query() }.getOrDefault(emptyList())
        val common = all.filter { isCommonBucket(it.bucket) }
        val buckets = (if (common.isNotEmpty()) common else all)
            .groupingBy { it.bucket }.eachCount().entries.sortedByDescending { it.value }.take(2).map { it.key }
        val videoBytes = all.sumOf { if (it.size > 0) it.size else 0L }
        val stat = runCatching { android.os.StatFs(android.os.Environment.getExternalStorageDirectory().absolutePath) }.getOrNull()
        MediaStoreSummary(
            count = all.size,
            videoBytes = videoBytes,
            totalBytes = stat?.totalBytes ?: -1,
            freeBytes = stat?.availableBytes ?: -1,
            buckets = buckets,
        )
    }

    override suspend fun list(path: String): MediaListing = withContext(Dispatchers.IO) {
        mapErrors {
            val p = MediaPaths.normalize(path)
            val segments = MediaPaths.segments(p)
            val entries = when {
                segments.isEmpty() -> {
                    val grouped = query().groupBy { it.bucket }
                    val common = grouped.filterKeys { isCommonBucket(it) }
                    val list = common.map { (bucket, videos) -> bucketEntry(bucket, videos) }.toMutableList()
                    // 只默认列出常见目录（Movies、Download……），但始终保留「浏览全部」入口：
                    // virtual = 只是浏览入口，不是真实目录；刮削遍历时跳过，避免把非常见目录也扫进来
                    list += MediaEntry(
                        ALL_BUCKETS_PATH,
                        "浏览全部",
                        true,
                        extra = mapOf("count" to grouped.values.sumOf { it.size }.toString(), "virtual" to "1"),
                    )
                    list
                }
                segments.size == 1 && segments[0] == ALL_MARKER -> query().groupBy { it.bucket }
                    .map { (bucket, videos) -> bucketEntry(bucket, videos) }
                segments.size == 1 -> query("${MediaStore.Video.Media.BUCKET_DISPLAY_NAME} = ?", arrayOf(segments[0])).map { v ->
                    MediaEntry(MediaPaths.join(p, v.name), v.name, false, v.size, v.modified, v.mime)
                }
                else -> throw MediaException("文件或目录不存在", MediaErrorKind.NotFound)
            }
            MediaListing(p, entries)
        }
    }

    private fun bucketEntry(bucket: String, videos: List<Video>) =
        MediaEntry("/$bucket", bucket, true, modified = videos.maxOfOrNull { it.modified ?: 0 }, extra = mapOf("count" to videos.size.toString()))

    override suspend fun stat(path: String): MediaEntry? = withContext(Dispatchers.IO) {
        val p = MediaPaths.normalize(path)
        when (MediaPaths.segments(p).size) {
            0 -> MediaEntry("/", displayName, true)
            1 -> MediaEntry(
                p,
                if (MediaPaths.name(p) == ALL_MARKER) "浏览全部" else MediaPaths.name(p),
                true,
                extra = if (MediaPaths.name(p) == ALL_MARKER) mapOf("virtual" to "1") else emptyMap(),
            )
            else -> byPath(p)?.let { MediaEntry(p, it.name, false, it.size, it.modified, it.mime) }
        }
    }

    override suspend fun playable(path: String): Playable = withContext(Dispatchers.IO) {
        mapErrors {
            val p = MediaPaths.normalize(path)
            val video = byPath(p) ?: throw MediaException("视频不存在", MediaErrorKind.NotFound)
            val uri = ContentUris.withAppendedId(collection, video.id)
            val registered = route.register(fileName = video.name, key = "$id\u0000$p") { ContentRandomAccessSource(resolver, uri) }
            Playable(url = route.urlOf(registered), mimeType = video.mime ?: MediaFiles.mimeType(video.name))
        }
    }

    override suspend fun readBytes(path: String, maxBytes: Long): ByteArray = withContext(Dispatchers.IO) {
        mapErrors {
            val video = byPath(path) ?: throw MediaException("文件不存在", MediaErrorKind.NotFound)
            readLimited(resolver, ContentUris.withAppendedId(collection, video.id), maxBytes)
        }
    }

    override suspend fun readAt(path: String, position: Long, length: Int): ByteArray = withContext(Dispatchers.IO) {
        mapErrors {
            if (position < 0 || length <= 0) return@mapErrors ByteArray(0)
            val video = byPath(path) ?: throw MediaException("文件不存在", MediaErrorKind.NotFound)
            ContentRandomAccessSource(resolver, ContentUris.withAppendedId(collection, video.id)).use { source ->
                if (source.length >= 0 && position >= source.length) return@use ByteArray(0)
                val want = if (source.length > 0) minOf(length.toLong(), source.length - position).toInt() else length
                val out = ByteArray(want)
                val n = source.read(position, out, 0, want)
                if (n <= 0) ByteArray(0) else if (n == want) out else out.copyOf(n)
            }
        }
    }

    companion object {
        val permission: String
            get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE

        /** 要申请的权限：Android 14 起连同「只选部分」一起申请，系统才会给出部分授权的选项。 */
        val permissions: Array<String>
            get() = if (Build.VERSION.SDK_INT >= 34) arrayOf(permission, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) else arrayOf(permission)

        fun hasPermission(context: Context): Boolean {
            if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) return true
            // Android 14 起用户可以只授权部分照片和视频
            return Build.VERSION.SDK_INT >= 34 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
        }
    }
}

// ============================================================================================ csp_Local

/** 普通 `java.io.File` 的随机读取（csp_Local 的 file:// 目录；本地代理的 Range 请求）。 */
class FileRandomAccessSource(file: java.io.File) : RandomAccessSource {
    private val stream = FileInputStream(file)
    private val channel = stream.channel
    override val length: Long = file.length()

    override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        if (this.length in 0..position) return -1
        val n = channel.read(ByteBuffer.wrap(buffer, offset, length), position)
        return if (n <= 0) -1 else n
    }

    override fun close() {
        runCatching { channel.close() }
        runCatching { stream.close() }
    }
}

/**
 * 配置里 `csp_Local` 带来的本机目录（S16「本机：csp_Local，file:// 直接播放」）。
 * 直接读底层文件；SAF 授权之外的位置可能需要「所有文件访问」权限，失败时给出人话。
 */
class LocalFileSystem(
    override val id: String,
    override val displayName: String,
    private val root: java.io.File,
    private val route: RangeStreamRoute,
) : MediaFileSystem {

    private fun resolve(path: String): java.io.File {
        val p = MediaPaths.normalize(path)
        var f = root
        for (s in MediaPaths.segments(p)) f = java.io.File(f, s)
        return f
    }

    private fun entry(path: String, f: java.io.File): MediaEntry {
        val isDir = f.isDirectory
        return MediaEntry(
            path = path, name = if (path == "/") displayName else f.name, isDirectory = isDir,
            size = if (isDir) -1 else f.length(),
            modified = f.lastModified().takeIf { it > 0 },
            mimeType = if (isDir) null else MediaFiles.mimeType(f.name),
            isHidden = f.name.startsWith('.'),
        )
    }

    override suspend fun list(path: String): MediaListing = withContext(Dispatchers.IO) {
        mapErrors {
            val dir = MediaPaths.normalize(path)
            val f = resolve(dir)
            if (!f.isDirectory) throw MediaException("不是文件夹", MediaErrorKind.NotFound)
            val files = f.listFiles()?.sortedBy { it.name.lowercase() }.orEmpty()
            MediaListing(dir, files.take(2000).map { entry(MediaPaths.join(dir, it.name), it) }, truncated = files.size > 2000)
        }
    }

    override suspend fun stat(path: String): MediaEntry? = withContext(Dispatchers.IO) {
        mapErrors {
            val p = MediaPaths.normalize(path)
            val f = resolve(p)
            if (!f.exists()) null else entry(p, f)
        }
    }

    override suspend fun playable(path: String): Playable = withContext(Dispatchers.IO) {
        mapErrors {
            val p = MediaPaths.normalize(path)
            val f = resolve(p)
            if (!f.isFile) throw MediaException("文件不存在", MediaErrorKind.NotFound)
            val registered = route.register(fileName = f.name, key = "$id\u0000$p") { FileRandomAccessSource(f) }
            Playable(url = route.urlOf(registered), mimeType = MediaFiles.mimeType(f.name))
        }
    }

    override suspend fun readBytes(path: String, maxBytes: Long): ByteArray = withContext(Dispatchers.IO) {
        mapErrors {
            val f = resolve(path)
            if (f.length() > maxBytes) throw MediaException("文件过大", MediaErrorKind.TooLarge)
            f.readBytes()
        }
    }

    override suspend fun readAt(path: String, position: Long, length: Int): ByteArray = withContext(Dispatchers.IO) {
        mapErrors {
            val f = resolve(path)
            FileRandomAccessSource(f).use { source ->
                if (position >= source.length || length <= 0) ByteArray(0) else {
                    val want = minOf(length.toLong(), source.length - position).toInt()
                    val out = ByteArray(want)
                    val n = source.read(position, out, 0, want)
                    if (n <= 0) ByteArray(0) else if (n == want) out else out.copyOf(n)
                }
            }
        }
    }

    override val supportsWrite: Boolean get() = true

    override suspend fun writeBytes(path: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        mapErrors { resolve(path).writeBytes(bytes) }
    }

    override suspend fun delete(path: String) = withContext(Dispatchers.IO) {
        mapErrors { if (!resolve(path).delete()) throw MediaException("删除失败", MediaErrorKind.Other) }
    }

    override suspend fun move(from: String, to: String) = withContext(Dispatchers.IO) {
        mapErrors { if (!resolve(from).renameTo(resolve(to))) throw MediaException("改名失败", MediaErrorKind.Other) }
    }
}
