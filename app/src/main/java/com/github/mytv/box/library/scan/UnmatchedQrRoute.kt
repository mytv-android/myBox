package com.github.mytv.box.library.scan

import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.scrape.ExternalLinks
import com.github.mytv.box.media.scrape.MatchCandidate
import com.github.mytv.box.tvbox.LocalRequest
import com.github.mytv.box.tvbox.LocalResponse
import com.github.mytv.box.tvbox.LocalRoute
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.runBlocking

// ---------------------------------------------------------------------------------------------
// S21「电视上的待确认：用手机搜」。
//
// 电视进入待确认页时在本地服务（S16 / S19 同一个端口，端口不固定、以实际启动的为准）上开一个一次性页面：
// `/library-match?t=<随机令牌>`，10 分钟有效，离开页面即作废。手机打开后可以搜片名 / 年份，
// 也可以粘贴 TMDB、IMDb、豆瓣、Bangumi 链接；选中候选后提交给电视，电视上再按「确定」采用。
// 页面上不出现任何已有的账号、令牌；只回传候选本身。
// ---------------------------------------------------------------------------------------------

/** 手机选中并提交给电视的候选。 */
data class PhonePick(val unmatchedId: String, val candidate: MatchCandidate)

/** 一次待确认扫码会话。线程安全（本地服务每个连接一个线程）。 */
class UnmatchedQrSession internal constructor(
    val token: String,
    val expiresAt: Long,
    private val clock: () -> Long,
) {
    /** 电视当前处理到哪个待确认条目；手机提交时带上它。 */
    @Volatile var itemId: String? = null

    /** 当前条目是不是剧集（影响候选类型和年份解释）。 */
    @Volatile var episode: Boolean = false

    @Volatile var opened: Boolean = false

    @Volatile var picked: PhonePick? = null

    @Volatile var candidates: Map<String, MatchCandidate> = emptyMap()

    @Volatile var lastError: String? = null

    fun markOpened() {
        opened = true
    }

    fun isExpired(): Boolean = clock() >= expiresAt

    fun matches(candidate: String?): Boolean =
        candidate != null && MessageDigest.isEqual(candidate.toByteArray(Charsets.UTF_8), token.toByteArray(Charsets.UTF_8))

    fun remainingSeconds(): Long = ((expiresAt - clock()) / 1000).coerceAtLeast(0)

    /** 电视取走手机的选择（取走后清空，避免重复弹出）。 */
    fun takePick(): PhonePick? {
        val p = picked ?: return null
        picked = null
        return p
    }
}

/**
 * 挂在本地服务上的 `/library-match` 路由。同一时间只有一个会话；电视离开待确认页时 [stop]。
 */
class UnmatchedQrRoute(
    private val repo: LibraryRepository,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newToken: () -> String = { randomToken() },
) : LocalRoute {
    override val prefix: String = PATH

    @Volatile
    private var session: UnmatchedQrSession? = null

    /** 开一个新会话（旧的作废）。 */
    fun start(itemId: String?, episode: Boolean): UnmatchedQrSession {
        val s = UnmatchedQrSession(newToken(), clock() + SESSION_MILLIS, clock)
        s.itemId = itemId
        s.episode = episode
        session = s
        return s
    }

    /** 电视换了当前条目。 */
    fun update(s: UnmatchedQrSession?, itemId: String?, episode: Boolean) {
        if (s == null || session !== s) return
        s.itemId = itemId
        s.episode = episode
    }

    /** 离开页面：会话作废。 */
    fun stop(s: UnmatchedQrSession? = null) {
        if (s == null || session === s) session = null
    }

    override fun handle(request: LocalRequest): LocalResponse? {
        val path = request.path.trimEnd('/')
        if (path != PATH && path != "$PATH/search" && path != "$PATH/pick") return null
        val s = session
        if (s == null || !s.matches(request.params["t"])) {
            return page(404, messagePage("二维码已失效", "请在电视上重新打开待确认页，再扫一次新的二维码。"))
        }
        if (s.isExpired()) {
            session = null
            return page(410, messagePage("二维码已过期", "二维码 10 分钟内有效。请在电视上换一个二维码再扫。"))
        }
        return when (path) {
            PATH -> if (request.method == "GET" || request.method == "HEAD") {
                s.markOpened()
                page(200, searchPage(s))
            } else {
                error(405, "不支持的请求方式")
            }
            "$PATH/search" -> search(s, request)
            else -> pick(s, request)
        }
    }

    private fun search(s: UnmatchedQrSession, request: LocalRequest): LocalResponse {
        if (request.method != "GET" && request.method != "POST") return error(405, "不支持的请求方式")
        val query = request.params["q"]?.trim().orEmpty()
        if (query.isEmpty()) return page(400, messagePage("还差一点", "请输入片名，或粘贴 TMDB、豆瓣、IMDb、Bangumi 链接。"))
        val year = request.params["year"]?.trim()?.toIntOrNull()
        s.lastError = null
        val results = try {
            runBlocking {
                if (ExternalLinks.parse(query) != null) {
                    listOf(repo.linkCandidate(query, s.episode))
                } else {
                    repo.search(query, year, s.episode)
                }
            }
        } catch (e: MediaException) {
            s.lastError = e.message ?: "搜索失败"
            emptyList()
        } catch (e: Exception) {
            s.lastError = e.message ?: "搜索失败"
            emptyList()
        }
        s.candidates = results.associateBy { key(it) }
        return page(200, resultsPage(s, query, year, results))
    }

    private fun pick(s: UnmatchedQrSession, request: LocalRequest): LocalResponse {
        if (request.method != "POST") return error(405, "不支持的请求方式")
        val key = request.params["key"]?.trim().orEmpty()
        val candidate = s.candidates[key]
            ?: return page(400, messagePage("候选已失效", "请回到搜索页重新搜一次。"))
        val itemId = s.itemId ?: return page(400, messagePage("电视不在待确认页", "请在电视上重新打开待确认页。"))
        s.picked = PhonePick(itemId, candidate)
        return page(200, messagePage("已交给电视", "请在电视上按「确定」采用「${candidate.title}」。"))
    }

    private fun searchPage(s: UnmatchedQrSession): String = """<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<meta name="referrer" content="no-referrer"><title>用手机搜片名</title><style>$CSS</style></head>
<body><main>
<h1>用手机搜片名</h1>
<p class="lead">电视上正在处理一个待确认文件。搜到正确的影片后选一下，电视上按「确定」采用。也可以直接粘贴豆瓣、TMDB、IMDb 或 Bangumi 的作品链接。</p>
<form class="card" method="get" action="$PATH/search" autocomplete="off">
<input type="hidden" name="t" value="${esc(s.token)}">
<label for="q">片名或作品链接</label>
<input id="q" name="q" type="search" autocapitalize="none" spellcheck="false" maxlength="512" placeholder="例如：长夜将尽，或 movie.douban.com/subject/…">
<label for="year">年份（可不填）</label>
<input id="year" name="year" type="number" inputmode="numeric" min="1870" max="2100" value="">
<button class="primary" type="submit">搜索</button>
</form>
<p class="note">这个页面由电视临时提供，只能提交一次搜索会话，10 分钟后失效；手机上不留存任何内容。</p>
</main></body></html>"""

    private fun resultsPage(s: UnmatchedQrSession, query: String, year: Int?, results: List<MatchCandidate>): String {
        val body = StringBuilder()
        body.append("""<h1>搜索结果</h1><p class="lead">「${esc(query)}」${year?.let { "（$it）" } ?: ""}。选一部正确的作品，交给电视确认。</p>""")
        s.lastError?.let { body.append("""<div class="warn card">${esc(it)}</div>""") }
        if (results.isEmpty()) {
            body.append("""<div class="card">没有找到。<a href="$PATH?t=${esc(s.token)}">换个片名或粘贴链接</a>再试。</div>""")
        } else {
            body.append("""<div class="list">""")
            for (c in results) {
                val k = key(c)
                body.append("""<form class="card row" method="post" action="$PATH/pick">
<input type="hidden" name="t" value="${esc(s.token)}"><input type="hidden" name="key" value="${esc(k)}">
<div class="info"><b>${esc(c.title)}</b><span>${listOfNotNull(c.originalTitle?.takeIf { it != c.title }, c.year?.toString(), if (c.type.path == "tv") "剧集" else "电影").joinToString("，" )}</span>
${c.overview?.take(80)?.let { "<small>${esc(it)}</small>" } ?: ""}</div>
<button type="submit">选这部</button>
</form>""")
            }
            body.append("</div>")
        }
        body.append("""<p><a class="back" href="$PATH?t=${esc(s.token)}">重新搜索</a></p>""")
        return "<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1,viewport-fit=cover\"><meta name=\"referrer\" content=\"no-referrer\"><title>搜索结果</title><style>$CSS</style></head><body><main>$body</main></body></html>"
    }

    private fun messagePage(title: String, detail: String): String =
        """<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>${esc(title)}</title><style>$CSS</style></head><body><main><h1>${esc(title)}</h1><p class="lead">${esc(detail)}</p></main></body></html>"""

    private fun page(status: Int, html: String): LocalResponse {
        val bytes = html.toByteArray(Charsets.UTF_8)
        return LocalResponse(status, "text/html; charset=utf-8", bytes.inputStream(), bytes.size.toLong(), SECURITY_HEADERS)
    }

    private fun error(status: Int, message: String): LocalResponse =
        LocalResponse.text(status, message).let { LocalResponse(it.status, "text/plain; charset=utf-8", it.body, it.length, SECURITY_HEADERS) }

    private fun key(c: MatchCandidate) = "${c.type.path}:${c.tmdbId}"

    companion object {
        const val PATH = "/library-match"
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

        /** 地址（不带令牌，电视屏幕上显示）。 */
        fun displayUrl(base: String): String = base.trimEnd('/') + PATH

        /** 二维码里的地址（带令牌）。 */
        fun qrUrl(base: String, token: String): String = displayUrl(base) + "?t=" + URLEncoder.encode(token, "UTF-8")

        private fun esc(s: String): String =
            s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

        private const val CSS = """
*{box-sizing:border-box}html,body{margin:0;background:#141218;color:#e6e0e9;font:16px/1.5 system-ui,-apple-system,"PingFang SC","Noto Sans SC",sans-serif}
main{max-width:600px;margin:0 auto;padding:20px 16px 40px}h1{font-size:24px;margin:8px 0 4px}p.lead{color:#cac4d0;margin:0 0 16px}
.card{background:#1d1b20;border-radius:20px;padding:16px;margin-bottom:12px}
label{display:block;font-weight:600;margin:12px 0 6px}input{width:100%;padding:12px 14px;border-radius:12px;border:1px solid #938f99;background:#2b2930;color:#e6e0e9;font:inherit}
button{border:0;border-radius:999px;padding:10px 18px;background:#d0bcff;color:#381e72;font:inherit;font-weight:700}
button.primary{width:100%;margin-top:18px;padding:14px}.note{font-size:13px;color:#938f99}
.list .row{display:flex;gap:12px;align-items:center}.row .info{flex:1;display:flex;flex-direction:column;gap:2px}.row .info span{color:#cac4d0;font-size:14px}.row .info small{color:#938f99}
.warn{color:#f2b8b5}.back{color:#d0bcff}
"""
    }
}
