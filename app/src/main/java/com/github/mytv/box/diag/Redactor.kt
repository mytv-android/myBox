package com.github.mytv.box.diag

/**
 * 日志、崩溃报告、诊断包里的脱敏（设计稿 S23「脱敏」）。纯 Kotlin，JVM 单元测试直接覆盖：
 * - 请求头 Cookie、Set-Cookie、Authorization、Proxy-Authorization 的值；
 * - 键名为 token、access_token、password、secret、api_key、sign、signature 等的值（`k=v`、`"k":"v"`、`k: v` 三种写法）；
 * - 网址里的 `用户名:密码@`；
 * - 形如 JWT 的长令牌。
 *
 * 日志写入时脱敏一次（[forLog] 还会把网址的普通查询参数换成 `…`，设计稿「不写网址参数和账号」），
 * 生成报告时再脱敏一次（[redact]）。两次的结果一致：已脱敏的文本再过一遍不会变。
 */
object Redactor {
    const val MASK = "<redacted>"

    /** 值要整段抹掉的键名（不分大小写；`-` 与 `_` 等价）。 */
    private const val SENSITIVE_KEYS =
        "cookie|set-cookie|authorization|proxy-authorization|access[_-]?token|refresh[_-]?token|id[_-]?token|" +
            "api[_-]?key|apikey|client[_-]?secret|secret|token|password|passwd|pwd|sessionid|session[_-]?id|" +
            "sign|signature|sig|auth"

    private val SENSITIVE = Regex("^(?:$SENSITIVE_KEYS)$", RegexOption.IGNORE_CASE)

    /** 一整行的请求头：`Cookie: a=b; c=d`、`Authorization = Bearer xxx`。 */
    private val HEADER_LINE = Regex(
        """(?im)(\b(?:cookie|set-cookie|authorization|proxy-authorization)\b\s*[:=]\s*)(?:"[^"\r\n]*"|'[^'\r\n]*'|[^\r\n]+)""",
    )

    /** `key=value`、`"key":"value"`、`key: value`。值到分隔符为止。 */
    private val KEY_VALUE = Regex(
        """(["']?)\b($SENSITIVE_KEYS)\1(\s*[=:]\s*)("[^"\r\n]*"|'[^'\r\n]*'|[^\s;,}&"'<>]+)""",
        RegexOption.IGNORE_CASE,
    )

    /** 网址里的账号密码：`http://user:pass@host` → `http://<redacted>@host`。 */
    private val URL_USER_INFO = Regex("""(?i)\b([a-z][a-z0-9+.-]*://)[^/\s@"'<>]+@""")

    private val JWT = Regex("""\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}""")

    /**
     * 网址（用来找查询串）。已经脱敏的 `<redacted>` 算网址的一部分：否则 `?token=<redacted>&wd=片名`
     * 会在 `<` 处断开，后面的普通参数就漏掉了 `…` 替换。
     */
    private val URL = Regex("""(?i)\b(?:https?|rtmp|rtsp|ftp)://(?:${Regex.escape(MASK)}|[^\s"'<>])+""")

    /** 诊断包、测速结果里只留主机名：`https://a.example/api?x=1` → `a.example`。 */
    fun hostsOnly(text: String): String = redact(text).replace(URL) { m -> hostOf(m.value) ?: "…" }

    /** 报告、诊断包用：抹掉凭据，保留普通查询参数。 */
    fun redact(text: String): String = text
        .replace(URL_USER_INFO, "$1$MASK@")
        .replace(HEADER_LINE, "$1$MASK")
        .replace(JWT, MASK)
        .replace(KEY_VALUE) { m ->
            val raw = m.groupValues[4]
            if (raw == MASK || raw == "\"$MASK\"" || raw == "'$MASK'") return@replace m.value
            val value = when {
                raw.startsWith('"') -> "\"$MASK\""
                raw.startsWith('\'') -> "'$MASK'"
                else -> MASK
            }
            val quote = m.groupValues[1]
            "$quote${m.groupValues[2]}$quote${m.groupValues[3]}$value"
        }

    /** 运行日志用：先 [redact]，再把网址里普通查询参数的值换成 `…`（片名、搜索词也不留）。 */
    fun forLog(text: String): String = redact(text).replace(URL) { m -> elideQuery(m.value) }

    /** `http://h/api?wd=片名&token=x&page=2` → `http://h/api?wd=…&token=<redacted>&page=…`。 */
    fun elideQuery(url: String): String {
        val q = url.indexOf('?')
        if (q < 0) return url
        val hash = url.indexOf('#', q).let { if (it < 0) url.length else it }
        val query = url.substring(q + 1, hash)
        if (query.isEmpty()) return url
        val elided = query.split('&').joinToString("&") { part ->
            val eq = part.indexOf('=')
            if (eq < 0) return@joinToString part
            val key = part.substring(0, eq)
            val value = part.substring(eq + 1)
            when {
                value.isEmpty() -> part
                value == MASK || value == "…" -> part
                SENSITIVE.matches(key) -> "$key=$MASK"
                else -> "$key=…"
            }
        }
        return url.substring(0, q + 1) + elided + url.substring(hash)
    }

    /** 只留主机名（诊断包的配置摘要：「站点名和域名」，不含完整地址和 ext 参数）。 */
    fun hostOf(url: String?): String? {
        val u = url?.trim().orEmpty()
        if (u.isEmpty()) return null
        val afterScheme = u.substringAfter("://", "")
        if (afterScheme.isEmpty()) return null
        val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        return authority.substringAfterLast('@').substringBefore(':').takeIf { it.isNotBlank() }?.lowercase()
    }
}
