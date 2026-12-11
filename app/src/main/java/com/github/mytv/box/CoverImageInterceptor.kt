package com.github.mytv.box

import coil3.intercept.Interceptor
import coil3.request.ImageResult
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val TMDB_THUMB = Regex("""/t/p/(?:w\d+|h\d+)/""")

/**
 * 封面地址按最高画质取：TMDB 的 `w342` / `w500` / `w1280` 都是缩略档位，豆瓣 `s_ratio_poster`
 * 只有 270 宽，列表和详情里铺开后会糊。TMDB 换成 `original`，豆瓣换成图床能给的最高档
 * `l_ratio_poster`（1080 宽）。只认这两家地址，其它原样返回；豆瓣地址尾部的 `@Referer=…`
 * 请求头后缀保持不动。
 */
fun bestCoverUrl(url: String): String =
    if ("/t/p/" !in url && "doubanio.com" !in url) {
        url
    } else {
        url.replace(TMDB_THUMB, "/t/p/original/")
            .replace("/view/photo/s_ratio_poster/", "/view/photo/l_ratio_poster/")
            .replace("/view/photo/m_ratio_poster/", "/view/photo/l_ratio_poster/")
    }

/**
 * 用户添加的蜘蛛源会把海报包成 `/proxy?do=image&url=<真实地址>` 交给本地服务，
 * 真实地址藏在参数里。解开后按 [bestCoverUrl] 升级再放回去，其它代理请求不动。
 */
internal fun bestProxiedCoverUrl(url: String): String {
    if (!url.contains("do=image") || !url.contains("url=")) return url
    val parsed = url.toHttpUrlOrNull() ?: return url
    if (parsed.queryParameter("do") != "image") return url
    val inner = parsed.queryParameter("url")?.takeIf(String::isNotBlank) ?: return url
    val best = bestCoverUrl(inner)
    if (best == inner) return url
    return parsed.newBuilder().setQueryParameter("url", best).build().toString()
}

/** 所有 Coil 请求（列表封面、Hero、详情大图、台标）都拿最高画质的那一档。 */
object CoverImageInterceptor : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val data = request.data as? String ?: return chain.proceed()
        val best = bestCoverUrl(bestProxiedCoverUrl(data))
        if (best == data) return chain.proceed()
        return chain.withRequest(request.newBuilder().data(best).build()).proceed()
    }
}
