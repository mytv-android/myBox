package com.github.mytv.box

import coil3.intercept.Interceptor
import coil3.request.ImageResult
import coil3.size.Dimension
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val TMDB_TIER = Regex("""/t/p/(?:w\d+|h\d+|original)/""")
private val DOUBAN_TIER = Regex("""/view/photo/[sml]_ratio_poster/""")

/** TMDB 图床的宽度档位；再大就取 `original`（海报 2000 宽、剧照 3840 宽）。 */
private val TMDB_WIDTHS = intArrayOf(342, 500, 780, 1280)

/** 地址本身标着大图档位：多半是 16:9 剧照，不是竖版海报。 */
private val TMDB_LARGE_TIER = Regex("""/t/p/(?:w780|w1280|original)/""")

/**
 * 封面地址按「画多大取多大」换档位：取铺满（Crop）[width] × [height] 像素够用的最小一档，屏幕上看不出差别，
 * 而一张 112 dp 的卡片不用再为 2000 × 3000 的原图下载 1.7 MB、解码几十毫秒（列表滚动卡顿的主要来源之一）。
 * [width] / [height] 为 null 表示不知道要画多大，取最高档。
 *
 * 只认两家地址：TMDB（`w342` … `original`）和豆瓣（`s` 270 / `m` 540 / `l` 1080 宽），其它原样返回；
 * 豆瓣地址尾部的 `@Referer=…` 请求头后缀保持不动。
 */
fun coverUrlFor(url: String, width: Int?, height: Int?): String = when {
    "/t/p/" in url -> {
        val need = neededWidth(width, height, landscape = TMDB_LARGE_TIER.containsMatchIn(url))
        val tier = need?.let { n -> TMDB_WIDTHS.firstOrNull { it >= n } }
        url.replace(TMDB_TIER, if (tier != null) "/t/p/w$tier/" else "/t/p/original/")
    }
    "doubanio.com" in url -> {
        val need = neededWidth(width, height, landscape = false)
        val tier = when {
            need == null || need > 540 -> 'l'
            need > 270 -> 'm'
            else -> 's'
        }
        url.replace(DOUBAN_TIER, "/view/photo/${tier}_ratio_poster/")
    }
    else -> url
}

/**
 * 铺满一个框需要多宽的图。图的比例要下载后才知道：竖框按海报 2:3 算；横框，以及往竖框里放剧照
 * （[landscape]，手机 Hero 没有海报时）按 16:9 算。横框里放海报时算出来只会偏大，不会糊。
 */
private fun neededWidth(width: Int?, height: Int?, landscape: Boolean): Int? {
    if (width == null || height == null) return null
    return maxOf(width, if (landscape || width >= height) height * 16 / 9 else height * 2 / 3)
}

/**
 * 用户添加的蜘蛛源会把海报包成 `/proxy?do=image&url=<真实地址>` 交给本地服务，
 * 真实地址藏在参数里。解开后按 [coverUrlFor] 换档位再放回去，其它代理请求不动。
 */
internal fun proxiedCoverUrlFor(url: String, width: Int?, height: Int?): String {
    if (!url.contains("do=image") || !url.contains("url=")) return url
    val parsed = url.toHttpUrlOrNull() ?: return url
    if (parsed.queryParameter("do") != "image") return url
    val inner = parsed.queryParameter("url")?.takeIf(String::isNotBlank) ?: return url
    val best = coverUrlFor(inner, width, height)
    if (best == inner) return url
    return parsed.newBuilder().setQueryParameter("url", best).build().toString()
}

private val Dimension.pxOrNull: Int? get() = (this as? Dimension.Pixels)?.px

/** 所有 Coil 请求（列表封面、Hero、详情大图、台标）都按实际要画的大小取图。 */
object CoverImageInterceptor : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val data = request.data as? String ?: return chain.proceed()
        if ("/t/p/" !in data && "doubanio.com" !in data && "do=image" !in data) return chain.proceed()
        val width = chain.size.width.pxOrNull
        val height = chain.size.height.pxOrNull
        val best = if ("do=image" in data) proxiedCoverUrlFor(data, width, height) else coverUrlFor(data, width, height)
        if (best == data) return chain.proceed()
        return chain.withRequest(request.newBuilder().data(best).build()).proceed()
    }
}
