package com.github.mytv.box.media.scrape

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy

// TMDB v3 接口的数据（https://developer.themoviedb.org/reference）。字段名 snake_case，统一由 [TmdbJson] 映射。

@OptIn(ExperimentalSerializationApi::class)
internal val TmdbJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
    namingStrategy = JsonNamingStrategy.SnakeCase
}

/** TMDB 的条目类型。 */
enum class TmdbType(val path: String) {
    Movie("movie"),
    Tv("tv"),
}

/** 搜索结果里的一条（电影与剧集共用：电影用 title / release_date，剧集用 name / first_air_date）。 */
@Serializable
data class TmdbSearchItem(
    val id: Int,
    val mediaType: String? = null,
    val title: String? = null,
    val name: String? = null,
    val originalTitle: String? = null,
    val originalName: String? = null,
    val originalLanguage: String? = null,
    val overview: String? = null,
    val releaseDate: String? = null,
    val firstAirDate: String? = null,
    val posterPath: String? = null,
    val backdropPath: String? = null,
    val popularity: Double = 0.0,
    val voteAverage: Double = 0.0,
    val voteCount: Int = 0,
    val genreIds: List<Int> = emptyList(),
    val originCountry: List<String> = emptyList(),
    val adult: Boolean = false,
) {
    val type: TmdbType get() = if (mediaType == "tv" || mediaType == null && name != null && title == null) TmdbType.Tv else TmdbType.Movie
    val displayTitle: String get() = title ?: name ?: originalTitle ?: originalName ?: ""
    val displayOriginalTitle: String? get() = originalTitle ?: originalName
    val date: String? get() = releaseDate ?: firstAirDate
    val year: Int? get() = yearOf(date)
}

@Serializable
data class TmdbPage<T>(
    val page: Int = 1,
    val results: List<T> = emptyList(),
    val totalPages: Int = 0,
    val totalResults: Int = 0,
)

@Serializable
data class TmdbGenre(val id: Int = 0, val name: String = "")

@Serializable
data class TmdbGenres(val genres: List<TmdbGenre> = emptyList())

@Serializable
data class TmdbCompany(val id: Int = 0, val name: String = "", val logoPath: String? = null, val originCountry: String? = null)

@Serializable
data class TmdbCountry(@SerialName("iso_3166_1") val iso31661: String = "", val name: String = "")

@Serializable
data class TmdbCollection(val id: Int = 0, val name: String = "", val posterPath: String? = null, val backdropPath: String? = null)

@Serializable
data class TmdbCast(
    val id: Int = 0,
    val name: String = "",
    val originalName: String? = null,
    val character: String? = null,
    val order: Int = 0,
    val profilePath: String? = null,
    val knownForDepartment: String? = null,
)

@Serializable
data class TmdbCrew(
    val id: Int = 0,
    val name: String = "",
    val job: String? = null,
    val department: String? = null,
    val profilePath: String? = null,
)

@Serializable
data class TmdbCredits(val cast: List<TmdbCast> = emptyList(), val crew: List<TmdbCrew> = emptyList())

@Serializable
data class TmdbImage(
    val filePath: String = "",
    @SerialName("iso_639_1") val iso6391: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val voteAverage: Double = 0.0,
    val voteCount: Int = 0,
    val aspectRatio: Double = 0.0,
)

@Serializable
data class TmdbImages(
    val posters: List<TmdbImage> = emptyList(),
    val backdrops: List<TmdbImage> = emptyList(),
    val logos: List<TmdbImage> = emptyList(),
    val stills: List<TmdbImage> = emptyList(),
)

@Serializable
data class TmdbExternalIds(
    val imdbId: String? = null,
    val tvdbId: Int? = null,
    val wikidataId: String? = null,
    val facebookId: String? = null,
    val instagramId: String? = null,
    val twitterId: String? = null,
)

@Serializable
data class TmdbReleaseDate(val certification: String? = null, val type: Int = 0, val releaseDate: String? = null)

@Serializable
data class TmdbReleaseCountry(@SerialName("iso_3166_1") val iso31661: String = "", val releaseDates: List<TmdbReleaseDate> = emptyList())

@Serializable
data class TmdbReleaseDates(val results: List<TmdbReleaseCountry> = emptyList())

@Serializable
data class TmdbContentRating(@SerialName("iso_3166_1") val iso31661: String = "", val rating: String? = null)

@Serializable
data class TmdbContentRatings(val results: List<TmdbContentRating> = emptyList())

/** 电影详情（`append_to_response=credits,images,external_ids,release_dates`）。 */
@Serializable
data class TmdbMovie(
    val id: Int,
    val title: String? = null,
    val originalTitle: String? = null,
    val originalLanguage: String? = null,
    val overview: String? = null,
    val tagline: String? = null,
    val releaseDate: String? = null,
    val runtime: Int? = null,
    val status: String? = null,
    val genres: List<TmdbGenre> = emptyList(),
    val productionCompanies: List<TmdbCompany> = emptyList(),
    val productionCountries: List<TmdbCountry> = emptyList(),
    val voteAverage: Double = 0.0,
    val voteCount: Int = 0,
    val popularity: Double = 0.0,
    val posterPath: String? = null,
    val backdropPath: String? = null,
    val imdbId: String? = null,
    val belongsToCollection: TmdbCollection? = null,
    val credits: TmdbCredits? = null,
    val images: TmdbImages? = null,
    val externalIds: TmdbExternalIds? = null,
    val releaseDates: TmdbReleaseDates? = null,
) {
    val year: Int? get() = yearOf(releaseDate)

    /** 某地区的分级（`CN` 没有时取 `US`）。 */
    fun certification(region: String?): String? {
        val all = releaseDates?.results.orEmpty()
        for (r in listOfNotNull(region, "US")) {
            all.firstOrNull { it.iso31661.equals(r, true) }?.releaseDates?.firstOrNull { !it.certification.isNullOrBlank() }?.certification?.let { return it }
        }
        return null
    }
}

@Serializable
data class TmdbSeasonSummary(
    val id: Int = 0,
    val seasonNumber: Int = 0,
    val name: String? = null,
    val overview: String? = null,
    val airDate: String? = null,
    val episodeCount: Int = 0,
    val posterPath: String? = null,
    val voteAverage: Double = 0.0,
)

@Serializable
data class TmdbNetwork(val id: Int = 0, val name: String = "", val logoPath: String? = null, val originCountry: String? = null)

@Serializable
data class TmdbEpisodeSummary(
    val id: Int = 0,
    val name: String? = null,
    val seasonNumber: Int = 0,
    val episodeNumber: Int = 0,
    val airDate: String? = null,
)

/** 剧集详情（`append_to_response=credits,images,external_ids,content_ratings`）。 */
@Serializable
data class TmdbTv(
    val id: Int,
    val name: String? = null,
    val originalName: String? = null,
    val originalLanguage: String? = null,
    val overview: String? = null,
    val tagline: String? = null,
    val firstAirDate: String? = null,
    val lastAirDate: String? = null,
    val status: String? = null,
    val inProduction: Boolean = false,
    val numberOfSeasons: Int = 0,
    val numberOfEpisodes: Int = 0,
    val episodeRunTime: List<Int> = emptyList(),
    val genres: List<TmdbGenre> = emptyList(),
    val networks: List<TmdbNetwork> = emptyList(),
    val productionCompanies: List<TmdbCompany> = emptyList(),
    val originCountry: List<String> = emptyList(),
    val seasons: List<TmdbSeasonSummary> = emptyList(),
    val voteAverage: Double = 0.0,
    val voteCount: Int = 0,
    val popularity: Double = 0.0,
    val posterPath: String? = null,
    val backdropPath: String? = null,
    val lastEpisodeToAir: TmdbEpisodeSummary? = null,
    val nextEpisodeToAir: TmdbEpisodeSummary? = null,
    val credits: TmdbCredits? = null,
    val images: TmdbImages? = null,
    val externalIds: TmdbExternalIds? = null,
    val contentRatings: TmdbContentRatings? = null,
) {
    val year: Int? get() = yearOf(firstAirDate)

    fun contentRating(region: String?): String? {
        val all = contentRatings?.results.orEmpty()
        for (r in listOfNotNull(region, "US")) all.firstOrNull { it.iso31661.equals(r, true) }?.rating?.takeIf(String::isNotBlank)?.let { return it }
        return null
    }
}

@Serializable
data class TmdbEpisode(
    val id: Int = 0,
    val name: String? = null,
    val overview: String? = null,
    val seasonNumber: Int = 0,
    val episodeNumber: Int = 0,
    val airDate: String? = null,
    val runtime: Int? = null,
    val stillPath: String? = null,
    val voteAverage: Double = 0.0,
    val voteCount: Int = 0,
    val crew: List<TmdbCrew> = emptyList(),
    val guestStars: List<TmdbCast> = emptyList(),
)

/** 一季的详情，含全部集。 */
@Serializable
data class TmdbSeason(
    val id: Int = 0,
    val seasonNumber: Int = 0,
    val name: String? = null,
    val overview: String? = null,
    val airDate: String? = null,
    val posterPath: String? = null,
    val episodes: List<TmdbEpisode> = emptyList(),
)

/** `GET /find/{external_id}?external_source=imdb_id` 的结果。 */
@Serializable
data class TmdbFindResult(
    val movieResults: List<TmdbSearchItem> = emptyList(),
    val tvResults: List<TmdbSearchItem> = emptyList(),
    val tvEpisodeResults: List<TmdbEpisode> = emptyList(),
)

@Serializable
internal data class TmdbError(val statusCode: Int = 0, val statusMessage: String? = null, val success: Boolean = true)

internal fun yearOf(date: String?): Int? = date?.takeIf { it.length >= 4 }?.substring(0, 4)?.toIntOrNull()?.takeIf { it in 1870..2200 }
