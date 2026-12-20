package com.github.mytv.box.share

import com.github.mytv.box.media.smb.SmbLocation
import com.github.mytv.box.netdisk.NetdiskCredentials
import com.github.mytv.box.netdisk.NetdiskDrive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

// ---------------------------------------------------------------------------------------------
// mybox://import 链接导入协议（docs/mybox-link-protocol.md）：
//   mybox://import?type=<来源类型>&url=<地址>[&name=<名称>][&其他参数]
// 一条链接只导入一个来源；解析器只做语法与边界校验，真正写入前必须经过确认面板。
// 纯 Kotlin，单元测试直接覆盖。
// ---------------------------------------------------------------------------------------------

enum class ImportKind(val type: String, val label: String, private val aliases: Set<String> = emptySet()) {
    Vod("vod", "点播配置", setOf("config", "repo", "tvbox")),
    Live("live", "直播源", setOf("m3u", "iptv")),
    Conflux("conflux", "Conflux 扩展包", setOf("extension", "package")),
    ConfluxSubscription("conflux-sub", "Conflux 订阅", setOf("conflux-subscription", "subscription", "sub")),
    Emby("emby", "Emby / Jellyfin", setOf("jellyfin", "mediaserver")),
    WebDav("webdav", "WebDAV", setOf("dav")),
    AList("alist", "AList"),
    Smb("smb", "SMB 共享", setOf("samba")),
    Netdisk("netdisk", "网盘账号", setOf("pan"));

    companion object {
        fun of(raw: String?): ImportKind? {
            val key = raw?.trim()?.lowercase().orEmpty()
            if (key.isEmpty()) return null
            return entries.firstOrNull { key == it.type || key in it.aliases }
        }
    }
}

/** 一条待确认/待导入的来源。字段已经过校验与规范化；密码、Cookie 只留在这里，不进入日志。 */
sealed interface ImportSource {
    val kind: ImportKind
    val name: String? get() = null

    data class Vod(val url: String, override val name: String? = null) : ImportSource {
        override val kind: ImportKind get() = ImportKind.Vod
    }

    data class Live(val url: String, override val name: String? = null) : ImportSource {
        override val kind: ImportKind get() = ImportKind.Live
    }

    data class Conflux(val url: String) : ImportSource {
        override val kind: ImportKind get() = ImportKind.Conflux
    }

    data class ConfluxSubscription(val url: String) : ImportSource {
        override val kind: ImportKind get() = ImportKind.ConfluxSubscription
    }

    data class Emby(val url: String, val username: String, val password: String = "") : ImportSource {
        override val kind: ImportKind get() = ImportKind.Emby
    }

    data class WebDav(
        val url: String,
        val username: String = "",
        val password: String = "",
        override val name: String? = null,
    ) : ImportSource {
        override val kind: ImportKind get() = ImportKind.WebDav
    }

    data class AList(
        val url: String,
        val path: String = "",
        val username: String = "",
        val password: String = "",
        val token: String = "",
        override val name: String? = null,
    ) : ImportSource {
        override val kind: ImportKind get() = ImportKind.AList
    }

    data class Smb(val location: SmbLocation, override val name: String? = null) : ImportSource {
        override val kind: ImportKind get() = ImportKind.Smb
    }

    data class Netdisk(val drive: NetdiskDrive, val credential: String) : ImportSource {
        override val kind: ImportKind get() = ImportKind.Netdisk
    }
}

sealed interface ImportParseResult {
    data class Ok(val source: ImportSource) : ImportParseResult
    data class Error(val message: String) : ImportParseResult
}

object ImportLinks {
    const val SCHEME = "mybox"
    const val ACTION = "import"
    const val MAX_LINK_LENGTH = 16 * 1024
    const val MAX_URL_LENGTH = 8 * 1024
    const val MAX_SECRET_LENGTH = 8 * 1024
    const val MAX_NAME_LENGTH = 80

    private const val MASK = "••••••"
    private val SMB_ENCODINGS = setOf("UTF-8", "GBK", "GB18030", "Big5")
    private val SECRET_QUERY = Regex(
        "(?i)([?&](?:password|passwd|pwd|token|access_token|apikey|api_key|key|secret|cookie|auth|authorization|sig|signature)=)([^&#]*)",
    )

    /** 解析 `mybox://import?...`；同时接受 `mybox://import/<type>?...` 的路径写法。 */
    fun parse(link: String): ImportParseResult {
        val text = link.trim()
        if (text.isEmpty()) return ImportParseResult.Error("链接是空的")
        if (text.length > MAX_LINK_LENGTH) return ImportParseResult.Error("链接太长（最多 16 KB）")
        val uri = runCatching { URI(text) }.getOrNull()
            ?: return ImportParseResult.Error("链接格式不正确：无法解析为 mybox:// 链接")
        if (!uri.scheme.equals(SCHEME, ignoreCase = true)) return ImportParseResult.Error("不是 mybox:// 链接")
        if (!actionOf(uri).equals(ACTION, ignoreCase = true)) return ImportParseResult.Error("不是 mybox://import 链接")
        val rawQuery = uri.rawQuery ?: uri.schemeSpecificPart?.substringAfter('?', "") ?: ""
        val q = query(rawQuery)
        val pathKind = uri.path?.trim('/')?.substringBefore('/')?.takeIf { it.isNotEmpty() }
        val type = q["type"]?.trim()?.takeIf { it.isNotEmpty() } ?: pathKind
            ?: return ImportParseResult.Error("缺少来源类型参数：type")
        val kind = ImportKind.of(type) ?: return ImportParseResult.Error("不支持的来源类型：$type")
        return try {
            ImportParseResult.Ok(build(kind, q))
        } catch (e: IllegalArgumentException) {
            ImportParseResult.Error(e.message ?: "链接参数不正确")
        }
    }

    /** 按协议规范生成链接（参数值 UTF-8 百分号编码，空格写成 `%20`）。 */
    fun encode(source: ImportSource): String {
        val params = LinkedHashMap<String, String>()
        params["type"] = source.kind.type
        fun put(key: String, value: String?) {
            if (!value.isNullOrEmpty()) params[key] = value
        }
        when (source) {
            is ImportSource.Vod -> {
                params["url"] = source.url
                put("name", source.name)
            }
            is ImportSource.Live -> {
                params["url"] = source.url
                put("name", source.name)
            }
            is ImportSource.Conflux -> params["url"] = source.url
            is ImportSource.ConfluxSubscription -> params["url"] = source.url
            is ImportSource.Emby -> {
                params["url"] = source.url
                params["username"] = source.username
                put("password", source.password)
            }
            is ImportSource.WebDav -> {
                params["url"] = source.url
                put("username", source.username)
                put("password", source.password)
                put("name", source.name)
            }
            is ImportSource.AList -> {
                params["url"] = source.url
                put("path", source.path)
                put("username", source.username)
                put("password", source.password)
                put("token", source.token)
                put("name", source.name)
            }
            is ImportSource.Smb -> {
                params["url"] = smbUrl(source.location)
                put("name", source.name)
                if (source.location.guest) params["guest"] = "true"
                if (source.location.encrypt) params["encrypt"] = "true"
                if (source.location.smb1) params["smb1"] = "true"
                put("encoding", source.location.encoding)
            }
            is ImportSource.Netdisk -> {
                params["drive"] = source.drive.key
                params["credential"] = source.credential
            }
        }
        return "$SCHEME://$ACTION?" + params.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }
    }

    /** 没有显式名称时用来显示、也用来保存的默认名。 */
    fun defaultName(source: ImportSource): String = when (source) {
        is ImportSource.Vod -> {
            val clean = source.url.substringBefore(";pk;").trim()
            clean.toHttpUrlOrNull()?.host?.removePrefix("www.")?.takeIf { it.isNotBlank() }
                ?: clean.substringAfterLast('/').substringBeforeLast('.').ifBlank { "配置" }
        }
        is ImportSource.Live -> source.url.substringBefore('?').trimEnd('/').substringAfterLast('/').substringBeforeLast('.').ifBlank { "自定义直播" }.take(24)
        is ImportSource.Conflux -> urlName(source.url, "Conflux 扩展包")
        is ImportSource.ConfluxSubscription -> urlName(source.url, "Conflux 订阅")
        is ImportSource.Emby -> hostOf(source.url) ?: "Emby 服务器"
        is ImportSource.WebDav -> hostOf(source.url) ?: "WebDAV"
        is ImportSource.AList -> hostOf(source.url) ?: "AList"
        is ImportSource.Smb -> source.location.share.ifBlank { source.location.host }
        is ImportSource.Netdisk -> source.drive.title
    }

    /** 给确认面板看的地址：`;pk;` 密钥、敏感查询参数和 SMB 账号密码都要遮住。 */
    fun displayAddress(source: ImportSource): String = when (source) {
        is ImportSource.Vod -> maskUrl(source.url)
        is ImportSource.Live -> maskUrl(source.url)
        is ImportSource.Conflux -> maskUrl(source.url)
        is ImportSource.ConfluxSubscription -> maskUrl(source.url)
        is ImportSource.Emby -> maskUrl(source.url)
        is ImportSource.WebDav -> maskUrl(source.url)
        is ImportSource.AList -> maskUrl(source.url)
        is ImportSource.Smb -> source.location.displayUrl()
        is ImportSource.Netdisk -> "${source.drive.title}（凭据已隐藏）"
    }

    /** 账号相关的一行说明；没有账号信息返回 null。 */
    fun accountSummary(source: ImportSource): String? = when (source) {
        is ImportSource.Emby -> "用户 ${source.username} · " + if (source.password.isNotEmpty()) "密码已提供" else "空密码"
        is ImportSource.WebDav -> when {
            source.username.isBlank() && source.password.isEmpty() -> "匿名访问"
            else -> "用户 ${source.username.ifBlank { "（空）" }}" + if (source.password.isNotEmpty()) " · 密码已提供" else " · 未提供密码"
        }
        is ImportSource.AList -> listOfNotNull(
            source.username.takeIf { it.isNotBlank() }?.let { "用户 $it" },
            "密码已提供".takeIf { source.password.isNotEmpty() },
            "令牌已提供".takeIf { source.token.isNotBlank() },
            source.path.takeIf { it.isNotBlank() }?.let { "目录 $it" },
        ).ifEmpty { listOf("匿名访问") }.joinToString(" · ")
        is ImportSource.Smb -> {
            val l = source.location
            listOfNotNull(
                if (l.isGuest) "访客" else "用户 ${l.username}",
                l.domain.takeIf { it.isNotBlank() }?.let { "域 $it" },
                "密码已提供".takeIf { l.password.isNotEmpty() },
                "强制加密".takeIf { l.encrypt },
                "SMB1".takeIf { l.smb1 },
                l.encoding.takeIf { it.isNotBlank() }?.let { "编码 $it" },
                "起始路径 /${l.path}".takeIf { l.path.isNotBlank() },
            ).joinToString(" · ")
        }
        is ImportSource.Netdisk -> "凭据通过校验，导入后加密保存在本机"
        else -> null
    }

    fun hasCredentials(source: ImportSource): Boolean = when (source) {
        is ImportSource.Emby, is ImportSource.Netdisk -> true
        is ImportSource.WebDav -> source.username.isNotBlank() || source.password.isNotEmpty()
        is ImportSource.AList -> source.username.isNotBlank() || source.password.isNotEmpty() || source.token.isNotBlank()
        is ImportSource.Smb -> !source.location.isGuest || source.location.password.isNotEmpty() || source.location.domain.isNotBlank()
        else -> false
    }

    /** 确认面板上必须让人看见的风险提示。 */
    fun warnings(source: ImportSource): List<String> = buildList {
        add("只导入你信任的来源；链接由外部传入，确认后才会写入本机。")
        when (source) {
            is ImportSource.Vod -> add("点播配置里可能包含爬虫脚本和解析接口，添加后会立即切换并加载这份配置。")
            is ImportSource.Live -> add("添加后会切换到新加的直播源；加载时会访问列表里的频道地址。")
            is ImportSource.Conflux -> add("Conflux 扩展包是在本机运行的 JavaScript 脚本，安装后会出现在片源与聚合搜索里。")
            is ImportSource.ConfluxSubscription -> add("订阅目录里的扩展包会在添加时自动安装，它们都是在本机运行的 JavaScript 脚本。")
            is ImportSource.Emby -> add("导入后会连到这台服务器并用给出的账号登录；密码只加密保存在本机。")
            is ImportSource.WebDav, is ImportSource.AList -> add("导入前会先连接一次服务器确认可用，账号密码只加密保存在本机。")
            is ImportSource.Smb -> add("导入前会先连接这台设备并确认共享存在；密码只加密保存在本机。")
            is ImportSource.Netdisk -> add("Cookie / token 等同于网盘账号的登录凭据，导入后会写入本机并同步到爬虫目录。")
        }
        if (hasCredentials(source)) add("这条链接带有账号或密码，不要再转发给不信任的人。")
    }

    // ------------------------------------------------------------------------------- 解析

    private fun actionOf(uri: URI): String =
        (uri.host ?: uri.schemeSpecificPart?.substringBefore('?')?.trim('/')?.substringBefore('/') ?: "")
            .ifBlank { uri.path?.trim('/')?.substringBefore('/').orEmpty() }

    private fun build(kind: ImportKind, q: Map<String, String>): ImportSource = when (kind) {
        ImportKind.Vod -> ImportSource.Vod(requireHttpUrl(q["url"]), nameOf(q))
        ImportKind.Live -> ImportSource.Live(requireHttpUrl(q["url"]), nameOf(q))
        ImportKind.Conflux -> ImportSource.Conflux(requireHttpUrl(q["url"]))
        ImportKind.ConfluxSubscription -> ImportSource.ConfluxSubscription(requireHttpUrl(q["url"]))
        ImportKind.Emby -> {
            val username = cleanText(q["username"], "username", 200)
            if (username.isEmpty()) fail("缺少参数 username")
            ImportSource.Emby(requireHttpUrl(q["url"]), username, secret(q["password"], "password"))
        }
        ImportKind.WebDav -> ImportSource.WebDav(
            url = requireHttpUrl(q["url"]),
            username = cleanText(q["username"], "username", 200),
            password = secret(q["password"], "password"),
            name = nameOf(q),
        )
        ImportKind.AList -> ImportSource.AList(
            url = requireHttpUrl(q["url"]),
            path = cleanText(q["path"], "path", 512),
            username = cleanText(q["username"], "username", 200),
            password = secret(q["password"], "password"),
            token = secret(q["token"], "token"),
            name = nameOf(q),
        )
        ImportKind.Smb -> buildSmb(q, nameOf(q))
        ImportKind.Netdisk -> buildNetdisk(q)
    }

    private fun requireHttpUrl(raw: String?, field: String = "url"): String {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) fail("缺少参数 $field")
        if (value.length > MAX_URL_LENGTH) fail("参数 $field 太长")
        if (value.any { it.isISOControl() }) fail("参数 $field 含有非法字符")
        val parsed = value.toHttpUrlOrNull() ?: fail("参数 $field 不是合法的 http(s) 地址")
        if (parsed.scheme != "http" && parsed.scheme != "https") fail("参数 $field 只支持 http:// 或 https:// 地址")
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
            fail("参数 $field 里不能带账号密码，请改用 username / password 参数")
        }
        return value
    }

    private fun buildSmb(q: Map<String, String>, name: String?): ImportSource.Smb {
        val rawUrl = q["url"]?.trim().orEmpty()
        val hostParam = q["host"]?.trim().orEmpty()
        val base: SmbLocation = when {
            rawUrl.isNotEmpty() -> {
                if (rawUrl.length > MAX_URL_LENGTH) fail("参数 url 太长")
                if (rawUrl.any { it.isISOControl() }) fail("参数 url 含有非法字符")
                SmbLocation.parse(rawUrl) ?: fail("参数 url 不是合法的 SMB 地址（形如 smb://user:pass@host/share/path）")
            }
            hostParam.isNotEmpty() -> SmbLocation(
                host = cleanSmbHost(hostParam),
                share = q["share"]?.trim().orEmpty().trimStart('\\', '/'),
                path = cleanText(q["path"], "path", 512).trim('/'),
                username = cleanText(q["username"], "username", 200),
                password = secret(q["password"], "password"),
            )
            else -> fail("缺少参数 url（SMB 地址，形如 smb://host/share）")
        }
        val port = q["port"]?.trim()?.takeIf { it.isNotEmpty() }?.let { p ->
            p.toIntOrNull()?.takeIf { it in 1..65535 } ?: fail("参数 port 必须在 1–65535 之间")
        } ?: base.port
        val encoding = q["encoding"]?.trim()?.takeIf { it.isNotEmpty() }?.let { e ->
            if (e !in SMB_ENCODINGS) fail("参数 encoding 只能是 UTF-8、GBK、GB18030 或 Big5")
            e
        } ?: base.encoding
        val shareOverride = q["share"]?.trim()?.trimStart('\\', '/')?.takeIf { it.isNotEmpty() }
        val path = if (q.containsKey("path")) cleanText(q["path"], "path", 512).trim('/') else base.path.trim('/')
        val location = base.copy(
            host = cleanSmbHost(base.host.trim().removeSurrounding("[", "]")),
            port = port,
            share = shareOverride ?: base.share.trim().trimStart('\\', '/'),
            path = path,
            username = if (q.containsKey("username")) cleanText(q["username"], "username", 200) else base.username,
            password = if (q.containsKey("password")) secret(q["password"], "password") else base.password,
            domain = if (q.containsKey("domain")) cleanText(q["domain"], "domain", 200) else base.domain,
            guest = q["guest"]?.let { parseBool("guest", it) } ?: base.guest,
            encrypt = q["encrypt"]?.let { parseBool("encrypt", it) } ?: base.encrypt,
            smb1 = q["smb1"]?.let { parseBool("smb1", it) } ?: base.smb1,
            encoding = encoding,
        )
        if (location.password.length > MAX_SECRET_LENGTH) fail("参数 password 太长")
        if (location.share.isEmpty()) fail("SMB 地址需要包含共享名，例如 smb://192.168.1.10/影视")
        return ImportSource.Smb(location, name)
    }

    private fun cleanSmbHost(raw: String): String {
        val host = raw.trim().removeSurrounding("[", "]")
        if (host.isEmpty()) fail("SMB 主机地址是空的")
        if (host.length > 253) fail("SMB 主机地址太长")
        if (host.any { it.isISOControl() || it.isWhitespace() || it == '/' || it == '\\' }) fail("SMB 主机地址不合法")
        return host
    }

    private fun buildNetdisk(q: Map<String, String>): ImportSource.Netdisk {
        val key = q["drive"]?.trim()?.lowercase().orEmpty()
        if (key.isEmpty()) fail("缺少参数 drive")
        val drive = NetdiskDrive.of(key)
            ?: fail("无法识别网盘：$key（可选：${NetdiskDrive.entries.joinToString("、") { it.key }}）")
        val raw = q["credential"] ?: q["cookie"] ?: q["token"] ?: fail("缺少参数 credential")
        if (raw.length > MAX_SECRET_LENGTH) fail("参数 credential 太长")
        val normalized = NetdiskCredentials.normalize(drive, raw)
        if (normalized.isEmpty()) fail(NetdiskCredentials.invalidMessage(drive))
        return ImportSource.Netdisk(drive, normalized)
    }

    private fun nameOf(q: Map<String, String>): String? =
        cleanText(q["name"], "name", MAX_NAME_LENGTH).takeIf { it.isNotEmpty() }

    private fun cleanText(raw: String?, field: String, max: Int): String {
        val value = raw.orEmpty().trim().filterNot { it.isISOControl() }
        if (value.length > max) fail("参数 $field 太长（最多 $max 个字符）")
        return value
    }

    /** 密码 / 令牌不裁剪空白；只限制长度和 NUL。 */
    private fun secret(raw: String?, field: String): String {
        val value = raw.orEmpty()
        if (value.length > MAX_SECRET_LENGTH) fail("参数 $field 太长")
        if (value.contains('\u0000')) fail("参数 $field 含有非法字符")
        return value
    }

    private fun parseBool(field: String, raw: String): Boolean = when (raw.trim().lowercase()) {
        "1", "true", "yes", "on" -> true
        "0", "false", "no", "off" -> false
        else -> fail("参数 $field 只能是 true 或 false")
    }

    private fun fail(message: String): Nothing = throw IllegalArgumentException(message)

    private fun query(raw: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (part in raw.split('&')) {
            if (part.isEmpty()) continue
            val key = part.substringBefore('=')
            val value = part.substringAfter('=', "")
            out[decode(key)] = decode(value)
        }
        return out
    }

    private fun decode(value: String): String = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    // ------------------------------------------------------------------------------- 辅助

    private fun hostOf(url: String): String? =
        url.substringBefore(";pk;").trim().toHttpUrlOrNull()?.host?.removePrefix("www.")?.takeIf { it.isNotBlank() }

    private fun urlName(url: String, fallback: String): String {
        val last = url.substringBefore(';').substringBefore('?').trimEnd('/').substringAfterLast('/')
            .let { runCatching { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }.getOrDefault(it) }
            .substringBeforeLast('.')
            .takeIf { it.isNotBlank() && it.length <= 60 }
        return last ?: hostOf(url) ?: fallback
    }

    /** `;pk;` 密钥、常见的敏感查询参数都打码；整条地址太长时截断显示。 */
    private fun maskUrl(url: String): String {
        val pk = url.indexOf(";pk;")
        val masked = if (pk >= 0) {
            url.substring(0, pk) + ";pk;$MASK"
        } else {
            SECRET_QUERY.replace(url) { m -> m.groupValues[1] + MASK }
        }
        return if (masked.length > 300) masked.take(299) + "…" else masked
    }

    private fun smbUrl(l: SmbLocation): String = buildString {
        append("smb://")
        if (l.username.isNotEmpty() || l.password.isNotEmpty() || l.domain.isNotEmpty()) {
            if (l.domain.isNotEmpty()) append(enc(l.domain)).append(';')
            append(enc(l.username))
            if (l.password.isNotEmpty()) append(':').append(enc(l.password))
            append('@')
        }
        val host = if (l.host.contains(':') && !l.host.startsWith("[")) "[${l.host}]" else l.host
        append(host)
        if (l.port != SmbLocation.DEFAULT_PORT) append(':').append(l.port)
        if (l.share.isNotEmpty()) append('/').append(enc(l.share))
        l.path.split('/').filter { it.isNotEmpty() }.forEach { append('/').append(enc(it)) }
    }
}
