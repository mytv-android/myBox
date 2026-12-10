package com.github.mytv.box.media

import kotlinx.serialization.Serializable

// ---------------------------------------------------------------------------------------------
// 统一的文件浏览抽象（S16）：SMB、WebDAV、AList 在这里实现，本机文件（SAF / MediaStore）由 app 侧实现。
//
// 路径约定：以 `/` 开头、`/` 分隔、相对位置根目录的路径；根目录是 `/`，目录不带结尾斜杠。
// 例：`/电影/北纬零度 (2025)/北纬零度.2025.2160p.HDR10.mkv`。
// 刮削与媒体库只用「位置 id + 路径」定位文件（[MediaFileRef]），不关心底层协议。
// ---------------------------------------------------------------------------------------------

/** 一个目录项。 */
data class MediaEntry(
    /** 位置内的绝对路径（见文件头约定）。 */
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    /** 字节数；未知为 -1，目录一般为 -1。 */
    val size: Long = -1,
    /** 修改时间（epoch 毫秒）；未知为 null。 */
    val modified: Long? = null,
    val mimeType: String? = null,
    /** 隐藏文件（SMB 的 hidden 属性、以 `.` 开头的名字）。 */
    val isHidden: Boolean = false,
    /** 协议特有的附加信息（如 AList 的 `sign`、`thumb`）。 */
    val extra: Map<String, String> = emptyMap(),
) {
    val kind: MediaKind get() = if (isDirectory) MediaKind.Directory else MediaFiles.kindOf(name)
    val extension: String get() = if (isDirectory) "" else MediaPaths.extension(name)
}

enum class MediaKind { Directory, Video, Audio, Subtitle, Image, Nfo, Other }

/** 一次列目录的结果。[truncated] = 超过条目上限（§4.9.2 的 2000 项）被截断。 */
data class MediaListing(
    val path: String,
    val entries: List<MediaEntry>,
    val truncated: Boolean = false,
)

/**
 * 交给播放器的地址。
 * - [url] + [headers]：ExoPlayer 等能带请求头的播放器直接用；
 * - [headerlessUrl]：不需要任何请求头也能播的地址（经本地服务转发），外部播放器、投屏用；
 *   null 表示 [url] 本身就不需要头。
 */
data class Playable(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val mimeType: String? = null,
    val headerlessUrl: String? = null,
)

/** 媒体库里对一个文件的引用：位置 id + 位置内路径；外加大小与修改时间做增量判断。 */
@Serializable
data class MediaFileRef(
    val sourceId: String,
    val path: String,
    val size: Long = -1,
    val modified: Long? = null,
)

/**
 * 一个可浏览的位置（SMB 共享、WebDAV、AList 网盘、本机目录）。
 * 所有方法都是挂起函数、可取消；失败抛 [MediaException]。
 */
interface MediaFileSystem {
    /** 位置 id（由 app 分配并持久化），写进 [MediaFileRef.sourceId]。 */
    val id: String

    /** 显示名（「客厅 NAS」）。 */
    val displayName: String

    /** 列目录：不保证顺序，界面用 [MediaFiles.sorted] 排。 */
    suspend fun list(path: String): MediaListing

    /** 单个文件 / 目录的信息；不存在返回 null。 */
    suspend fun stat(path: String): MediaEntry?

    /** 播放地址。 */
    suspend fun playable(path: String): Playable

    /** 读小文件（NFO、字幕），超过 [maxBytes] 抛 [MediaErrorKind.TooLarge]。 */
    suspend fun readBytes(path: String, maxBytes: Long = DEFAULT_SMALL_FILE_LIMIT): ByteArray

    /**
     * 从 [position] 开始读最多 [length] 字节（S21 文件指纹取头尾各 64 KB）。
     * 默认不支持；支持随机读取的位置覆盖它，不支持时指纹只留大小和修改时间。
     */
    suspend fun readAt(path: String, position: Long, length: Int): ByteArray =
        throw MediaException("这个位置不支持分段读取", MediaErrorKind.Unsupported)

    /** 是否支持写（写回 NFO / 海报）。 */
    val supportsWrite: Boolean get() = false

    /** 写文件（覆盖）。 */
    suspend fun writeBytes(path: String, bytes: ByteArray): Unit =
        throw MediaException("这个位置不支持写入", MediaErrorKind.Unsupported)

    /** 删除文件。 */
    suspend fun delete(path: String): Unit = throw MediaException("这个位置不支持写入", MediaErrorKind.Unsupported)

    /** 重命名 / 移动（覆盖目标）；写 NFO 时先写临时文件再改名用。 */
    suspend fun move(from: String, to: String): Unit = throw MediaException("这个位置不支持写入", MediaErrorKind.Unsupported)

    companion object {
        /** 单个字幕 / NFO 的默认上限（§4.9.2：单个字幕 8 MiB）。 */
        const val DEFAULT_SMALL_FILE_LIMIT: Long = 8L * 1024 * 1024
    }
}

/**
 * 写权限测试（S21「写到 NAS 上」）：新建再删除一个 `.mybox-write-test`。
 * 返回 null 表示可写，否则是不能写的原因。
 */
suspend fun MediaFileSystem.probeWritable(dir: String): String? {
    if (!supportsWrite) return "这个位置不支持写入"
    val path = MediaPaths.join(dir, ".mybox-write-test")
    return try {
        writeBytes(path, "myBox".toByteArray())
        runCatching { delete(path) }
        null
    } catch (e: MediaException) {
        e.message ?: "写入失败"
    }
}

/** 路径工具（只处理 `/` 分隔的位置内路径）。 */
object MediaPaths {
    /** 统一分隔符、去掉 `.`/`..`/重复斜杠，以 `/` 开头、不带结尾斜杠。 */
    fun normalize(path: String): String {
        val parts = ArrayDeque<String>()
        for (segment in path.replace('\\', '/').split('/')) {
            when (segment) {
                "", "." -> {}
                ".." -> parts.removeLastOrNull()
                else -> parts.addLast(segment)
            }
        }
        return "/" + parts.joinToString("/")
    }

    fun join(dir: String, name: String): String = normalize(normalize(dir) + "/" + name)

    fun parent(path: String): String {
        val n = normalize(path)
        if (n == "/") return "/"
        val idx = n.lastIndexOf('/')
        return if (idx <= 0) "/" else n.substring(0, idx)
    }

    fun name(path: String): String = normalize(path).substringAfterLast('/')

    fun segments(path: String): List<String> = normalize(path).split('/').filter(String::isNotEmpty)

    /** 扩展名（小写、不含点）；没有返回空串。 */
    fun extension(name: String): String {
        val n = name.substringAfterLast('/')
        val dot = n.lastIndexOf('.')
        return if (dot <= 0 || dot == n.length - 1) "" else n.substring(dot + 1).lowercase()
    }

    /** 去掉扩展名的文件名。 */
    fun baseName(name: String): String {
        val n = name.substringAfterLast('/')
        val dot = n.lastIndexOf('.')
        return if (dot <= 0) n else n.substring(0, dot)
    }

    /** [path] 是否在 [dir] 之下（含相等）。 */
    fun isUnder(path: String, dir: String): Boolean {
        val p = normalize(path)
        val d = normalize(dir)
        return d == "/" || p == d || p.startsWith("$d/")
    }
}
