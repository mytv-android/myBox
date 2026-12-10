package com.github.mytv.box.tvbox.net

import com.github.mytv.box.tvbox.TvBoxConfig
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * `ads` 广告拦截（规范 §3.6 / §8.4）：元素是**域名或域名片段**（不是正则）。
 *
 * - [isAd]：WebView / 播放器用，规则与 M3 `AdBlocker` 相同 —— `url.lowercase().contains(adHost)`；
 * - [isAdHost]：网络层用，只看请求主机名是否包含 adHost（避免本地代理地址的查询参数里带了广告域名而被误杀）。
 *
 * 配置的列表为空时注入内置默认表 [DEFAULT_HOSTS]（M3 `ApiConfig.defaultIJKADS`，57 条），否则只用配置的列表。
 */
class AdBlocker(hosts: List<String>) {

    /** 实际生效的广告域名片段（小写、去重、保序）。 */
    val hosts: List<String> = hosts.map { it.trim().lowercase() }.filter(String::isNotEmpty).distinct()

    fun isAd(url: String?): Boolean {
        if (url.isNullOrEmpty() || hosts.isEmpty()) return false
        val lower = url.lowercase()
        return hosts.any { lower.contains(it) }
    }

    fun isAdHost(host: String?): Boolean {
        if (host.isNullOrEmpty() || hosts.isEmpty()) return false
        val lower = host.lowercase()
        return hosts.any { lower.contains(it) }
    }

    companion object {
        /** 内置默认广告域名（TVBoxOS-M3 `ApiConfig.defaultIJKADS`，AGPL-3.0），仅当配置的 `ads` 为空时使用。 */
        val DEFAULT_HOSTS: List<String> = listOf(
            "mimg.0c1q0l.cn", "www.googletagmanager.com", "www.google-analytics.com", "mc.usihnbcq.cn",
            "mg.g1mm3d.cn", "mscs.svaeuzh.cn", "cnzz.hhttm.top", "tp.vinuxhome.com", "cnzz.mmstat.com",
            "www.baihuillq.com", "s23.cnzz.com", "z3.cnzz.com", "c.cnzz.com", "stj.v1vo.top", "z12.cnzz.com",
            "img.mosflower.cn", "tips.gamevvip.com", "ehwe.yhdtns.com", "xdn.cqqc3.com", "www.jixunkyy.cn",
            "sp.chemacid.cn", "hm.baidu.com", "s9.cnzz.com", "z6.cnzz.com", "um.cavuc.com", "mav.mavuz.com",
            "wofwk.aoidf3.com", "z5.cnzz.com", "xc.hubeijieshikj.cn", "tj.tianwenhu.com", "xg.gars57.cn",
            "k.jinxiuzhilv.com", "cdn.bootcss.com", "ppl.xunzhuo123.com", "xomk.jiangjunmh.top",
            "img.xunzhuo123.com", "z1.cnzz.com", "s13.cnzz.com", "xg.huataisangao.cn", "z7.cnzz.com",
            "xg.huataisangao.cn", "z2.cnzz.com", "s96.cnzz.com", "q11.cnzz.com", "thy.dacedsfa.cn",
            "xg.whsbpw.cn", "s19.cnzz.com", "z8.cnzz.com", "s4.cnzz.com", "f5w.as12df.top", "ae01.alicdn.com",
            "www.92424.cn", "k.wudejia.com", "vivovip.mmszxc.top", "qiu.xixiqiu.com", "cdnjs.hnfenxun.com",
            "cms.qdwght.com",
        )

        /** 按配置构造：`ads` 为空时用 [DEFAULT_HOSTS]。 */
        fun from(config: TvBoxConfig?): AdBlocker = from(config?.ads.orEmpty())

        fun from(ads: List<String>): AdBlocker = AdBlocker(ads.ifEmpty { DEFAULT_HOSTS })
    }
}

/**
 * 网络层广告拦截：请求主机命中 [AdBlocker.isAdHost] 时不发请求，直接返回空的 `200 text/plain`
 * （与 WebView 侧返回空 `WebResourceResponse` 的效果一致）。本机地址（本地代理）永不拦截。
 */
class AdBlockInterceptor(private val blocker: AdBlocker) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val host = request.url.host
        if (host != "127.0.0.1" && host != "localhost" && blocker.isAdHost(host)) {
            return Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("Blocked")
                .header(BLOCKED_HEADER, "1")
                .body(ByteArray(0).toResponseBody("text/plain".toMediaType()))
                .build()
        }
        return chain.proceed(request)
    }

    companion object {
        /** 被拦截的响应带这个头，方便调用方区分「真的空响应」与「广告被拦」。 */
        const val BLOCKED_HEADER = "X-TvBox-Ad-Blocked"
    }
}
