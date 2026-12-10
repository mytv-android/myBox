package com.github.mytv.box.media.scrape

import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import kotlinx.serialization.Serializable
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/** 一个候选条目（S21「识别结果」里的候选卡片）。 */
@Serializable
data class MatchCandidate(
    val tmdbId: Int,
    val type: TmdbType,
    val title: String,
    val originalTitle: String? = null,
    val year: Int? = null,
    val overview: String? = null,
    val posterUrl: String? = null,
    val popularity: Double = 0.0,
    val voteCount: Int = 0,
    /** 0–1。 */
    val confidence: Double = 0.0,
    /** 打分依据（「片名一致」「年份一致」……），界面可以显示。 */
    val reasons: List<String> = emptyList(),
)

/** 匹配结论。 */
sealed interface MatchResult {
    val candidates: List<MatchCandidate>

    /** 有把握：直接用 [best]。 */
    data class Matched(val best: MatchCandidate, override val candidates: List<MatchCandidate>) : MatchResult

    /** 有几个差不多的，需要用户确认（S21「需要确认」）。 */
    data class Ambiguous(override val candidates: List<MatchCandidate>, val reason: String) : MatchResult

    /** 没搜到或都不像。[candidates] 可能有低分结果，仍可手动挑。 */
    data class NotFound(val queries: List<String>, override val candidates: List<MatchCandidate> = emptyList()) : MatchResult
}

/**
 * 文件名 → TMDB 条目（S21）。流程：
 * 1. 用解析出的片名（中文名、英文名、目录名）依次搜索，带年份搜不到再去掉年份；
 * 2. 电影搜不到再按剧集搜（反之亦然，类型不符扣分）；
 * 3. 打分：片名相似度（归一化后精确 / 包含 / 编辑距离）占 70%，年份（±1 年有部分分）占 30%；
 * 4. 最高分 ≥ [autoThreshold] 且领先第二名 [margin] 以上 → 自动匹配；
 *    同分的同名条目（翻拍、同名剧）在热度相差悬殊时取热门的，否则交给用户确认。
 */
class TmdbMatcher(
    private val tmdb: TmdbClient,
    private val autoThreshold: Double = 0.8,
    private val margin: Double = 0.08,
    private val maxCandidates: Int = 8,
) {

    suspend fun match(parsed: ParsedName, type: TmdbType = if (parsed.isEpisode) TmdbType.Tv else TmdbType.Movie): MatchResult {
        val titles = parsed.searchTitles.take(4)
        if (titles.isEmpty()) return MatchResult.NotFound(emptyList())
        val found = LinkedHashMap<Pair<TmdbType, Int>, TmdbSearchItem>()
        val normalizedQueries = titles.map(::normalize).toSet()
        suspend fun searchAll(t: TmdbType) {
            for (title in titles) {
                var hits = emptyList<TmdbSearchItem>()
                if (parsed.year != null) hits = tmdb.search(t, title, parsed.year).results
                // 剧集的年份常是本季年份、不是首播年份，所以剧集总要再不带年份搜一次
                if (hits.isEmpty() || t == TmdbType.Tv) hits = hits + tmdb.search(t, title, null).results.take(10)
                hits.forEach { found.putIfAbsent(t to it.id, it) }
                // 已有片名完全一致的结果就不再用别的名字搜，省请求
                if (hits.any { h -> normalize(h.displayTitle) in normalizedQueries || h.displayOriginalTitle?.let(::normalize) in normalizedQueries }) break
            }
        }
        searchAll(type)
        // 文件名没季集的电影也可能是剧（单集纪录片、迷你剧），搜不到时按另一类型再试
        if (found.isEmpty() && !parsed.isEpisode) searchAll(if (type == TmdbType.Movie) TmdbType.Tv else TmdbType.Movie)
        val scored = found.values.map { candidate(it, parsed, type) }
            .sortedWith(compareByDescending<MatchCandidate> { it.confidence }.thenByDescending { it.popularity })
            .take(maxCandidates)
        return decide(scored, titles, parsed, type)
    }

    /** 按 TMDB id 直接取（用户手动指定、NFO 或目录名里带 id）。 */
    suspend fun byId(type: TmdbType, id: Int): MatchCandidate = when (type) {
        TmdbType.Movie -> tmdb.movie(id).let {
            MatchCandidate(it.id, TmdbType.Movie, it.title.orEmpty(), it.originalTitle, it.year, it.overview, tmdb.imageUrl(it.posterPath, TmdbImageSize.POSTER_SMALL), it.popularity, it.voteCount, 1.0, listOf("指定 id"))
        }
        TmdbType.Tv -> tmdb.tv(id).let {
            MatchCandidate(it.id, TmdbType.Tv, it.name.orEmpty(), it.originalName, it.year, it.overview, tmdb.imageUrl(it.posterPath, TmdbImageSize.POSTER_SMALL), it.popularity, it.voteCount, 1.0, listOf("指定 id"))
        }
    }

    /**
     * 外部链接 → 候选（S21 手动指定）。TMDB 链接没写类型时先试 [preferred]；
     * IMDb / TheTVDB 走 `/find`；豆瓣、Bangumi 暂不支持。
     */
    suspend fun resolveLink(link: ExternalLink, preferred: TmdbType = TmdbType.Movie): MatchCandidate = when (link.provider) {
        ExternalProvider.Tmdb -> {
            val id = link.id.toIntOrNull() ?: throw MediaException("TMDB id 无效", MediaErrorKind.Other)
            val type = link.type
            if (type != null) {
                byId(type, id)
            } else {
                try {
                    byId(preferred, id)
                } catch (e: MediaException) {
                    if (e.kind != MediaErrorKind.NotFound) throw e
                    byId(if (preferred == TmdbType.Movie) TmdbType.Tv else TmdbType.Movie, id)
                }
            }
        }

        ExternalProvider.Imdb, ExternalProvider.Tvdb -> {
            val result = if (link.provider == ExternalProvider.Imdb) tmdb.findByImdb(link.id) else tmdb.findByTvdb(link.id.toInt())
            val item = (if (preferred == TmdbType.Tv) result.tvResults + result.movieResults else result.movieResults + result.tvResults).firstOrNull()
                ?: throw MediaException("TMDB 上找不到 ${link.id}", MediaErrorKind.NotFound)
            byId(item.type, item.id)
        }

        ExternalProvider.Douban -> throw MediaException("暂不支持豆瓣链接，请改用 TMDB 或 IMDb 链接", MediaErrorKind.Unsupported)
        ExternalProvider.Bangumi -> throw MediaException("暂不支持 Bangumi 链接，请改用 TMDB 链接", MediaErrorKind.Unsupported)
    }

    /**
     * S21 匹配规则：**恰好一个**候选的片名、年份、类型全部满足才自动采用，否则进「待确认」。
     * 不再用「最高分领先」或热度打破平局——宁可让用户选，也不拿第一个搜索结果凑数。
     *
     * 片名按 [normalize] 后精确相等（候选的片名或原名任一相等即可）；年份允许差 1；
     * 类型必须一致。文件名里没有年份时无法确认年份，多个同名候选仍然进待确认。
     */
    private fun decide(scored: List<MatchCandidate>, queries: List<String>, parsed: ParsedName, wanted: TmdbType): MatchResult {
        val best = scored.firstOrNull() ?: return MatchResult.NotFound(queries)
        if (best.confidence < 0.45) return MatchResult.NotFound(queries, scored)
        val queriesNormalized = parsed.searchTitles.map(::normalize).filter(String::isNotEmpty).toSet()
        fun titleExact(c: MatchCandidate): Boolean =
            queriesNormalized.isNotEmpty() &&
                (listOfNotNull(c.title, c.originalTitle).map(::normalize).any { it in queriesNormalized })
        fun yearOk(c: MatchCandidate): Boolean =
            parsed.year != null && c.year != null && abs(parsed.year - c.year) <= 1
        val titleMatches = scored.filter { it.type == wanted && titleExact(it) }
        val full = titleMatches.filter(::yearOk)
        return when {
            full.size == 1 -> MatchResult.Matched(full.single(), scored)
            full.size > 1 -> MatchResult.Ambiguous(scored, "有多个同名条目")
            titleMatches.size > 1 -> MatchResult.Ambiguous(scored, "有多个同名条目")
            titleMatches.size == 1 -> MatchResult.Ambiguous(scored, if (parsed.year == null) "片名对得上，但文件名里没有年份" else "年份对不上")
            else -> MatchResult.Ambiguous(scored, "片名或年份对不上")
        }
    }

    private fun candidate(item: TmdbSearchItem, parsed: ParsedName, wanted: TmdbType): MatchCandidate {
        val (confidence, reasons) = score(parsed, wanted, item.type, item.displayTitle, item.displayOriginalTitle, item.year)
        return MatchCandidate(
            tmdbId = item.id,
            type = item.type,
            title = item.displayTitle,
            originalTitle = item.displayOriginalTitle?.takeIf { it != item.displayTitle },
            year = item.year,
            overview = item.overview?.takeIf(String::isNotBlank),
            posterUrl = tmdb.imageUrl(item.posterPath, TmdbImageSize.POSTER_SMALL),
            popularity = item.popularity,
            voteCount = item.voteCount,
            confidence = confidence,
            reasons = reasons,
        )
    }

    companion object {

        /** 打分（纯函数，便于测试）。 */
        fun score(parsed: ParsedName, wanted: TmdbType, type: TmdbType, title: String, originalTitle: String?, year: Int?): Pair<Double, List<String>> {
            val reasons = mutableListOf<String>()
            val queries = parsed.searchTitles.map(::normalize).filter(String::isNotEmpty)
            val names = listOfNotNull(title, originalTitle).map(::normalize).filter(String::isNotEmpty)
            var titleScore = 0.0
            for (q in queries) for (n in names) titleScore = maxOf(titleScore, similarity(q, n))
            when {
                titleScore >= 0.999 -> reasons += "片名一致"
                titleScore >= 0.8 -> reasons += "片名相近"
                else -> reasons += "片名差异较大"
            }
            val yearScore = when {
                parsed.year == null -> 0.6
                year == null -> 0.5
                parsed.year == year -> 1.0.also { reasons += "年份一致" }
                abs(parsed.year - year) == 1 -> 0.75.also { reasons += "年份差 1 年" }
                // 剧集文件里的年份常是后面某一季的年份
                type == TmdbType.Tv && parsed.year > year -> 0.6.also { reasons += "年份晚于首播" }
                else -> 0.0.also { reasons += "年份不符" }
            }
            var confidence = titleScore * 0.7 + yearScore * 0.3
            if (type != wanted) {
                confidence *= 0.85
                reasons += if (type == TmdbType.Tv) "是剧集" else "是电影"
            }
            return confidence.coerceIn(0.0, 1.0) to reasons
        }

        private val ROMAN = mapOf("ii" to "2", "iii" to "3", "iv" to "4", "v" to "5", "vi" to "6", "vii" to "7", "viii" to "8", "ix" to "9", "x" to "10")
        private val LEADING_ARTICLE = Regex("""^(the|a|an)\s+""")

        /** 归一化：全角转半角、小写、罗马数字转阿拉伯数字、去掉开头冠词和所有标点空白。 */
        fun normalize(title: String): String {
            var t = Normalizer.normalize(FilenameParser.normalizeWidth(title), Normalizer.Form.NFKC).lowercase(Locale.ROOT)
            t = t.replace('&', ' ').replace(" and ", " ")
            t = LEADING_ARTICLE.replace(t.trim(), "")
            t = t.split(Regex("""[\s\p{Punct}·：，。！？、“”‘’《》「」『』（）]+""")).filter(String::isNotEmpty)
                .joinToString(" ") { ROMAN[it] ?: it }
            return t.filter { it.isLetterOrDigit() }
        }

        /** 0–1 相似度：相同 1；一个包含另一个按长度比给 0.8–0.95；否则用编辑距离。 */
        fun similarity(a: String, b: String): Double {
            if (a.isEmpty() || b.isEmpty()) return 0.0
            if (a == b) return 1.0
            val (short, long) = if (a.length <= b.length) a to b else b to a
            if (long.contains(short) && short.length >= 2) return 0.8 + 0.15 * short.length / long.length
            val distance = levenshtein(a, b)
            return (1.0 - distance.toDouble() / maxOf(a.length, b.length)).coerceAtLeast(0.0) * 0.9
        }

        private fun levenshtein(a: String, b: String): Int {
            var prev = IntArray(b.length + 1) { it }
            var cur = IntArray(b.length + 1)
            for (i in 1..a.length) {
                cur[0] = i
                for (j in 1..b.length) {
                    val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                    cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                }
                val t = prev
                prev = cur
                cur = t
            }
            return prev[b.length]
        }
    }
}
