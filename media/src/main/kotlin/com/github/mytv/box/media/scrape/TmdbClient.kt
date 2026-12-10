package com.github.mytv.box.media.scrape

import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.internal.httpError
import com.github.mytv.box.media.internal.parseRetryAfter
import com.github.mytv.box.media.internal.send
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

/**
 * TMDB 设置（S21 刮削设置）。
 * - 认证：v3 的 API Key（`api_key` 参数）或 v4 的 API Read Access Token（`Authorization: Bearer`），二选一；
 *   把 v4 令牌填进 [apiKey] 也认（按 JWT 形状识别）。
 * - 语言：先用 [language]（默认 zh-CN），简介 / 集名缺失时用 [fallbackLanguage]（默认 en-US）补。
 * - [apiBaseUrl] / [imageBaseUrl] 可换成反代地址（国内网络连不上 api.themoviedb.org 时）。
 */
@Serializable
data class TmdbConfig(
    val apiKey: String = "",
    val bearerToken: String = "",
    val language: String = "zh-CN",
    val fallbackLanguage: String = "en-US",
    /** 分级取哪个地区的。 */
    val region: String = "CN",
    val apiBaseUrl: String = DEFAULT_API_BASE,
    val imageBaseUrl: String = DEFAULT_IMAGE_BASE,
    val includeAdult: Boolean = false,
    /** 每个主机每秒最多请求数（TMDB 的上限约 50 次 / 秒，留余量）。 */
    val requestsPerSecond: Int = 20,
    /** 429 / 5xx 最多重试几次。 */
    val maxRetries: Int = 3,
) {
    val hasCredentials: Boolean get() = apiKey.isNotBlank() || bearerToken.isNotBlank()

    internal val effectiveBearer: String?
        get() = bearerToken.takeIf(String::isNotBlank) ?: apiKey.trim().takeIf { it.startsWith("eyJ") && it.length > 80 }

    internal val effectiveApiKey: String? get() = if (effectiveBearer != null) null else apiKey.trim().takeIf(String::isNotEmpty)

    companion object {
        const val DEFAULT_API_BASE = "https://api.themoviedb.org/3/"
        const val DEFAULT_IMAGE_BASE = "https://image.tmdb.org/t/p/"
    }
}

/** 图片尺寸（TMDB `/configuration` 里的固定档位）。 */
object TmdbImageSize {
    const val POSTER = "w500"
    const val POSTER_SMALL = "w342"
    const val BACKDROP = "w1280"
    const val PROFILE = "w185"
    const val STILL = "w300"
    const val LOGO = "w500"
    const val ORIGINAL = "original"
}

/**
 * TMDB v3 客户端（S21 刮削）。所有方法可取消，失败抛 [MediaException]：
 * 401 → [MediaErrorKind.Unauthorized]（Key 无效），404 → [MediaErrorKind.NotFound]，
 * 多次 429 后 → [MediaErrorKind.RateLimited]。
 */
class TmdbClient(
    val config: TmdbConfig,
    private val client: OkHttpClient,
) {
    private val apiBase: HttpUrl = config.apiBaseUrl.let { if (it.endsWith('/')) it else "$it/" }.toHttpUrlOrNull()
        ?: throw MediaException("TMDB 接口地址无效", MediaErrorKind.Other)

    private val limiter: RateLimiter = limiters.getOrPut("${apiBase.host}:${apiBase.port}") { RateLimiter(config.requestsPerSecond) }

    // ------------------------------------------------------------------ 搜索

    /** 搜电影；[year] 同时按上映年份过滤（`primary_release_year` 更严，`year` 含重映，这里用 `year`）。 */
    suspend fun searchMovie(query: String, year: Int? = null, page: Int = 1, language: String = config.language): TmdbPage<TmdbSearchItem> =
        get(
            "search/movie",
            mapOf("query" to query, "year" to year?.toString(), "page" to page.toString(), "language" to language, "include_adult" to config.includeAdult.toString()),
            TmdbPage.serializer(TmdbSearchItem.serializer()),
        ).let { p -> p.copy(results = p.results.map { it.copy(mediaType = "movie") }) }

    /** 搜剧集；[year] 是首播年份。 */
    suspend fun searchTv(query: String, year: Int? = null, page: Int = 1, language: String = config.language): TmdbPage<TmdbSearchItem> =
        get(
            "search/tv",
            mapOf("query" to query, "first_air_date_year" to year?.toString(), "page" to page.toString(), "language" to language, "include_adult" to config.includeAdult.toString()),
            TmdbPage.serializer(TmdbSearchItem.serializer()),
        ).let { p -> p.copy(results = p.results.map { it.copy(mediaType = "tv") }) }

    /** 电影 + 剧集一起搜（人物结果丢弃）。 */
    suspend fun searchMulti(query: String, page: Int = 1, language: String = config.language): TmdbPage<TmdbSearchItem> =
        get(
            "search/multi",
            mapOf("query" to query, "page" to page.toString(), "language" to language, "include_adult" to config.includeAdult.toString()),
            TmdbPage.serializer(TmdbSearchItem.serializer()),
        ).let { p -> p.copy(results = p.results.filter { it.mediaType == "movie" || it.mediaType == "tv" }) }

    suspend fun search(type: TmdbType, query: String, year: Int? = null, page: Int = 1): TmdbPage<TmdbSearchItem> =
        if (type == TmdbType.Movie) searchMovie(query, year, page) else searchTv(query, year, page)

    // ------------------------------------------------------------------ 目录（S24 发现）

    /** 本周 / 今日趋势。 */
    suspend fun trending(
        type: TmdbType,
        window: String = "week",
        page: Int = 1,
        language: String = config.language,
    ): TmdbPage<TmdbSearchItem> =
        get(
            "trending/${type.path}/$window",
            mapOf("page" to page.toString(), "language" to language, "include_adult" to config.includeAdult.toString()),
            TmdbPage.serializer(TmdbSearchItem.serializer()),
        ).let { p -> p.copy(results = p.results.map { it.copy(mediaType = type.path) }) }

    /**
     * 按题材 / 平台 / 公司筛目录（S24「按题材逛逛」）。[voteCountGte] 过滤掉刚上映、评分人数太少的条目，
     * 避免榜单被冷门片占满；不需要时传 null。
     */
    suspend fun discover(
        type: TmdbType,
        genres: String? = null,
        sortBy: String = "popularity.desc",
        voteCountGte: Int? = 50,
        watchProviders: String? = null,
        watchRegion: String? = null,
        companies: String? = null,
        page: Int = 1,
        language: String = config.language,
    ): TmdbPage<TmdbSearchItem> =
        get(
            "discover/${type.path}",
            mapOf(
                "with_genres" to genres,
                "sort_by" to sortBy,
                "vote_count.gte" to voteCountGte?.toString(),
                "watch_region" to watchRegion,
                "with_watch_providers" to watchProviders,
                "with_companies" to companies,
                "page" to page.toString(),
                "language" to language,
                "include_adult" to config.includeAdult.toString(),
            ),
            TmdbPage.serializer(TmdbSearchItem.serializer()),
        ).let { p -> p.copy(results = p.results.map { it.copy(mediaType = type.path) }) }

    /** 本周正在播出的剧集（`/tv/on_the_air`）；具体播出日期要再取每部剧的详情。 */
    suspend fun onTheAir(page: Int = 1, language: String = config.language): TmdbPage<TmdbSearchItem> =
        get(
            "tv/on_the_air",
            mapOf("page" to page.toString(), "language" to language, "include_adult" to config.includeAdult.toString()),
            TmdbPage.serializer(TmdbSearchItem.serializer()),
        ).let { p -> p.copy(results = p.results.map { it.copy(mediaType = TmdbType.Tv.path) }) }

    /** 高分榜。 */
    suspend fun topRated(type: TmdbType, page: Int = 1, language: String = config.language): TmdbPage<TmdbSearchItem> =
        get(
            "${type.path}/top_rated",
            mapOf("page" to page.toString(), "language" to language, "include_adult" to config.includeAdult.toString()),
            TmdbPage.serializer(TmdbSearchItem.serializer()),
        ).let { p -> p.copy(results = p.results.map { it.copy(mediaType = type.path) }) }

    /** 题材列表（`genre/{movie|tv}/list`），发现页的题材卡用它拿中文名。 */
    suspend fun genres(type: TmdbType, language: String = config.language): List<TmdbGenre> =
        get("genre/${type.path}/list", mapOf("language" to language), TmdbGenres.serializer()).genres

    /** 剧集详情里只关心下一集播出日期时的轻量版本：不带 credits / images。 */
    suspend fun tvSummary(id: Int, language: String = config.language): TmdbTv =
        get("tv/$id", mapOf("language" to language), TmdbTv.serializer())

    // ------------------------------------------------------------------ 详情

    /** 电影详情，附带演职员、图片、外部 id、分级；简介缺失时用备用语言补。 */
    suspend fun movie(id: Int): TmdbMovie {
        val primary = get(
            "movie/$id",
            mapOf(
                "language" to config.language,
                "append_to_response" to "credits,images,external_ids,release_dates",
                "include_image_language" to imageLanguages(),
            ),
            TmdbMovie.serializer(),
        )
        if (!needsFallback(primary.overview) && !primary.title.isNullOrBlank()) return primary
        val fallback = runCatching { get("movie/$id", mapOf("language" to config.fallbackLanguage), TmdbMovie.serializer()) }.getOrNull() ?: return primary
        return primary.copy(
            title = primary.title?.takeIf(String::isNotBlank) ?: fallback.title,
            overview = primary.overview?.takeIf(String::isNotBlank) ?: fallback.overview,
            tagline = primary.tagline?.takeIf(String::isNotBlank) ?: fallback.tagline,
        )
    }

    /** 剧集详情，附带演职员、图片、外部 id、分级。 */
    suspend fun tv(id: Int): TmdbTv {
        val primary = get(
            "tv/$id",
            mapOf(
                "language" to config.language,
                "append_to_response" to "credits,images,external_ids,content_ratings",
                "include_image_language" to imageLanguages(),
            ),
            TmdbTv.serializer(),
        )
        if (!needsFallback(primary.overview) && !primary.name.isNullOrBlank()) return primary
        val fallback = runCatching { get("tv/$id", mapOf("language" to config.fallbackLanguage), TmdbTv.serializer()) }.getOrNull() ?: return primary
        return primary.copy(
            name = primary.name?.takeIf(String::isNotBlank) ?: fallback.name,
            overview = primary.overview?.takeIf(String::isNotBlank) ?: fallback.overview,
            tagline = primary.tagline?.takeIf(String::isNotBlank) ?: fallback.tagline,
        )
    }

    /**
     * 一季的全部集。没翻译的集 TMDB 中文接口返回「第 N 集」占位名和空简介，
     * 这时用备用语言的集名（不是「Episode N」占位时）和简介补上。
     */
    suspend fun season(tvId: Int, season: Int): TmdbSeason {
        val primary = get("tv/$tvId/season/$season", mapOf("language" to config.language), TmdbSeason.serializer())
        val missing = primary.episodes.any { needsFallback(it.overview) || isPlaceholderEpisodeName(it.name) } || needsFallback(primary.overview)
        if (!missing || config.fallbackLanguage.equals(config.language, true)) return primary
        val fallback = runCatching { get("tv/$tvId/season/$season", mapOf("language" to config.fallbackLanguage), TmdbSeason.serializer()) }.getOrNull()
            ?: return primary
        val byNumber = fallback.episodes.associateBy { it.episodeNumber }
        return primary.copy(
            overview = primary.overview?.takeIf(String::isNotBlank) ?: fallback.overview,
            episodes = primary.episodes.map { ep ->
                val alt = byNumber[ep.episodeNumber] ?: return@map ep
                ep.copy(
                    name = if (isPlaceholderEpisodeName(ep.name) && !alt.name.isNullOrBlank() && !isPlaceholderEpisodeName(alt.name)) alt.name else ep.name,
                    overview = ep.overview?.takeIf(String::isNotBlank) ?: alt.overview,
                )
            },
        )
    }

    suspend fun episode(tvId: Int, season: Int, episode: Int): TmdbEpisode =
        get("tv/$tvId/season/$season/episode/$episode", mapOf("language" to config.language), TmdbEpisode.serializer())

    /** 按 IMDb id（`tt0133093`）找。 */
    suspend fun findByImdb(imdbId: String): TmdbFindResult =
        get("find/${imdbId.trim()}", mapOf("external_source" to "imdb_id", "language" to config.language), TmdbFindResult.serializer())

    /** 按 TheTVDB id 找。 */
    suspend fun findByTvdb(tvdbId: Int): TmdbFindResult =
        get("find/$tvdbId", mapOf("external_source" to "tvdb_id", "language" to config.language), TmdbFindResult.serializer())

    /** 测试 Key 与网络（S21「测试连接」）：`GET /configuration`。 */
    suspend fun testConnection() {
        get("configuration", emptyMap(), kotlinx.serialization.json.JsonObject.serializer())
    }

    /** 图片地址；[path] 为空返回 null。 */
    fun imageUrl(path: String?, size: String = TmdbImageSize.POSTER): String? {
        if (path.isNullOrBlank()) return null
        val base = config.imageBaseUrl.let { if (it.endsWith('/')) it else "$it/" }
        return base + size + (if (path.startsWith('/')) path else "/$path")
    }

    // ------------------------------------------------------------------ 内部

    /** 图片语言：界面语言、英文、无文字（`zh,en,null`）。 */
    private fun imageLanguages(): String {
        val primary = config.language.substringBefore('-').lowercase()
        val fallback = config.fallbackLanguage.substringBefore('-').lowercase()
        return listOf(primary, fallback, "null").distinct().joinToString(",")
    }

    private fun needsFallback(text: String?): Boolean = text.isNullOrBlank() && !config.fallbackLanguage.equals(config.language, true)

    internal suspend fun <T> get(path: String, params: Map<String, String?>, serializer: KSerializer<T>): T {
        if (!config.hasCredentials) throw MediaException("未设置 TMDB API Key", MediaErrorKind.Unauthorized)
        val url = apiBase.newBuilder().addPathSegments(path).apply {
            config.effectiveApiKey?.let { addQueryParameter("api_key", it) }
            for ((k, v) in params) if (!v.isNullOrEmpty()) addQueryParameter(k, v)
        }.build()
        val request = Request.Builder().url(url).header("Accept", "application/json").apply {
            config.effectiveBearer?.let { header("Authorization", "Bearer $it") }
        }.build()
        var attempt = 0
        while (true) {
            limiter.acquire()
            val response = try {
                client.send(request)
            } catch (e: MediaException) {
                // 超时重试；连不上（DNS / 拒绝连接）重试也没用，直接报
                if (e.kind == MediaErrorKind.Timeout && attempt < config.maxRetries) {
                    attempt++
                    delay(backoff(attempt))
                    continue
                }
                throw e
            }
            when {
                response.isSuccessful -> return try {
                    TmdbJson.decodeFromString(serializer, response.text())
                } catch (e: Exception) {
                    throw MediaException("TMDB 返回的数据无法解析", MediaErrorKind.Protocol, response.code, e)
                }

                response.code == 429 || response.code in 500..599 && response.code != 501 -> {
                    val retryAfter = parseRetryAfter(response.header("Retry-After"))
                    if (response.code == 429) limiter.cooldown(retryAfter ?: 1000)
                    if (attempt >= config.maxRetries) {
                        throw if (response.code == 429) httpError(429, "TMDB", retryAfter) else httpError(response.code, "TMDB")
                    }
                    attempt++
                    delay((retryAfter ?: backoff(attempt)).coerceAtMost(MAX_RETRY_WAIT_MILLIS))
                }

                else -> throw error(response.code, response.text())
            }
        }
    }

    private fun backoff(attempt: Int): Long = (500L shl (attempt - 1).coerceAtMost(5)).coerceAtMost(MAX_RETRY_WAIT_MILLIS)

    private fun error(code: Int, body: String): MediaException {
        val message = runCatching { TmdbJson.decodeFromString(TmdbError.serializer(), body).statusMessage }.getOrNull()
        return when (code) {
            401 -> MediaException("TMDB API Key 无效" + (message?.let { "（$it）" } ?: ""), MediaErrorKind.Unauthorized, code)
            404 -> MediaException("TMDB 上没有这个条目", MediaErrorKind.NotFound, code)
            else -> httpError(code, "TMDB")
        }
    }

    companion object {
        private const val MAX_RETRY_WAIT_MILLIS = 10_000L

        /** 同一主机共用一个限速器（多个刮削任务并行时总速率不超）。 */
        private val limiters = ConcurrentHashMap<String, RateLimiter>()

        private val PLACEHOLDER_EPISODE = Regex("""^\s*(第\s*\d+\s*[集话話]|Episode\s*\d+|エピソード\s*\d+|에피소드\s*\d+)\s*$""", RegexOption.IGNORE_CASE)

        /** TMDB 没翻译时的占位集名（「第 3 集」「Episode 3」）。 */
        fun isPlaceholderEpisodeName(name: String?): Boolean = name.isNullOrBlank() || PLACEHOLDER_EPISODE.matches(name)
    }
}

/**
 * 简单的匀速限流：两次请求至少间隔 `1000 / permitsPerSecond` 毫秒；
 * 收到 429 时整体冷却 [cooldown] 指定的时间。
 */
internal class RateLimiter(permitsPerSecond: Int, private val now: () -> Long = System::currentTimeMillis) {
    private val intervalMillis = (1000L / permitsPerSecond.coerceAtLeast(1)).coerceAtLeast(1)
    private val mutex = Mutex()
    private var nextAt = 0L

    @Volatile
    private var cooldownUntil = 0L

    suspend fun acquire() {
        val wait = mutex.withLock {
            val t = now()
            val start = maxOf(t, nextAt, cooldownUntil)
            nextAt = start + intervalMillis
            start - t
        }
        if (wait > 0) delay(wait)
    }

    fun cooldown(millis: Long) {
        val until = now() + millis.coerceIn(0, 60_000)
        if (until > cooldownUntil) cooldownUntil = until
    }
}
