package com.github.mytv.box.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.data.db.VodCollect
import com.github.mytv.box.data.db.VodRecord
import com.github.mytv.box.tvbox.Episode
import com.github.mytv.box.tvbox.PlayLine
import com.github.mytv.box.tvbox.VodDetail
import com.github.mytv.box.tvbox.VodItem
import com.github.mytv.box.ui.navigation.DetailRoute
import com.github.mytv.box.vod.SourceCandidate
import com.github.mytv.box.vod.TitleMatcher
import com.github.mytv.box.vod.db.VodPref
import com.github.mytv.box.vod.follow.FollowCheck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** 播放页 `playerContent` 回传的详情（规范 §5.5）。 */
internal data class PlayerDetail(val siteKey: String, val vodId: String, val detail: VodDetail)

/**
 * 播放页 `playerContent` 可能回传 `list[0]`（规范 §5.5）。播放层解析出新的详情后通过这里发布，
 * 详情页订阅同一部片子的更新；没有发布者时保持静默，不影响页面。
 */
internal object DetailContentInbox {
    private val _updates = MutableSharedFlow<PlayerDetail>(extraBufferCapacity = 8)
    val updates: SharedFlow<PlayerDetail> = _updates.asSharedFlow()

    fun publish(siteKey: String, vodId: String, detail: VodDetail) {
        _updates.tryEmit(PlayerDetail(siteKey, vodId, detail))
    }
}

/** 豆瓣简介：按片名 + 年份 + 类型匹配，命中后才返回（设计稿 S08 标注 8，规范 §4.8）。 */
private data class DoubanIntro(val id: String, val text: String)

data class DetailUiState(
    val detail: VodDetail? = null,
    val loading: Boolean = true,
    val error: String? = null,
    val siteName: String = "",
    /** 站点还在当前配置里（不在时只能换源）。 */
    val siteExists: Boolean = true,
    /** 爬虫站点：没有播放列表时多半是缺存储权限或网盘没登录，而不是片子没有源。 */
    val spiderSite: Boolean = false,
    val line: Int = 0,
    val reverse: Boolean = false,
    /** 「另有 N 个站点有这部」。 */
    val alternatives: Int = 0,
    val fastest: SourceCandidate? = null,
    /** 豆瓣简介：按片名 / 年份 / 类型匹配成功才有；对不上时保持 null，只显示站点简介。 */
    val doubanIntro: String? = null,
    /** 同类推荐（设计稿 S08）：同站点同分类的在播内容，取不到时为空。 */
    val recommend: List<VodItem> = emptyList(),
    val recommendTitle: String = "同类推荐",
)

/** 详情（设计稿 S08）：详情放在内存仓库（VodRepository 有缓存），路由只带站点 key 与 vod_id。 */
class DetailViewModel(private val c: AppContainer, val route: DetailRoute) : ViewModel() {
    private val _ui = MutableStateFlow(DetailUiState())
    val ui: StateFlow<DetailUiState> = _ui.asStateFlow()
    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val events: SharedFlow<String> = _events.asSharedFlow()

    val record: Flow<VodRecord?> = c.history.observe(route.siteKey, route.vodId)
    val collect: Flow<VodCollect?> = c.favorites.observe(route.siteKey, route.vodId)
    val grid: Flow<Boolean> = c.vodPrefs.detailGrid
    private val prefs = c.vodExtras.vodPrefs()
    private var altJob: Job? = null

    init {
        viewModelScope.launch { prefs.observe(route.siteKey, route.vodId).collect { p -> _ui.update { it.copy(reverse = p?.reverse == true) } } }
        // 播放页 playerContent 回传（§5.5）：只接收同一部片子的更新
        viewModelScope.launch {
            DetailContentInbox.updates.collect { u ->
                if (u.siteKey == route.siteKey && u.vodId == route.vodId) mergePlayerDetail(u.detail)
            }
        }
        load(refresh = false)
    }

    fun load(refresh: Boolean) {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            // 冷启动时配置可能还在读缓存：等它就绪再取站点
            withTimeoutOrNull(15_000) { c.sources.state.first { it is ConfigState.Ready || it is ConfigState.Failed } }
            val ready = c.sources.state.value as? ConfigState.Ready
            val site = ready?.config?.sites?.firstOrNull { it.key == route.siteKey }
            _ui.update { it.copy(siteName = site?.name ?: route.siteKey, siteExists = site != null, spiderSite = site?.type == 3) }
            if (site == null) {
                _ui.update { it.copy(loading = false, error = "站点「${route.siteKey}」已不在当前配置里") }
                return@launch
            }
            val result = try {
                Result.success(c.vod.detail(route.siteKey, route.vodId, refresh))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            val detail = result.getOrNull()
            if (detail == null) {
                _ui.update { it.copy(loading = false, error = result.exceptionOrNull()?.message ?: "站点没有返回这部片的详情") }
                return@launch
            }
            val rec = record.first()
            val lineIndex = rec?.flag?.let { f -> detail.lines.indexOfFirst { it.flag == f } }?.takeIf { it >= 0 } ?: 0
            _ui.update { it.copy(detail = detail, loading = false, error = null, line = lineIndex, doubanIntro = null) }
            // 追更：进详情即标为已读
            c.follow.markSeen(route.siteKey, route.vodId, FollowCheck.episodeCount(detail))
            findAlternatives(detail)
            loadDouban(detail)
            loadRecommend(detail)
        }
    }

    /** 同类推荐（设计稿 S08）：优先取同分类第一页，分类对不上时退回站点首页。 */
    private fun loadRecommend(detail: VodDetail) {
        viewModelScope.launch {
            val src = c.vod.source(route.siteKey) ?: return@launch
            val home = runCatching {
                withTimeoutOrNull(10_000) { withContext(Dispatchers.IO) { src.home() } }
            }.getOrNull() ?: return@launch
            val typeName = detail.typeName?.takeIf { it.isNotBlank() }
            val cls = typeName?.let { t ->
                home.classes.firstOrNull { it.typeName == t } ?: home.classes.firstOrNull { t.contains(it.typeName) || it.typeName.contains(t) }
            }
            val page = cls?.let { runCatching { withTimeoutOrNull(10_000) { withContext(Dispatchers.IO) { src.category(it.typeId, 1) } } }.getOrNull() }
            val items = (page?.items ?: home.items)
                .filter { it.vodId != detail.vodId && !it.isFolder }
                .distinctBy { it.vodId }
                .take(18)
            if (items.isEmpty()) return@launch
            if (_ui.value.detail?.vodId != detail.vodId) return@launch
            _ui.update {
                it.copy(
                    recommend = items,
                    recommendTitle = listOfNotNull(
                        _ui.value.siteName.takeIf(String::isNotBlank),
                        (cls?.typeName ?: typeName)?.takeIf(String::isNotBlank),
                    ).joinToString(" · ").ifBlank { "同类推荐" } + " 推荐",
                )
            }
        }
    }

    /** 后台匹配豆瓣简介（片名 + 年份 + 类型）；失败、对不上都保留站点简介。 */
    private fun loadDouban(detail: VodDetail) {
        viewModelScope.launch {
            val intro = DoubanIntroLookup.find(c.okHttp, detail) ?: return@launch
            // 期间可能已换了一部片或刷新出新详情
            if (_ui.value.detail?.vodId != detail.vodId) return@launch
            _ui.update { it.copy(doubanIntro = intro.text) }
        }
    }

    /**
     * 播放页回传的新详情：按线路 flag 合并（同名同值去重），换行后尽量停回原来的线路。
     * 选集位置由历史记录 / 播放路由保持，这里只保证线路下标不丢。
     */
    private fun mergePlayerDetail(incoming: VodDetail) {
        val old = _ui.value.detail ?: return
        val currentFlag = old.lines.getOrNull(_ui.value.line)?.flag
        val lines = mergeLines(old.lines, incoming.lines)
        if (lines == old.lines && incoming == old) return
        val merged = old.copy(
            vodName = incoming.vodName.ifBlank { old.vodName },
            vodPic = incoming.vodPic ?: old.vodPic,
            typeName = incoming.typeName ?: old.typeName,
            vodYear = incoming.vodYear ?: old.vodYear,
            vodArea = incoming.vodArea ?: old.vodArea,
            vodRemarks = incoming.vodRemarks ?: old.vodRemarks,
            vodActor = incoming.vodActor ?: old.vodActor,
            vodDirector = incoming.vodDirector ?: old.vodDirector,
            vodContent = incoming.vodContent ?: old.vodContent,
            lines = lines,
        )
        val line = lines.indexOfFirst { it.flag == currentFlag }.takeIf { it >= 0 }
            ?: _ui.value.line.coerceIn(0, (lines.size - 1).coerceAtLeast(0))
        _ui.update { it.copy(detail = merged, line = line) }
    }

    private fun mergeLines(old: List<PlayLine>, new: List<PlayLine>): List<PlayLine> {
        if (new.isEmpty()) return old
        val byFlag = LinkedHashMap<String, PlayLine>()
        old.forEach { byFlag[it.flag] = it }
        new.forEach { line ->
            val previous = byFlag[line.flag]
            byFlag[line.flag] = if (previous == null) line else line.copy(
                episodes = (line.episodes + previous.episodes).distinctBy { it.name to it.url },
            )
        }
        return byFlag.values.toList()
    }

    /**
     * 从播放页返回时静默刷新：用仓库缓存里的详情合并一次。播放层把 `playerContent` 结果写回
     * [DetailContentInbox] 后，这里也能立即反映线路与选集变化（不显示 loading）。
     */
    fun refreshFromCache() {
        if (_ui.value.detail == null || _ui.value.loading) return
        viewModelScope.launch {
            val fresh = runCatching { c.vod.detail(route.siteKey, route.vodId) }.getOrNull() ?: return@launch
            mergePlayerDetail(fresh)
        }
    }

    /** 播放页可以调用：把 `playerContent` 回传的 `list[0]` 交给详情页。 */
    fun onPlayerContent(detail: VodDetail) = DetailContentInbox.publish(route.siteKey, route.vodId, detail)

    /** 后台用快速搜索找其它站点的同名影片（不补详情，换源面板打开时再补）；播放时让路，退出播放接着找。 */
    private fun findAlternatives(detail: VodDetail) {
        altJob?.cancel()
        altJob = viewModelScope.launch {
            delay(1200)
            val year = TitleMatcher.yearOf(detail.vodYear)
            c.changeSource.search(detail.vodName, year, route.siteKey, route.vodId, detail, withDetails = false, turn = c.playback::awaitClosed).collect { s ->
                val others = s.candidates.filter { !it.isCurrent && it.match == TitleMatcher.Match.SAME }
                _ui.update { it.copy(alternatives = others.size, fastest = others.minByOrNull { c -> c.latencyMs }) }
            }
        }
    }

    fun selectLine(i: Int) = _ui.update { it.copy(line = i) }

    fun toggleReverse() {
        viewModelScope.launch {
            val p = prefs.get(route.siteKey, route.vodId) ?: VodPref(route.siteKey, route.vodId)
            prefs.upsert(p.copy(reverse = !p.reverse))
        }
    }

    fun setGrid(grid: Boolean) = viewModelScope.launch { c.vodPrefs.setDetailGrid(grid) }

    fun toggleFavorite() {
        viewModelScope.launch {
            val d = _ui.value.detail
            val old = c.favorites.get(route.siteKey, route.vodId)
            if (old != null) {
                c.favorites.remove(route.siteKey, route.vodId)
                _events.emit("已取消收藏")
            } else {
                c.favorites.add(
                    VodCollect(
                        sourceKey = route.siteKey, vodId = route.vodId, updateTime = 0,
                        name = d?.vodName ?: route.name, pic = d?.vodPic ?: route.pic, siteName = _ui.value.siteName,
                        remarks = d?.vodRemarks, episodeCount = d?.let(FollowCheck::episodeCount) ?: 0,
                    ),
                )
                _events.emit("已收藏")
            }
        }
    }

    /** 追更：没收藏的先收藏再打开追更。 */
    fun toggleFollow() {
        viewModelScope.launch {
            val d = _ui.value.detail
            val old = c.favorites.get(route.siteKey, route.vodId)
            if (old == null) {
                c.favorites.add(
                    VodCollect(
                        sourceKey = route.siteKey, vodId = route.vodId, updateTime = 0,
                        name = d?.vodName ?: route.name, pic = d?.vodPic ?: route.pic, siteName = _ui.value.siteName,
                        remarks = d?.vodRemarks, follow = true, episodeCount = d?.let(FollowCheck::episodeCount) ?: 0,
                    ),
                )
                _events.emit("已追更：有新集时会通知你")
            } else {
                c.follow.setFollow(old, !old.follow)
                _events.emit(if (old.follow) "已取消追更" else "已追更：有新集时会通知你")
            }
        }
    }

    fun download(indices: List<Int>) {
        val d = _ui.value.detail ?: return
        val line = d.lines.getOrNull(_ui.value.line) ?: return
        val eps: List<Pair<Int, Episode>> = indices.sorted().mapNotNull { i -> line.episodes.getOrNull(i)?.let { i to it } }
        if (eps.isEmpty()) return
        viewModelScope.launch {
            val n = c.downloads.enqueue(route.siteKey, _ui.value.siteName, route.vodId, d.vodName, d.vodPic ?: route.pic, line.flag, eps)
            _events.emit(if (n > 0) "已加入下载：$n 集" else "这些集已经在下载列表里了")
        }
    }

    fun freeSpace(): Long = c.downloads.freeSpace()
}

/**
 * 豆瓣简介匹配（设计稿 S08：只有 ID 或片名与年份都对得上时才显示，绝不借用别的片子）。
 * 用 `subject_suggest` 搜片名，再取 `subject_abstract` 的 intro；接口不可用时静默失败，调用方保留站点简介。
 */
private object DoubanIntroLookup {
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"

    /** 名字 + 年份 → 简介；只缓存成功结果，失败下次进详情还能再试。 */
    private val cache = object : LinkedHashMap<String, DoubanIntro>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, DoubanIntro>?) = size > 64
    }

    suspend fun find(okHttp: OkHttpClient, detail: VodDetail): DoubanIntro? = withContext(Dispatchers.IO) {
        val name = detail.vodName.trim().takeIf { it.isNotEmpty() } ?: return@withContext null
        val year = TitleMatcher.yearOf(detail.vodYear)
        val key = "$name|${year ?: ""}"
        synchronized(cache) { cache[key] }?.let { return@withContext it }
        val result = runCatching { lookup(okHttp, detail, name, year) }.getOrNull()
        if (result != null) synchronized(cache) { cache[key] = result }
        result
    }

    private fun lookup(okHttp: OkHttpClient, detail: VodDetail, name: String, year: Int?): DoubanIntro? {
        val client = okHttp.newBuilder().callTimeout(8, TimeUnit.SECONDS).build()
        val suggest = get(client, "https://movie.douban.com/j/subject_suggest?q=" + URLEncoder.encode(name, "UTF-8")) ?: return null
        val root = runCatching { JSONArray(suggest) }.getOrNull() ?: return null
        val expectedType = expectedType(detail)
        val exact = ArrayList<JSONObject>()
        for (i in 0 until root.length()) {
            val o = root.optJSONObject(i) ?: continue
            val title = o.optString("title").trim()
            if (!sameTitle(title, name)) continue
            val candidateYear = o.optString("year").trim().toIntOrNull()
            // 年份：两边都有时必须一致；站点缺年份时只接受唯一同名候选
            if (year != null && candidateYear != null && candidateYear != year) continue
            if (year != null && candidateYear == null) continue
            val type = o.optString("type").trim()
            if (expectedType != null && type.isNotBlank() && type != expectedType) continue
            exact += o
        }
        if (exact.isEmpty()) return null
        // 有年份时按年份再确认一次；站点没有年份时只在同名结果唯一时采用，避免借用别的片子
        val chosen = if (year == null) {
            exact.singleOrNull()
        } else {
            exact.firstOrNull { o ->
                o.optString("year").trim().toIntOrNull() == year &&
                    (expectedType == null || o.optString("type").trim() == expectedType)
            } ?: exact.singleOrNull()
        } ?: return null
        val id = chosen.optString("id").trim().takeIf { it.isNotEmpty() } ?: return null
        val text = subjectIntro(client, id) ?: return null
        return DoubanIntro(id, text)
    }

    private fun subjectIntro(client: OkHttpClient, id: String): String? {
        val json = get(client, "https://movie.douban.com/j/subject_abstract?subject_id=$id")
        val intro = json?.let { runCatching { JSONObject(it).optJSONObject("subject")?.optString("intro") }.getOrNull() }
            ?.let(::strip)
            ?.takeIf { it.isNotEmpty() }
        if (intro != null) return intro
        val html = get(client, "https://movie.douban.com/subject/$id/") ?: return null
        val match = Regex("<span[^>]*property=\"v:summary\"[^>]*>([\\s\\S]*?)</span>").find(html) ?: return null
        return strip(match.groupValues[1]).takeIf { it.isNotEmpty() }
    }

    private fun get(client: OkHttpClient, url: String): String? = runCatching {
        val request = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Referer", "https://movie.douban.com/")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .build()
        client.newCall(request).execute().use { response -> if (response.isSuccessful) response.body.string() else null }
    }.getOrNull()

    private fun expectedType(detail: VodDetail): String? {
        val type = detail.typeName.orEmpty()
        // 动漫可能是剧场版也可能是剧集，不强制类型
        if (listOf("动画", "动漫", "番剧", "国漫", "日漫").any { type.contains(it) }) return null
        if (listOf("电影", "影片").any { type.contains(it) }) return "movie"
        if (listOf("剧", "电视", "连续", "短剧").any { type.contains(it) }) return "tv"
        return if (detail.lines.any { it.episodes.size > 1 } ||
            listOf("更新", "连载", "集").any { detail.vodRemarks.orEmpty().contains(it) }
        ) "tv" else null
    }

    /** 片名归一化后比较，去掉常见标点、空格与「电影版 / 电视剧」后缀。 */
    private fun sameTitle(candidate: String, target: String): Boolean {
        val a = normalize(candidate)
        val b = normalize(target)
        return a.isNotEmpty() && a == b
    }

    private fun normalize(text: String): String = text.lowercase()
        .replace(Regex("[\\s\\u3000·・:：!！?？,，.。'\"“”‘’()（）\\[\\]【】《》<>/\\\\|\\-–—_]+"), "")
        .replace(Regex("第[一二三四五六七八九十0-9]+季"), "")
        .replace(Regex("season\\s*\\d+"), "")
        .removeSuffix("电影版")
        .removeSuffix("电视剧")
        .removeSuffix("剧场版")

    private fun strip(text: String): String = text
        .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("<[^>]+>"), "")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&ldquo;", "“")
        .replace("&rdquo;", "”")
        .replace(Regex("[\\s\\u3000]+"), " ")
        .trim()
}
