package com.github.mytv.box.torrent

import java.net.URLDecoder
import java.util.Base64

/** 播放地址里的 P2P 链接类型（规范 §5.10）。 */
enum class P2pKind { MAGNET, TORRENT, ED2K }

/** ed2k 文件链接：`ed2k://|file|名字|大小|MD4|/`。 */
data class Ed2kLink(val name: String, val size: Long, val hash: String) {
    companion object {
        fun parse(url: String): Ed2kLink? {
            val parts = url.trim().removePrefix("ed2k://").split('|')
            // ["", "file", name, size, hash, ...]
            val i = parts.indexOfFirst { it.equals("file", ignoreCase = true) }
            if (i < 0 || parts.size < i + 4) return null
            val name = runCatching { URLDecoder.decode(parts[i + 1], "UTF-8") }.getOrDefault(parts[i + 1])
            val size = parts[i + 2].toLongOrNull() ?: return null
            val hash = parts[i + 3].takeIf { it.length == 32 && it.all { c -> c.isLetterOrDigit() } } ?: return null
            return Ed2kLink(name, size, hash.uppercase())
        }
    }
}

/**
 * 磁力、种子、迅雷、ed2k 链接的识别与还原（设计稿 S11「迅雷链接会先还原成原始地址，再按磁力或直链处理」）。
 */
object P2pLinks {
    /** 不是 P2P 链接返回 null；迅雷 / 快车 / QQ 旋风链接先还原再判断。 */
    fun kind(url: String): P2pKind? {
        val u = unwrap(url).trim()
        val lower = u.lowercase()
        return when {
            lower.startsWith("magnet:") -> P2pKind.MAGNET
            lower.startsWith("ed2k://") -> P2pKind.ED2K
            lower.substringBefore('?').substringBefore('#').endsWith(".torrent") -> P2pKind.TORRENT
            lower.startsWith("data:application/x-bittorrent") -> P2pKind.TORRENT
            else -> null
        }
    }

    fun isP2p(url: String): Boolean = kind(url) != null

    /** `thunder://`、`flashget://`、`qqdl://` 还原成原始地址；其它原样返回。 */
    fun unwrap(url: String): String {
        val u = url.trim()
        val lower = u.lowercase()
        return when {
            lower.startsWith("thunder://") -> decode(u.substring(10))?.removeSurrounding("AA", "ZZ") ?: u
            lower.startsWith("flashget://") -> decode(u.substring(11).substringBefore('&'))
                ?.removePrefix("[FLASHGET]")?.removeSuffix("[FLASHGET]") ?: u
            lower.startsWith("qqdl://") -> decode(u.substring(7)) ?: u
            else -> u
        }
    }

    private fun decode(b64: String): String? {
        val clean = b64.trim().trimEnd('/').replace('-', '+').replace('_', '/')
        val padded = clean + "=".repeat((4 - clean.length % 4) % 4)
        val bytes = runCatching { Base64.getDecoder().decode(padded) }.getOrNull() ?: return null
        // 迅雷链接里的中文常是 GBK：UTF-8 解不干净就退回 GBK
        val utf8 = String(bytes, Charsets.UTF_8)
        return if (utf8.contains('\uFFFD')) runCatching { String(bytes, charset("GBK")) }.getOrDefault(utf8) else utf8
    }

    /** 磁力链接里的 info hash（40 位十六进制或 32 位 base32），用于去重与本地地址。 */
    fun infoHash(magnet: String): String? {
        val xt = magnet.substringAfter('?', "").split('&')
            .firstOrNull { it.startsWith("xt=", ignoreCase = true) && it.contains("btih:", ignoreCase = true) } ?: return null
        val h = xt.substring(xt.indexOf("btih:", ignoreCase = true) + 5)
        return when (h.length) {
            40 -> h.lowercase()
            32 -> base32ToHex(h.uppercase())
            else -> null
        }
    }

    /** 磁力链接的显示名（`dn=`）。 */
    fun displayName(magnet: String): String? = magnet.substringAfter('?', "").split('&')
        .firstOrNull { it.startsWith("dn=", ignoreCase = true) }
        ?.substring(3)?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }

    private fun base32ToHex(s: String): String? {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        var bits = 0L
        var count = 0
        val out = StringBuilder()
        for (c in s) {
            val v = alphabet.indexOf(c)
            if (v < 0) return null
            bits = (bits shl 5) or v.toLong()
            count += 5
            while (count >= 4) {
                count -= 4
                out.append("0123456789abcdef"[((bits shr count) and 0xF).toInt()])
            }
        }
        return out.toString().takeIf { it.length == 40 }
    }
}
