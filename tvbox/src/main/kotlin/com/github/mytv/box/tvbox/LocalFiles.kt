package com.github.mytv.box.tvbox

import java.io.File
import java.net.URI
import java.net.URLDecoder

/**
 * 手填的本机文件地址（各模块共用）：`file://…`、`content://…`，以及不带协议的绝对路径——
 * 电视上用遥控器输入时最常见的就是 `/storage/emulated/0/TV/JSIPTV.m3u` 这种写法。
 *
 * TVBox 系接口还有一套从共享存储根目录写起的地址，配置包里的「订阅链接」多半是这种：
 * `clan://localhost/TVBoxOSC/api.json`、`file://TVBoxOSC/api.json`，指的都是
 * `/storage/emulated/0/TVBoxOSC/api.json`。设了 [sharedRoot] 后这里统一换成真实路径，
 * 于是权限判断、授权后重试、相对引用用的都是同一个文件。
 */
object LocalFiles {
    /** 共享存储根目录（`/storage/emulated/0`），应用启动时设置；没设置时不认从根目录写起的地址。 */
    @Volatile
    var sharedRoot: String? = null

    /** 这个地址是不是指向本机文件（[pathOf] 能对上路径，或者是 `content://`）。 */
    fun isLocal(address: String): Boolean = pathOf(address) != null || address.trim().startsWith("content:", ignoreCase = true)

    /**
     * 按路径读取的地址（`file://`、`clan://localhost/` 或绝对路径）对应的文件路径；`content://`、网址等不是路径时返回 null。
     * `//主机/路径` 是协议相对网址，不算本机文件。
     */
    fun pathOf(address: String): String? {
        val t = address.trim()
        if (t.startsWith(CLAN, ignoreCase = true)) return clanPath(t)
        if (!t.startsWith("file:", ignoreCase = true)) return if (t.startsWith("/") && !t.startsWith("//")) onSharedRoot(t) else null
        // 先按 URI 解析（处理 `%20` 这类转义）；路径里有空格、或写成 `file://TV/a.json`（主机段其实是目录）时退回直接取路径
        val path = runCatching { File(URI(t)).path }.getOrNull()
            ?: t.substring(5).removePrefix("//").let { if (it.startsWith("localhost/", ignoreCase = true)) it.substring(9) else it }
        return onSharedRoot(path)
    }

    /** 地址对应的文件；不是本机路径时把原文当路径。 */
    fun fileOf(address: String): File = File(pathOf(address) ?: address.trim())

    /** `clan://localhost/…` 是本机文件；`clan://<其它主机>/…` 要经局域网 HTTP 取，不归这里管。 */
    private fun clanPath(address: String): String? {
        if (sharedRoot == null) return null
        val rest = address.substring(CLAN.length)
        val host = rest.substringBefore('/')
        if (host.isNotEmpty() && !host.equals("localhost", ignoreCase = true) && host != "127.0.0.1") return null
        val path = rest.substringAfter('/', "").takeIf { it.isNotBlank() } ?: return null
        return onSharedRoot("/" + decode(path))
    }

    /**
     * 本地 HTTP 服务 `/file/<路径>` 里的路径对应哪个文件：`/TVBox/a.txt` 从共享存储根目录算起，
     * `/storage/…`、`/sdcard/…`、`/data/…` 这些系统里确实有的目录按绝对路径算。
     */
    fun onSharedRoot(path: String): String {
        val root = sharedRoot?.trimEnd('/') ?: return path
        val absolute = path.startsWith("/") || path.startsWith(File.separator)
        if (!absolute && File(path).isAbsolute) return path // Windows 盘符，只在单元测试里出现
        val relative = path.replace(File.separatorChar, '/').trimStart('/')
        val top = relative.substringBefore('/')
        if (absolute && (top.isEmpty() || top in SYSTEM_DIRS || File("/$top").exists())) return path
        return "$root/$relative"
    }

    private fun decode(path: String): String =
        if ('%' in path) runCatching { URLDecoder.decode(path.replace("+", "%2B"), "UTF-8") }.getOrDefault(path) else path

    /** 手填地址的统一写法：绝对路径前面补上 `file://`，其余原样（保留大小写和空格，不转义）。 */
    fun normalize(address: String): String {
        val t = address.trim()
        return if (t.startsWith("/") && !t.startsWith("//")) "file://$t" else t
    }

    /** 系统拒绝访问（EACCES / EPERM），而不是文件不存在：分区存储下没有「所有文件访问」时读共享存储里的文件就是这种报错。 */
    fun isPermissionDenied(e: Throwable?): Boolean {
        val m = e?.message ?: return false
        return m.contains("EACCES") || m.contains("EPERM") ||
            m.contains("Permission denied", ignoreCase = true) ||
            m.contains("Permission Denial", ignoreCase = true) ||
            m.contains("Operation not permitted", ignoreCase = true)
    }

    private const val CLAN = "clan://"

    /** Android 根目录下的系统目录：以它们开头的是绝对路径（应用不一定有权限看到，不能只靠 exists 判断）。 */
    private val SYSTEM_DIRS = setOf(
        "storage", "sdcard", "mnt", "data", "system", "vendor", "product", "odm", "apex", "cache", "proc", "dev", "sys", "etc", "tmp",
    )
}
