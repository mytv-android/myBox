package com.github.mytv.box.library.scan

import com.github.mytv.box.library.db.LockableField
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.MediaFileSystem
import com.github.mytv.box.media.MediaPaths
import com.github.mytv.box.media.scrape.LibraryEpisode
import com.github.mytv.box.media.scrape.LibraryFile
import com.github.mytv.box.media.scrape.LibraryMovie
import com.github.mytv.box.media.scrape.LibraryShow
import com.github.mytv.box.media.scrape.Nfo
import com.github.mytv.box.media.scrape.NfoActor
import com.github.mytv.box.media.scrape.NfoArtwork
import com.github.mytv.box.media.scrape.NfoData
import com.github.mytv.box.media.scrape.NfoField
import com.github.mytv.box.media.scrape.NfoKind
import com.github.mytv.box.media.scrape.NfoRating
import com.github.mytv.box.media.scrape.NfoStamp
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** 写回之前给用户看的清单（S21「把信息写到 NAS 上？」）。 */
data class NfoPlan(
    /** 用这台 NAS 上真实文件名举的例子。 */
    val movieExample: List<String>,
    val showExample: List<String>,
    /** 会写入的部数。 */
    val itemCount: Int,
    /** 已有、但不是 myBox 写的 NFO：只读不改。 */
    val foreignNfo: Int,
    /** 不能写的原因（没有写权限、位置只读）；null 表示测试写入成功。 */
    val unwritable: String?,
)

/**
 * 把刮削结果写回 NAS（Kodi / Emby / Jellyfin 通用的 NFO + 海报）：
 * - 别人写的 NFO（没有 `<mybox>` 记号）一律不碰；myBox 写过的按 [Nfo.write] 的规则刷新，锁定字段不动；
 * - 先写 `.mybox-tmp` 再改名，不留下写了一半的文件；
 * - 海报只在 NAS 上还没有图片时下载。
 */
class NfoWriteBack(private val okHttp: OkHttpClient, private val now: () -> Long = System::currentTimeMillis) {

    suspend fun plan(fs: MediaFileSystem, root: String, movies: List<LibraryMovie>, shows: List<LibraryShow>, unwritable: String?): NfoPlan {
        val movieExample = movies.firstOrNull()?.files?.firstOrNull()?.let { f ->
            val base = MediaPaths.baseName(MediaPaths.name(f.ref.path))
            listOf("$base.nfo", "$base-poster.jpg", "$base-fanart.jpg")
        }.orEmpty()
        val showExample = if (shows.isEmpty()) emptyList() else listOf("tvshow.nfo", "poster.jpg", "season01-poster.jpg")
        var foreign = 0
        for (f in movies.mapNotNull { it.files.firstOrNull() } + shows.flatMap { s -> s.seasons.flatMap { it.episodes } }.mapNotNull { it.files.firstOrNull() }) {
            val nfo = f.nfoPath ?: continue
            val bytes = runCatching { fs.readBytes(nfo, MAX_NFO) }.getOrNull() ?: continue
            if (!isOurs(bytes)) foreign++
        }
        return NfoPlan(movieExample, showExample, movies.size + shows.size, foreign, unwritable)
    }

    /** 写入；返回写了几部。单个文件失败不影响其它。 */
    suspend fun write(
        fs: MediaFileSystem,
        movies: List<LibraryMovie>,
        shows: List<LibraryShow>,
        locks: suspend (kind: String, id: String) -> Set<LockableField>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Int = withContext(Dispatchers.IO) {
        val total = movies.size + shows.size
        var done = 0
        var written = 0
        for (m in movies) {
            if (runCatchingIo { writeMovie(fs, m, locks("movie", m.id)) }) written++
            onProgress(++done, total)
        }
        for (s in shows) {
            if (runCatchingIo { writeShow(fs, s, locks("show", s.id)) }) written++
            onProgress(++done, total)
        }
        written
    }

    private suspend fun writeMovie(fs: MediaFileSystem, movie: LibraryMovie, locked: Set<LockableField>): Boolean {
        val file = movie.files.firstOrNull() ?: return false
        val dir = MediaPaths.parent(file.ref.path)
        val base = MediaPaths.baseName(MediaPaths.name(file.ref.path))
        val nfoPath = file.nfoPath ?: MediaPaths.join(dir, "$base.nfo")
        val ok = writeNfo(fs, nfoPath, movieNfo(movie, locked, file))
        if (movie.artwork.posterFile == null) download(fs, movie.artwork.posterUrl, MediaPaths.join(dir, "$base-poster.jpg"))
        if (movie.artwork.backdropFile == null) download(fs, movie.artwork.backdropUrl, MediaPaths.join(dir, "$base-fanart.jpg"))
        return ok
    }

    private suspend fun writeShow(fs: MediaFileSystem, show: LibraryShow, locked: Set<LockableField>): Boolean {
        val firstFile = show.seasons.firstNotNullOfOrNull { s -> s.episodes.firstNotNullOfOrNull { it.files.firstOrNull() } } ?: return false
        val folder = show.folder?.path ?: MediaPaths.parent(firstFile.ref.path)
        val ok = writeNfo(fs, MediaPaths.join(folder, "tvshow.nfo"), showNfo(show, locked))
        if (show.artwork.posterFile == null) download(fs, show.artwork.posterUrl, MediaPaths.join(folder, "poster.jpg"))
        if (show.artwork.backdropFile == null) download(fs, show.artwork.backdropUrl, MediaPaths.join(folder, "fanart.jpg"))
        for (season in show.seasons) {
            if (season.posterFile == null) download(fs, season.posterUrl, MediaPaths.join(folder, "season%02d-poster.jpg".format(season.number)))
            for (ep in season.episodes) for (f in ep.files) {
                val nfo = f.nfoPath ?: MediaPaths.join(MediaPaths.parent(f.ref.path), MediaPaths.baseName(MediaPaths.name(f.ref.path)) + ".nfo")
                runCatchingIo { writeNfo(fs, nfo, episodeNfo(show, ep, f)) }
            }
        }
        return ok
    }

    /** 返回 false：别人写的 NFO、或者 NFO 里锁了整份数据。 */
    private suspend fun writeNfo(fs: MediaFileSystem, path: String, data: NfoData): Boolean {
        val existing = if (fs.stat(path) != null) fs.readBytes(path, MAX_NFO) else null
        if (existing != null && !isOurs(existing)) return false
        val bytes = Nfo.write(data, existing) ?: return false
        writeAtomic(fs, path, bytes)
        return true
    }

    private suspend fun download(fs: MediaFileSystem, url: String?, path: String) {
        url ?: return
        runCatchingIo {
            if (fs.stat(path) != null) return@runCatchingIo
            val bytes = okHttp.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) return@runCatchingIo
                r.body.bytes().takeIf { it.size in 1..MAX_IMAGE } ?: return@runCatchingIo
            }
            writeAtomic(fs, path, bytes)
        }
    }

    private suspend fun writeAtomic(fs: MediaFileSystem, path: String, bytes: ByteArray) {
        val tmp = "$path.mybox-tmp"
        fs.writeBytes(tmp, bytes)
        try {
            if (fs.stat(path) != null) fs.delete(path)
            fs.move(tmp, path)
        } catch (e: MediaException) {
            // 不支持改名的位置：直接覆盖写
            fs.writeBytes(path, bytes)
            runCatching { fs.delete(tmp) }
        }
    }

    private inline fun runCatchingIo(block: () -> Unit): Boolean = try {
        block()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    private fun stamp(file: LibraryFile?, source: String) =
        NfoStamp(source.lowercase(), Instant.ofEpochMilli(now()).toString(), file?.ref?.size?.takeIf { it >= 0 }, file?.ref?.modified)

    private fun lockedNames(locked: Set<LockableField>): Set<String> = locked.mapNotNull {
        when (it) {
            LockableField.Title -> NfoField.Name.jellyfinName
            LockableField.Plot -> NfoField.Overview.jellyfinName
            LockableField.Genres -> NfoField.Genres.jellyfinName
            else -> null
        }
    }.toSet()

    fun movieNfo(m: LibraryMovie, locked: Set<LockableField>, file: LibraryFile?) = NfoData(
        kind = NfoKind.Movie,
        title = m.title,
        originalTitle = m.originalTitle,
        sortTitle = m.sortTitle,
        year = m.year,
        premiered = m.releaseDate,
        plot = m.plot,
        tagline = m.tagline,
        runtimeMinutes = m.runtimeMinutes,
        mpaa = m.contentRating,
        ratings = listOfNotNull(m.rating?.let { NfoRating("themoviedb", it, m.voteCount, isDefault = true) }),
        genres = m.genres,
        studios = m.studios,
        countries = m.countries,
        directors = m.directors,
        writers = m.writers,
        actors = m.cast.map { NfoActor(it.name, it.role, it.order, it.profileUrl, it.tmdbId) },
        uniqueIds = ids(m.ids.tmdb, m.ids.imdb, m.ids.tvdb),
        defaultIdType = if (m.ids.tmdb != null) "tmdb" else null,
        setName = m.collection,
        thumbs = listOfNotNull(m.artwork.posterUrl?.let { NfoArtwork(it, "poster") }),
        fanart = listOfNotNull(m.artwork.backdropUrl),
        lockedFields = lockedNames(locked),
        stamp = stamp(file, m.source.name),
    )

    fun showNfo(s: LibraryShow, locked: Set<LockableField>) = NfoData(
        kind = NfoKind.TvShow,
        title = s.title,
        originalTitle = s.originalTitle,
        sortTitle = s.sortTitle,
        year = s.year,
        premiered = s.firstAirDate,
        plot = s.plot,
        mpaa = s.contentRating,
        ratings = listOfNotNull(s.rating?.let { NfoRating("themoviedb", it, s.voteCount, isDefault = true) }),
        genres = s.genres,
        studios = s.studios,
        countries = s.countries,
        actors = s.cast.map { NfoActor(it.name, it.role, it.order, it.profileUrl, it.tmdbId) },
        uniqueIds = ids(s.ids.tmdb, s.ids.imdb, s.ids.tvdb),
        defaultIdType = if (s.ids.tmdb != null) "tmdb" else null,
        status = s.status,
        thumbs = listOfNotNull(s.artwork.posterUrl?.let { NfoArtwork(it, "poster") }) +
            s.seasons.mapNotNull { season -> season.posterUrl?.let { NfoArtwork(it, "poster", season.number) } },
        fanart = listOfNotNull(s.artwork.backdropUrl),
        lockedFields = lockedNames(locked),
        stamp = stamp(null, s.source.name),
    )

    fun episodeNfo(s: LibraryShow, e: LibraryEpisode, file: LibraryFile) = NfoData(
        kind = NfoKind.Episode,
        title = e.title ?: "第 ${e.episode} 集",
        showTitle = s.title,
        season = e.season,
        episode = e.episode,
        aired = e.airDate,
        plot = e.plot,
        runtimeMinutes = e.runtimeMinutes,
        ratings = listOfNotNull(e.rating?.let { NfoRating("themoviedb", it, null, isDefault = true) }),
        directors = e.directors,
        writers = e.writers,
        uniqueIds = ids(e.tmdbId, null, null),
        thumbs = listOfNotNull(e.stillUrl?.let { NfoArtwork(it, "thumb") }),
        stamp = stamp(file, e.source.name),
    )

    private fun ids(tmdb: Int?, imdb: String?, tvdb: Int?) = buildMap {
        tmdb?.let { put("tmdb", it.toString()) }
        imdb?.let { put("imdb", it) }
        tvdb?.let { put("tvdb", it.toString()) }
    }

    companion object {
        private const val MAX_NFO = 2L * 1024 * 1024
        private const val MAX_IMAGE = 15 * 1024 * 1024

        /** myBox 自己写的 NFO 带 `<mybox>` 记号。 */
        fun isOurs(bytes: ByteArray): Boolean = runCatching { Nfo.read(bytes).firstOrNull()?.stamp != null }.getOrDefault(false)
    }
}
