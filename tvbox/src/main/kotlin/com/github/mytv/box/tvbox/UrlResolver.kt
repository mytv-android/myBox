package com.github.mytv.box.tvbox

/**
 * 相对路径解析（规范 §3.8）：只解析以 `./`、`../`、`/` 开头的值，基准是配置文件自身的地址。
 * 不用 java.net.URI：配置里常见中文路径、空格和 `{name}` 模板，URI 会抛异常或把它们编码掉。
 * `路径;md5;摘要` 两段各自解析（§9.3 第 3 条）。
 */
internal object UrlResolver {
    private val BASE = Regex("^([A-Za-z][A-Za-z0-9+.\\-]*:)(//[^/?#]*)?([^?#]*)")
    private const val MD5_SEP = ";md5;"

    fun isRelative(value: String): Boolean =
        value.startsWith("./") || value.startsWith("../") || value.startsWith("/")

    fun resolve(base: String, value: String): String {
        if (value.contains(MD5_SEP)) {
            return value.split(MD5_SEP).joinToString(MD5_SEP) { resolve(base, it) }
        }
        if (!isRelative(value) || base.isBlank()) return value
        val m = BASE.find(base.trim()) ?: return value
        val scheme = m.groupValues[1]
        val authority = m.groupValues[2]
        val basePath = m.groupValues[3]
        if (value.startsWith("//")) return scheme + value

        val cut = value.indexOfAny(charArrayOf('?', '#')).let { if (it < 0) value.length else it }
        val relPath = value.substring(0, cut)
        val suffix = value.substring(cut)
        val merged = if (relPath.startsWith("/")) {
            relPath
        } else {
            val dir = basePath.substringBeforeLast('/', "")
            "$dir/$relPath"
        }
        return scheme + authority + removeDotSegments(merged) + suffix
    }

    /** RFC 3986 remove_dot_segments（输入总以 `/` 开头）。 */
    private fun removeDotSegments(path: String): String {
        val segments = path.split('/')
        val out = ArrayList<String>(segments.size)
        segments.forEachIndexed { index, seg ->
            val last = index == segments.lastIndex
            when {
                index == 0 -> out += seg // 开头的空段 = 前导 '/'
                seg == "." -> if (last) out += ""
                seg == ".." -> {
                    if (out.size > 1) out.removeAt(out.lastIndex)
                    if (last) out += ""
                }
                else -> out += seg
            }
        }
        return out.joinToString("/").ifEmpty { "/" }
    }
}
