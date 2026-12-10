package com.github.mytv.box.library.drive

import com.github.mytv.box.tvbox.LocalRequest
import com.github.mytv.box.tvbox.LocalResponse
import com.github.mytv.box.tvbox.LocalRoute
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

/** 手机上填好、交给电视去连接的 SMB 账号（设计稿 S16「电视上添加 SMB：账号由手机填写」）。 */
data class SmbPhoneCreds(
    val username: String,
    val password: String,
    val domain: String = "",
    val guest: Boolean = false,
    val encoding: String = "",
)

/** 一次电视扫码填写会话：10 分钟有效，只接受一次提交，密码不落盘。 */
class SmbFillSession internal constructor(
    val token: String,
    val host: String,
    val name: String,
    val expiresAt: Long,
    private val clock: () -> Long,
) {
    @Volatile var opened: Boolean = false
    @Volatile var creds: SmbPhoneCreds? = null

    fun markOpened() {
        opened = true
    }

    fun isExpired(): Boolean = clock() >= expiresAt

    fun matches(token: String?): Boolean =
        token != null && MessageDigest.isEqual(token.toByteArray(Charsets.UTF_8), this.token.toByteArray(Charsets.UTF_8))

    fun remainingSeconds(): Long = ((expiresAt - clock()) / 1000).coerceAtLeast(0)

    /** 电视取走手机填写的账号（取走后清空）。 */
    fun take(): SmbPhoneCreds? = creds.also { creds = null }
}

/**
 * 挂在本机服务上的 `/smb-fill` 页面：电视添加 SMB 时显示二维码，手机打开后填用户名和密码。
 * 连接和列共享都由电视完成，账号只在内存里用一次（设计稿 S16）。
 */
class SmbFillRoute(
    private val clock: () -> Long = System::currentTimeMillis,
    private val newToken: () -> String = { randomToken() },
) : LocalRoute {
    override val prefix: String = PATH

    @Volatile
    private var session: SmbFillSession? = null

    fun start(host: String, name: String): SmbFillSession {
        val s = SmbFillSession(newToken(), host, name, clock() + SESSION_MILLIS, clock)
        session = s
        return s
    }

    fun stop(s: SmbFillSession? = null) {
        if (s == null || session === s) session = null
    }

    override fun handle(request: LocalRequest): LocalResponse? {
        val path = request.path.trimEnd('/')
        if (path != PATH && path != "$PATH/submit") return null
        val s = session
        if (s == null || !s.matches(request.params["t"])) {
            return page(404, messagePage("二维码已失效", "请在电视上重新打开添加 SMB 页面，再扫一次新的二维码。"))
        }
        if (s.isExpired()) {
            session = null
            return page(410, messagePage("二维码已过期", "二维码 10 分钟内有效，请让电视刷新后再扫。"))
        }
        return when (path) {
            PATH -> if (request.method == "GET" || request.method == "HEAD") {
                s.markOpened()
                page(200, formPage(s))
            } else {
                page(405, messagePage("不支持的请求方式", "请用手机浏览器打开这个地址。"))
            }
            else -> submit(s, request)
        }
    }

    private fun submit(s: SmbFillSession, request: LocalRequest): LocalResponse {
        if (request.method != "POST") return page(405, messagePage("不支持的请求方式", "请从填写页面提交。"))
        val guest = request.params["guest"] == "1"
        val username = request.params["u"]?.trim().orEmpty()
        val password = request.params["p"].orEmpty()
        val domain = request.params["d"]?.trim().orEmpty()
        val encoding = request.params["enc"]?.trim().orEmpty()
        if (!guest && username.isEmpty()) {
            return page(400, messagePage("还差用户名", "账号登录需要填用户名；访客登录可以勾选「访客」。"))
        }
        s.creds = SmbPhoneCreds(username, password, domain, guest, encoding)
        return page(200, messagePage("已交给电视", "电视正在用这个账号连接「${s.name}」并列共享；这个网页不留存账号。"))
    }

    private fun formPage(s: SmbFillSession): String = """<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<meta name="referrer" content="no-referrer"><title>给电视添加 SMB 共享</title><style>$CSS</style></head>
<body><main>
<h1>给电视添加共享</h1>
<p class="lead">${esc(s.name)}，${esc(s.host)}。填入账号后由电视连接并列出共享；账号只交给电视，这个网页不留存。</p>
<form class="card" method="post" action="$PATH/submit" autocomplete="off">
<input type="hidden" name="t" value="${esc(s.token)}">
<label for="u">用户名</label>
<input id="u" name="u" type="text" autocapitalize="none" spellcheck="false" maxlength="128" placeholder="lin">
<label for="p">密码</label>
<input id="p" name="p" type="password" maxlength="256">
<label class="check"><input type="checkbox" name="guest" value="1" onchange="document.getElementById('u').disabled=this.checked;document.getElementById('p').disabled=this.checked"> 访客登录（不发送账号）</label>
<details><summary>域 / 工作组与文件名编码（一般不用改）</summary>
<label for="d">域 / 工作组</label><input id="d" name="d" type="text" maxlength="64" placeholder="WORKGROUP">
<label for="enc">文件名编码（仅 SMB1 老设备）</label>
<select id="enc" name="enc"><option value="">默认</option><option value="GBK">GBK（简体中文）</option><option value="GB18030">GB18030</option><option value="Big5">Big5</option></select>
</details>
<button class="primary" type="submit">让电视连接并列出共享</button>
</form>
<p class="note">这个页面由电视临时提供，10 分钟后失效；手机关闭后不会保留任何内容。</p>
</main></body></html>"""

    private fun messagePage(title: String, detail: String): String =
        """<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>${esc(title)}</title><style>$CSS</style></head><body><main><h1>${esc(title)}</h1><p class="lead">${esc(detail)}</p></main></body></html>"""

    private fun page(status: Int, html: String): LocalResponse {
        val bytes = html.toByteArray(Charsets.UTF_8)
        return LocalResponse(status, "text/html; charset=utf-8", bytes.inputStream(), bytes.size.toLong(), SECURITY_HEADERS)
    }

    private fun esc(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    companion object {
        const val PATH = "/smb-fill"
        const val SESSION_MILLIS = 10 * 60 * 1000L

        private val SECURITY_HEADERS = mapOf(
            "Cache-Control" to "no-store",
            "Referrer-Policy" to "no-referrer",
            "X-Content-Type-Options" to "nosniff",
            "X-Frame-Options" to "DENY",
            "Content-Security-Policy" to "default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; base-uri 'none'",
        )

        private val random = SecureRandom()

        fun randomToken(): String = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }

        fun displayUrl(base: String): String = base.trimEnd('/') + PATH

        fun qrUrl(base: String, token: String): String = displayUrl(base) + "?t=" + URLEncoder.encode(token, "UTF-8")

        private const val CSS = """
*{box-sizing:border-box}html,body{margin:0;background:#141218;color:#e6e0e9;font:16px/1.5 system-ui,-apple-system,"PingFang SC","Noto Sans SC",sans-serif}
main{max-width:600px;margin:0 auto;padding:20px 16px 40px}h1{font-size:24px;margin:8px 0 4px}p.lead{color:#cac4d0;margin:0 0 16px}
.card{background:#1d1b20;border-radius:20px;padding:16px;margin-bottom:12px}
label{display:block;font-weight:600;margin:12px 0 6px}label.check{font-weight:400;display:flex;gap:8px;align-items:center}
input,select{width:100%;padding:12px 14px;border-radius:12px;border:1px solid #938f99;background:#2b2930;color:#e6e0e9;font:inherit}
input[type=checkbox]{width:auto}button{border:0;border-radius:999px;padding:10px 18px;background:#d0bcff;color:#381e72;font:inherit;font-weight:700}
button.primary{width:100%;margin-top:18px;padding:14px}.note{font-size:13px;color:#938f99}details{margin-top:12px;color:#cac4d0}
"""
    }
}
