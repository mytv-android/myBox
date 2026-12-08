package com.mytv.box.media.scrape

import com.mytv.box.media.MediaFileRef
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

// ---------------------------------------------------------------------------------------------
// 媒体库数据（S21）。全部可序列化，app 侧按需存进数据库或 JSON。
// 文件一律用 [MediaFileRef]（位置 id + 路径）引用，不关心是 SMB、WebDAV 还是 AList。
// ---------------------------------------------------------------------------------------------

/** 元数据来自哪里。 */
@Serializable
enum class MetadataSource { Tmdb, Nfo, Manual, FileName }

@Serializable
data class LibraryIds(
    val tmdb: Int? = null,
    val imdb: String? = null,
    val tvdb: Int? = null,
    val douban: String? = null,
    val bangumi: String? = null,
)

@Serializable
data class LibraryPerson(
    val name: String,
    /** 演员是角色名，幕后是职务。 */
    val role: String? = null,
    val profileUrl: String? = null,
    val order: Int = 0,
    val tmdbId: Int? = null,
)

/** 图片：网络地址（TMDB / NFO 里的）与本地旁挂文件（`poster.jpg`）；界面优先用本地文件。 */
@Serializable
data class LibraryArtwork(
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val logoUrl: String? = null,
    val thumbUrl: String? = null,
    val posterFile: MediaFileRef? = null,
    val backdropFile: MediaFileRef? = null,
    val logoFile: MediaFileRef? = null,
    val thumbFile: MediaFileRef? = null,
) {
    val hasPoster: Boolean get() = posterUrl != null || posterFile != null

    /** 逐项用 [other] 补空缺。 */
    fun orElse(other: LibraryArtwork): LibraryArtwork = LibraryArtwork(
        posterUrl ?: other.posterUrl, backdropUrl ?: other.backdropUrl, logoUrl ?: other.logoUrl, thumbUrl ?: other.thumbUrl,
        posterFile ?: other.posterFile, backdropFile ?: other.backdropFile, logoFile ?: other.logoFile, thumbFile ?: other.thumbFile,
    )
}

/** 一个视频文件（电影的一个版本 / 分段，或一集的一个版本）。 */
@Serializable
data class LibraryFile(
    val ref: MediaFileRef,
    /** CD1 / Part2。 */
    val part: Int? = null,
    /** 「2160p HDR10 REMUX」这类版本说明，界面上区分多个版本。 */
    val versionLabel: String? = null,
    val resolution: String? = null,
    /** 旁挂字幕的路径（同一位置内）。 */
    val subtitles: List<String> = emptyList(),
    /** 对应的 NFO 路径。 */
    val nfoPath: String? = null,
)

@Serializable
data class LibraryMovie(
    /** `tmdb-movie-603`；没有 TMDB id 时用路径派生的 id。 */
    val id: String,
    val title: String,
    val originalTitle: String? = null,
    val sortTitle: String? = null,
    val year: Int? = null,
    val releaseDate: String? = null,
    val plot: String? = null,
    val tagline: String? = null,
    val runtimeMinutes: Int? = null,
    /** 0–10。 */
    val rating: Double? = null,
    val voteCount: Int? = null,
    val contentRating: String? = null,
    val genres: List<String> = emptyList(),
    val countries: List<String> = emptyList(),
    val studios: List<String> = emptyList(),
    val directors: List<String> = emptyList(),
    val writers: List<String> = emptyList(),
    val cast: List<LibraryPerson> = emptyList(),
    val artwork: LibraryArtwork = LibraryArtwork(),
    val ids: LibraryIds = LibraryIds(),
    /** 系列（「黑客帝国（系列）」）。 */
    val collection: String? = null,
    val files: List<LibraryFile> = emptyList(),
    val source: MetadataSource = MetadataSource.FileName,
    val updatedAt: Long = 0,
)

@Serializable
data class LibraryEpisode(
    val season: Int,
    val episode: Int,
    /** 多集文件的最后一集。 */
    val episodeEnd: Int? = null,
    val title: String? = null,
    val plot: String? = null,
    val airDate: String? = null,
    val runtimeMinutes: Int? = null,
    val rating: Double? = null,
    val stillUrl: String? = null,
    val stillFile: MediaFileRef? = null,
    val tmdbId: Int? = null,
    val directors: List<String> = emptyList(),
    val writers: List<String> = emptyList(),
    val guestStars: List<LibraryPerson> = emptyList(),
    val files: List<LibraryFile> = emptyList(),
    val source: MetadataSource = MetadataSource.FileName,
)

@Serializable
data class LibrarySeason(
    val number: Int,
    val title: String? = null,
    val plot: String? = null,
    val airDate: String? = null,
    val posterUrl: String? = null,
    val posterFile: MediaFileRef? = null,
    /** TMDB 上这一季总集数（界面显示「已有 8 / 10 集」）；未知为 null。 */
    val totalEpisodes: Int? = null,
    val episodes: List<LibraryEpisode> = emptyList(),
)

@Serializable
data class LibraryShow(
    /** `tmdb-tv-1396`；没有 TMDB id 时用目录派生的 id。 */
    val id: String,
    val title: String,
    val originalTitle: String? = null,
    val sortTitle: String? = null,
    val year: Int? = null,
    val firstAirDate: String? = null,
    val lastAirDate: String? = null,
    /** `Returning Series` / `Ended`…… */
    val status: String? = null,
    val plot: String? = null,
    val rating: Double? = null,
    val voteCount: Int? = null,
    val contentRating: String? = null,
    val genres: List<String> = emptyList(),
    /** 播出平台 / 出品公司。 */
    val studios: List<String> = emptyList(),
    val countries: List<String> = emptyList(),
    val cast: List<LibraryPerson> = emptyList(),
    val artwork: LibraryArtwork = LibraryArtwork(),
    val ids: LibraryIds = LibraryIds(),
    /** 剧集根目录（`/剧集/绝命毒师`）；文件直接放在扫描根目录时为 null。 */
    val folder: MediaFileRef? = null,
    val seasons: List<LibrarySeason> = emptyList(),
    val source: MetadataSource = MetadataSource.FileName,
    val updatedAt: Long = 0,
) {
    val episodeCount: Int get() = seasons.sumOf { it.episodes.size }
}

/** 认不出或拿不准的条目（S21「未识别」列表），等用户手动指定。 */
@Serializable
data class UnmatchedItem(
    /** 由位置 + 路径派生，同一批文件多次扫描 id 不变。 */
    val id: String,
    val sourceId: String,
    val kind: MediaGuess,
    val files: List<LibraryFile>,
    /** 剧集：剧集根目录。 */
    val folder: String? = null,
    val parsedTitle: String,
    val parsedOriginalTitle: String? = null,
    val parsedYear: Int? = null,
    val reason: String,
    val candidates: List<MatchCandidate> = emptyList(),
    val updatedAt: Long = 0,
)

/** 增量扫描用的文件指纹。 */
@Serializable
data class FileFingerprint(val size: Long, val modified: Long?)

/**
 * 扫描器写入的目标；持久化由 app 实现（Room / JSON 都行）。
 * 方法可能被并发调用，实现需要自己保证线程安全。
 *
 * 合并语义（[InMemoryLibraryStore] 是参考实现）：
 * - [saveMovie]：同 id 覆盖元数据，`files` 与已有文件按路径合并；
 * - [saveShow]：同 id 覆盖剧集元数据，季按季号、集按 (季, 集) 合并，集的 `files` 按路径合并——
 *   增量扫描时传进来的只有新增的集；
 * - [removeFiles]：从所有电影 / 集 / 未识别里去掉这些文件，没有文件了的条目整条删除。
 */
interface LibraryStore {
    /** 上次扫描记下的指纹（路径 → 大小 + 修改时间）。 */
    suspend fun fingerprints(sourceId: String): Map<String, FileFingerprint>

    suspend fun saveFingerprints(sourceId: String, fingerprints: Map<String, FileFingerprint>)

    suspend fun saveMovie(movie: LibraryMovie)

    suspend fun saveShow(show: LibraryShow)

    suspend fun saveUnmatched(item: UnmatchedItem)

    suspend fun removeUnmatched(id: String)

    suspend fun removeFiles(sourceId: String, paths: Set<String>)

    /** 之前在这个剧集目录里认出的剧（增量扫描时新增的集不用再搜 TMDB）。 */
    suspend fun showForFolder(sourceId: String, folder: String): LibraryShow? = null
}

/** 整个媒体库的快照（[InMemoryLibraryStore] 导出 / 导入用）。 */
@Serializable
data class LibrarySnapshot(
    val movies: List<LibraryMovie> = emptyList(),
    val shows: List<LibraryShow> = emptyList(),
    val unmatched: List<UnmatchedItem> = emptyList(),
    val fingerprints: Map<String, Map<String, FileFingerprint>> = emptyMap(),
)

/** 内存实现：测试用，也可以作为 app 侧「整库存成一个 JSON」的简单方案。 */
class InMemoryLibraryStore(snapshot: LibrarySnapshot = LibrarySnapshot()) : LibraryStore {
    private val mutex = Mutex()
    private val movies = LinkedHashMap(snapshot.movies.associateBy { it.id })
    private val shows = LinkedHashMap(snapshot.shows.associateBy { it.id })
    private val unmatched = LinkedHashMap(snapshot.unmatched.associateBy { it.id })
    private val prints = HashMap(snapshot.fingerprints.mapValues { HashMap(it.value) })

    suspend fun snapshot(): LibrarySnapshot = mutex.withLock {
        LibrarySnapshot(movies.values.toList(), shows.values.toList(), unmatched.values.toList(), prints.mapValues { it.value.toMap() })
    }

    suspend fun movies(): List<LibraryMovie> = mutex.withLock { movies.values.toList() }
    suspend fun shows(): List<LibraryShow> = mutex.withLock { shows.values.toList() }
    suspend fun unmatched(): List<UnmatchedItem> = mutex.withLock { unmatched.values.toList() }

    override suspend fun fingerprints(sourceId: String): Map<String, FileFingerprint> = mutex.withLock { prints[sourceId]?.toMap().orEmpty() }

    override suspend fun saveFingerprints(sourceId: String, fingerprints: Map<String, FileFingerprint>) = mutex.withLock {
        prints[sourceId] = HashMap(fingerprints)
    }

    override suspend fun saveMovie(movie: LibraryMovie) = mutex.withLock {
        val old = movies[movie.id]
        movies[movie.id] = if (old == null) movie else movie.copy(files = mergeFiles(old.files, movie.files))
    }

    override suspend fun saveShow(show: LibraryShow) = mutex.withLock {
        val old = shows[show.id]
        shows[show.id] = if (old == null) show else show.copy(seasons = mergeSeasons(old.seasons, show.seasons), folder = show.folder ?: old.folder)
    }

    override suspend fun saveUnmatched(item: UnmatchedItem) = mutex.withLock {
        unmatched[item.id] = item
    }

    override suspend fun removeUnmatched(id: String) = mutex.withLock {
        unmatched.remove(id)
        Unit
    }

    override suspend fun removeFiles(sourceId: String, paths: Set<String>) = mutex.withLock {
        if (paths.isEmpty()) return@withLock
        fun keep(f: LibraryFile) = !(f.ref.sourceId == sourceId && f.ref.path in paths)
        for ((id, m) in movies.entries.toList()) {
            val files = m.files.filter(::keep)
            if (files.isEmpty()) movies.remove(id) else if (files.size != m.files.size) movies[id] = m.copy(files = files)
        }
        for ((id, s) in shows.entries.toList()) {
            val seasons = s.seasons.map { season -> season.copy(episodes = season.episodes.map { it.copy(files = it.files.filter(::keep)) }.filter { it.files.isNotEmpty() }) }
                .filter { it.episodes.isNotEmpty() }
            if (seasons.isEmpty()) shows.remove(id) else shows[id] = s.copy(seasons = seasons)
        }
        for ((id, u) in unmatched.entries.toList()) {
            val files = u.files.filter(::keep)
            if (files.isEmpty()) unmatched.remove(id) else if (files.size != u.files.size) unmatched[id] = u.copy(files = files)
        }
    }

    override suspend fun showForFolder(sourceId: String, folder: String): LibraryShow? = mutex.withLock {
        shows.values.firstOrNull { it.folder?.sourceId == sourceId && it.folder.path == folder }
    }

    companion object {
        /** 按 (位置, 路径) 合并文件，新的覆盖旧的。 */
        fun mergeFiles(old: List<LibraryFile>, new: List<LibraryFile>): List<LibraryFile> {
            val keys = new.map { it.ref.sourceId to it.ref.path }.toSet()
            return old.filter { (it.ref.sourceId to it.ref.path) !in keys } + new
        }

        fun mergeSeasons(old: List<LibrarySeason>, new: List<LibrarySeason>): List<LibrarySeason> {
            val byNumber = LinkedHashMap(old.associateBy { it.number })
            for (season in new) {
                val prev = byNumber[season.number]
                byNumber[season.number] = if (prev == null) season else season.copy(episodes = mergeEpisodes(prev.episodes, season.episodes))
            }
            return byNumber.values.sortedBy { it.number }
        }

        private fun mergeEpisodes(old: List<LibraryEpisode>, new: List<LibraryEpisode>): List<LibraryEpisode> {
            val byKey = LinkedHashMap(old.associateBy { it.season to it.episode })
            for (ep in new) {
                val prev = byKey[ep.season to ep.episode]
                byKey[ep.season to ep.episode] = if (prev == null) ep else ep.copy(files = mergeFiles(prev.files, ep.files))
            }
            return byKey.values.sortedBy { it.episode }
        }
    }
}
