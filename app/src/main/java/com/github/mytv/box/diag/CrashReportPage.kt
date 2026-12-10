package com.github.mytv.box.diag

import com.github.mytv.box.tvbox.LocalRequest
import com.github.mytv.box.tvbox.LocalResponse
import com.github.mytv.box.tvbox.LocalRoute

/**
 * 电视崩溃提示里「用手机看报告」的页面（设计稿 S23「手机看报告」）：同一个本地服务提供 `/report`，
 * 只在电视上的对话框打开时可以访问——对话框打开时 [register]、关闭时撤掉，平时这个地址是 404。
 * 页面上有「复制」和「去 GitHub 反馈」；颜色跟随电视当前的主题。
 */
class CrashReportPageRoute : LocalRoute {
    override val prefix: String = PATH

    @Volatile private var page: ByteArray? = null

    /** 对话框打开：放上这一页。 */
    fun open(html: String) {
        page = html.toByteArray(Charsets.UTF_8)
    }

    /** 对话框关闭：之后访问 404。 */
    fun close() {
        page = null
    }

    val isOpen: Boolean get() = page != null

    override fun handle(request: LocalRequest): LocalResponse? {
        if (request.path != PATH && request.path != "$PATH/") return null
        if (request.method != "GET" && request.method != "HEAD") return LocalResponse.text(405, "只支持 GET")
        val bytes = page ?: return LocalResponse.text(404, "报告页面已关闭：在电视上重新打开崩溃提示后再扫码。")
        return LocalResponse(
            200, "text/html; charset=utf-8", bytes.inputStream(), bytes.size.toLong(),
            mapOf(
                "Cache-Control" to "no-store",
                "X-Content-Type-Options" to "nosniff",
                "Referrer-Policy" to "no-referrer",
                "Content-Security-Policy" to "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; base-uri 'none'; form-action 'none'",
            ),
        )
    }

    companion object {
        const val PATH = "/report"
    }
}

/** 页面用的几种颜色（`#RRGGBB`），由电视当前的 Material 配色换算过来。 */
data class PageColors(
    val background: String = "#141218",
    val surfaceHigh: String = "#2B2930",
    val onSurface: String = "#E6E0E9",
    val onSurfaceVariant: String = "#CAC4D0",
    val primary: String = "#D0BCFF",
    val onPrimary: String = "#381E72",
    val tonal: String = "#4A4458",
    val onTonal: String = "#E8DEF8",
    val error: String = "#F2B8B5",
    val outline: String = "#49454F",
    val dark: Boolean = true,
)

/** 报告页的 HTML（纯函数，单元测试覆盖转义）。报告全文放在 `<pre>` 里，复制取它的 textContent。 */
object CrashReportPage {
    fun html(report: CrashReport, whenText: String, colors: PageColors = PageColors()): String {
        val issue = CrashReportText.issueUrl(report.issueTitle(), hasReport = true)
        val activity = report.activity.takeIf { it.isNotBlank() && it != "未知" }?.let { "当时$it。" }.orEmpty()
        val c = colors
        return """<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<meta name="color-scheme" content="${if (c.dark) "dark" else "light"}">
<title>myBox 崩溃报告</title>
<style>
:root{--bg:${c.background};--high:${c.surfaceHigh};--on:${c.onSurface};--var:${c.onSurfaceVariant};--primary:${c.primary};--on-primary:${c.onPrimary};--tonal:${c.tonal};--on-tonal:${c.onTonal};--error:${c.error};--outline:${c.outline}}
*{box-sizing:border-box}
html{-webkit-text-size-adjust:100%}
body{margin:0;background:var(--bg);color:var(--on);font:15px/1.6 system-ui,-apple-system,"PingFang SC","Noto Sans SC","Microsoft YaHei",sans-serif}
main{max-width:760px;margin:0 auto;padding:24px 16px 0}
.label{color:var(--error);font-weight:600;font-size:13px;letter-spacing:.02em}
h1{font-size:22px;line-height:1.3;margin:6px 0 8px}
.note{color:var(--var);margin:0 0 12px}
.env{display:inline-block;color:var(--var);font-size:13px;border:1px solid var(--outline);border-radius:8px;padding:2px 8px;margin-bottom:14px;word-break:break-word}
pre{margin:0;background:var(--high);border-radius:16px;padding:14px;white-space:pre-wrap;word-break:break-word;overflow-wrap:anywhere;font:12.5px/1.55 ui-monospace,"SF Mono",Menlo,Consolas,"Roboto Mono",monospace;-webkit-user-select:text;user-select:text}
.actions{position:sticky;bottom:0;display:flex;gap:10px;padding:14px 0 calc(14px + env(safe-area-inset-bottom));background:linear-gradient(to bottom,transparent,var(--bg) 35%)}
.btn{flex:1;min-height:48px;border:0;border-radius:24px;font:inherit;font-weight:600;display:inline-flex;align-items:center;justify-content:center;text-decoration:none;cursor:pointer;padding:0 16px}
.tonal{background:var(--tonal);color:var(--on-tonal)}
.filled{background:var(--primary);color:var(--on-primary)}
.btn:focus-visible{outline:3px solid var(--on);outline-offset:2px}
#toast{position:fixed;left:50%;bottom:88px;transform:translateX(-50%);max-width:calc(100% - 32px);background:var(--on);color:var(--bg);padding:10px 16px;border-radius:12px;font-size:14px;opacity:0;transition:opacity .2s;pointer-events:none}
#toast.show{opacity:1}
</style></head>
<body><main>
<div class="label">上次意外退出</div>
<h1>myBox ${esc(whenText)} 退出了</h1>
<p class="note">${esc(activity)}报告已经去掉了 Cookie、令牌和网址里的密码。点「去 GitHub 反馈」会先复制报告，到 GitHub 页面粘贴到正文；粘贴前看一眼有没有个人信息。</p>
<div class="env">${esc(report.environment)}</div>
<pre id="report">${esc(report.text)}</pre>
<div class="actions"><button class="btn tonal" id="copy" type="button">复制</button><a class="btn filled" id="gh" href="${esc(issue)}" target="_blank" rel="noopener noreferrer">去 GitHub 反馈</a></div>
</main>
<div id="toast" role="status" aria-live="polite"></div>
<script>
(function(){
var report=document.getElementById('report');var toastEl=document.getElementById('toast');var timer=0;
function toast(t){toastEl.textContent=t;toastEl.className='show';clearTimeout(timer);timer=setTimeout(function(){toastEl.className=''},2800)}
function legacy(text){var ta=document.createElement('textarea');ta.value=text;ta.setAttribute('readonly','');ta.style.position='fixed';ta.style.top='-1000px';ta.style.opacity='0';document.body.appendChild(ta);ta.focus();ta.select();try{ta.setSelectionRange(0,text.length)}catch(e){}var ok=false;try{ok=document.execCommand('copy')}catch(e){}document.body.removeChild(ta);return ok}
function selectAll(){var r=document.createRange();r.selectNodeContents(report);var s=window.getSelection();s.removeAllRanges();s.addRange(r)}
function copy(done){var text=report.textContent;if(legacy(text)){done(true);return}
if(navigator.clipboard&&window.isSecureContext){navigator.clipboard.writeText(text).then(function(){done(true)},function(){done(false)})}else{done(false)}}
document.getElementById('copy').addEventListener('click',function(){copy(function(ok){if(ok){toast('已复制完整报告')}else{selectAll();toast('浏览器不让直接复制，已选中全文，长按复制')}})});
document.getElementById('gh').addEventListener('click',function(){copy(function(ok){toast(ok?'报告已复制，在 GitHub 页面粘贴到正文':'先长按复制报告，再到 GitHub 页面粘贴')})});
})();
</script>
</body></html>
"""
    }

    /** HTML 转义：报告里的日志可能带 `<script>` 之类的东西。 */
    fun esc(s: String): String = buildString(s.length + 16) {
        s.forEach { ch ->
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(ch)
            }
        }
    }
}
