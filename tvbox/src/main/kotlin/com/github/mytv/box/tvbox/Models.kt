package com.github.mytv.box.tvbox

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
    /** 第一张壁纸；全部见 [wallpapers]。 */
    val wallpaper: String? = null,
    val sites: List<Site> = emptyList(),
    val lives: List<Live> = emptyList(),
    val parses: List<Parse> = emptyList(),
    val flags: List<String> = emptyList(),
    /** 广告域名片段（规范 §3.6 / §8.4）；为空时 [com.github.mytv.box.tvbox.net.AdBlocker] 用内置默认表。 */
    val ads: List<String> = emptyList(),
    /** 全部壁纸（逗号串 / 字符串数组 / `[{"url"}]` 三种写法都展开，已解析相对路径）。 */
    val wallpapers: List<String> = emptyList(),
    /** 顶栏图标（GIF/PNG）。 */
    val logo: String? = null,
    /** 公告文本（`notice`，对象时取 `msg`/`text`/`content`）。 */
    val notice: String? = null,
    /** 嗅探/点击规则（两代结构，规范 §3.6 / §8.5）。 */
    val rules: List<SniffRule> = emptyList(),
    /** DNS 覆盖表 `域名=IP` / `域名=目标域名`（规范 §8.3）。 */
    val hosts: List<String> = emptyList(),
    /** 配置自带的 DoH 服务器（规范 §8.1）。 */
    val doh: List<Doh> = emptyList(),
    /** 按域名附加的请求头（规范 §8.6）。 */
    val headers: List<HostHeader> = emptyList(),
    /** 按域名走的代理（http / socks）。 */
    val proxy: List<ProxyRule> = emptyList(),
    /** IJK 解码器选项分组（只解析，myBox 不用 IJK）。 */
    val ijk: List<IjkGroup> = emptyList(),
    /** 全局 EPG 模板（直播源没有 `epg` 时使用）。 */
    val epg: String? = null,
    /** 弹幕搜索接口地址（`danmaku` 为字符串，或对象的 `api`/`url`）。 */
    val danmaku: String? = null,
    /** 字幕搜索接口（`assrt`），原样保留。 */
    val assrt: String? = null,
    /** M3 的 `jarCache`：`"false"` 时 jar 缓存必须重新校验 md5。 */
    val jarCache: Boolean = true,
    /**
     * `rules`/`headers`/`proxy`/`doh` 里出现的字符串（外部 JSON 文件，规范 §3.1.1 第 4 条），
     * 由 [TvBoxConfigLoader] 拉取后合并进对应字段；合并完成后清空。
     */
    val includes: List<ConfigInclude> = emptyList(),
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
    /** 网页点击规则 `URL片段;JS代码`（规范 §3.3 / §5.7），见 [com.github.mytv.box.tvbox.sniff.Sniffer.clickScripts]。 */
    val click: String? = null,
)

/**
 * `lives[]` 的一项（规范 §6.1）。三种形态都落到这个模型上：
 * - 形态 A 源描述符：[url] 指向 txt / m3u / JSON 列表；
 * - 形态 B 内联分组：同一配置里所有 `{"group","channels"}` 合并成一项，原样放在 [groups]，[url] 为空；
 * - 形态 C / type 0 代理：[url] 是 `proxy://do=live&type=txt&ext=<base64>`，由 [com.github.mytv.box.tvbox.live.LiveLoader] 解包；
 * - 爬虫直播：`type == 3` 或 [api] 非空（见 [kind]），只建模，由 app 的爬虫层实现 `liveContent`。
 *
 * [ua] 已合并 `header` 里的 `User-Agent`；[header] 是完整的请求头对象（或字符串化的 JSON）。
 */
@Serializable
data class Live(
    val name: String = "",
    val type: Int = 0,
    val url: String = "",
    val epg: String? = null,
    val logo: String? = null,
    val ua: String? = null,
    val api: String? = null,
    val ext: JsonElement? = null,
    val jar: String? = null,
    val click: String? = null,
    val origin: String? = null,
    val referer: String? = null,
    /** EPG 时间换算用的时区（如 `Asia/Shanghai`、`GMT+8`）。 */
    val timeZone: String? = null,
    /** 超时（秒）。 */
    val timeout: Int? = null,
    val header: JsonElement? = null,
    val catchup: com.github.mytv.box.tvbox.live.Catchup? = null,
    /** 形态 B 的内联分组（原始 JSON 数组），由 [com.github.mytv.box.tvbox.live.LivePlaylistParser.parseGroups] 解析。 */
    val groups: JsonElement? = null,
    /** 开机自启动。 */
    val boot: Boolean = false,
    /** true = 分组名里的 `_` 不当密码分隔符（FongMi `Live.pass`）。 */
    val pass: Boolean = false,
    val playerType: Int = -1,
) {
    /** 直播源的来源类别。 */
    val kind: LiveKind
        get() = when {
            type == 3 || !api.isNullOrBlank() -> LiveKind.SPIDER
            url.isBlank() && groups != null -> LiveKind.INLINE
            else -> LiveKind.REMOTE
        }

    /** 播放与拉取用的请求头：`header` 对象 + `ua`/`referer`/`origin`（后者覆盖前者）。 */
    val headers: Map<String, String>
        get() {
            val out = Headers.canonical(header.toHeaderMap())
            ua?.takeIf(String::isNotBlank)?.let { out.putHeader("User-Agent", it) }
            referer?.takeIf(String::isNotBlank)?.let { out.putHeader("Referer", it) }
            origin?.takeIf(String::isNotBlank)?.let { out.putHeader("Origin", it) }
            return out
        }
}

/** [Live.kind]：远程列表（形态 A / C）、内联分组（形态 B）、爬虫直播（`type 3` / `api`）。 */
enum class LiveKind { REMOTE, INLINE, SPIDER }

@Serializable
data class Parse(
    val name: String = "",
    val type: Int = 0,
    val url: String = "",
    val ext: JsonElement? = null,
    /** 解析请求头（对象）；`ext.header` 里的请求头同样生效。 */
    val header: JsonElement? = null,
    /** type 0 解析页的 WebView 点击脚本（规范 §3.5）。 */
    val click: String? = null,
)

/** 多仓订阅（`urls` / `storeHouse`）里的一条线路。 */
data class Depot(val name: String, val url: String)

sealed interface ConfigDocument {
    data class Single(val config: TvBoxConfig) : ConfigDocument
    data class Depots(val depots: List<Depot>) : ConfigDocument
}

/** 协议层的失败（中文原因）。各加载器可以派生出带更具体原因的子类，界面据此给出对应的办法。 */
open class TvBoxException(message: String, cause: Throwable? = null) : Exception(message, cause)

// ---------------------------------------------------------------------------------------------
// 点播模型
// ---------------------------------------------------------------------------------------------

/**
 * 分类。[folder] = `type_flag == "1"`：文件夹型分类（网盘/AList），点击进入下一级目录。
 * [parentId] = 采集站的 `type_pid`：非空且指向列表里的另一条分类时，它是那条分类的二级分类。
 */
data class VodClass(
    val typeId: String,
    val typeName: String,
    val folder: Boolean = false,
    val parentId: String? = null,
)

/** 「分类」筛选组的键：值是要请求的子分类 `type_id`；采集站用它作 `t`，爬虫/远程源用它作 tid。 */
const val SUB_TYPE_FILTER_KEY = "t"

/** 筛选项的一个取值：`n` 显示名、`v` 回传值（规范 §4.3.5 Filter/Value）。 */
data class VodFilterValue(val name: String, val value: String)

/** 一组筛选：[key] 回传时成为 `categoryContent(extend)` 的键，[init] 是默认值。 */
data class VodFilter(val key: String, val name: String, val init: String? = null, val values: List<VodFilterValue> = emptyList())

/** 卡片样式：`rect`（默认 0.75）/ `oval`（默认 1.0）/ `list`；ratio = 宽 / 高，上限 4。 */
data class VodStyle(val type: String = "rect", val ratio: Float? = null)

data class VodItem(
    val vodId: String,
    val vodName: String,
    val vodPic: String? = null,
    val vodRemarks: String? = null,
    val vodYear: String? = null,
    /** `"folder"` = 文件夹卡片：点击用 [vodId] 作为 typeId 再调 `category` 进入下一级。 */
    val vodTag: String? = null,
    /** 卡片点击透传给 [VodSource.action]（爬虫自定义动作）。 */
    val action: String? = null,
    val style: VodStyle? = null,
    /** 类型（`type_name` / `vod_class`，如「悬疑 剧情」）；列表接口给了才有，Hero meta 用（设计稿 S03）。 */
    val typeName: String? = null,
    val vodArea: String? = null,
    /** 简介（`vod_content` / `vod_blurb`）；列表接口给了才有，Hero 最多展示两行。 */
    val vodContent: String? = null,
) {
    val isFolder: Boolean get() = vodTag == "folder"
}

/** [filters]：typeId → 该分类的筛选组；键必须等于某个 [VodClass.typeId]。 */
data class VodHome(
    val classes: List<VodClass>,
    val items: List<VodItem>,
    val filters: Map<String, List<VodFilter>> = emptyMap(),
)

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
    /** `jx=1`：强制走配置里的 VIP 解析（规范 §5.2）。 */
    val jx: Boolean = false,
    /** 多画质（`url` 为数组或 `{values,position}` 时）；[url] 是当前选中的那一个。 */
    val qualities: List<Quality> = emptyList(),
    val subtitles: List<Subtitle> = emptyList(),
    /** 弹幕文件地址（XML / JSON），没有为 null。 */
    val danmaku: String? = null,
    /** 已经拿到的弹幕（Conflux 弹幕扩展返回的 cue），不为空时播放器直接使用。 */
    val danmakuItems: List<com.github.mytv.box.tvbox.danmaku.DanmakuItem> = emptyList(),
    val drm: Drm? = null,
    /** 片头片尾等跳过区间（毫秒）。 */
    val skips: List<SkipSegment> = emptyList(),
    /** 起播位置（毫秒）。 */
    val positionMs: Long? = null,
    /** 媒体格式提示（MIME，如 `application/x-mpegURL`）。 */
    val format: String? = null,
    /** 嗅探时注入网页的自定义脚本（`click`）。 */
    val click: String? = null,
    /** 无源时爬虫给的提示（`msg`）。 */
    val message: String? = null,
)

data class Quality(val name: String, val url: String)

/** 字幕：[mimeType] 如 `application/x-subrip`、`text/vtt`；[flag] 1 默认选中、2 强制。 */
data class Subtitle(val url: String, val name: String = "", val lang: String? = null, val mimeType: String? = null, val flag: Int = 0)

/** DRM：[type] ∈ widevine / playready / clearkey。 */
data class Drm(val type: String, val key: String, val forceKey: Boolean = false, val headers: Map<String, String> = emptyMap())

/** [type] ∈ opening / middle / ending；ending 可以没有 [endMs]（到片尾）。 */
data class SkipSegment(val type: String, val startMs: Long, val endMs: Long? = null)

interface VodSource {
    val site: Site

    /**
     * 站点第一次使用前的准备（例如下载、启动 Python 运行时），可能要几分钟，自带时限；没有要准备的立即返回。
     * 给 [home] 等调用套站点超时的地方先调它，免得准备时间算进站点超时。失败时抛出的消息可以直接显示。
     */
    suspend fun prepare() {}

    suspend fun home(): VodHome
    /** [filters]：筛选键 → 取值（`categoryContent` 的 `extend`）；文件夹卡片的下一级也走这里（typeId = vodId）。 */
    suspend fun category(typeId: String, page: Int, filters: Map<String, String> = emptyMap()): VodPage
    suspend fun detail(vodId: String): VodDetail?
    /** [quick] = 快速搜索（同名换源、搜索联想），站点 `quickSearch == 0` 时调用方不应传 true。 */
    suspend fun search(keyword: String, quick: Boolean = false): List<VodItem>
    /** [vipFlags]：配置的 `flags`，爬虫据此决定是否返回 `jx=1`。 */
    suspend fun play(flag: String, episodeUrl: String, vipFlags: List<String> = emptyList()): PlayTarget
    /** 卡片 `action` 透传；返回爬虫给的 JSON（`{"msg"}` / `{"web"}`），不支持时返回 null。 */
    suspend fun action(action: String): String? = null
    /** 释放爬虫实例（切换配置时调用）。 */
    fun close() {}
}

/**
 * 站点 → [VodSource] 的工厂。app 把多个 provider（苹果 CMS、jar / js / py 爬虫）串起来，
 * 第一个 [supports] 的负责创建。[env] 带着整份配置（全局 `spider` jar）和配置地址（相对路径基准）。
 */
interface VodSourceProvider {
    fun supports(site: Site): Boolean
    fun create(site: Site, env: SourceEnv): VodSource
}

data class SourceEnv(val config: TvBoxConfig, val configUrl: String, val client: okhttp3.OkHttpClient)
