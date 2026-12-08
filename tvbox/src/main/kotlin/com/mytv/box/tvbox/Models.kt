package com.mytv.box.tvbox

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

// ---------------------------------------------------------------------------------------------
// 配置模型（TVBox 配置 JSON，见规范 §3）。
// 解析入口是 TvBoxConfigParser：它先把宽松 JSON 规整（数字字符串 → Int、逗号串 → 列表等）再交给
// kotlinx.serialization，所以这里的字段类型可以保持「干净」。
// ---------------------------------------------------------------------------------------------

@Serializable
data class TvBoxConfig(
    val spider: String? = null,
    val wallpaper: String? = null,
    val sites: List<Site> = emptyList(),
    val lives: List<Live> = emptyList(),
    val parses: List<Parse> = emptyList(),
    val flags: List<String> = emptyList(),
    val ads: List<String> = emptyList(),
)

@Serializable
data class Site(
    val key: String,
    val name: String = key,
    val type: Int = 0,
    val api: String = "",
    val searchable: Int = 1,
    val quickSearch: Int = 1,
    val filterable: Int = 1,
    val playerType: Int = -1,
    val ext: JsonElement? = null,
    val jar: String? = null,
    val categories: List<String> = emptyList(),
    /** 站点请求超时（秒）；使用时钳制到 5..60（与 TVBox M3 一致）。 */
    val timeout: Int? = null,
    /** 站点级解析前缀/指令：普通前缀、`json:<接口>`、`parse:<解析名>`（规范 §3.3）。 */
    val playUrl: String? = null,
    val hide: Int = 0,
    /** 站点级请求头（对象，或字符串化的 JSON 对象）；采集站请求与播放都会带上。 */
    val header: JsonElement? = null,
)

@Serializable
data class Live(
    val name: String = "",
    val type: Int = 0,
    val url: String = "",
    val epg: String? = null,
    val logo: String? = null,
    val ua: String? = null,
)

@Serializable
data class Parse(
    val name: String = "",
    val type: Int = 0,
    val url: String = "",
    val ext: JsonElement? = null,
    /** 解析请求头（对象）；`ext.header` 里的请求头同样生效。 */
    val header: JsonElement? = null,
)

/** 多仓订阅（`urls` / `storeHouse`）里的一条线路。 */
data class Depot(val name: String, val url: String)

sealed interface ConfigDocument {
    data class Single(val config: TvBoxConfig) : ConfigDocument
    data class Depots(val depots: List<Depot>) : ConfigDocument
}

class TvBoxException(message: String, cause: Throwable? = null) : Exception(message, cause)

// ---------------------------------------------------------------------------------------------
// 点播模型
// ---------------------------------------------------------------------------------------------

data class VodClass(val typeId: String, val typeName: String)

data class VodItem(
    val vodId: String,
    val vodName: String,
    val vodPic: String? = null,
    val vodRemarks: String? = null,
)

data class VodHome(val classes: List<VodClass>, val items: List<VodItem>)

data class VodPage(val page: Int, val pageCount: Int, val items: List<VodItem>)

data class Episode(val name: String, val url: String)

data class PlayLine(val flag: String, val episodes: List<Episode>)

data class VodDetail(
    val vodId: String,
    val vodName: String,
    val vodPic: String? = null,
    val typeName: String? = null,
    val vodYear: String? = null,
    val vodArea: String? = null,
    val vodRemarks: String? = null,
    val vodActor: String? = null,
    val vodDirector: String? = null,
    val vodContent: String? = null,
    val lines: List<PlayLine> = emptyList(),
)

/**
 * What the player should open. needsParse = the url is a web page (needs a parse/sniff), not a media url.
 *
 * [playUrl] 是站点级 `playUrl`（规范 §3.3 / §5.2）：
 * - `json:<接口>` → [ParseResolver] 先用该 JSON 解析接口；
 * - `parse:<名称>` → 只用配置里同名的解析；
 * - 其它非空值 → 普通前缀，嗅探页面是 `playUrl + url`（见 [ParseResolver.sniffUrls]）。
 * [url] 始终是未拼前缀的原始播放地址。
 */
data class PlayTarget(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val needsParse: Boolean = false,
    val flag: String = "",
    val playUrl: String = "",
)

interface VodSource {
    val site: Site
    suspend fun home(): VodHome
    suspend fun category(typeId: String, page: Int): VodPage
    suspend fun detail(vodId: String): VodDetail?
    suspend fun search(keyword: String): List<VodItem>
    suspend fun play(flag: String, episodeUrl: String): PlayTarget
}
