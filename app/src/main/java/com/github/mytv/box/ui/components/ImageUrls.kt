package com.github.mytv.box.ui.components

private val TMDB_THUMB = Regex("""/t/p/(?:w\d+|h\d+)/""")

/**
 * Hero 大图按原图取：站点和目录给的 TMDB `w342` / `w500`、豆瓣 `s_ratio_poster`（270 宽）
 * 铺满屏幕会糊。只改这两家的缩略档位，其它地址原样返回；豆瓣地址尾部的 `@Referer=…`
 * 请求头后缀保持不动。
 */
fun heroImageUrl(url: String?): String? {
    if (url.isNullOrBlank()) return url
    return url
        .replace(TMDB_THUMB, "/t/p/original/")
        .replace("/view/photo/s_ratio_poster/", "/view/photo/l_ratio_poster/")
        .replace("/view/photo/m_ratio_poster/", "/view/photo/l_ratio_poster/")
}
