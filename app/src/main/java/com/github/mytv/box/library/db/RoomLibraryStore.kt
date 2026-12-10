package com.github.mytv.box.library.db

import androidx.room.withTransaction
import com.github.mytv.box.media.MediaFileRef
import com.github.mytv.box.media.MediaPaths
import com.github.mytv.box.media.scrape.FileFingerprint
import com.github.mytv.box.media.scrape.InMemoryLibraryStore
import com.github.mytv.box.media.scrape.LibraryFile
import com.github.mytv.box.media.scrape.LibraryMovie
import com.github.mytv.box.media.scrape.LibraryShow
import com.github.mytv.box.media.scrape.LibraryStore
import com.github.mytv.box.media.scrape.UnmatchedItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

/** 可以锁定的字段（S21「手动改过的字段会锁住，以后重新刮削也不覆盖」）。 */
enum class LockableField(val label: String) {
    Title("片名"),
    OriginalTitle("原名"),
    Year("年份"),
    Plot("简介"),
    Genres("类型"),
    Rating("评分"),
    Poster("海报"),
    Backdrop("背景图"),
}

/**
 * [LibraryStore] 的 Room 实现。合并语义与 [InMemoryLibraryStore] 一致（扫描器按这个语义写），另外：
 * - 锁定的字段（[LockableField]）在重新刮削时保留旧值；
 * - 条目第一次入库的时间（「最近添加」排序）不随重新刮削变化；
 * - 用户忽略的待确认条目，重新扫描后仍然是忽略状态。
 *
 * 扫描器会并发调用（每次最多 4 个条目），读改写放在同一个锁 + 事务里。
 */
class RoomLibraryStore(
    private val db: MediaDatabase,
    private val now: () -> Long = System::currentTimeMillis,
) : LibraryStore {
    private val dao = db.library()
    private val lock = Mutex()

    private suspend fun <T> write(block: suspend () -> T): T = lock.withLock { db.withTransaction { block() } }

    // ------------------------------------------------------------------------------------ 指纹

    override suspend fun fingerprints(sourceId: String): Map<String, FileFingerprint> =
        dao.fingerprints(sourceId).associate { it.path to FileFingerprint(it.size, it.modified, it.headHash, it.tailHash) }

    override suspend fun saveFingerprints(sourceId: String, fingerprints: Map<String, FileFingerprint>) = write {
        dao.clearFingerprints(sourceId)
        fingerprints.entries.chunked(500).forEach { chunk ->
            dao.putFingerprints(chunk.map { (path, fp) -> FingerprintRow(sourceId, path, fp.size, fp.modified, fp.headHash, fp.tailHash) })
        }
    }

    /** 让某个目录下的文件在下次扫描时全部重新识别（「重新刮削」）。 */
    suspend fun forgetFingerprints(sourceId: String, root: String) = write {
        if (root == "/" || root.isEmpty()) dao.clearFingerprints(sourceId)
        else dao.clearFingerprintsUnder(sourceId, root, likePrefix(root))
    }

    // ------------------------------------------------------------------------------------ 电影

    override suspend fun saveMovie(movie: LibraryMovie) = write { saveMovieLocked(movie, replaceFiles = false) }

    /** 整条替换（不与已有文件合并），编辑元数据、换匹配时用。 */
    suspend fun replaceMovie(movie: LibraryMovie, locked: Set<LockableField>? = null) = write {
        saveMovieLocked(movie, replaceFiles = true, lockedOverride = locked)
    }

    private suspend fun saveMovieLocked(movie: LibraryMovie, replaceFiles: Boolean, lockedOverride: Set<LockableField>? = null) {
        val oldRow = dao.movie(movie.id)
        val old = oldRow?.let { decodeMovie(it.data) }
        val locked = lockedOverride ?: oldRow?.let { parseLocked(it.locked) }.orEmpty()
        var merged = if (old == null || replaceFiles) movie else movie.copy(files = InMemoryLibraryStore.mergeFiles(old.files, movie.files))
        if (old != null && lockedOverride == null) merged = LibraryMerge.keepLocked(merged, old, locked)
        dao.putMovie(LibraryMerge.movieRow(merged, json.encodeToString(LibraryMovie.serializer(), merged), oldRow?.addedAt ?: now(), now(), locked))
        dao.deleteFilesOf(KIND_MOVIE, merged.id)
        dao.putFiles(merged.files.map { FileRow(it.ref.sourceId, it.ref.path, KIND_MOVIE, merged.id) }.distinct())
    }

    suspend fun movie(id: String): LibraryMovie? = dao.movie(id)?.let { decodeMovie(it.data) }

    fun observeMovie(id: String): Flow<Pair<LibraryMovie, Set<LockableField>>?> =
        dao.observeMovie(id).map { row -> row?.let { decodeMovie(it.data) to parseLocked(it.locked) } }

    suspend fun lockedFields(kind: String, id: String): Set<LockableField> = when (kind) {
        KIND_MOVIE -> dao.movie(id)?.locked
        else -> dao.show(id)?.locked
    }?.let(::parseLocked).orEmpty()

    suspend fun deleteMovie(id: String) = write {
        dao.deleteMovie(id)
        dao.deleteFilesOf(KIND_MOVIE, id)
    }

    // ------------------------------------------------------------------------------------ 剧集

    override suspend fun saveShow(show: LibraryShow) = write { saveShowLocked(show, replace = false) }

    suspend fun replaceShow(show: LibraryShow, locked: Set<LockableField>? = null) = write {
        saveShowLocked(show, replace = true, lockedOverride = locked)
    }

    private suspend fun saveShowLocked(show: LibraryShow, replace: Boolean, lockedOverride: Set<LockableField>? = null) {
        val oldRow = dao.show(show.id)
        val old = oldRow?.let { decodeShow(it.data) }
        val locked = lockedOverride ?: oldRow?.let { parseLocked(it.locked) }.orEmpty()
        var merged = if (old == null || replace) {
            show
        } else {
            show.copy(seasons = InMemoryLibraryStore.mergeSeasons(old.seasons, show.seasons), folder = show.folder ?: old.folder)
        }
        if (old != null && lockedOverride == null) merged = LibraryMerge.keepLocked(merged, old, locked)
        dao.putShow(LibraryMerge.showRow(merged, json.encodeToString(LibraryShow.serializer(), merged), oldRow?.addedAt ?: now(), now(), locked))
        dao.deleteFilesOf(KIND_SHOW, merged.id)
        dao.putFiles(LibraryMerge.showFiles(merged).map { FileRow(it.sourceId, it.path, KIND_SHOW, merged.id) }.distinct())
    }

    suspend fun show(id: String): LibraryShow? = dao.show(id)?.let { decodeShow(it.data) }

    fun observeShow(id: String): Flow<Pair<LibraryShow, Set<LockableField>>?> =
        dao.observeShow(id).map { row -> row?.let { decodeShow(it.data) to parseLocked(it.locked) } }

    suspend fun deleteShow(id: String) = write {
        dao.deleteShow(id)
        dao.deleteFilesOf(KIND_SHOW, id)
    }

    override suspend fun showForFolder(sourceId: String, folder: String): LibraryShow? =
        dao.showForFolder(sourceId, folder)?.let { decodeShow(it.data) }

    // ------------------------------------------------------------------------------------ 待确认

    override suspend fun saveUnmatched(item: UnmatchedItem) = write {
        val old = dao.unmatched(item.id)
        dao.putUnmatched(
            UnmatchedRow(
                id = item.id,
                sourceId = item.sourceId,
                kind = item.kind.name,
                title = item.parsedTitle,
                reason = item.reason,
                candidateCount = item.candidates.size,
                ignored = old?.ignored ?: false,
                updatedAt = item.updatedAt.takeIf { it > 0 } ?: now(),
                data = json.encodeToString(UnmatchedItem.serializer(), item),
            ),
        )
        dao.deleteFilesOf(KIND_UNMATCHED, item.id)
        dao.putFiles(item.files.map { FileRow(it.ref.sourceId, it.ref.path, KIND_UNMATCHED, item.id) }.distinct())
    }

    override suspend fun removeUnmatched(id: String) = write {
        dao.deleteUnmatched(id)
        dao.deleteFilesOf(KIND_UNMATCHED, id)
    }

    suspend fun unmatched(id: String): UnmatchedItem? = dao.unmatched(id)?.let { decodeUnmatched(it.data) }

    fun observeUnmatched(): Flow<List<UnmatchedItem>> = dao.observeUnmatched().map { rows -> rows.mapNotNull { runCatching { decodeUnmatched(it.data) }.getOrNull() } }

    suspend fun setIgnored(id: String, ignored: Boolean) = write { dao.setIgnored(id, ignored) }

    // ------------------------------------------------------------------------------------ 删文件

    override suspend fun removeFiles(sourceId: String, paths: Set<String>) = write {
        if (paths.isEmpty()) return@write
        val owners = paths.toList().chunked(500).flatMap { dao.filesAt(sourceId, it) }
            .map { it.ownerKind to it.ownerId }.toSet()
        fun keep(f: LibraryFile) = !(f.ref.sourceId == sourceId && f.ref.path in paths)
        for ((kind, id) in owners) {
            when (kind) {
                KIND_MOVIE -> {
                    val row = dao.movie(id) ?: continue
                    val movie = decodeMovie(row.data)
                    val files = movie.files.filter(::keep)
                    dao.deleteFilesOf(KIND_MOVIE, id)
                    if (files.isEmpty()) {
                        dao.deleteMovie(id)
                    } else {
                        val updated = movie.copy(files = files)
                        dao.putMovie(LibraryMerge.movieRow(updated, json.encodeToString(LibraryMovie.serializer(), updated), row.addedAt, now(), parseLocked(row.locked)))
                        dao.putFiles(files.map { FileRow(it.ref.sourceId, it.ref.path, KIND_MOVIE, id) }.distinct())
                    }
                }
                KIND_SHOW -> {
                    val row = dao.show(id) ?: continue
                    val show = decodeShow(row.data)
                    val seasons = show.seasons
                        .map { s -> s.copy(episodes = s.episodes.map { e -> e.copy(files = e.files.filter(::keep)) }.filter { it.files.isNotEmpty() }) }
                        .filter { it.episodes.isNotEmpty() }
                    dao.deleteFilesOf(KIND_SHOW, id)
                    if (seasons.isEmpty()) {
                        dao.deleteShow(id)
                    } else {
                        val updated = show.copy(seasons = seasons)
                        dao.putShow(LibraryMerge.showRow(updated, json.encodeToString(LibraryShow.serializer(), updated), row.addedAt, now(), parseLocked(row.locked)))
                        dao.putFiles(LibraryMerge.showFiles(updated).map { FileRow(it.sourceId, it.path, KIND_SHOW, id) }.distinct())
                    }
                }
                KIND_UNMATCHED -> {
                    val row = dao.unmatched(id) ?: continue
                    val item = decodeUnmatched(row.data)
                    val files = item.files.filter(::keep)
                    dao.deleteFilesOf(KIND_UNMATCHED, id)
                    if (files.isEmpty()) {
                        dao.deleteUnmatched(id)
                    } else {
                        val updated = item.copy(files = files)
                        dao.putUnmatched(row.copy(data = json.encodeToString(UnmatchedItem.serializer(), updated)))
                        dao.putFiles(files.map { FileRow(it.ref.sourceId, it.ref.path, KIND_UNMATCHED, id) }.distinct())
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------------------------ 改名恢复

    /**
     * 文件改名 / 挪目录后把已入库的引用换到新路径（S21）：文件名、NFO 路径、字幕路径、剧集目录都跟着改。
     * 元数据、锁定字段、观看进度都用原来的条目，不重新识别。
     */
    override suspend fun renameFiles(sourceId: String, mapping: Map<String, String>) = write {
        if (mapping.isEmpty()) return@write
        // 目录改名 / 挪走：由目录下命中的文件推出新目录（保留相对子路径）
        fun movedFolder(folder: String): String {
            val f = MediaPaths.normalize(folder)
            val hit = mapping.entries.firstOrNull { MediaPaths.isUnder(it.key, f) } ?: return folder
            val rel = hit.key.removePrefix(f)
            if (rel.isEmpty()) return hit.value
            // 只有相对路径也被保留时才认为整个目录挪了；单个文件挪走不改剧集目录
            return if (hit.value.endsWith(rel)) hit.value.dropLast(rel.length).ifEmpty { "/" } else folder
        }
        // 只处理真的换了路径的文件；它同目录的字幕 / NFO 跟着换到新目录（目录改名时整批都会命中）
        fun LibraryFile.renamed(): LibraryFile {
            if (ref.sourceId != sourceId) return this
            val newPath = mapping[ref.path] ?: return this
            val oldDir = MediaPaths.parent(ref.path)
            val newDir = MediaPaths.parent(newPath)
            fun sidecar(p: String) = if (MediaPaths.parent(p) == oldDir) MediaPaths.join(newDir, MediaPaths.name(p)) else p
            return copy(
                ref = ref.copy(path = newPath),
                subtitles = subtitles.map(::sidecar),
                nfoPath = nfoPath?.let(::sidecar),
            )
        }

        for (row in dao.allMovies()) {
            val movie = decodeMovie(row.data)
            if (movie.files.none { it.ref.sourceId == sourceId && it.ref.path in mapping }) continue
            val updated = movie.copy(files = movie.files.map { it.renamed() })
            dao.putMovie(LibraryMerge.movieRow(updated, json.encodeToString(LibraryMovie.serializer(), updated), row.addedAt, now(), parseLocked(row.locked)))
            dao.deleteFilesOf(KIND_MOVIE, movie.id)
            dao.putFiles(updated.files.map { FileRow(it.ref.sourceId, it.ref.path, KIND_MOVIE, movie.id) }.distinct())
        }
        for (row in dao.allShows()) {
            val show = decodeShow(row.data)
            val touched = show.folder?.let { it.sourceId == sourceId && it.path in mapping } == true ||
                show.seasons.any { s -> s.episodes.any { e -> e.files.any { it.ref.sourceId == sourceId && it.ref.path in mapping } } }
            if (!touched) continue
            val updated = show.copy(
                folder = show.folder?.let { if (it.sourceId == sourceId) it.copy(path = movedFolder(it.path)) else it },
                seasons = show.seasons.map { s -> s.copy(episodes = s.episodes.map { e -> e.copy(files = e.files.map { it.renamed() }) }) },
            )
            dao.putShow(LibraryMerge.showRow(updated, json.encodeToString(LibraryShow.serializer(), updated), row.addedAt, now(), parseLocked(row.locked)))
            dao.deleteFilesOf(KIND_SHOW, show.id)
            dao.putFiles(LibraryMerge.showFiles(updated).map { FileRow(it.sourceId, it.path, KIND_SHOW, show.id) }.distinct())
        }
        for (row in dao.allUnmatched()) {
            val item = decodeUnmatched(row.data)
            val touched = item.files.any { it.ref.sourceId == sourceId && it.ref.path in mapping } ||
                (item.sourceId == sourceId && item.folder?.let { f -> mapping.keys.any { MediaPaths.isUnder(it, f) } } == true)
            if (!touched) continue
            val updated = item.copy(
                files = item.files.map { it.renamed() },
                folder = item.folder?.let { f -> if (item.sourceId == sourceId) movedFolder(f) else f },
            )
            dao.putUnmatched(row.copy(data = json.encodeToString(UnmatchedItem.serializer(), updated)))
            dao.deleteFilesOf(KIND_UNMATCHED, item.id)
            dao.putFiles(updated.files.map { FileRow(it.ref.sourceId, it.ref.path, KIND_UNMATCHED, item.id) }.distinct())
        }
    }

    // ------------------------------------------------------------------------------------ 海报墙

    fun observeCards(): Flow<List<LibraryCard>> = dao.observeCards()

    fun observeFileIndex(): Flow<List<FileRow>> = dao.observeFileIndex()

    fun observeUnmatchedCount(): Flow<Int> = dao.observeUnmatchedCount()

    /** 修改字段并锁住（S21「媒体信息」里手动改）。 */
    suspend fun setLocked(kind: String, id: String, locked: Set<LockableField>) = write {
        when (kind) {
            KIND_MOVIE -> dao.movie(id)?.let { dao.putMovie(it.copy(locked = formatLocked(locked))) }
            KIND_SHOW -> dao.show(id)?.let { dao.putShow(it.copy(locked = formatLocked(locked))) }
        }
    }

    companion object {
        const val KIND_MOVIE = "movie"
        const val KIND_SHOW = "show"
        const val KIND_UNMATCHED = "unmatched"

        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = false
            explicitNulls = false
            coerceInputValues = true
        }

        fun decodeMovie(data: String): LibraryMovie = json.decodeFromString(LibraryMovie.serializer(), data)
        fun decodeShow(data: String): LibraryShow = json.decodeFromString(LibraryShow.serializer(), data)
        fun decodeUnmatched(data: String): UnmatchedItem = json.decodeFromString(UnmatchedItem.serializer(), data)

        fun parseLocked(text: String): Set<LockableField> =
            text.split(',').mapNotNull { name -> LockableField.entries.firstOrNull { it.name == name.trim() } }.toSet()

        fun formatLocked(fields: Set<LockableField>): String = fields.sortedBy { it.ordinal }.joinToString(",") { it.name }

        /** `LIKE` 用的前缀：`/电影` → `/电影/%`，转义 `%`、`_`、`\`。 */
        fun likePrefix(dir: String): String =
            dir.trimEnd('/').replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "/%"
    }
}

/** 纯函数部分：行的派生列、锁定字段、角标（单独放，便于 JVM 单元测试）。 */
object LibraryMerge {

    fun movieRow(movie: LibraryMovie, data: String, addedAt: Long, updatedAt: Long, locked: Set<LockableField>): MovieRow {
        val poster = movie.artwork.posterFile
        return MovieRow(
            id = movie.id,
            title = movie.title,
            sortTitle = sortKey(movie.sortTitle ?: movie.title),
            year = movie.year,
            rating = movie.rating,
            source = movie.source.name,
            posterUrl = movie.artwork.posterUrl,
            posterSource = poster?.sourceId,
            posterPath = poster?.path,
            quality = qualityBadge(movie.files),
            genres = movie.genres.joinToString("|"),
            fileCount = movie.files.size,
            addedAt = addedAt,
            updatedAt = updatedAt,
            locked = RoomLibraryStore.formatLocked(locked),
            data = data,
        )
    }

    fun showRow(show: LibraryShow, data: String, addedAt: Long, updatedAt: Long, locked: Set<LockableField>): ShowRow {
        val poster = show.artwork.posterFile
        val files = show.seasons.flatMap { s -> s.episodes.flatMap { it.files } }
        return ShowRow(
            id = show.id,
            title = show.title,
            sortTitle = sortKey(show.sortTitle ?: show.title),
            year = show.year,
            rating = show.rating,
            source = show.source.name,
            posterUrl = show.artwork.posterUrl,
            posterSource = poster?.sourceId,
            posterPath = poster?.path,
            quality = qualityBadge(files),
            genres = show.genres.joinToString("|"),
            folderSource = show.folder?.sourceId,
            folderPath = show.folder?.path,
            seasonCount = show.seasons.size,
            episodeCount = show.episodeCount,
            addedAt = addedAt,
            updatedAt = updatedAt,
            locked = RoomLibraryStore.formatLocked(locked),
            data = data,
        )
    }

    fun showFiles(show: LibraryShow): List<MediaFileRef> = show.seasons.flatMap { s -> s.episodes.flatMap { e -> e.files.map { it.ref } } }

    /** 排序键：去掉英文冠词、统一小写。 */
    fun sortKey(title: String): String {
        val t = title.trim()
        val lower = t.lowercase()
        for (article in listOf("the ", "a ", "an ")) if (lower.startsWith(article) && lower.length > article.length) return lower.substring(article.length)
        return lower
    }

    /** 新刮削结果 [new] 里被锁定的字段换回旧值 [old]。 */
    fun keepLocked(new: LibraryMovie, old: LibraryMovie, locked: Set<LockableField>): LibraryMovie {
        if (locked.isEmpty()) return new
        var m = new
        if (LockableField.Title in locked) m = m.copy(title = old.title, sortTitle = old.sortTitle)
        if (LockableField.OriginalTitle in locked) m = m.copy(originalTitle = old.originalTitle)
        if (LockableField.Year in locked) m = m.copy(year = old.year, releaseDate = old.releaseDate)
        if (LockableField.Plot in locked) m = m.copy(plot = old.plot)
        if (LockableField.Genres in locked) m = m.copy(genres = old.genres)
        if (LockableField.Rating in locked) m = m.copy(rating = old.rating, voteCount = old.voteCount)
        if (LockableField.Poster in locked) m = m.copy(artwork = m.artwork.copy(posterUrl = old.artwork.posterUrl, posterFile = old.artwork.posterFile))
        if (LockableField.Backdrop in locked) m = m.copy(artwork = m.artwork.copy(backdropUrl = old.artwork.backdropUrl, backdropFile = old.artwork.backdropFile))
        return m
    }

    fun keepLocked(new: LibraryShow, old: LibraryShow, locked: Set<LockableField>): LibraryShow {
        if (locked.isEmpty()) return new
        var s = new
        if (LockableField.Title in locked) s = s.copy(title = old.title, sortTitle = old.sortTitle)
        if (LockableField.OriginalTitle in locked) s = s.copy(originalTitle = old.originalTitle)
        if (LockableField.Year in locked) s = s.copy(year = old.year, firstAirDate = old.firstAirDate)
        if (LockableField.Plot in locked) s = s.copy(plot = old.plot)
        if (LockableField.Genres in locked) s = s.copy(genres = old.genres)
        if (LockableField.Rating in locked) s = s.copy(rating = old.rating, voteCount = old.voteCount)
        if (LockableField.Poster in locked) s = s.copy(artwork = s.artwork.copy(posterUrl = old.artwork.posterUrl, posterFile = old.artwork.posterFile))
        if (LockableField.Backdrop in locked) s = s.copy(artwork = s.artwork.copy(backdropUrl = old.artwork.backdropUrl, backdropFile = old.artwork.backdropFile))
        return s
    }

    private val RES_RANK = listOf("4320p" to "8K", "2160p" to "4K", "1440p" to "2K", "1080p" to "1080P", "1080i" to "1080P", "720p" to "720P")

    /** 「4K HDR10」「1080P」：多个版本取最高画质；有 HDR / 杜比视界时加上。 */
    fun qualityBadge(files: List<LibraryFile>): String? {
        if (files.isEmpty()) return null
        fun rank(f: LibraryFile): Int {
            val r = (f.resolution ?: f.versionLabel)?.lowercase() ?: return RES_RANK.size
            val i = RES_RANK.indexOfFirst { r.contains(it.first) || (it.first == "2160p" && r.contains("4k")) }
            return if (i < 0) RES_RANK.size else i
        }
        val best = files.minBy(::rank)
        val i = rank(best)
        val res = RES_RANK.getOrNull(i)?.second
        val label = best.versionLabel.orEmpty()
        val hdr = when {
            Regex("""(?i)\b(dv|dovi|dolby[ .]?vision)\b""").containsMatchIn(label) -> "杜比视界"
            label.contains("HDR10+", true) -> "HDR10+"
            label.contains("HDR10", true) -> "HDR10"
            label.contains("HDR", true) -> "HDR"
            else -> null
        }
        return listOfNotNull(res, hdr).joinToString(" ").ifEmpty { null }
    }
}
