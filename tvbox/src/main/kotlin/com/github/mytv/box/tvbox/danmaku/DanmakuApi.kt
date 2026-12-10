package com.github.mytv.box.tvbox.danmaku

import com.github.mytv.box.tvbox.Http
import com.github.mytv.box.tvbox.HttpBody
import com.github.mytv.box.tvbox.LenientJson
import com.github.mytv.box.tvbox.fetch
import com.github.mytv.box.tvbox.str
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException

/**
 * 一个可加载弹幕的候选：dandanplay 兼容接口里的某一集，或自定义接口直接给出的弹幕文件地址。
 * [url] 交给 [DanmakuApi.comments] 即可取弹幕。
 */
data class DanmakuMatch(
    /** 显示名：「番剧名 集标题」；自定义接口用它返回的 `name`/`title`。 */
    val title: String,
    /** 取弹幕的完整地址；dandanplay 兼容接口为 `{base}/api/v2/comment/{episodeId}?format=json`。 */
    val url: String,
    /** dandanplay 剧集 id；自定义接口为 null。 */
    val episodeId: String? = null,
    val animeTitle: String? = null,
    val episodeTitle: String? = null,
)

/**
 * 文件型弹幕的搜索与加载（规范 §5.12.2.4）。流程：[search] 列候选 → 用户选一个 → [comments] 取弹幕；
 * 或者 [find] 一步到位自动匹配。
 *
 * 所有方法都不因网络/内容问题抛异常（失败返回空列表），协程取消照常传播。
 * 同一个实例上，新的 [search] / [comments] / [find] 调用会让还在进行中的旧调用作废（返回空列表），见 [cancel]。
 */
interface DanmakuApi {
    /** 按片名列出候选集（给用户手选）；[episode] 只对自定义接口有意义（作为 `{episode}` / 表单字段传过去）。 */
    suspend fun search(title: String, episode: String? = null): List<DanmakuMatch>

    /** 取某个候选的弹幕；[startPositionMs] > 0 时只保留此后的弹幕（续播）。 */
    suspend fun comments(match: DanmakuMatch, startPositionMs: Long = 0L): List<DanmakuItem>

    /**
     * 自动匹配：按片名 + 集名（`"3"`、`"第3集"`、`"EP03"` 都行，电影可为空）找到最合适的一集并取弹幕。
     * [year] 只用于在同名作品里优先选年份对得上的那个，不参与请求。找不到返回空列表。
     */
    suspend fun find(title: String, episode: String? = null, year: Int? = null): List<DanmakuItem>

    /** 作废所有进行中的调用（它们会返回空列表）。 */
    fun cancel()
}

/**
 * [DanmakuApi] 的默认实现，按 [baseUrl] 的形态分三种（规范 §5.12.2.4「自定义弹幕源的三种形态」）：
 *
 * 1. **带占位符**（含 `{name}` / `{episode}`）：替换成 URL 编码后的值，GET；
 * 2. **以 `/danmaku` 结尾**：旧版接口，`POST {baseUrl}`，表单 `name=…&episode=…`；
 *    拿不到结果时再把它当基址（规范化后去掉 `/danmaku`）走第 3 种——规范既说「当作弹幕 API 基址」又说规范化时去掉
 *    `/danmaku`，M3 代码则是 POST 旧接口，这里两者都试，先旧后新；
 * 3. **其它**：dandanplay 兼容基址（默认 [DanmakuSettings.DEFAULT_API]），规范化 = 去掉尾部 `/`、再去掉结尾的
 *    `/danmaku`、再去掉结尾的 `/87654321`，然后拼 `/api/v2/...`。
 *
 * 形态 1、2 的响应可以是 `{"url":…}`、`[{"name":…,"url":…}]`、`{"data"|"list"|"results":[…]}`、纯文本地址
 * （相对地址按请求地址解析），也可以直接就是弹幕内容（XML / JSON，交给 [DanmakuParser]）。
 *
 * 形态 3 的 [find] 流程（照 M3 `DanmakuApi.searchBuiltin`）：
 * 1. `GET /api/v2/search/episodes?anime=<片名>&episode=<集号>`（集号是从 [find] 的 episode 里提取的数字；提不出数字就不带）；
 *    命中某集 → `GET /api/v2/comment/{episodeId}?format=json`；
 *    网络错误重试 2 次（间隔 1.5 s、3 s），仍失败直接跳到第 3 步；
 * 2. **集号降级**：第 1 步没匹配上、且带过集号 → 不带 `episode` 再搜一次；
 *    结果是电影（`type` 为「电影」/`movie`/`jpmovie`）时用电影兜底：粤语请求优先粤语版，否则优先「国语/普通话」版，再否则第一个；
 *    电影结果仍没匹配上 → 直接判定找不到（不再搜番剧）；
 * 3. `GET /api/v2/search/anime?keyword=<片名>` 取第一个番剧 → `GET /api/v2/bangumi/{animeId}` 按集匹配
 *    （电影同样走国语优先兜底）→ 取弹幕。
 *
 * 集匹配（每集依次）：集名是非纯数字文本（如「第3集」）时先看集标题是否包含它；再比 `episodeNumber`；
 * 再比从集标题里提取的集号。集号提取认 `第N集/话/回/期`、`EPn`/`En`/`Episode n`，否则取第一段数字——
 * M3 把所有数字拼起来（「第1季第3集」→ 13），这里不照抄；`episodeNumber` 只接受纯数字（dandanplay 的
 * `S1`/`C1` 是特别篇/OP，不参与按号匹配）。
 *
 * 片名和集名先经 [nameTransform]（M3 是繁转简 `Trans.t2s`，本模块没有繁简表，由 app 注入）。
 * 请求超时 20 s（[client] 已设 `callTimeout` 时沿用）。每次调用取一个新的搜索序号（M3 `searchSeq`），
 * 每个响应回来都核对序号，过期即丢弃，防止串台。
 *
 * 流程、端点与匹配规则移植自 TVBoxOS-M3 `DanmakuApi.java`（AGPL-3.0）；占位符 URL 编码参考 FongMi/TV
 * `DanmakuApi.java`（GPL-3.0）。
 */
class DefaultDanmakuApi(
    client: OkHttpClient,
    baseUrl: String = DanmakuSettings.DEFAULT_API,
    private val nameTransform: (String) -> String = { it },
) : DanmakuApi {

    private val http: OkHttpClient =
        if (client.callTimeoutMillis > 0) client else client.newBuilder().callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS).build()

    private val apiUrl: String = baseUrl.trim().ifEmpty { DanmakuSettings.DEFAULT_API }
    private val form: Form = formOf(apiUrl)
    private val base: String = normalizeBaseUrl(apiUrl)
    private val searchSeq = AtomicInteger()

    override suspend fun search(title: String, episode: String?): List<DanmakuMatch> {
        val seq = searchSeq.incrementAndGet()
        val name = transform(title)
        val ep = transform(episode)
        if (name.isEmpty()) return emptyList()
        return guarded(seq) {
            when (form) {
                Form.PLACEHOLDER -> searchCustom(name, ep, seq)
                Form.LEGACY -> searchCustom(name, ep, seq).ifEmpty { searchV2(name, seq) }
                Form.V2 -> searchV2(name, seq)
            }
        }
    }

    override suspend fun comments(match: DanmakuMatch, startPositionMs: Long): List<DanmakuItem> {
        val seq = searchSeq.incrementAndGet()
        return guarded(seq) { loadItems(match.url, seq, startPositionMs) }
    }

    override suspend fun find(title: String, episode: String?, year: Int?): List<DanmakuItem> {
        val seq = searchSeq.incrementAndGet()
        val name = transform(title)
        val ep = transform(episode)
        if (name.isEmpty()) return emptyList()
        return guarded(seq) {
            when (form) {
                Form.PLACEHOLDER -> findCustom(name, ep, seq)
                Form.LEGACY -> findCustom(name, ep, seq).ifEmpty { findV2(name, ep, year, seq) }
                Form.V2 -> findV2(name, ep, year, seq)
            }
        }
    }

    override fun cancel() {
        searchSeq.incrementAndGet()
    }

    // ---------------------------------------------------------------------------------------------
    // 形态 1、2：自定义接口
    // ---------------------------------------------------------------------------------------------

    private fun customRequest(name: String, episode: String): Request? = when (form) {
        Form.PLACEHOLDER -> apiUrl.replace("{name}", encode(name)).replace("{episode}", encode(episode))
            .toHttpUrlOrNull()?.let { Http.request(it) }
        Form.LEGACY -> apiUrl.toHttpUrlOrNull()?.let { url ->
            Http.request(url).newBuilder().post(FormBody.Builder().add("name", name).add("episode", episode).build()).build()
        }
        Form.V2 -> null
    }

    private suspend fun searchCustom(name: String, episode: String, seq: Int): List<DanmakuMatch> {
        val request = customRequest(name, episode) ?: return emptyList()
        val body = send(request, seq)?.takeIf { it.isSuccessful } ?: return emptyList()
        val matches = parseCustomList(body.text(), request.url)
        if (matches.isNotEmpty()) return matches
        // GET 接口直接返回弹幕内容：候选地址就是请求地址本身（POST 的无法再次 GET，不列）
        if (request.method == "GET" && DanmakuParser.parse(body.bytes).isNotEmpty()) {
            return listOf(DanmakuMatch(title = name, url = request.url.toString()))
        }
        return emptyList()
    }

    private suspend fun findCustom(name: String, episode: String, seq: Int): List<DanmakuItem> {
        val request = customRequest(name, episode) ?: return emptyList()
        val body = send(request, seq)?.takeIf { it.isSuccessful } ?: return emptyList()
        val first = parseCustomList(body.text(), request.url).firstOrNull()
        return if (first != null) loadItems(first.url, seq, 0L) else DanmakuParser.parse(body.bytes)
    }

    /** 自定义接口的响应 → 候选列表（M3 `parseUrl` + `parseSearchList`）。 */
    private fun parseCustomList(text: String, requestUrl: HttpUrl): List<DanmakuMatch> {
        val body = text.removePrefix("﻿").trim()
        if (body.isEmpty()) return emptyList()
        if (body.startsWith("http://", ignoreCase = true) || body.startsWith("https://", ignoreCase = true)) {
            val url = body.lineSequence().first().trim()
            return listOfNotNull(requestUrl.resolve(url)?.let { DanmakuMatch(title = it.toString(), url = it.toString()) })
        }
        if (body[0] != '{' && body[0] != '[') return emptyList()
        val root = parseJson(body) ?: return emptyList()
        val items: List<JsonElement> = when (root) {
            is JsonArray -> root
            is JsonObject -> root["data"] as? JsonArray ?: root["list"] as? JsonArray ?: root["results"] as? JsonArray ?: listOf(root)
            else -> emptyList()
        }
        return items.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val url = obj.str("url")?.let { requestUrl.resolve(it) }?.toString() ?: return@mapNotNull null
            DanmakuMatch(title = obj.str("name", "title", "episode", "vod_name") ?: url, url = url)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 形态 3：dandanplay 兼容接口
    // ---------------------------------------------------------------------------------------------

    private suspend fun findV2(name: String, episode: String, year: Int?, seq: Int): List<DanmakuItem> {
        val number = episodeNumber(episode)
        var withNumber = number > 0
        while (true) {
            val request = episodesRequest(name, if (withNumber) number.toString() else null) ?: return emptyList()
            // 网络错误重试用尽：M3 直接退到番剧搜索，不再做集号降级
            val body = sendWithRetry(request, seq) ?: return findByAnime(name, episode, year, seq)
            val root = body.takeIf { it.isSuccessful }?.let { parseJson(it.text()) } as? JsonObject
            if (root != null) {
                val match = findEpisode(root, episode, allowMovieFallback = false, year = year) ?: findMovieFallback(root, episode, year)
                if (match != null) return loadItems(commentUrl(match.id), seq, 0L)
                if (isMovieResult(root)) return emptyList()
            }
            if (!withNumber) return findByAnime(name, episode, year, seq)
            withNumber = false // 集号降级：不带 episode 再搜一次
        }
    }

    private suspend fun findByAnime(name: String, episode: String, year: Int?, seq: Int): List<DanmakuItem> {
        val searchUrl = "$base/api/v2/search/anime".toHttpUrlOrNull()?.newBuilder()?.addQueryParameter("keyword", name)?.build()
            ?: return emptyList()
        val animes = send(Http.request(searchUrl), seq)?.takeIf { it.isSuccessful }?.let { parseJson(it.text()) } as? JsonObject
            ?: return emptyList()
        val animeId = preferYear(animesOf(animes), year).firstNotNullOfOrNull { it.str("animeId", "id") } ?: return emptyList()
        val bangumiUrl = "$base/api/v2/bangumi".toHttpUrlOrNull()?.newBuilder()?.addPathSegment(animeId)?.build() ?: return emptyList()
        val bangumi = send(Http.request(bangumiUrl), seq)?.takeIf { it.isSuccessful }?.let { parseJson(it.text()) } as? JsonObject
            ?: return emptyList()
        val match = findEpisode(bangumi, episode, allowMovieFallback = true, year = year) ?: return emptyList()
        return loadItems(commentUrl(match.id), seq, 0L)
    }

    /** 候选列表：`/api/v2/search/episodes?anime=<片名>`（不带集号）里的全部剧集（M3 `searchBuiltinList`）。 */
    private suspend fun searchV2(name: String, seq: Int): List<DanmakuMatch> {
        val request = episodesRequest(name, null) ?: return emptyList()
        val root = send(request, seq)?.takeIf { it.isSuccessful }?.let { parseJson(it.text()) } as? JsonObject ?: return emptyList()
        val out = ArrayList<DanmakuMatch>()
        appendEpisodes(out, root, "")
        (root["bangumi"] as? JsonObject)?.let { appendEpisodes(out, it, it.str("animeTitle", "title", "name").orEmpty()) }
        for (key in ANIME_KEYS) {
            val animes = root[key] as? JsonArray ?: continue
            for (anime in animes.filterIsInstance<JsonObject>()) {
                val animeTitle = anime.str("animeTitle", "title", "name").orEmpty()
                appendEpisodes(out, anime, animeTitle)
                (anime["bangumi"] as? JsonObject)?.let { appendEpisodes(out, it, animeTitle) }
            }
        }
        return out.distinctBy { it.url }
    }

    private fun appendEpisodes(out: MutableList<DanmakuMatch>, obj: JsonObject, animeTitle: String) {
        val episodes = obj["episodes"] as? JsonArray ?: return
        for (item in episodes.filterIsInstance<JsonObject>()) {
            val id = item.str("episodeId", "id") ?: continue
            val episodeTitle = item.str("episodeTitle", "title", "name").orEmpty()
            val title = (if (animeTitle.isEmpty()) episodeTitle else "$animeTitle $episodeTitle").trim().ifEmpty { id }
            out += DanmakuMatch(
                title = title,
                url = commentUrl(id),
                episodeId = id,
                animeTitle = animeTitle.ifEmpty { null },
                episodeTitle = episodeTitle.ifEmpty { null },
            )
        }
    }

    private fun episodesRequest(name: String, episode: String?): Request? {
        val builder = "$base/api/v2/search/episodes".toHttpUrlOrNull()?.newBuilder() ?: return null
        builder.addQueryParameter("anime", name)
        if (!episode.isNullOrEmpty()) builder.addQueryParameter("episode", episode)
        return Http.request(builder.build())
    }

    private fun commentUrl(episodeId: String): String =
        "$base/api/v2/comment".toHttpUrlOrNull()?.newBuilder()?.addPathSegment(episodeId)?.addQueryParameter("format", "json")
            ?.build()?.toString() ?: "$base/api/v2/comment/$episodeId?format=json"

    // ---- 剧集匹配 ----

    private class EpisodeMatch(val id: String, val title: String, val number: Int)

    private class EpisodeList(val episodes: List<JsonObject>, val isMovie: Boolean)

    private fun episodeOf(item: JsonObject): EpisodeMatch? {
        val id = item.str("episodeId", "id") ?: return null
        return EpisodeMatch(id, item.str("episodeTitle", "title", "name").orEmpty(), parseEpisodeNumber(item.str("episodeNumber", "number", "sort")))
    }

    /** 剧集数组：顶层 `episodes` → `bangumi.episodes` → 番剧数组里第一个非空的 `episodes`（[year] 对得上的番剧优先）。 */
    private fun episodeList(root: JsonObject, year: Int?): EpisodeList? {
        (root["episodes"] as? JsonArray)?.let { return EpisodeList(it.filterIsInstance<JsonObject>(), isMovie(root)) }
        (root["bangumi"] as? JsonObject)?.let { bangumi ->
            (bangumi["episodes"] as? JsonArray)?.let { return EpisodeList(it.filterIsInstance<JsonObject>(), isMovie(bangumi)) }
        }
        for (anime in preferYear(animesOf(root), year)) {
            val episodes = anime["episodes"] as? JsonArray ?: continue
            if (episodes.isNotEmpty()) return EpisodeList(episodes.filterIsInstance<JsonObject>(), isMovie(anime))
        }
        return null
    }

    private fun findEpisode(root: JsonObject, episode: String, allowMovieFallback: Boolean, year: Int?): EpisodeMatch? {
        val list = episodeList(root, year) ?: return null
        val target = episodeNumber(episode)
        val textual = episode.isNotEmpty() && !episode.all { it in '0'..'9' }
        var first: EpisodeMatch? = null
        var firstMandarin: EpisodeMatch? = null
        for (item in list.episodes) {
            val match = episodeOf(item) ?: continue
            if (first == null) first = match
            if (firstMandarin == null && isMandarin(match.title)) firstMandarin = match
            if (textual && match.title.contains(episode)) return match
            if (target > 0 && (match.number == target || episodeNumber(match.title) == target)) return match
        }
        if (episode.isEmpty()) return first
        if (allowMovieFallback && list.isMovie) return firstMandarin ?: first
        return null
    }

    /** 搜剧集结果里的电影兜底：粤语请求优先粤语版，否则优先国语/普通话版，再否则第一个电影剧集。 */
    private fun findMovieFallback(root: JsonObject, episode: String, year: Int?): EpisodeMatch? {
        val preferCantonese = isCantonese(episode)
        var firstMovie: EpisodeMatch? = null
        for (anime in preferYear(animesOf(root), year)) {
            if (!isMovie(anime)) continue
            val episodes = anime["episodes"] as? JsonArray ?: continue
            for (item in episodes.filterIsInstance<JsonObject>()) {
                val match = episodeOf(item) ?: continue
                if (firstMovie == null) firstMovie = match
                if (if (preferCantonese) isCantonese(match.title) else isMandarin(match.title)) return match
            }
        }
        return firstMovie
    }

    private fun isMovieResult(root: JsonObject): Boolean =
        animesOf(root).any { isMovie(it) && it["episodes"] is JsonArray }

    private fun isMovie(obj: JsonObject): Boolean {
        if (isMovieText(obj.str("type")) || isMovieText(obj.str("typeDescription"))) return true
        if (isMovieText((obj["bangumi"] as? JsonObject)?.str("type"))) return true
        return animesOf(obj).any { isMovieText(it.str("type")) }
    }

    private fun animesOf(obj: JsonObject): List<JsonObject> {
        val array = ANIME_KEYS.firstNotNullOfOrNull { obj[it] as? JsonArray } ?: return emptyList()
        return array.filterIsInstance<JsonObject>()
    }

    /** 稳定排序：`startDate`/`year`/标题里含 [year] 的排前面；[year] 为 null 原样返回。 */
    private fun preferYear(animes: List<JsonObject>, year: Int?): List<JsonObject> {
        if (year == null) return animes
        val y = year.toString()
        return animes.sortedByDescending { anime ->
            listOf(anime.str("startDate", "year", "airDate", "date"), anime.str("animeTitle", "title", "name")).any { it?.contains(y) == true }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 网络
    // ---------------------------------------------------------------------------------------------

    private suspend fun loadItems(url: String, seq: Int, startPositionMs: Long): List<DanmakuItem> {
        val httpUrl = url.trim().toHttpUrlOrNull() ?: return emptyList()
        val body = send(Http.request(httpUrl), seq)?.takeIf { it.isSuccessful } ?: return emptyList()
        return DanmakuParser.parse(body.bytes, startPositionMs)
    }

    /** 发请求：网络错误返回 null，协程取消照常抛出；响应回来时若序号已过期抛 [StaleSearchException]。 */
    private suspend fun send(request: Request, seq: Int): HttpBody? {
        val body = try {
            http.fetch(request)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (!isCurrent(seq)) throw StaleSearchException()
        return body
    }

    /** M3：网络错误最多重试 [MAX_RETRY] 次，第 n 次重试前等 1.5 s × n。HTTP 错误码不重试。 */
    private suspend fun sendWithRetry(request: Request, seq: Int): HttpBody? {
        var retry = 0
        while (true) {
            send(request, seq)?.let { return it }
            if (retry >= MAX_RETRY) return null
            retry++
            delay(RETRY_DELAY_MS * retry)
            if (!isCurrent(seq)) throw StaleSearchException()
        }
    }

    private fun isCurrent(seq: Int): Boolean = searchSeq.get() == seq

    /** 执行 [block]；过期（期间有新调用或 [cancel]）时返回空列表。 */
    private inline fun <T> guarded(seq: Int, block: () -> List<T>): List<T> = try {
        val result = block()
        if (isCurrent(seq)) result else emptyList()
    } catch (_: StaleSearchException) {
        emptyList()
    }

    private fun transform(text: String?): String {
        val value = text?.trim().orEmpty()
        if (value.isEmpty()) return ""
        return try {
            nameTransform(value).trim()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            value
        }
    }

    private fun parseJson(text: String): JsonElement? = try {
        LenientJson.parse(text)
    } catch (_: Exception) {
        null
    }

    /** 搜索序号过期的内部信号；不是 [CancellationException]，不会被当成协程取消。 */
    private class StaleSearchException : Exception() {
        override fun fillInStackTrace(): Throwable = this
    }

    internal enum class Form { PLACEHOLDER, LEGACY, V2 }

    internal companion object {
        private const val TIMEOUT_SECONDS = 20L
        private const val MAX_RETRY = 2
        private const val RETRY_DELAY_MS = 1500L
        private val ANIME_KEYS = listOf("animes", "anime", "data")

        private val EPISODE_CN = Regex("第\\s*(\\d+)\\s*[集话話回期]")
        private val EPISODE_EN = Regex("(?i)(?:^|[^a-z])(?:episode|ep|e)\\s*\\.?\\s*(\\d+)")
        private val DIGITS = Regex("\\d+")

        fun formOf(apiUrl: String): Form = when {
            "{name}" in apiUrl || "{episode}" in apiUrl -> Form.PLACEHOLDER
            apiUrl.trim().trimEnd('/').endsWith("/danmaku") -> Form.LEGACY
            else -> Form.V2
        }

        /** 规范：去掉尾部 `/`；以 `/danmaku` 结尾则去掉该段；以 `/87654321` 结尾也去掉。 */
        fun normalizeBaseUrl(apiUrl: String): String {
            var url = apiUrl.trim().trimEnd('/')
            if (url.endsWith("/danmaku")) url = url.removeSuffix("/danmaku").trimEnd('/')
            if (url.endsWith("/87654321")) url = url.removeSuffix("/87654321").trimEnd('/')
            return url
        }

        /** 集号：`第N集/话/回/期` → `EPn`/`En`/`Episode n` → 第一段数字；没有数字返回 -1。 */
        fun episodeNumber(text: String?): Int {
            val value = text?.trim().orEmpty()
            if (value.isEmpty()) return -1
            val digits = EPISODE_CN.find(value)?.groupValues?.get(1)
                ?: EPISODE_EN.find(value)?.groupValues?.get(1)
                ?: DIGITS.find(value)?.value
                ?: return -1
            return digits.toIntOrNull() ?: -1
        }

        /** dandanplay `episodeNumber`：只认纯数字（可带小数），`S1`/`C1` 之类返回 -1。 */
        fun parseEpisodeNumber(value: String?): Int =
            value?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 && it <= Int.MAX_VALUE }?.toInt() ?: -1

        fun isMovieText(type: String?): Boolean {
            val t = type?.trim().orEmpty()
            return t == "电影" || t == "剧场版" || t.equals("movie", ignoreCase = true) || t.equals("jpmovie", ignoreCase = true)
        }

        fun isMandarin(title: String): Boolean = title.contains("国语") || title.contains("普通话")

        fun isCantonese(title: String): Boolean = title.contains("粤语")

        /** 占位符替换用的 URL 编码（空格编码为 `%20`，路径和查询里都安全）。 */
        fun encode(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
    }
}
