package com.github.mytv.box.vod

/**
 * 配置地址的识别（设计稿 S02「地址识别」）：边输入边识别 ;pk; 密钥、clan://、file:// 和缺 scheme 的地址；
 * 粘贴整段分享文本时只取出其中的网址。
 */
object ConfigUrls {
    enum class Hint(val text: String) {
        Key("识别到 ;pk; 密钥，下载后自动用 AES 解密"),
        Clan("clan:// 本机存储地址，会换成本地文件读取"),
        File("本机文件，只在这台设备上可用"),
        Assets("assets:// 内置资源地址"),
        NoScheme("地址缺少 http://，加载时自动补上"),
        Http("使用 http 明文传输"),
        Node("Node 源（index.js.md5）：会下载 JS 并启动本机 Node 运行时"),
        Script("这是爬虫包/脚本地址，不是配置地址"),
    }

    private const val PK = ";pk;"
    private val URL = Regex("""(?i)\b(?:https?|clan|file|assets|content)://[^\s"'<>，。；、）)】\]]+""")
    private val BARE = Regex("""(?i)\b(?:[a-z0-9-]+\.)+[a-z]{2,}(?::\d+)?/[^\s"'<>，。；、）)】\]]*""")

    /**
     * 从一段文字里取出配置地址：完整网址优先，其次是缺 scheme 的「域名/路径」。
     * 地址后面紧跟的 `;pk;密钥` 一起保留。找不到返回 null。
     */
    fun extract(text: String): String? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val m = URL.find(t) ?: BARE.find(t) ?: return null
        var url = m.value.trimEnd('.', ',', ';', ':', '!', '?')
        // ;pk; 被字符类截断时补回来：地址后面直接跟着 ;pk;xxx
        val after = t.substring(m.range.last + 1)
        if (!url.contains(PK) && after.startsWith(PK)) {
            val key = after.removePrefix(PK).takeWhile { !it.isWhitespace() && it !in "，。、" }
            if (key.isNotEmpty()) url = "$url$PK$key"
        }
        return url
    }

    /** 这个字符串看起来像不像配置地址（剪贴板检测用）。 */
    fun looksLikeConfig(text: String): Boolean {
        val u = extract(text) ?: return false
        return u.length in 8..2048
    }

    fun hints(input: String): List<Hint> {
        val t = input.trim()
        if (t.isEmpty()) return emptyList()
        val lower = t.lowercase()
        val out = ArrayList<Hint>()
        if (t.contains(PK)) out += Hint.Key
        when {
            lower.startsWith("clan://") -> out += Hint.Clan
            lower.startsWith("file://") || lower.startsWith("content:") || lower.startsWith("/") -> out += Hint.File
            lower.startsWith("assets://") -> out += Hint.Assets
            lower.startsWith("http://") -> out += Hint.Http
            lower.startsWith("https://") -> Unit
            else -> out += Hint.NoScheme
        }
        val path = lower.substringBefore(';').substringBefore('?').substringBefore('#')
        when {
            path.endsWith(".md5") -> out += Hint.Node
            path.endsWith(".js") || path.endsWith(".mjs") || path.endsWith(".jar") ||
                path.endsWith(".zip") || path.endsWith(".dex") -> out += Hint.Script
        }
        return out
    }

    /** 地址的密钥部分打码显示（源中心卡片：`xinghe.example/tv.json;pk;••••••`）。 */
    fun masked(url: String): String {
        val i = url.indexOf(PK)
        return if (i < 0) url else url.substring(0, i + PK.length) + "••••••"
    }

    /** 去掉 scheme 的简短显示。 */
    fun short(url: String): String = masked(url).replaceFirst(Regex("(?i)^https?://"), "")
}
