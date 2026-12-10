package com.github.mytv.box.tvbox

import java.util.Locale

/**
 * `vod_play_from` / `vod_play_url` 解析（规范 §4.2 / §9.3 第 8 条）：线路 `$$$`、剧集 `#`、每集 `名称$地址`。
 *
 * 容错（与 FongMi `Vod.setVodFlags` / `Flag.createEpisode` 对齐，并补了几处它会产出空地址的情况）：
 * - 线路名缺失/为空 → `线路N`；线路名比地址组多 → 多出的名字丢弃；地址组更多 → 多出的组用默认名；
 * - 没有 `$` 的条目整段当地址，名称按序号 `01`、`02`…；`名称$` 这种空地址条目跳过；
 * - `名称$地址$附加` 取第二段为地址；`名称$$地址` 取第一个非空段；
 * - 结尾/连续的 `#` 产生的空条目跳过；没有任何剧集的线路跳过；同一线路内完全相同的剧集去重。
 */
object PlayUrlParser {
    private const val LINE_SEP = "$$$"

    fun parse(playFrom: String?, playUrl: String?): List<PlayLine> {
        if (playUrl.isNullOrBlank()) return emptyList()
        val flags = playFrom?.split(LINE_SEP)?.map(String::trim).orEmpty()
        val lines = ArrayList<PlayLine>()
        playUrl.split(LINE_SEP).forEachIndexed { index, group ->
            val episodes = parseEpisodes(group)
            if (episodes.isEmpty()) return@forEachIndexed
            val flag = flags.getOrNull(index)?.takeIf(String::isNotEmpty) ?: "线路${index + 1}"
            lines += PlayLine(flag, episodes)
        }
        return lines
    }

    /** 单条线路的剧集串（XML `<dd>` 的文本也走这里）。 */
    fun parseEpisodes(group: String?): List<Episode> {
        if (group.isNullOrBlank()) return emptyList()
        val episodes = LinkedHashSet<Episode>()
        for (raw in group.split('#', '\n', '\r')) {
            val item = raw.trim()
            if (item.isEmpty()) continue
            val sep = item.indexOf('$')
            val name: String
            val url: String
            if (sep < 0) {
                name = ""
                url = item
            } else {
                name = item.substring(0, sep).trim()
                url = item.substring(sep + 1).split('$').map(String::trim).firstOrNull(String::isNotEmpty).orEmpty()
            }
            if (url.isEmpty()) continue
            episodes += Episode(name.ifEmpty { String.format(Locale.ROOT, "%02d", episodes.size + 1) }, url)
        }
        return episodes.toList()
    }
}
