package com.github.mytv.box.ui.cast

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * 投给别的设备之前，把「只有本机能打开」的地址换成局域网能访问的地址（设计稿 S17）。
 *
 * - `http://127.0.0.1:<port>/…`、`localhost`、`[::1]`、`0.0.0.0`：换成本机的局域网 IP，端口不变。本地服务的
 *   `/torrent`、`/smb`、`/relay`、`/proxy`、`/local`、`/download`、`/file` 都是这样给出去的；
 * - `proxy://?…`、`assets://x`（规范 §8.2 scheme 转换）：先转成本地服务地址，再换 IP；
 * - `file:///sdcard/a.mp4`：交给 [registerFile] 换成令牌地址（`/local/<令牌>/a.mp4`，不受远程管理的目录限制）；
 *   没有提供时退回 `/file/<路径>`（只有远程管理根目录里的文件能被别的设备读到）；
 * - `content://` 这类别的设备永远打不开的地址返回 null；其它地址原样返回。
 *
 * 没有局域网地址（没连 Wi-Fi）时，需要换 IP 的地址返回 null。
 */
object LanUrls {
    private val LOCAL_HOSTS = setOf("127.0.0.1", "localhost", "::1", "[::1]", "0.0.0.0")

    fun forRemote(
        url: String,
        lanHost: String?,
        port: Int,
        registerFile: ((path: String) -> String?)? = null,
    ): String? {
        val u = url.trim()
        if (u.isEmpty()) return null
        val lower = u.lowercase()
        val base = lanHost?.let { "http://$it:$port" }
        return when {
            lower.startsWith("proxy://") -> base?.let { it + "/proxy" + u.substring(8).let { q -> if (q.startsWith("?")) q else "?" + q.trimStart('/') } }
            lower.startsWith("assets://") -> base?.let { it + "/" + u.substring(9).trimStart('/') }
            lower.startsWith("file://") -> {
                val path = decodePath(u.substring(7).let { if (it.startsWith("/")) it else "/$it" })
                registerFile?.invoke(path)?.let { local -> forRemote(local, lanHost, port) }
                    ?: base?.let { it + "/file" + path.split('/').joinToString("/") { seg -> encodeSegment(seg) } }
            }
            lower.startsWith("content://") || lower.startsWith("android.resource://") -> null
            lower.startsWith("http://") || lower.startsWith("https://") -> {
                val host = hostOf(u) ?: return u
                if (host.lowercase() !in LOCAL_HOSTS) return u
                lanHost ?: return null
                replaceHost(u, host, lanHost)
            }
            // 磁力、迅雷、rtmp 之类原样给出去：对方自己能处理
            else -> u
        }
    }

    /** 是不是只有本机能打开的地址（投屏面板据此提示「需要和电视在同一个 Wi-Fi」）。 */
    fun isLocalOnly(url: String): Boolean {
        val lower = url.trim().lowercase()
        if (lower.startsWith("file://") || lower.startsWith("content://") || lower.startsWith("proxy://") || lower.startsWith("assets://")) return true
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        return hostOf(url.trim())?.lowercase() in LOCAL_HOSTS
    }

    private fun hostOf(url: String): String? {
        val afterScheme = url.substringAfter("://")
        val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@')
        if (authority.startsWith("[")) return authority.substringBefore(']') + "]"
        return authority.substringBefore(':').takeIf { it.isNotEmpty() }
            ?: runCatching { URI(url).host }.getOrNull()
    }

    private fun replaceHost(url: String, host: String, lanHost: String): String {
        val schemeEnd = url.indexOf("://") + 3
        val authorityEnd = url.indexOfAny(charArrayOf('/', '?', '#'), schemeEnd).let { if (it < 0) url.length else it }
        val authority = url.substring(schemeEnd, authorityEnd)
        val userInfo = authority.substringBefore('@', "").let { if (it.isEmpty()) "" else "$it@" }
        val hostPort = authority.substringAfterLast('@')
        val portPart = hostPort.removePrefix(host).let { rest -> if (rest.startsWith(":")) rest else "" }
        return url.substring(0, schemeEnd) + userInfo + lanHost + portPart + url.substring(authorityEnd)
    }

    private fun decodePath(path: String): String = runCatching { URLDecoder.decode(path.replace("+", "%2B"), "UTF-8") }.getOrDefault(path)

    private fun encodeSegment(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
