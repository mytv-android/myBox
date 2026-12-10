package com.github.mytv.box.media.scrape

import kotlinx.serialization.Serializable

/** 外部资料站。 */
enum class ExternalProvider { Tmdb, Imdb, Tvdb, Douban, Bangumi }

/** 一个外部 id（S21「手动指定：粘贴 TMDB / IMDb 链接」）。[type] 只有 TMDB 链接能确定。 */
@Serializable
data class ExternalLink(
    val provider: ExternalProvider,
    val id: String,
    val type: TmdbType? = null,
)

/**
 * 从链接 / 文本里认外部 id：
 * - TMDB：`themoviedb.org/movie/603-the-matrix`、`/tv/1396`、`tmdb:603`、`tmdb:tv:1396`、`[tmdbid-603]`、`{tmdb-603}`；
 * - IMDb：`imdb.com/title/tt0133093`、`tt0133093`、`[imdbid-tt0133093]`；
 * - TheTVDB：`thetvdb.com/?tab=series&id=81189`、`[tvdbid-81189]`；
 * - 豆瓣：`movie.douban.com/subject/1291843`；Bangumi：`bgm.tv/subject/12345`（只识别，暂无对应刮削源）。
 */
object ExternalLinks {

    fun parse(text: String): ExternalLink? = parseAll(text).firstOrNull()

    /** 文本里所有能认出的 id（按上面的顺序，同一 provider 只取第一个）。 */
    fun parseAll(text: String): List<ExternalLink> {
        val t = text.trim()
        if (t.isEmpty()) return emptyList()
        val found = mutableListOf<ExternalLink>()
        TMDB_URL.find(t)?.let { found += ExternalLink(ExternalProvider.Tmdb, it.groupValues[2], if (it.groupValues[1] == "tv") TmdbType.Tv else TmdbType.Movie) }
        if (found.none { it.provider == ExternalProvider.Tmdb }) TMDB_TAG.find(t)?.let { m ->
            val type = when (m.groupValues[1].lowercase()) {
                "tv" -> TmdbType.Tv
                "movie" -> TmdbType.Movie
                else -> null
            }
            found += ExternalLink(ExternalProvider.Tmdb, m.groupValues[2], type)
        }
        IMDB.find(t)?.let { found += ExternalLink(ExternalProvider.Imdb, it.groupValues[1]) }
        (TVDB_URL.find(t) ?: TVDB_TAG.find(t))?.let { found += ExternalLink(ExternalProvider.Tvdb, it.groupValues[1], TmdbType.Tv) }
        DOUBAN.find(t)?.let { found += ExternalLink(ExternalProvider.Douban, it.groupValues[1]) }
        BANGUMI.find(t)?.let { found += ExternalLink(ExternalProvider.Bangumi, it.groupValues[1]) }
        return found
    }

    private val TMDB_URL = Regex("""themoviedb\.org/(movie|tv)/(\d+)""", RegexOption.IGNORE_CASE)
    private val TMDB_TAG = Regex("""(?<![A-Za-z])tmdb(?:id)?[\s:=_-]*(?:(movie|tv)[:/_-])?(\d{1,9})(?!\d)""", RegexOption.IGNORE_CASE)
    private val IMDB = Regex("""(?<![A-Za-z0-9])(tt\d{7,9})(?!\d)""")
    private val TVDB_URL = Regex("""thetvdb\.com/.*?[?&]id=(\d+)""", RegexOption.IGNORE_CASE)
    private val TVDB_TAG = Regex("""(?<![A-Za-z])tvdb(?:id)?[\s:=_-]*(\d{1,9})(?!\d)""", RegexOption.IGNORE_CASE)
    private val DOUBAN = Regex("""douban\.com/(?:movie/)?subject/(\d+)""", RegexOption.IGNORE_CASE)
    private val BANGUMI = Regex("""(?:bgm\.tv|bangumi\.tv|chii\.in)/subject/(\d+)""", RegexOption.IGNORE_CASE)
}
