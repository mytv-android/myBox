package com.mytv.box.media.scrape

import com.mytv.box.media.internal.parseRetryAfter
import com.mytv.box.media.internal.send
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import kotlin.math.abs

// ---------------------------------------------------------------------------------------------
// S21 多数据源（豆瓣 / Bangumi）。
//
// - 准入：豆瓣查电影和剧集，Bangumi 只查动画；没有开关或不在冷却期内的不查。
// - 限速：按主机限量，豆瓣每 3 秒最多一次、Bangumi 每秒最多一次；收到 429 / 403 时按
//   Retry-After 冷却，没有就冷却 10 分钟（TMDB 的 429 由 TmdbClient 自己的限速器处理）。
// - 预算：每个文件最多问 3 个数据源，单源 15 秒、整体 60 秒（[ScrapeEnricher]）。
// - 失败降级：任何异常都只让这一项为空，不影响 TMDB / NFO 已经识别出的结果。
// ---------------------------------------------------------------------------------------------

/** 一个数据源查到的结果（评分与外部 id；标题、海报用于以后做「已有片名海报就停止」的提前结束）。 */
data class ScrapeHit(
    val provider: String,
    val id: String,
    val title: String? = null,
    val year: Int? = null,
    val rating: Double? = null,
    val posterUrl: String? = null,
)

/** 按主机限速（两次请求至少间隔 [intervalMillis]，冷却时间可到 10 分钟）。 */
internal class HostLimiter(
    private val intervalMillis: Long,
    private val now: () -> Long = System::currentTimeMillis,
    private val maxCooldownMillis: Long = 10 * 60_000L,
) {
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
        val until = now() + millis.coerceIn(0, maxCooldownMillis)
        if (until > cooldownUntil) cooldownUntil = until
    }

    /** 当前是否在冷却（刮削进度页的「豆瓣让我们慢一点」用）。 */
    fun coolingDown(): Boolean = now() < cooldownUntil
}

/** 同一主机共用一个限速器：多个刮削任务并行时总速率也不超。 */
internal object ScrapeHosts {
    val douban = HostLimiter(3_000)
    val bangumi = HostLimiter(1_000)
}

/** 豆瓣（网页接口，没有公开 API；按 §4.8.5 的思路只做尽力而为）。 */
class DoubanClient(
    private val http: OkHttpClient,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val limiter = ScrapeHosts.douban
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun request(url: String): Request = Request.Builder()
        .url(url)
        .header("User-Agent", UA)
        .header("Referer", "https://movie.douban.com/")
        .build()

    /** 搜索建议：片名 + 年份 + 类型。查不到返回空。 */
    suspend fun suggest(title: String, originalTitle: String?, year: Int?, isTv: Boolean): ScrapeHit? {
        val query = title.trim().ifEmpty { originalTitle?.trim().orEmpty() }
        if (query.isEmpty()) return null
        val url = "https://movie.douban.com/j/subject_suggest?q=" + URLEncoder.encode(query, "UTF-8")
        val body = fetch(url) ?: return null
        val items = runCatching {
            json.parseToJsonElement(body).jsonArray.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val id = o["id"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                DoubanItem(
                    id = id,
                    title = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    subTitle = o["sub_title"]?.jsonPrimitive?.contentOrNull,
                    year = o["year"]?.jsonPrimitive?.contentOrNull?.toIntOrNull(),
                    type = o["type"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    poster = o["img"]?.jsonPrimitive?.contentOrNull,
                )
            }
        }.getOrDefault(emptyList())
        val pick = pick(items, title, originalTitle, year, isTv) ?: return null
        return ScrapeHit("douban", pick.id, pick.title, pick.year, ratingOf(pick.id), pick.poster)
    }

    /** 按豆瓣编号取条目（粘贴链接用）。 */
    suspend fun subject(id: String): ScrapeHit? {
        val body = fetch("https://movie.douban.com/subject/$id/") ?: return null
        val title = Regex("""<span\s+property="v:itemreviewed">([^<]+)</span>""").find(body)?.groupValues?.get(1)?.trim()
            ?.ifEmpty { null } ?: return null
        val year = Regex("""<span\s+class="year">\((\d{4})\)</span>""").find(body)?.groupValues?.get(1)?.toIntOrNull()
        val rating = parseRating(body)
        return ScrapeHit("douban", id, title, year, rating)
    }

    private suspend fun ratingOf(id: String): Double? {
        val body = fetch("https://movie.douban.com/subject/$id/") ?: return null
        return parseRating(body)
    }

    private fun parseRating(html: String): Double? {
        val m = Regex("""(?:property="v:average"[^>]*>|rating_num[^>]*>)\s*(\d+(?:\.\d+)?)""").find(html)
        return m?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it in 0.1..10.0 }
    }

    private suspend fun fetch(url: String): String? {
        limiter.acquire()
        return try {
            val response = http.send(request(url), MAX_BODY)
            if (response.code == 429 || response.code == 403) {
                limiter.cooldown(parseRetryAfter(response.header("Retry-After")) ?: DEFAULT_COOLDOWN)
                null
            } else if (response.isSuccessful) {
                response.text()
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun pick(items: List<DoubanItem>, title: String, originalTitle: String?, year: Int?, isTv: Boolean): DoubanItem? {
        if (items.isEmpty()) return null
        val wantedType = if (isTv) "tv" else "movie"
        val names = listOf(title, originalTitle).filterNotNull().map { TmdbMatcher.normalize(it) }.filter(String::isNotEmpty).toSet()
        val typed = items.filter { it.type.isBlank() || it.type.equals(wantedType, true) }
        val exact = typed.filter { listOfNotNull(it.title, it.subTitle).map { TmdbMatcher.normalize(it) }.any { n -> n in names } }
        val withYear = exact.filter { year != null && it.year != null && abs(year - it.year) <= 1 }
        return when {
            withYear.size == 1 -> withYear.single()
            withYear.size > 1 -> null // 多个都像，不替用户猜
            exact.size == 1 && year == null -> exact.single()
            exact.size == 1 && exact.single().year == null -> exact.single()
            else -> null
        }
    }

    private data class DoubanItem(val id: String, val title: String, val subTitle: String?, val year: Int?, val type: String, val poster: String?)

    companion object {
        private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/122.0 Safari/537.36"
        private const val MAX_BODY = 2L * 1024 * 1024
        private const val DEFAULT_COOLDOWN = 10 * 60_000L
    }
}

/** Bangumi（`/v0` 公开接口；只查动画，请求带 User-Agent）。 */
class BangumiClient(
    private val http: OkHttpClient,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val limiter = ScrapeHosts.bangumi
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val mediaJson = "application/json; charset=utf-8".toMediaType()

    /** 搜动画。片名、年份必须能对上唯一一个，多个同名不猜。 */
    suspend fun search(title: String, originalTitle: String?, year: Int?): ScrapeHit? {
        val query = title.trim().ifEmpty { originalTitle?.trim().orEmpty() }
        if (query.isEmpty()) return null
        limiter.acquire()
        val body = buildJsonObject {
            put("keyword", query)
            put("filter", buildJsonObject { put("type", JsonArray(listOf(JsonPrimitive(2)))) })
        }.toString()
        val request = Request.Builder()
            .url("https://api.bgm.tv/v0/search/subjects")
            .header("User-Agent", UA)
            .header("Accept", "application/json")
            .post(body.toRequestBody(mediaJson))
            .build()
        val response = try {
            http.send(request, MAX_BODY)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        if (response.code == 429 || response.code == 403) {
            limiter.cooldown(parseRetryAfter(response.header("Retry-After")) ?: DEFAULT_COOLDOWN)
            return null
        }
        if (!response.isSuccessful) return null
        val items = runCatching {
            json.parseToJsonElement(response.text()).jsonObject["data"]?.jsonArray.orEmpty().mapNotNull { el -> toHit(el as? JsonObject) }
        }.getOrDefault(emptyList())
        return pick(items, title, originalTitle, year)
    }

    /** 按 Bangumi 编号取条目（粘贴链接用）。 */
    suspend fun subject(id: String): ScrapeHit? {
        limiter.acquire()
        val request = Request.Builder().url("https://api.bgm.tv/v0/subjects/$id").header("User-Agent", UA).build()
        val response = try {
            http.send(request, MAX_BODY)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        if (!response.isSuccessful) return null
        return runCatching { toHit(json.parseToJsonElement(response.text()).jsonObject) }.getOrNull()
    }

    private fun toHit(o: JsonObject?): ScrapeHit? {
        if (o == null) return null
        val id = o["id"]?.jsonPrimitive?.contentOrNull ?: return null
        val name = o["name_cn"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
            ?: o["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val date = o["date"]?.jsonPrimitive?.contentOrNull
        val year = date?.takeIf { it.length >= 4 }?.substring(0, 4)?.toIntOrNull()
        val rating = o["rating"]?.jsonObject?.get("score")?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()?.takeIf { it > 0 }
        val poster = o["images"]?.jsonObject?.get("large")?.jsonPrimitive?.contentOrNull
            ?: o["images"]?.jsonObject?.get("common")?.jsonPrimitive?.contentOrNull
        val original = o["name"]?.jsonPrimitive?.contentOrNull
        return ScrapeHit("bangumi", id, name, year, rating, poster).let {
            // 原名放进 title 之外没有字段，这里只在原名不同时补充到标题里，供匹配用
            if (original != null && original != name) it.copy(title = name) else it
        }
    }

    private fun pick(items: List<ScrapeHit>, title: String, originalTitle: String?, year: Int?): ScrapeHit? {
        if (items.isEmpty()) return null
        val names = listOf(title, originalTitle).filterNotNull().map { TmdbMatcher.normalize(it) }.filter(String::isNotEmpty).toSet()
        val exact = items.filter { listOfNotNull(it.title).map { TmdbMatcher.normalize(it) }.any { n -> n in names } }
        val withYear = exact.filter { year != null && it.year != null && abs(year - it.year) <= 1 }
        return when {
            withYear.size == 1 -> withYear.single()
            withYear.size > 1 -> null
            exact.size == 1 && (year == null || exact.single().year == null) -> exact.single()
            else -> null
        }
    }

    companion object {
        private const val UA = "myBox/1.0 (Android; +https://github.com/mytv-box/mybox)"
        private const val MAX_BODY = 2L * 1024 * 1024
        private const val DEFAULT_COOLDOWN = 10 * 60_000L
    }
}

/**
 * 把 TMDB / NFO 已经认出的条目补上豆瓣、Bangumi 的评分与编号（S21「评分两个都显示」「多数据源准入」）。
 *
 * - 顺序按设置里的来源优先级；最多问 3 个源；
 * - 单源 15 秒、整体 60 秒，超时或出错只跳过这一项；
 * - 豆瓣查电影和剧集，Bangumi 只查动画；
 * - TMDB 匹配阶段在拿到精确片名后已经停止再搜别的名字（[TmdbMatcher]），这里只补信息，
 *   不再用另一个源的结果替换已认出的条目。
 */
class ScrapeEnricher(
    private val douban: DoubanClient? = null,
    private val bangumi: BangumiClient? = null,
    /** `douban` / `bangumi` 的先后顺序（其余来源忽略）。 */
    private val priority: List<String> = listOf("douban", "bangumi"),
    private val perSourceTimeoutMs: Long = 15_000L,
    private val totalTimeoutMs: Long = 60_000L,
) {
    private val order = priority.filter { it == "douban" || it == "bangumi" }.distinct().ifEmpty { listOf("douban", "bangumi") }

    suspend fun movie(m: LibraryMovie): LibraryMovie {
        val animation = isAnimation(m.genres)
        val extras = gather(m.title, m.originalTitle, m.year, isTv = false, animation = animation, doubanId = m.ids.douban, bangumiId = m.ids.bangumi)
        if (extras.isEmpty()) return m
        val d = extras["douban"]
        val b = extras["bangumi"]
        return m.copy(
            doubanRating = m.doubanRating ?: d?.rating,
            bangumiRating = m.bangumiRating ?: b?.rating,
            ids = m.ids.copy(douban = m.ids.douban ?: d?.id, bangumi = m.ids.bangumi ?: b?.id),
        )
    }

    suspend fun show(s: LibraryShow): LibraryShow {
        val animation = isAnimation(s.genres)
        val extras = gather(s.title, s.originalTitle, s.year, isTv = true, animation = animation, doubanId = s.ids.douban, bangumiId = s.ids.bangumi)
        if (extras.isEmpty()) return s
        val d = extras["douban"]
        val b = extras["bangumi"]
        return s.copy(
            doubanRating = s.doubanRating ?: d?.rating,
            bangumiRating = s.bangumiRating ?: b?.rating,
            ids = s.ids.copy(douban = s.ids.douban ?: d?.id, bangumi = s.ids.bangumi ?: b?.id),
        )
    }

    private suspend fun gather(
        title: String,
        originalTitle: String?,
        year: Int?,
        isTv: Boolean,
        animation: Boolean,
        doubanId: String?,
        bangumiId: String?,
    ): Map<String, ScrapeHit> {
        if (title.isBlank()) return emptyMap()
        val sources = buildList<Pair<String, suspend () -> ScrapeHit?>> {
            for (id in order) {
                if (size >= MAX_SOURCES) break
                when (id) {
                    "douban" -> if (doubanId == null) douban?.let { client ->
                        val query: suspend () -> ScrapeHit? = { client.suggest(title, originalTitle, year, isTv) }
                        add("douban" to query)
                    }
                    "bangumi" -> if (bangumiId == null && animation) bangumi?.let { client ->
                        val query: suspend () -> ScrapeHit? = { client.search(title, originalTitle, year) }
                        add("bangumi" to query)
                    }
                }
            }
        }
        if (sources.isEmpty()) return emptyMap()
        return withTimeoutOrNull(totalTimeoutMs) {
            val result = HashMap<String, ScrapeHit>()
            // 顺序执行：前面的源失败 / 被限流时，后面的照常；整体超时由外层兜底。
            for ((id, query) in sources) {
                // 单源超时 / 出错只跳过这一项；整个任务被取消时继续往上抛
                val hit = try {
                    withTimeout(perSourceTimeoutMs) { query() }
                } catch (e: TimeoutCancellationException) {
                    // 区分单源超时与整体任务超时 / 取消：后者继续往上抛
                    if (!currentCoroutineContext().isActive) throw e
                    null
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (hit == null) continue
                result[id] = hit
            }
            result
        } ?: emptyMap()
    }

    companion object {
        /** S21：每个文件最多同时问 3 个数据源。 */
        const val MAX_SOURCES = 3

        private val ANIMATION_WORDS = listOf("动画", "动漫", "anime", "animation")

        fun isAnimation(genres: List<String>): Boolean =
            genres.any { g -> ANIMATION_WORDS.any { g.contains(it, ignoreCase = true) } }
    }
}
