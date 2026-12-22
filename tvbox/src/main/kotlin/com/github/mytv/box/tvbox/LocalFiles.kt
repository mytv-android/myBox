package com.github.mytv.box.tvbox

import java.io.File
import java.net.URI

/**
 * 手填的本机文件地址（各模块共用）：`file://…`、`content://…`，以及不带协议的绝对路径——
 * 电视上用遥控器输入时最常见的就是 `/storage/emulated/0/TV/JSIPTV.m3u` 这种写法。
 */
object LocalFiles {
    /** 这个地址是不是指向本机文件（[pathOf] 能对上路径，或者是 `content://`）。 */
    fun isLocal(address: String): Boolean = pathOf(address) != null || address.trim().startsWith("content:", ignoreCase = true)

    /**
     * 按路径读取的地址（`file://` 或绝对路径）对应的文件路径；`content://`、网址等不是路径时返回 null。
     * `//主机/路径` 是协议相对网址，不算本机文件。
     */
    fun pathOf(address: String): String? {
        val t = address.trim()
        if (!t.startsWith("file:", ignoreCase = true)) return t.takeIf { it.startsWith("/") && !it.startsWith("//") }
        return runCatching { File(URI(t)).path }.getOrNull()
            ?: t.substring(5).let { if (it.startsWith("//")) it.substring(2) else it }
    }

    /** 地址对应的文件：`file://` 先按 URI 解析（处理 `%20` 这类转义），路径里有中文、空格时退回直接取路径。 */
    fun fileOf(address: String): File {
        val t = address.trim()
        if (!t.startsWith("file:", ignoreCase = true)) return File(t)
        return try {
            File(URI(t))
        } catch (_: Exception) {
            File(t.substring(5).let { if (it.startsWith("//")) it.substring(2) else it })
        }
    }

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
}
