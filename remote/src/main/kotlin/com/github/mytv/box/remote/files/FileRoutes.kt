package com.github.mytv.box.remote.files

import com.github.mytv.box.remote.control.LanGate
import com.github.mytv.box.remote.control.RemoteSender
import com.github.mytv.box.server.RangeResponse
import com.github.mytv.box.tvbox.LocalFiles
import com.github.mytv.box.tvbox.LocalRequest
import com.github.mytv.box.tvbox.LocalResponse
import com.github.mytv.box.tvbox.LocalRoute
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.File

@Serializable
data class FileEntry(val name: String, val path: String, val dir: Boolean, val size: Long, val time: Long)

@Serializable
data class FileListing(val path: String, val root: String, val parent: String?, val files: List<FileEntry>)

/**
 * 远程管理的文件管理（设计稿 S19「文件」，规范 §8.2 路由表）：
 *
 * - `GET /file/<路径>`（绝对路径，或从共享存储根目录写起）：目录回 JSON 列表，文件按 Range 读取（`file:///sdcard/a` 也转成这个地址，§8.2）；
 * - `POST /upload?path=<目录>`：multipart，文件字段名带 `files-` 前缀（原版约定），其它字段名也收；
 * - `POST /newFolder`（path、name）、`/delFolder`（path）、`/delFile`（path）。
 *
 * 局域网来的请求只能碰 [root] 以内的文件；本机（127.0.0.1）可以读任意路径（配置里的 `file://`）。
 */
class FileRoutes(
    private val root: () -> File,
    private val gate: LanGate,
    /** 收到上传的文件（电视上记一条「收到文件」）。 */
    private val onReceived: (File, RemoteSender) -> Unit = { _, _ -> },
) {
    private val json = Json { encodeDefaults = true }

    val routes: List<LocalRoute> = listOf(
        route("/file") { browse(it) },
        route("/upload") { upload(it) },
        route("/newFolder") { newFolder(it) },
        route("/delFolder") { delete(it, folder = true) },
        route("/delFile") { delete(it, folder = false) },
    )

    private fun route(prefix: String, handler: (LocalRequest) -> LocalResponse?) = object : LocalRoute {
        override val prefix = prefix
        override fun handle(request: LocalRequest): LocalResponse? {
            if (prefix != "/file" && request.path != prefix) return null
            gate.check(request)?.let { return it }
            return handler(request)
        }
    }

    private fun isLocal(request: LocalRequest) = RemoteSender.isLoopback(request.remoteAddress)

    /** 规范化并校验路径；越界返回 null。 */
    private fun resolve(path: String?, request: LocalRequest): File? {
        val base = root().canonicalFile
        val raw = path?.trim().orEmpty()
        val file = when {
            raw.isEmpty() || raw == "/" -> base
            // Windows 盘符（只在 JVM 单元测试里出现）：/C:/x 或 C:\x
            WINDOWS_DRIVE.containsMatchIn(raw) -> File(raw.removePrefix("/"))
            // TVBox 约定 `/file/<路径>` 从共享存储根目录算起（`/file/TVBox/cookie.txt`），系统目录开头的才是绝对路径
            else -> File(LocalFiles.onSharedRoot(if (raw.startsWith("/")) raw else "/$raw"))
        }.canonicalFile
        if (isLocal(request)) return file
        return if (file == base || file.path.startsWith(base.path + File.separator)) file else null
    }

    private fun browse(request: LocalRequest): LocalResponse {
        if (request.method != "GET" && request.method != "HEAD") return LocalResponse.text(405, "Method Not Allowed")
        val sub = request.path.removePrefix("/file")
        val file = resolve(sub, request) ?: return LocalResponse.text(403, "不能访问这个位置")
        if (!file.exists()) return LocalResponse.text(404, "文件不存在")
        if (file.isFile) return RangeResponse.file(request, file)
        return jsonResponse(json.encodeToString(FileListing.serializer(), listing(file, request)))
    }

    internal fun listing(dir: File, request: LocalRequest): FileListing {
        val base = root().canonicalFile
        val files = dir.listFiles().orEmpty()
            .filterNot { it.name.startsWith(".") }
            .sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
            .map { FileEntry(it.name, it.path, it.isDirectory, if (it.isFile) it.length() else 0, it.lastModified()) }
        val parent = dir.parentFile?.takeIf { dir != base && (isLocal(request) || it.path.startsWith(base.path)) }?.path
        return FileListing(dir.path, base.path, parent, files)
    }

    private fun upload(request: LocalRequest): LocalResponse {
        if (request.method != "POST") return LocalResponse.text(405, "Method Not Allowed")
        val boundary = MultipartReader.boundary(header(request, "Content-Type")) ?: return LocalResponse.text(400, "需要 multipart/form-data")
        val input = request.bodyFile?.inputStream() ?: ByteArrayInputStream(request.body ?: ByteArray(0))
        val sender = RemoteSender.of(request)
        val saved = ArrayList<File>()
        var targetPath = request.params["path"]
        input.use {
            val reader = MultipartReader(it, boundary)
            while (true) {
                val part = reader.next() ?: break
                val fileName = part.fileName
                if (fileName == null) {
                    // 普通字段：path 可能在表单里而不在查询串里（要求它出现在文件字段之前）
                    val value = part.body.readBytes().toString(Charsets.UTF_8)
                    if (part.name == "path" && targetPath.isNullOrBlank()) targetPath = value
                    continue
                }
                val dir = resolve(targetPath, request) ?: return LocalResponse.text(403, "不能写入这个位置")
                if (!dir.isDirectory && !dir.mkdirs()) return LocalResponse.text(500, "目录不存在：${dir.path}")
                val target = uniqueFile(dir, sanitize(fileName))
                target.outputStream().use { out -> part.body.copyTo(out, 64 * 1024) }
                saved += target
            }
        }
        saved.forEach { runCatching { onReceived(it, sender) } }
        return jsonResponse("""{"ok":true,"files":[${saved.joinToString(",") { "\"" + escape(it.path) + "\"" }}]}""")
    }

    private fun newFolder(request: LocalRequest): LocalResponse {
        if (request.method != "POST") return LocalResponse.text(405, "Method Not Allowed")
        val dir = resolve(request.params["path"], request) ?: return LocalResponse.text(403, "不能写入这个位置")
        val name = sanitize(request.params["name"].orEmpty())
        if (name.isEmpty()) return LocalResponse.text(400, "缺少文件夹名")
        val target = File(dir, name)
        if (!target.exists() && !target.mkdirs()) return LocalResponse.text(500, "新建失败")
        return jsonResponse("""{"ok":true}""")
    }

    private fun delete(request: LocalRequest, folder: Boolean): LocalResponse {
        if (request.method != "POST") return LocalResponse.text(405, "Method Not Allowed")
        val file = resolve(request.params["path"], request) ?: return LocalResponse.text(403, "不能删除这个位置")
        if (file == root().canonicalFile) return LocalResponse.text(403, "不能删除根目录")
        if (!file.exists()) return jsonResponse("""{"ok":true}""")
        val ok = if (folder) file.isDirectory && file.deleteRecursively() else file.isFile && file.delete()
        return if (ok) jsonResponse("""{"ok":true}""") else LocalResponse.text(500, "删除失败")
    }

    private fun jsonResponse(text: String) = LocalResponse.text(200, text, "application/json; charset=utf-8")

    private fun header(request: LocalRequest, name: String) =
        request.headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

    companion object {
        private val WINDOWS_DRIVE = Regex("^/?[A-Za-z]:[/\\\\]")

        internal fun sanitize(name: String): String =
            name.replace('\\', '/').substringAfterLast('/').replace(Regex("[\\u0000-\\u001f:*?\"<>|]"), "_").trim().trim('.').take(200)

        internal fun uniqueFile(dir: File, name: String): File {
            val safe = name.ifEmpty { "upload" }
            var f = File(dir, safe)
            if (!f.exists()) return f
            val base = safe.substringBeforeLast('.', safe)
            val ext = safe.substringAfterLast('.', "").let { if (it.isEmpty() || it == safe) "" else ".$it" }
            var i = 1
            while (f.exists()) f = File(dir, "$base ($i)$ext").also { i++ }
            return f
        }

        private fun escape(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"")
    }
}
