package com.github.mytv.box.share

import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.ui.navigation.DetailRoute
import com.github.mytv.box.ui.navigation.DiscoverRoute
import com.github.mytv.box.ui.navigation.FeedbackRoute
import com.github.mytv.box.ui.navigation.HistoryRoute
import com.github.mytv.box.ui.navigation.LiveRoute
import com.github.mytv.box.ui.navigation.SearchQueryRoute
import com.github.mytv.box.ui.navigation.SearchRoute
import com.github.mytv.box.ui.navigation.SettingsRoute
import com.github.mytv.box.ui.navigation.SyncRoute
import com.github.mytv.box.ui.navigation.VodPlayerRoute
import com.github.mytv.box.ui.remote.RemoteManageRoute
import com.github.mytv.box.ui.scan.QrScanRoute
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * myBox 自己的深链接（桌面小组件、长按图标、电视主屏「继续观看」，设计稿 S23）：
 * - `mybox://play?site=&id=&name=&pic=&flag=&ep=` 直接从记录的位置接着播；返回键回到详情页（不经过首页和详情页进入）。
 * - `mybox://detail?site=&id=&name=&pic=`、`mybox://history`、`mybox://search[?q=]`、`mybox://live`、
 *   `mybox://push`（扫码推送：手机上扫电视的推送码或配置二维码；电视上没有摄像头，打开远程管理）、
 *   `mybox://remote`（远程管理）、`mybox://settings[?group=&item=]`、`mybox://sync`、`mybox://feedback`。
 */
sealed interface DeepLinkTarget {
    /** 切换到一级页面（直播、搜索）。 */
    data class SwitchTo(val key: NavKey) : DeepLinkTarget

    /** 返回栈换成「首页 → [stack]」。 */
    data class Stack(val stack: List<NavKey>) : DeepLinkTarget
}

object DeepLinks {
    const val SCHEME = "mybox"

    /** [tv] 为 true 时按电视处理（`mybox://push` 打开远程管理而不是扫码）。 */
    fun parse(link: String, tv: Boolean = false): DeepLinkTarget? {
        val uri = runCatching { URI(link.trim()) }.getOrNull() ?: return null
        if (!uri.scheme.equals(SCHEME, ignoreCase = true)) return null
        // mybox://play?… 的 host 是动作；也接受 mybox:play?… / mybox:///play
        val action = (uri.host ?: uri.schemeSpecificPart?.substringBefore('?')?.trim('/')?.substringBefore('/') ?: "")
            .ifBlank { uri.path?.trim('/')?.substringBefore('/').orEmpty() }.lowercase()
        val q = query(uri.rawQuery ?: uri.schemeSpecificPart?.substringAfter('?', "") ?: "")
        return when (action) {
            "play" -> {
                val site = q["site"] ?: return null
                val id = q["id"] ?: return null
                val name = q["name"].orEmpty()
                val pic = q["pic"]?.takeIf { it.isNotBlank() }
                val detail = DetailRoute(site, id, name, pic)
                val flag = q["flag"]
                if (flag.isNullOrBlank()) {
                    DeepLinkTarget.Stack(listOf(detail))
                } else {
                    val ep = q["ep"]?.toIntOrNull() ?: 0
                    DeepLinkTarget.Stack(listOf(detail, VodPlayerRoute(site, id, name, pic, flag, ep)))
                }
            }
            "detail" -> {
                val site = q["site"] ?: return null
                val id = q["id"] ?: return null
                DeepLinkTarget.Stack(listOf(DetailRoute(site, id, q["name"].orEmpty(), q["pic"]?.takeIf { it.isNotBlank() })))
            }
            "discover" -> DeepLinkTarget.SwitchTo(DiscoverRoute())
            "history" -> DeepLinkTarget.Stack(listOf(HistoryRoute))
            "search" -> q["q"]?.takeIf { it.isNotBlank() }?.let { DeepLinkTarget.Stack(listOf(SearchQueryRoute(it))) }
                ?: DeepLinkTarget.SwitchTo(SearchRoute)
            "live" -> DeepLinkTarget.SwitchTo(LiveRoute)
            "push" -> DeepLinkTarget.Stack(listOf(if (tv) RemoteManageRoute else QrScanRoute))
            "remote" -> DeepLinkTarget.Stack(listOf(RemoteManageRoute))
            "settings" -> DeepLinkTarget.Stack(listOf(SettingsRoute(q["group"], q["item"])))
            "sync" -> DeepLinkTarget.Stack(listOf(SyncRoute))
            "feedback" -> DeepLinkTarget.Stack(listOf(FeedbackRoute))
            else -> null
        }
    }

    /** 生成「接着播」的深链接（小组件、快捷方式、Watch Next 共用）。 */
    fun play(site: String, id: String, name: String, pic: String?, flag: String?, episode: Int): String = buildString {
        append("$SCHEME://play?site=").append(enc(site)).append("&id=").append(enc(id)).append("&name=").append(enc(name))
        if (!pic.isNullOrBlank()) append("&pic=").append(enc(pic))
        if (!flag.isNullOrBlank()) append("&flag=").append(enc(flag)).append("&ep=").append(episode)
    }

    /** 详情页的深链接（分享出去的片子）。 */
    fun detail(site: String, id: String, name: String, pic: String?): String = buildString {
        append("$SCHEME://detail?site=").append(enc(site)).append("&id=").append(enc(id)).append("&name=").append(enc(name))
        if (!pic.isNullOrBlank()) append("&pic=").append(enc(pic))
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun query(raw: String): Map<String, String> = raw.split('&').filter { it.isNotEmpty() }.associate { part ->
        val k = part.substringBefore('=')
        val v = part.substringAfter('=', "")
        URLDecoder.decode(k, "UTF-8") to runCatching { URLDecoder.decode(v, "UTF-8") }.getOrDefault(v)
    }
}
