package com.github.mytv.box.sync

import com.github.mytv.box.tvbox.LocalRequest
import com.github.mytv.box.tvbox.LocalResponse
import com.github.mytv.box.tvbox.LocalRoute
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.security.MessageDigest
import java.security.SecureRandom

// ---------------------------------------------------------------------------------------------
// 电视扫码设置同步（设计稿 S23「电视扫码设置」「一次性页面」）。做法来自 myMusic 的 SyncSetupServer，
// 只是挂在 S19 的本地服务上（端口不固定，以实际启动的为准），不另开端口：
// - 电视进入「用手机设置同步」时开一个会话：`/sync?t=<随机令牌>`，10 分钟有效，只接受一次提交，
//   请求体不超过 16 KB；离开页面、过期或提交成功后失效；
// - 页面配色跟随电视当前主题，但只下发颜色；页面上不回显任何已有的账号、令牌；
// - 电视屏幕上只显示不带令牌的地址（二维码里才有令牌），不显示令牌和账号；
// - 提交后电视测试连接，手机页面轮询 `/sync/status` 看进度，接下来的流程和手机上一样（第一次连上时问怎么合并）。
// ---------------------------------------------------------------------------------------------

/** 页面配色（#RRGGBB）。只有颜色，不带任何账号信息。 */
data class SyncSetupTheme(
    val background: String = "#141218",
    val surface: String = "#1D1B20",
    val surfaceHigh: String = "#2B2930",
    val primary: String = "#F2B8B5",
    val onPrimary: String = "#601410",
    val primaryContainer: String = "#8C1D18",
    val onPrimaryContainer: String = "#F9DEDC",
    val onSurface: String = "#E6E0E9",
    val onSurfaceVariant: String = "#CAC4D0",
    val outline: String = "#938F99",
    val error: String = "#F2B8B5",
)

/** 手机提交的账号。 */
data class SyncSetupSubmission(val account: SyncAccount, val credentials: SyncCredentials)

/** 手机页面上显示的进度。[state]：idle / working / needs_tv / success / error。 */
data class SyncSetupStatus(val state: String, val title: String, val detail: String)

enum class SyncSetupResult { Accepted, Invalid, Used, Expired, NotFound }

@Serializable
internal class SetupRequest(
    val provider: String = "",
    val url: String = "",
    val username: String = "",
    val password: String = "",
    val directory: String = SyncAccount.DEFAULT_DIRECTORY,
    val token: String = "",
    val remote: String = "",
)

/**
 * 一次会话。线程安全：本地服务每个连接一个线程。
 */
class SyncSetupSession internal constructor(
    val token: String,
    val expiresAt: Long,
    val theme: SyncSetupTheme,
    private val clock: () -> Long,
    private val onSubmit: (SyncSetupSubmission) -> Unit,
    private val statusProvider: () -> SyncSetupStatus,
) {
    @Volatile var submitted: Boolean = false
        private set

    /** 手机打开过设置页（电视上显示「手机已打开设置页，等待提交」）。 */
    @Volatile var opened: Boolean = false
        private set

    internal fun markOpened() {
        opened = true
    }

    fun isExpired(): Boolean = clock() >= expiresAt

    fun matches(candidate: String?): Boolean =
        candidate != null && MessageDigest.isEqual(candidate.toByteArray(Charsets.UTF_8), token.toByteArray(Charsets.UTF_8))

    @Synchronized
    fun submit(submission: SyncSetupSubmission): SyncSetupResult {
        if (isExpired()) return SyncSetupResult.Expired
        if (submitted) return SyncSetupResult.Used
        submitted = true
        onSubmit(submission)
        return SyncSetupResult.Accepted
    }

    fun status(): SyncSetupStatus =
        if (!submitted) SyncSetupStatus("idle", "等待提交", "填好以后点「交给电视」。") else statusProvider()

    /** 剩余秒数（电视上倒计时）。 */
    fun remainingSeconds(): Long = ((expiresAt - clock()) / 1000).coerceAtLeast(0)
}

/**
 * 挂在本地服务上的 `/sync` 路由。同一时间只有一个会话；没有会话时所有请求都是 404。
 */
class SyncSetupRoute(
    private val clock: () -> Long = System::currentTimeMillis,
    private val newToken: () -> String = ::randomToken,
) : LocalRoute {
    override val prefix: String = PATH

    @Volatile private var session: SyncSetupSession? = null

    private val json = Json { ignoreUnknownKeys = true }

    /** 开一个新会话（旧的作废）。 */
    fun start(theme: SyncSetupTheme, onSubmit: (SyncSetupSubmission) -> Unit, status: () -> SyncSetupStatus): SyncSetupSession {
        val s = SyncSetupSession(newToken(), clock() + SESSION_MILLIS, theme, clock, onSubmit, status)
        session = s
        return s
    }

    /** 离开电视上的设置页：会话作废。 */
    fun stop(s: SyncSetupSession? = null) {
        if (s == null || session === s) session = null
    }

    val current: SyncSetupSession? get() = session

    override fun handle(request: LocalRequest): LocalResponse? {
        val path = request.path.trimEnd('/')
        if (path != PATH && path != "$PATH/connect" && path != "$PATH/status") return null
        val s = session
        if (s == null || !s.matches(request.params["t"])) {
            return if (path == PATH) page(404, messagePage("二维码已失效", "请在电视上重新打开「用手机设置同步」，再扫一次新的二维码。"))
            else error(404, "二维码已失效，请重新扫码")
        }
        if (s.isExpired()) {
            session = null
            return if (path == PATH) page(410, messagePage("二维码已过期", "二维码 10 分钟内有效。请在电视上换一个二维码再扫。"))
            else error(410, "二维码已过期，请在电视上换一个二维码")
        }
        return when (path) {
            PATH -> if (request.method == "GET" || request.method == "HEAD") {
                s.markOpened()
                page(200, setupPage(s.theme))
            } else {
                error(405, "不支持的请求方式")
            }
            "$PATH/status" -> {
                val st = s.status()
                jsonResponse(200, buildJsonObject { put("state", st.state); put("title", st.title); put("detail", st.detail) }.toString())
            }
            else -> connect(s, request)
        }
    }

    private fun connect(s: SyncSetupSession, request: LocalRequest): LocalResponse {
        if (request.method != "POST") return error(405, "不支持的请求方式")
        if (request.bodyFile != null) return error(413, "请求内容过大")
        val body = request.body ?: return error(400, "没有收到内容")
        if (body.size > MAX_BODY_BYTES) return error(413, "请求内容过大")
        val parsed = try {
            json.decodeFromString(SetupRequest.serializer(), body.toString(Charsets.UTF_8))
        } catch (_: Exception) {
            return error(400, "内容格式不对")
        }
        val submission = validate(parsed) ?: return error(400, invalidMessage(parsed.provider))
        return when (s.submit(submission)) {
            SyncSetupResult.Accepted -> jsonResponse(202, buildJsonObject { put("state", "working"); put("title", "已交给电视"); put("detail", "电视正在测试连接…") }.toString())
            SyncSetupResult.Used -> error(409, "这个二维码已经用过了。要改的话，请在电视上换一个二维码")
            SyncSetupResult.Expired -> error(410, "二维码已过期，请在电视上换一个二维码")
            else -> error(400, "提交失败")
        }
    }

    private fun invalidMessage(provider: String) = when (SyncBackendKind.of(provider)) {
        SyncBackendKind.WebDav -> "请检查服务器地址、用户名和密码"
        null -> "请选择同步方式"
        else -> "请填写访问令牌；Gist / 代码片段 ID 不超过 2048 个字符"
    }

    private fun page(status: Int, html: String): LocalResponse {
        val bytes = html.toByteArray(Charsets.UTF_8)
        return LocalResponse(status, "text/html; charset=utf-8", bytes.inputStream(), bytes.size.toLong(), SECURITY_HEADERS)
    }

    private fun jsonResponse(status: Int, text: String): LocalResponse {
        val bytes = text.toByteArray(Charsets.UTF_8)
        return LocalResponse(status, "application/json; charset=utf-8", bytes.inputStream(), bytes.size.toLong(), SECURITY_HEADERS)
    }

    private fun error(status: Int, message: String): LocalResponse = jsonResponse(status, buildJsonObject { put("error", message) }.toString())

    companion object {
        const val PATH = "/sync"
        const val SESSION_MILLIS = 10 * 60 * 1000L
        const val MAX_BODY_BYTES = 16 * 1024
        private const val MAX_SECRET = 1024
        private const val MAX_FIELD = 512
        private const val MAX_REMOTE = 2048

        private val SECURITY_HEADERS = mapOf(
            "Cache-Control" to "no-store",
            "Referrer-Policy" to "no-referrer",
            "X-Content-Type-Options" to "nosniff",
            "X-Frame-Options" to "DENY",
            "Content-Security-Policy" to "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; img-src data:; form-action 'none'; base-uri 'none'",
        )

        private val random = SecureRandom()

        /** 128 位随机令牌，十六进制。 */
        fun randomToken(): String = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }

        /** 地址（不带令牌，电视屏幕上显示这个）。 */
        fun displayUrl(base: String): String = base.trimEnd('/') + PATH

        /** 二维码里的地址（带令牌）。 */
        fun qrUrl(base: String, token: String): String = displayUrl(base) + "?t=" + token

        internal fun validate(r: SetupRequest): SyncSetupSubmission? = when (SyncBackendKind.of(r.provider)) {
            SyncBackendKind.WebDav -> {
                val url = normalizeWebDavUrl(r.url)
                val user = r.username.trim()
                val dir = normalizeDirectory(r.directory)
                if (url == null || r.url.length > MAX_REMOTE || user.isEmpty() || user.length > MAX_FIELD ||
                    r.password.isEmpty() || r.password.length > MAX_SECRET || dir.length > MAX_FIELD
                ) {
                    null
                } else {
                    SyncSetupSubmission(SyncAccount(SyncBackendKind.WebDav.id, url = url.toString(), username = user, directory = dir), SyncCredentials(password = r.password))
                }
            }
            SyncBackendKind.Gist, SyncBackendKind.Gitee -> {
                val token = r.token.trim()
                if (token.isEmpty() || token.length > MAX_SECRET || r.remote.length > MAX_REMOTE || token.any { it.isWhitespace() }) null
                else SyncSetupSubmission(SyncAccount(r.provider, remoteId = extractRemoteId(r.remote)), SyncCredentials(token = token))
            }
            null -> null
        }

        private fun esc(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

        /** 颜色只接受 #RRGGBB，别的一律换成默认值（防止往 CSS 里塞东西）。 */
        private fun color(v: String, fallback: String): String = if (Regex("^#[0-9A-Fa-f]{6}$").matches(v)) v else fallback

        private fun themeCss(t: SyncSetupTheme): String {
            val d = SyncSetupTheme()
            return ":root{--bg:${color(t.background, d.background)};--surface:${color(t.surface, d.surface)};" +
                "--high:${color(t.surfaceHigh, d.surfaceHigh)};--primary:${color(t.primary, d.primary)};" +
                "--on-primary:${color(t.onPrimary, d.onPrimary)};--pc:${color(t.primaryContainer, d.primaryContainer)};" +
                "--on-pc:${color(t.onPrimaryContainer, d.onPrimaryContainer)};--text:${color(t.onSurface, d.onSurface)};" +
                "--muted:${color(t.onSurfaceVariant, d.onSurfaceVariant)};--outline:${color(t.outline, d.outline)};" +
                "--error:${color(t.error, d.error)}}"
        }

        private const val BASE_CSS = """
*{box-sizing:border-box}html,body{margin:0;background:var(--bg);color:var(--text);font:16px/1.5 system-ui,-apple-system,"PingFang SC","Noto Sans SC",sans-serif}
main{max-width:560px;margin:0 auto;padding:20px 16px 40px}
h1{font-size:24px;margin:8px 0 4px}p.lead{color:var(--muted);margin:0 0 20px}
.card{background:var(--surface);border-radius:24px;padding:20px;margin-bottom:16px}
.seg{display:flex;gap:6px;background:var(--high);border-radius:999px;padding:4px;margin-bottom:16px}
.seg button{flex:1;border:0;border-radius:999px;padding:10px 6px;background:transparent;color:var(--text);font:inherit;font-weight:600}
.seg button[aria-pressed=true]{background:var(--primary);color:var(--on-primary)}
.chips{display:flex;flex-wrap:wrap;gap:8px;margin-bottom:12px}
.chips button{border:1px solid var(--outline);border-radius:10px;padding:6px 12px;background:transparent;color:var(--text);font:inherit}
.chips button[aria-checked=true]{background:var(--pc);color:var(--on-pc);border-color:transparent}
label{display:block;font-weight:600;margin:12px 0 6px}
input{width:100%;padding:12px 14px;border-radius:12px;border:1px solid var(--outline);background:var(--high);color:var(--text);font:inherit}
input:focus{outline:2px solid var(--primary);border-color:transparent}
.help{font-size:13px;color:var(--muted);margin:6px 0 0}.help a{color:var(--primary)}
.warn{color:var(--error)}
button.primary{width:100%;margin-top:20px;border:0;border-radius:999px;padding:14px;background:var(--primary);color:var(--on-primary);font:inherit;font-weight:700}
button.primary:disabled{opacity:.5}
.status{border-radius:20px;padding:16px;background:var(--pc);color:var(--on-pc)}.status h2{margin:0 0 4px;font-size:18px}.status p{margin:0}
.status.error{background:var(--high);color:var(--error)}
.note{font-size:13px;color:var(--muted)}[hidden]{display:none!important}
"""

        private const val SCRIPT = """
(function(){
var t=new URLSearchParams(location.search).get('t')||'';
var provider='webdav';
var presets={jianguoyun:['https://dav.jianguoyun.com/dav/','坚果云要用「安全选项 › 第三方应用管理」里生成的应用密码，不是登录密码。'],
nas:['https://','群晖、Nextcloud、AList 等，填 WebDAV 的完整地址，如 https://nas.local:5006/。'],
other:['','WebDAV 服务器的完整地址。']};
function q(id){return document.getElementById(id)}
function setProvider(p){provider=p;
document.querySelectorAll('.seg button').forEach(function(b){b.setAttribute('aria-pressed',String(b.dataset.p===p))});
q('dav').hidden=p!=='webdav';q('tok').hidden=p==='webdav';
if(p==='gist'){q('tokenHelp').innerHTML='需要 <b>gist</b> 权限。<a href="https://github.com/settings/tokens/new?scopes=gist&description=myBox" target="_blank" rel="noopener noreferrer">去 GitHub 生成令牌</a>';q('remoteLabel').textContent='Gist ID（可选）';}
if(p==='gitee'){q('tokenHelp').innerHTML='私人令牌需要 <b>gists</b> 权限。<a href="https://gitee.com/profile/personal_access_tokens" target="_blank" rel="noopener noreferrer">去 Gitee 生成令牌</a>';q('remoteLabel').textContent='代码片段 ID（可选）';}
}
function setPreset(k){document.querySelectorAll('.chips button').forEach(function(b){b.setAttribute('aria-checked',String(b.dataset.k===k))});
var cur=q('url').value.trim();var urls=Object.keys(presets).map(function(x){return presets[x][0]});
if(!cur||urls.indexOf(cur)>=0)q('url').value=presets[k][0];q('passHelp').textContent=presets[k][1]+' 密码只由电视加密保存，不会写进同步文件。';}
function show(cls,title,detail){var s=q('status');s.hidden=false;s.className='status '+cls;q('stTitle').textContent=title;q('stDetail').textContent=detail}
function busy(b,label){q('submit').disabled=b;q('submit').textContent=label}
var timer=null,done=false;
function poll(){fetch('/sync/status?t='+encodeURIComponent(t),{cache:'no-store'}).then(function(r){return r.json().then(function(j){return [r.status,j]})}).then(function(x){
var st=x[0],j=x[1];if(st!==200){done=true;show('error','会话已结束',j.error||'请在电视上换一个二维码');busy(true,'会话已结束');return}
if(j.state==='success'){done=true;show('ok',j.title,j.detail);busy(true,'已连接');return}
if(j.state==='error'){done=true;show('error',j.title,j.detail);busy(true,'请在电视上换一个二维码');return}
show('ok',j.title,j.detail);timer=setTimeout(poll,1000)}).catch(function(){timer=setTimeout(poll,2000)})}
q('form').addEventListener('submit',function(e){e.preventDefault();if(done)return;var body;
if(provider==='webdav'){var url=q('url').value.trim();if(!/^https?:\/\/[^\/\s]+/i.test(url)){show('error','还差一点','请填写完整的服务器地址，以 https:// 或 http:// 开头。');return}
if(!q('user').value.trim()){show('error','还差一点','请填写用户名。');return}
if(!q('pass').value){show('error','还差一点','请填写密码。');return}
body={provider:'webdav',url:url,username:q('user').value.trim(),password:q('pass').value,directory:q('dir').value.trim()}}
else{if(!q('token').value.trim()){show('error','还差一点','请填写访问令牌。');return}
body={provider:provider,token:q('token').value.trim(),remote:q('remote').value.trim()}}
busy(true,'正在交给电视…');
fetch('/sync/connect?t='+encodeURIComponent(t),{method:'POST',headers:{'Content-Type':'application/json','X-MyBox-Sync':'1'},body:JSON.stringify(body),cache:'no-store'})
.then(function(r){return r.json().then(function(j){return [r.status,j]})}).then(function(x){var st=x[0],j=x[1];
q('pass').value='';q('token').value='';
if(st===202){show('ok',j.title,j.detail);poll();return}
if(st===400){busy(false,'交给电视');show('error','还差一点',j.error||'请检查填写的内容');return}
done=true;busy(true,'会话已结束');show('error','没有交给电视',j.error||'请在电视上换一个二维码')})
.catch(function(){busy(false,'交给电视');show('error','没连上电视','请确认手机和电视连着同一个 Wi-Fi，再试一次。')})});
document.querySelectorAll('.seg button').forEach(function(b){b.addEventListener('click',function(){if(!done)setProvider(b.dataset.p)})});
document.querySelectorAll('.chips button').forEach(function(b){b.addEventListener('click',function(){if(!done)setPreset(b.dataset.k)})});
q('url').addEventListener('input',function(){var h=/^http:\/\//i.test(q('url').value.trim());q('urlHelp').hidden=!h});
window.addEventListener('pagehide',function(){q('pass').value='';q('token').value='';if(timer)clearTimeout(timer)});
setProvider('webdav');setPreset('jianguoyun');
})();
"""

        private fun setupPage(theme: SyncSetupTheme): String = """<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<meta name="referrer" content="no-referrer"><meta name="theme-color" content="${esc(color(theme.background, SyncSetupTheme().background))}">
<title>设置 myBox 同步</title><style>${themeCss(theme)}$BASE_CSS</style></head>
<body><main>
<h1>设置 myBox 同步</h1>
<p class="lead">在手机上填好，交给电视。电视会自己测试连接，第一次连上已有数据的账号时，在电视上选怎么合并。</p>
<form id="form" class="card" novalidate autocomplete="off">
<div class="seg" role="group" aria-label="同步方式">
<button type="button" data-p="webdav" aria-pressed="true">WebDAV</button>
<button type="button" data-p="gist" aria-pressed="false">GitHub Gist</button>
<button type="button" data-p="gitee" aria-pressed="false">Gitee</button>
</div>
<div id="dav">
<div class="chips" role="radiogroup" aria-label="服务商">
<button type="button" data-k="jianguoyun" role="radio" aria-checked="true">坚果云</button>
<button type="button" data-k="nas" role="radio" aria-checked="false">NAS / Nextcloud</button>
<button type="button" data-k="other" role="radio" aria-checked="false">其它</button>
</div>
<label for="url">服务器地址</label><input id="url" type="url" inputmode="url" autocapitalize="none" spellcheck="false" maxlength="2048">
<p id="urlHelp" class="help warn" hidden>这是 http 地址，密码会明文传输。能用 https 就用 https。</p>
<label for="user">用户名</label><input id="user" type="text" autocapitalize="none" spellcheck="false" maxlength="512">
<label for="pass">密码</label><input id="pass" type="password" autocapitalize="none" spellcheck="false" maxlength="1024">
<p id="passHelp" class="help"></p>
<label for="dir">目录</label><input id="dir" type="text" autocapitalize="none" spellcheck="false" maxlength="512" value="myBox">
<p class="help">同步文件 mybox-sync.json 放在这个目录里，没有会自动建。</p>
</div>
<div id="tok" hidden>
<label for="token">访问令牌</label><input id="token" type="password" autocapitalize="none" spellcheck="false" maxlength="1024">
<p id="tokenHelp" class="help"></p>
<label for="remote" id="remoteLabel">Gist ID（可选）</label><input id="remote" type="text" autocapitalize="none" spellcheck="false" maxlength="2048" placeholder="留空会先找已有的，找不到就新建一个私密的">
</div>
<button id="submit" class="primary" type="submit">交给电视</button>
</form>
<section id="status" class="status" aria-live="polite" hidden><h2 id="stTitle"></h2><p id="stDetail"></p></section>
<p class="note">这个页面由电视临时提供，只能提交一次，10 分钟后失效。密码和令牌只交给电视加密保存，不会写进同步文件，也不会显示在电视屏幕上。</p>
</main><script>$SCRIPT</script></body></html>"""

        private fun messagePage(title: String, detail: String): String = """<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>${esc(title)}</title><style>${themeCss(SyncSetupTheme())}$BASE_CSS</style></head>
<body><main><h1>${esc(title)}</h1><p class="lead">${esc(detail)}</p></main></body></html>"""
    }
}
