package com.github.mytv.box.tvbox.live

import com.github.mytv.box.tvbox.Drm
import kotlinx.serialization.Serializable

// ---------------------------------------------------------------------------------------------
// 直播的界面模型（规范 §6）。解析入口是 [LivePlaylistParser]（txt / m3u / JSON 分组），
// 拉取入口是 [LiveLoader]；节目单见 Epg*.kt，回看地址见 [CatchupUrlBuilder]。
// ---------------------------------------------------------------------------------------------

/**
 * 频道的一条播放线路。
 *
 * - [name]：线路名（txt 的 `地址$线路名`、形态 B 的 `"url$备用源"`），没有时为空串，界面显示「线路 n/m」；
 * - [headers]：播放请求头，已合并 `|k=v`、`#EXTVLCOPT`、`ua`/`referer`/`origin` 以及源级继承的请求头；
 * - [format]：媒体格式提示（MIME，如 `application/x-mpegURL`、`application/dash+xml`），来自 KODIPROP 或 `format=`；
 * - [drm]：KODIPROP 的 `license_type` / `license_key`；
 * - [parse]：txt `parse=1` —— 地址是网页，需要嗅探；
 * - [click]：嗅探时注入的点击脚本（txt `click=` 或源级 `click`）。
 */
data class LiveSource(
    val url: String,
    val name: String = "",
    val headers: Map<String, String> = emptyMap(),
    val format: String? = null,
    val drm: Drm? = null,
    val parse: Boolean = false,
    val click: String? = null,
)

/**
 * 一个频道。
 *
 * - [number]：频道号（`tvg-chno` / JSON `number`）；没有时按出现顺序 `%03d` 递增编号；
 * - [tvgId] / [tvgName]：EPG / 台标映射键；形态 B 里不像地址的 `epg` 字段也会落到 [tvgId]（规范 §6.1）；
 * - [epg]：频道级 EPG 地址或模板（已继承源级模板，见 [LiveChannel.epgKey]）；
 * - [catchup]：回看配置（频道级优先，其次列表级 `#EXTM3U catchup`，再次源级 `catchup`）；
 * - [tvgShift]：XMLTV 时间偏移（小时，`tvg-shift`），没有为 null。
 */
data class LiveChannel(
    val name: String,
    val number: String = "",
    val logo: String? = null,
    val sources: List<LiveSource> = emptyList(),
    val group: String = "",
    val tvgId: String? = null,
    val tvgName: String? = null,
    val epg: String? = null,
    val catchup: Catchup? = null,
    val tvgShift: Double? = null,
) {
    /** 节目单查找键（模板 `{id}`）：有 `tvg-id` 用它，否则用频道名；`tvg-name` 见 [displayTvgName]（规范 §6.5）。 */
    val epgKey: String get() = tvgId?.takeIf(String::isNotBlank) ?: name

    /** EPG / 台标模板里 `{name}` 的取值：`tvg-name` 优先，空则频道名。 */
    val displayTvgName: String get() = tvgName?.takeIf(String::isNotBlank) ?: name

    /** 第一条线路的地址；没有线路时为空串。 */
    val url: String get() = sources.firstOrNull()?.url.orEmpty()
}

/**
 * 分组。分组名里的 `_` 分隔名称与密码（`央视_1234`，规范 §6.1 形态 B / FongMi `Group.parse`），
 * 有密码的分组默认隐藏，输入 [password] 后才显示（界面上的「分组锁」）。
 */
data class LiveGroup(
    val name: String,
    val channels: List<LiveChannel> = emptyList(),
    val password: String? = null,
) {
    /** 是否需要密码才能看到。 */
    val locked: Boolean get() = !password.isNullOrEmpty()

    /** 校验密码；不需要密码的分组总是 true。 */
    fun unlock(input: String): Boolean = !locked || input == password
}

/**
 * 一份解析好的直播列表。
 *
 * - [epgUrls]：列表自带的 XMLTV 地址（`#EXTM3U x-tvg-url` / `url-tvg` / `tvg-url`，逗号分隔的多个都保留）；
 * - [catchup]：列表级回看配置（`#EXTM3U catchup=…`）；频道没有自己的回看配置时已经继承到频道上。
 */
data class LivePlaylist(
    val groups: List<LiveGroup> = emptyList(),
    val epgUrls: List<String> = emptyList(),
    val catchup: Catchup? = null,
) {
    /** 所有频道（含锁定分组）。 */
    val channels: List<LiveChannel> get() = groups.flatMap { it.channels }

    /** 只看未锁定分组的频道。 */
    val visibleGroups: List<LiveGroup> get() = groups.filterNot { it.locked }

    val isEmpty: Boolean get() = groups.all { it.channels.isEmpty() }
}

/**
 * 回看配置（规范 §6.4，字段与 FongMi `Catchup` 一致，另加 Kodi 的 `correction`）。
 *
 * - [type]：`append`（默认，模板拼在地址后）/ `default`（模板就是完整地址）/ `shift`（`utc`/`lutc` 参数）/
 *   `flussonic`（含 `flussonic-hls`、`flussonic-ts`、`fs`）/ `xc`（Xtream Codes）/ `vod`（同 default）；
 * - [source]：时间模板，如 `?playseek=${(b)yyyyMMddHHmmss}-${(e)yyyyMMddHHmmss}`；
 * - [regex]：地址命中（包含或正则匹配）才启用，空 = 总是启用；
 * - [replace]：`旧正则,新串`，拼接前先对直播地址做替换（如 `/PLTV/,/TVOD/`）；
 * - [days]：可回看天数，<= 0 时按 [DEFAULT_DAYS]；
 * - [correction]：时间修正（秒），加到开始/结束时间上（Kodi `catchup-correction` 是小时，解析时已换算成秒）。
 */
@Serializable
data class Catchup(
    val type: String = "",
    val source: String = "",
    val regex: String = "",
    val replace: String = "",
    val days: Int = 0,
    val correction: Long = 0,
) {
    val effectiveDays: Int get() = if (days > 0) days else DEFAULT_DAYS

    /** 没有任何可用信息（既没模板也不是能自动生成模板的类型）。 */
    val isEmpty: Boolean get() = source.isBlank() && type.isBlank() && replace.isBlank()

    companion object {
        const val DEFAULT_DAYS = 7

        /** 默认 PLTV 规则：地址含 `/PLTV/` 时改成 `/TVOD/` 并追加 playseek（FongMi `Catchup.PLTV`）。 */
        val PLTV = Catchup(
            type = "append",
            source = "?playseek=\${(b)yyyyMMddHHmmss}-\${(e)yyyyMMddHHmmss}",
            regex = "/PLTV/",
            replace = "/PLTV/,/TVOD/",
            days = DEFAULT_DAYS,
        )
    }
}
