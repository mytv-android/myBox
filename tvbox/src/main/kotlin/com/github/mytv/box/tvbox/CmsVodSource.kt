package com.github.mytv.box.tvbox

import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * type 0 (XML maccms) and type 1 (JSON maccms).
 *
 * 请求规则（规范 §3.4 / §4.2.1，FongMi `SiteViewModel` 对齐）：
 * - 首页：`GET {api}`（maccms 默认 `ac=list`，返回 `class` + 最新列表）；列表缺封面时用 `ids=` 再补一次；
 * - 分类：type 1 `ac=detail&t=&pg=`（无结果再退回 `ac=videolist`），type 0 `ac=videolist&t=&pg=`；
 * - 详情：`ac=detail|videolist&ids=`；
 * - 搜索：`wd=`，type 1 附加 `ac=detail`；
 * - 播放：直链（媒体后缀）直接播；网页、站点配了 `playUrl`、或详情给了 `parse=1`/`jx=1` → needsParse。
 */
class CmsVodSource(override val site: Site, private val client: OkHttpClient) : VodSource {

    private val http: OkHttpClient by lazy { Http.withTimeout(client, site.timeout) }
    private val siteHeaders: Map<String, String> by lazy { site.header.toHeaderMap() }
    private val listAc: String get() = if (site.type == 0) "videolist" else "detail"

    /** 详情里拿到的 `parse`/`jx` 提示：flag → 0/1；键 "" 是响应顶层的提示。 */
    private val parseHints = ConcurrentHashMap<String, Int>()

    override suspend fun home(): VodHome {
        val result = request(emptyMap())
        // `filterable = 0` 的站点不显示筛选（规范 §3.3）：宁可把二级分类平铺成 Tab，也不让它们没入口
        val tabs: Pair<List<VodClass>, Map<String, List<VodFilter>>> = if (site.filterable == 0) {
            filterCategories(result.classes) to emptyMap()
        } else {
            toTabsAndFilters(result.classes)
        }
        val (classes, filters) = tabs
        // 采集站首页自带的 filters（cate/year/area 等）：接在子分类「分类」组后面；filterable=0 时不显示
        val mergedFilters = if (site.filterable == 0) {
            filters
        } else {
            LinkedHashMap(filters).apply {
                result.filters.forEach { (typeId, groups) ->
                    if (groups.isNotEmpty()) put(typeId, get(typeId).orEmpty() + groups)
                }
            }
        }
        return VodHome(classes = classes, items = withPictures(result.list).map(CmsVod::toItem), filters = mergedFilters)
    }

    override suspend fun category(typeId: String, page: Int, filters: Map<String, String>): VodPage {
        val pg = page.coerceAtLeast(1)
        // 「分类」组的值是子分类的 type_id，优先用它作为 t 参数
        val requestType = filters[SUB_TYPE_FILTER_KEY]?.trim()?.takeIf(String::isNotEmpty) ?: typeId
        // 苹果 CMS 没有标准筛选参数；筛选键原样作为查询参数透传（部分站点支持 year / area / class）
        val params = filters.filterKeys { it != SUB_TYPE_FILTER_KEY }.filterValues(String::isNotBlank) +
            mapOf("t" to requestType, "pg" to pg.toString())
        val result = if (site.type == 0) {
            request(params + ("ac" to "videolist"))
        } else {
            val first = attempt { request(params + ("ac" to "detail")) }
            val primary = first.getOrNull()
            if (primary != null && primary.list.isNotEmpty()) {
                primary
            } else {
                val fallback = attempt { request(params + ("ac" to "videolist")) }.getOrNull()
                when {
                    fallback != null && fallback.list.isNotEmpty() -> fallback
                    primary != null -> primary
                    fallback != null -> fallback
                    else -> throw first.exceptionOrNull()!!
                }
            }
        }
        val items = result.list.map(CmsVod::toItem)
        val current = result.page?.takeIf { it > 0 } ?: pg
        val pageCount = result.pageCount?.takeIf { it > 0 }
            // 没给总页数：有数据就假定还有下一页，空页即最后一页
            ?: if (items.isEmpty()) current else current + 1
        return VodPage(page = current, pageCount = pageCount, items = items)
    }

    override suspend fun detail(vodId: String): VodDetail? {
        val result = request(mapOf("ac" to listAc, "ids" to vodId))
        val vod = result.list.firstOrNull { it.id == vodId } ?: result.list.firstOrNull() ?: return null
        result.parse?.let { parseHints[""] = it }
        vod.parse?.let { hint -> vod.lines.forEach { parseHints[it.flag] = hint } }
        return vod.toDetail()
    }

    override suspend fun search(keyword: String, quick: Boolean): List<VodItem> {
        val params = buildMap {
            put("wd", keyword)
            if (site.type != 0) put("ac", "detail")
        }
        return withPictures(request(params).list).map(CmsVod::toItem)
    }

    override suspend fun play(flag: String, episodeUrl: String, vipFlags: List<String>): PlayTarget {
        val url = episodeUrl.trim()
        val prefix = site.playUrl?.trim().orEmpty()
        val hint = parseHints[flag] ?: parseHints[""]
        val needsParse = when {
            prefix.isNotEmpty() -> true // FongMi：站点配了 playUrl 一律走解析
            hint == 1 -> true
            hint == 0 -> false
            else -> !MediaUrls.isMediaUrl(url)
        }
        return PlayTarget(url = url, headers = siteHeaders, needsParse = needsParse, flag = flag, playUrl = prefix)
    }

    // ------------------------------------------------------------------------------------------

    /**
     * `type_pid` 给出的二级分类折进「分类」筛选组（设计稿 S06 的第一组）：一级分类留作 Tab，
     * 二级分类成为对应 Tab 下的选项，选中后用它作 `t` 参数请求。没有二级分类时行为不变。
     */
    private fun toTabsAndFilters(classes: List<VodClass>): Pair<List<VodClass>, Map<String, List<VodFilter>>> {
        val ids = classes.mapTo(HashSet()) { it.typeId }
        val byParent = classes.filter { it.parentId != null }.groupBy { it.parentId!! }
        val roots = classes.filter { it.parentId == null || it.parentId !in ids }
        if (roots.isEmpty()) return filterCategories(classes) to emptyMap()
        val filters = LinkedHashMap<String, List<VodFilter>>()
        roots.forEach { root ->
            val children = ArrayList<VodClass>()
            val seen = HashSet<String>()
            fun collect(parent: String) {
                byParent[parent].orEmpty().forEach { child ->
                    if (seen.add(child.typeId)) {
                        children += child
                        collect(child.typeId)
                    }
                }
            }
            collect(root.typeId)
            if (children.isNotEmpty()) {
                val values = listOf(VodFilterValue("全部", root.typeId)) +
                    children.map { VodFilterValue(it.typeName, it.typeId) }
                filters[root.typeId] = listOf(VodFilter(key = SUB_TYPE_FILTER_KEY, name = "分类", init = root.typeId, values = values))
            }
        }
        return filterCategories(roots) to filters
    }

    /** `site.categories` 非空时按它的顺序过滤分类；一个都对不上时保留全部（比空白页友好）。 */
    private fun filterCategories(classes: List<VodClass>): List<VodClass> {
        val wanted = site.categories.map(String::trim).filter(String::isNotEmpty)
        if (wanted.isEmpty()) return classes
        val filtered = wanted.mapNotNull { name -> classes.firstOrNull { it.typeName.trim() == name } }
        return filtered.ifEmpty { classes }
    }

    /** maccms 的 `ac=list` 不带封面：缺图时用 `ids=` 批量补（FongMi `fetchPic`），失败就保持原样。 */
    private suspend fun withPictures(list: List<CmsVod>): List<CmsVod> {
        val missing = list.filter { it.pic.isNullOrBlank() }.map(CmsVod::id).distinct()
        if (missing.isEmpty()) return list
        val detail = attempt { request(mapOf("ac" to listAc, "ids" to missing.joinToString(","))) }.getOrNull()
            ?: return list
        val byId = detail.list.associateBy(CmsVod::id)
        return list.map { vod ->
            val full = byId[vod.id]
            if (vod.pic.isNullOrBlank() && full != null) vod.copy(pic = full.pic, remarks = vod.remarks ?: full.remarks) else vod
        }
    }

    private suspend fun request(params: Map<String, String>): CmsResult {
        val url = apiUrl(params)
        val body = try {
            http.fetch(Http.request(url, siteHeaders))
        } catch (e: IOException) {
            throw TvBoxException("「${site.name}」${Http.describe(e)}", e)
        }
        if (!body.isSuccessful) throw TvBoxException("「${site.name}」服务器返回 HTTP ${body.code}")
        return try {
            CmsParser.parse(body.bytes, body.charset, site.api)
        } catch (e: Exception) {
            throw TvBoxException("「${site.name}」返回的数据无法解析", e)
        }
    }

    private fun apiUrl(params: Map<String, String>): HttpUrl {
        val base = site.api.trim().toHttpUrlOrNull() ?: throw TvBoxException("「${site.name}」接口地址无效")
        return base.newBuilder().apply { params.forEach { (k, v) -> setQueryParameter(k, v) } }.build()
    }
}

object VodSources {
    /** CmsVodSource for type 0/1; null for types not supported yet (type 3 jar/js/py spiders, type 4 remote). */
    fun create(site: Site, client: OkHttpClient): VodSource? = if (isSupported(site)) CmsVodSource(site, client) else null

    /** type 0 / 1 苹果 CMS 的 [VodSourceProvider]。 */
    val cms: VodSourceProvider = object : VodSourceProvider {
        override fun supports(site: Site) = isSupported(site)
        override fun create(site: Site, env: SourceEnv): VodSource = CmsVodSource(site, env.client)
    }

    fun isSupported(site: Site): Boolean =
        (site.type == 0 || site.type == 1) && site.api.trim().toHttpUrlOrNull() != null
}

/** runCatching，但不吞协程取消。 */
internal inline fun <T> attempt(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}
