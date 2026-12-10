package com.github.mytv.box.media.smb

import kotlinx.serialization.Serializable
import java.net.URLDecoder

/**
 * 一个 SMB 位置（S16「添加 SMB 共享」）。可序列化，由 app 加密保存（密码用 Keystore AES-GCM）。
 * [share] 为空表示「只连到主机」，用来列共享。
 */
@Serializable
data class SmbLocation(
    val host: String,
    val port: Int = DEFAULT_PORT,
    val share: String = "",
    /** 共享内的起始子路径（`/` 分隔，可空）。 */
    val path: String = "",
    val username: String = "",
    val password: String = "",
    /** 域 / 工作组，一般留空（服务端当作 WORKGROUP）。 */
    val domain: String = "",
    /** 访客登录（S16「访客」）；用户名为空时也按访客处理。 */
    val guest: Boolean = false,
    /** 强制加密传输（服务器要求加密时 smbj 会自动开启，这里是客户端主动要求）。 */
    val encrypt: Boolean = false,
    /**
     * SMB1 老设备的文件名编码（S16「文件名编码」）：`UTF-8`、`GBK`、`GB18030`、`Big5`。
     * SMB2 起文件名统一用 Unicode，这里只对 SMB1 有意义；空串表示默认 UTF-8。
     */
    val encoding: String = "",
    /** 用户确认「仍然连接」的 SMB1 设备：改用 jcifs-ng，445 不通时回落 139。 */
    val smb1: Boolean = false,
) {
    val isGuest: Boolean get() = guest || username.isBlank()

    /** 不含密码的展示地址：`smb://192.168.1.10/影视/电影`。 */
    fun displayUrl(): String = buildString {
        append("smb://").append(host)
        if (port != DEFAULT_PORT) append(':').append(port)
        if (share.isNotEmpty()) append('/').append(share)
        val p = path.trim('/')
        if (p.isNotEmpty()) append('/').append(p)
    }

    override fun toString(): String = "SmbLocation(${displayUrl()}, user=${if (isGuest) "guest" else username})"

    companion object {
        const val DEFAULT_PORT = 445

        /**
         * 解析用户输入或 `csp_Samba` 的 `server`（§4.7）：
         * - `smb://[domain;][user[:pass]@]host[:port]/share/sub`
         * - `\\host\share\sub`、`//host/share`
         * - 只写 IP / 主机名（连上后再选共享）、`host/share/sub`
         * 用户名和密码做 URL 解码；无法识别返回 null。
         */
        fun parse(input: String): SmbLocation? {
            var s = input.trim()
            if (s.isEmpty()) return null
            if (s.startsWith("\\\\")) s = "smb://" + s.removePrefix("\\\\").replace('\\', '/')
            else if (s.startsWith("//")) s = "smb:$s"
            else if (s.startsWith("smb://", ignoreCase = true)) s = "smb://" + s.substring(6)
            else if (s.contains("://")) return null
            else s = "smb://" + s.replace('\\', '/')
            val rest = s.removePrefix("smb://")
            val slash = rest.indexOf('/')
            val authority = if (slash < 0) rest else rest.substring(0, slash)
            val pathPart = if (slash < 0) "" else rest.substring(slash + 1)
            val at = authority.lastIndexOf('@')
            val userInfo = if (at < 0) "" else authority.substring(0, at)
            val hostPort = if (at < 0) authority else authority.substring(at + 1)
            var domain = ""
            var user = ""
            var pass = ""
            if (userInfo.isNotEmpty()) {
                val colon = userInfo.indexOf(':')
                user = decode(if (colon < 0) userInfo else userInfo.substring(0, colon))
                pass = if (colon < 0) "" else decode(userInfo.substring(colon + 1))
                val sep = user.indexOfAny(charArrayOf(';', '\\'))
                if (sep > 0) {
                    domain = user.substring(0, sep)
                    user = user.substring(sep + 1)
                }
            }
            val (host, port) = splitHostPort(hostPort) ?: return null
            if (host.isEmpty()) return null
            val segments = pathPart.split('/').filter(String::isNotEmpty).map(::decode)
            return SmbLocation(
                host = host,
                port = port,
                share = segments.firstOrNull().orEmpty(),
                path = segments.drop(1).joinToString("/"),
                username = user,
                password = pass,
                domain = domain,
            )
        }

        private fun splitHostPort(hostPort: String): Pair<String, Int>? {
            if (hostPort.startsWith("[")) { // IPv6
                val end = hostPort.indexOf(']')
                if (end < 0) return null
                val host = hostPort.substring(1, end)
                val port = hostPort.substring(end + 1).removePrefix(":").toIntOrNull() ?: DEFAULT_PORT
                return host to port
            }
            val colon = hostPort.lastIndexOf(':')
            if (colon > 0 && hostPort.indexOf(':') == colon) {
                val port = hostPort.substring(colon + 1).toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
                return hostPort.substring(0, colon) to port
            }
            return hostPort to DEFAULT_PORT
        }

        private fun decode(s: String): String = runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)
    }
}
