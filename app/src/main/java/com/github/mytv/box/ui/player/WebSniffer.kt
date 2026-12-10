package com.github.mytv.box.ui.player

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.github.mytv.box.tvbox.SniffPage
import com.github.mytv.box.tvbox.sniff.Sniffer
import kotlinx.coroutines.delay
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicBoolean

// ---------------------------------------------------------------------------------------------
// 网页嗅探（设计稿 S11 第二屏，规范 §5.7）：后台 WebView 打开解析页，拦每个子请求——广告返回空响应，
// 第一个判成视频的地址带上网页的请求头（Referer、UA、Cookie）交给播放器，立即停止。
// 每页最多 20 秒；站点 click（「页面片段;JS」）原样执行。
// ---------------------------------------------------------------------------------------------

enum class SniffLogKind { Request, Ad, Hit }

data class SniffLog(val url: String, val kind: SniffLogKind)

/** 一个嗅探页面的状态：WebView、计数和请求日志（界面线程读，拦截线程写的部分先投递到主线程）。 */
@Stable
class SniffSession(context: Context, val page: SniffPage, private val sniffer: Sniffer, private val siteClick: String?) {
    var checked by mutableIntStateOf(0)
        private set
    var ads by mutableIntStateOf(0)
        private set
    var clicked by mutableStateOf(false)
        private set
    var currentUrl by mutableStateOf(page.url)
        private set
    val log = mutableStateListOf<SniffLog>()
    private val done = AtomicBoolean(false)
    @Volatile private var pageUrl: String = page.url
    var onHit: (String, Map<String, String>) -> Unit = { _, _ -> }

    @SuppressLint("SetJavaScriptEnabled")
    val webView: WebView = WebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        isFocusable = false
        isFocusableInTouchMode = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            loadWithOverviewMode = true
            useWideViewPort = true
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            blockNetworkImage = true
            page.headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.let { userAgentString = it.value }
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        webChromeClient = WebChromeClient()
        webViewClient = Client()
    }
    private val userAgent: String = webView.settings.userAgentString

    fun start() {
        val headers = page.headers.filterKeys { !it.equals("User-Agent", true) }
        webView.loadUrl(page.url, headers)
    }

    /** 再执行一次点击脚本（有的播放器要等页面里的脚本初始化完）。 */
    fun runScripts() {
        if (done.get()) return
        val url = pageUrl
        val scripts = sniffer.pageScripts(url) + listOfNotNull(page.click?.takeIf(String::isNotBlank)) + sniffer.clickScripts(url, siteClick)
        if (scripts.isEmpty()) return
        scripts.distinct().forEach { webView.evaluateJavascript(it, null) }
        clicked = true
    }

    fun destroy() {
        done.set(true)
        webView.apply {
            stopLoading()
            webViewClient = WebViewClient()
            (parent as? ViewGroup)?.removeView(this)
            loadUrl("about:blank")
            clearHistory()
            removeAllViews()
            destroy()
        }
    }

    private fun record(entry: SniffLog) {
        mainHandler.post {
            checked++
            if (entry.kind == SniffLogKind.Ad) ads++
            log += entry
            if (log.size > MAX_LOG) log.removeRange(0, log.size - MAX_LOG)
        }
    }

    private inner class Client : WebViewClient() {
        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            pageUrl = url
            currentUrl = url
        }

        override fun onPageFinished(view: WebView, url: String) {
            pageUrl = url
            runScripts()
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val scheme = request.url.scheme?.lowercase()
            // 网页想拉起别的应用（intent://、weixin:// …）时拦下
            return scheme != "http" && scheme != "https"
        }

        @SuppressLint("WebViewClientOnReceivedSslError")
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            // 与 TVBox 一致：解析页证书常有问题，嗅探页里继续加载（页面不接触用户数据）
            handler.proceed()
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (done.get()) return empty()
            val url = request.url.toString()
            if (url.startsWith("data:") || url.startsWith("blob:")) return null
            val page = pageUrl
            if (sniffer.isAd(url)) {
                record(SniffLog(url, SniffLogKind.Ad))
                return empty()
            }
            if (sniffer.isMedia(url, page, null)) {
                if (!done.compareAndSet(false, true)) return empty()
                record(SniffLog(url, SniffLogKind.Hit))
                val headers = LinkedHashMap<String, String>()
                request.requestHeaders?.forEach { (k, v) ->
                    if (!k.equals("Range", true) && !k.equals("Accept-Encoding", true)) headers[k] = v
                }
                if (headers.keys.none { it.equals("Referer", true) }) headers["Referer"] = page
                if (headers.keys.none { it.equals("User-Agent", true) }) headers["User-Agent"] = userAgent
                CookieManager.getInstance().getCookie(url)?.takeIf(String::isNotBlank)?.let { headers["Cookie"] = it }
                mainHandler.post { onHit(url, headers) }
                return empty()
            }
            record(SniffLog(url, SniffLogKind.Request))
            return null
        }

        private fun empty() = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
    }

    companion object {
        const val MAX_LOG = 60
    }
}

/**
 * 嗅探器本体加上 S11 的卡片：网页缩略、点击脚本提示、请求计数与日志、倒计时环。
 * [concurrent] 时同时打开所有页面（最多 4 个），否则只开 [pageIndex] 那一页。
 * [compact] 为 true 时只显示一行状态（电视的横排步骤条下方）。
 */
@Composable
fun WebSniffer(
    pages: List<SniffPage>,
    pageIndex: Int,
    concurrent: Boolean,
    sniffer: Sniffer,
    siteClick: String?,
    onHit: (String, Map<String, String>) -> Unit,
    onPageFailed: (Int, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val hit by rememberUpdatedState(onHit)
    val failed by rememberUpdatedState(onPageFailed)
    val active = if (concurrent) pages.take(4) else listOfNotNull(pages.getOrNull(pageIndex))
    val sessions = active.map { page ->
        key(page.url) {
            val session = remember { SniffSession(context, page, sniffer, siteClick) }
            session.onHit = { url, headers -> hit(url, headers) }
            DisposableEffect(session) {
                session.start()
                onDispose { session.destroy() }
            }
            session
        }
    }
    val first = sessions.firstOrNull() ?: return
    val total = Sniffer.TIMEOUT_MILLIS
    var remaining by remember(pageIndex, concurrent) { mutableLongStateOf(total) }
    LaunchedEffect(pageIndex, concurrent, pages) {
        val began = SystemClock.elapsedRealtime()
        var clickedAgain = false
        while (true) {
            val elapsed = SystemClock.elapsedRealtime() - began
            remaining = (total - elapsed).coerceAtLeast(0)
            if (!clickedAgain && elapsed > 3_000) {
                // 页面里的播放器常常要等脚本跑完才接得住点击
                sessions.forEach { it.runScripts() }
                clickedAgain = true
            }
            if (remaining <= 0) {
                failed(pageIndex, "20 秒内没有视频请求")
                break
            }
            delay(250)
        }
    }

    Surface(modifier, shape = RoundedCornerShape(20.dp), color = Color(0xFF15161A), contentColor = Color.White) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // 网页缩成小卡片：WebView 按 640×360 排版后整体缩小，页面不会因为窗口太小换成手机版式
                Box(Modifier.size(160.dp, 90.dp).clip(RoundedCornerShape(10.dp)).background(Color.Black)) {
                    sessions.forEachIndexed { i, s ->
                        AndroidView(
                            factory = { s.webView.also { (it.parent as? ViewGroup)?.removeView(it) } },
                            modifier = Modifier
                                .wrapContentSize(Alignment.TopStart, unbounded = true)
                                .requiredSize(640.dp, 360.dp)
                                .graphicsLayer {
                                    transformOrigin = TransformOrigin(0f, 0f)
                                    scaleX = 0.25f
                                    scaleY = 0.25f
                                    alpha = if (i == 0) 1f else 0f
                                },
                        )
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Lock, null, Modifier.size(14.dp), tint = Color.White.copy(alpha = .6f))
                        Text(
                            first.currentUrl.substringAfter("://"), Modifier.padding(start = 4.dp),
                            style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = .75f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (first.page.parseName.isNotBlank()) {
                        Text(first.page.parseName + if (concurrent && sessions.size > 1) " 等 ${sessions.size} 个页面" else "", style = MaterialTheme.typography.titleSmall)
                    }
                    if (sessions.any { it.clicked }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.TouchApp, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                            Text("已执行站点点击脚本", Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                Box(contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(progress = { remaining / total.toFloat() }, modifier = Modifier.size(40.dp), strokeWidth = 3.dp)
                    Text("${(remaining + 999) / 1000}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
            Text(
                "已检查 ${sessions.sumOf { it.checked }} 个请求，拦掉广告 ${sessions.sumOf { it.ads }} 个",
                style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = .7f),
            )
            // 设计稿 S11：请求日志完整保留、可滚动；新请求进来时跟到底部
            val logState = rememberScrollState()
            LaunchedEffect(first.log.size) { logState.animateScrollTo(logState.maxValue) }
            Column(
                Modifier.heightIn(max = 180.dp).verticalScroll(logState),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                first.log.forEach { entry ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        val (label, color) = when (entry.kind) {
                            SniffLogKind.Hit -> "命中" to MaterialTheme.colorScheme.primary
                            SniffLogKind.Ad -> "广告" to Color(0xFFE57373)
                            SniffLogKind.Request -> "GET" to Color.White.copy(alpha = .5f)
                        }
                        Text(label, Modifier.width(36.dp), color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text(
                            entry.url.substringAfter("://"), color = if (entry.kind == SniffLogKind.Hit) color else Color.White.copy(alpha = .7f),
                            fontSize = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            textDecoration = if (entry.kind == SniffLogKind.Ad) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
                        )
                    }
                }
            }
        }
    }
}
