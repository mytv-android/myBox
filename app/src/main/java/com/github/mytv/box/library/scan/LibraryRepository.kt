package com.github.mytv.box.library.scan

import com.github.mytv.box.library.MediaPrefs
import com.github.mytv.box.library.MediaSettings
import com.github.mytv.box.library.db.LibraryRootEntity
import com.github.mytv.box.library.db.LockableField
import com.github.mytv.box.library.db.MediaDatabase
import com.github.mytv.box.library.db.RoomLibraryStore
import com.github.mytv.box.library.db.RoomLibraryStore.Companion.KIND_MOVIE
import com.github.mytv.box.library.db.RoomLibraryStore.Companion.KIND_SHOW
import com.github.mytv.box.library.db.RuleRow
import com.github.mytv.box.library.drive.DriveGroup
import com.github.mytv.box.library.drive.DriveRepository
import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.MediaFileRef
import com.github.mytv.box.media.MediaPaths
import com.github.mytv.box.media.probeWritable
import com.github.mytv.box.media.scrape.BangumiClient
import com.github.mytv.box.media.scrape.DoubanClient
import com.github.mytv.box.media.scrape.ExternalLinks
import com.github.mytv.box.media.scrape.FilenameParser
import com.github.mytv.box.media.scrape.LibraryContentType
import com.github.mytv.box.media.scrape.LibraryEpisode
import com.github.mytv.box.media.scrape.LibraryMovie
import com.github.mytv.box.media.scrape.LibraryScanner
import com.github.mytv.box.media.scrape.LibrarySeason
import com.github.mytv.box.media.scrape.LibraryShow
import com.github.mytv.box.media.scrape.LibraryStore
import com.github.mytv.box.media.scrape.MatchCandidate
import com.github.mytv.box.media.scrape.MediaGuess
import com.github.mytv.box.media.scrape.MetadataSource
import com.github.mytv.box.media.scrape.ParsedName
import com.github.mytv.box.media.scrape.ScanOptions
import com.github.mytv.box.media.scrape.ScanPhase
import com.github.mytv.box.media.scrape.ScanReport
import com.github.mytv.box.media.scrape.ScrapeEnricher
import com.github.mytv.box.media.scrape.TmdbClient
import com.github.mytv.box.media.scrape.TmdbMatcher
import com.github.mytv.box.media.scrape.TmdbType
import com.github.mytv.box.media.scrape.UnmatchedItem
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

enum class ScanItemStatus { Matched, Ambiguous, NotFound, Error }

/** 刮削进度页的一行（S21「每一行写明结果来自哪几个数据源」）。 */
data class ScanItemEvent(
    val status: ScanItemStatus,
    val title: String,
    val detail: String,
    val sources: List<String> = emptyList(),
    val unmatchedId: String? = null,
)

data class ScanState(
    val rootId: String,
    val title: String,
    val running: Boolean,
    val paused: Boolean = false,
    val phase: ScanPhase = ScanPhase.Walking,
    val done: Int = 0,
    val total: Int = 0,
    val current: String? = null,
    val matched: Int = 0,
    val ambiguous: Int = 0,
    val notFound: Int = 0,
    val errors: Int = 0,
    val events: List<ScanItemEvent> = emptyList(),
    val report: ScanReport? = null,
    val message: String? = null,
)

/** 手动改字段（S21「媒体信息」）；null = 不改。 */
data class FieldEdit(
    val title: String? = null,
    val originalTitle: String? = null,
    val year: Int? = null,
    val plot: String? = null,
    val genres: List<String>? = null,
    val rating: Double? = null,
)

/**
 * 影视库（S21）：根目录、扫描（带逐条进度）、待确认的处理（选候选 / 粘贴链接 / 手动填 / 忽略 / 记住规则）、
 * 「认错了」、字段编辑与锁定、NFO 写回。数据都在 [RoomLibraryStore]。
 */
class LibraryRepository(
    private val db: MediaDatabase,
    val store: RoomLibraryStore,
    private val drives: DriveRepository,
    private val settings: MediaSettings,
    private val okHttp: OkHttpClient,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val rootsDao = db.roots()
    private val dao = db.library()
    private val jobs = ConcurrentHashMap<String, Job>()
    private val writeBack = NfoWriteBack(okHttp, now)

    val roots: Flow<List<LibraryRootEntity>> = rootsDao.observe()
    val rules: Flow<List<RuleRow>> = dao.observeRules()

    private val _scans = MutableStateFlow<Map<String, ScanState>>(emptyMap())
    val scans: StateFlow<Map<String, ScanState>> = _scans.asStateFlow()

    suspend fun root(id: String): LibraryRootEntity? = rootsDao.get(id)

    suspend fun rootsFor(driveId: String): List<LibraryRootEntity> = rootsDao.forDrive(driveId)

    // ------------------------------------------------------------------------------------ 根目录

    suspend fun addRoot(
        driveId: String,
        path: String,
        name: String,
        contentType: LibraryContentType,
        writeNfo: Boolean,
        autoScan: Boolean,
        useNfo: Boolean = true,
        useTmdb: Boolean = true,
    ): String {
        val p = MediaPaths.normalize(path)
        rootsDao.forDrive(driveId).firstOrNull { it.path == p }?.let { old ->
            rootsDao.put(old.copy(name = name, contentType = contentType.name, writeNfo = writeNfo, autoScan = autoScan, useNfo = useNfo, useTmdb = useTmdb))
            return old.id
        }
        val id = "r" + UUID.randomUUID().toString().replace("-", "").take(12)
        rootsDao.put(LibraryRootEntity(id, driveId, p, name, contentType.name, writeNfo, autoScan, useNfo, useTmdb, now()))
        return id
    }

    suspend fun updateRoot(root: LibraryRootEntity) = rootsDao.put(root)

    /** 删除根目录；[removeItems] 时把这个目录下的条目一并移出影视库（文件本身不动）。 */
    suspend fun removeRoot(id: String, removeItems: Boolean) {
        val root = rootsDao.get(id) ?: return
        jobs.remove(id)?.cancel()
        rootsDao.delete(id)
        if (removeItems) {
            val paths = (dao.allMovies().flatMap { RoomLibraryStore.decodeMovie(it.data).files.map { f -> f.ref } } +
                dao.allShows().flatMap { com.github.mytv.box.library.db.LibraryMerge.showFiles(RoomLibraryStore.decodeShow(it.data)) } +
                dao.allUnmatched().flatMap { RoomLibraryStore.decodeUnmatched(it.data).files.map { f -> f.ref } })
                .filter { it.sourceId == root.driveId && MediaPaths.isUnder(it.path, root.path) }
                .map { it.path }.toSet()
            store.removeFiles(root.driveId, paths)
            store.forgetFingerprints(root.driveId, root.path)
        }
        _scans.update { it - id }
    }

    /** 写到 NAS 上之前实际写一个测试文件；返回不能写的原因（null = 能写）。来自配置的位置只能存本机。 */
    suspend fun writableReason(driveId: String, path: String): String? {
        val drive = drives.drive(driveId) ?: return "位置不存在"
        if (drive.group == DriveGroup.Config) return "来自配置的位置只能存在本机"
        val fs = runCatching { drives.fileSystem(driveId) }.getOrElse { return it.message ?: "连接失败" }
        if (!fs.supportsWrite) return "${drive.type.label} 位置不支持写入"
        return fs.probeWritable(path)
    }

    // ------------------------------------------------------------------------------------ 扫描

    fun isRunning(rootId: String): Boolean = jobs[rootId]?.isActive == true

    /** 后台开始扫描（同一个根目录只跑一个）。 */
    fun scan(rootId: String, force: Boolean = false): Job {
        jobs[rootId]?.takeIf { it.isActive }?.let { return it }
        val job = scope.launch(Dispatchers.IO) { runScan(rootId, force) }
        jobs[rootId] = job
        return job
    }

    /** 暂停：取消协程，已写入的条目保留，下次接着来。 */
    fun pause(rootId: String) {
        jobs.remove(rootId)?.cancel()
        _scans.update { m -> m[rootId]?.let { m + (rootId to it.copy(running = false, paused = true)) } ?: m }
    }

    /** 打开位置时检查新文件（离上次超过 [minIntervalMs] 才查）。 */
    suspend fun autoScanIfStale(driveId: String, minIntervalMs: Long = 30 * 60_000L) {
        for (root in rootsDao.forDrive(driveId)) {
            if (root.autoScan && now() - root.lastScanAt > minIntervalMs && !isRunning(root.id)) scan(root.id)
        }
    }

    /** 定期任务：依次扫描所有开了自动刮削的根目录（挂起直到全部完成）。 */
    suspend fun scanAll(onlyAuto: Boolean = true) {
        for (root in rootsDao.all()) {
            if (onlyAuto && !root.autoScan) continue
            if (isRunning(root.id)) continue
            runScan(root.id, force = false)
        }
    }

    private fun updateScan(rootId: String, block: (ScanState) -> ScanState) {
        _scans.update { m -> m[rootId]?.let { m + (rootId to block(it)) } ?: m }
    }

    private suspend fun tmdbClient(): TmdbClient? = settings.tmdbConfig(settings.current())?.let { TmdbClient(it, okHttp) }

    suspend fun hasTmdb(): Boolean = settings.tmdbConfig(settings.current()) != null

    /** S21 多数据源：按设置里的开关和来源优先级建豆瓣 / Bangumi 适配器；都关了返回 null。 */
    private fun enricherFor(prefs: MediaPrefs): ScrapeEnricher? {
        val priority = prefs.scrapePriority.split(',').map(String::trim).filter(String::isNotEmpty)
        val douban = if (prefs.scrapeDouban) DoubanClient(okHttp) else null
        val bangumi = if (prefs.scrapeBangumi) BangumiClient(okHttp) else null
        if (douban == null && bangumi == null) return null
        return ScrapeEnricher(douban, bangumi, priority)
    }

    private suspend fun runScan(rootId: String, force: Boolean) {
        val root = rootsDao.get(rootId) ?: return
        val drive = drives.drive(root.driveId)
        val title = "${drive?.name ?: "位置"} / ${root.name}"
        _scans.update { it + (rootId to ScanState(rootId, title, running = true)) }
        val touched = ConcurrentHashMap.newKeySet<Pair<String, String>>()
        try {
            val fs = drives.fileSystem(root.driveId)
            val prefs = settings.current()
            val tmdb = if (root.useTmdb) tmdbClient() else null
            val observed = ObservedStore(store) { event, key ->
                key?.let(touched::add)
                updateScan(rootId) { s ->
                    s.copy(
                        events = (listOf(event) + s.events).take(MAX_EVENTS),
                        matched = s.matched + if (event.status == ScanItemStatus.Matched) 1 else 0,
                        ambiguous = s.ambiguous + if (event.status == ScanItemStatus.Ambiguous) 1 else 0,
                        notFound = s.notFound + if (event.status == ScanItemStatus.NotFound) 1 else 0,
                    )
                }
            }
            val options = ScanOptions(
                roots = listOf(root.path),
                contentType = runCatching { LibraryContentType.valueOf(root.contentType) }.getOrDefault(LibraryContentType.Mixed),
                force = force,
                useNfo = root.useNfo,
                writeNfo = false,
                ignoreWords = prefs.ignoreWords.split(',', '，', ' ').map(String::trim).filter(String::isNotEmpty),
            )
            val scanner = LibraryScanner(fs, observed, tmdb, options, now, enricherFor(prefs))
            val report = scanner.scan { p -> updateScan(rootId) { it.copy(phase = p.phase, done = p.done, total = p.total, current = p.current) } }
            if (tmdb != null) applyRules(scanner, root)
            if (root.writeNfo && fs.supportsWrite && touched.isNotEmpty()) {
                val movies = touched.filter { it.first == KIND_MOVIE }.mapNotNull { store.movie(it.second) }
                val shows = touched.filter { it.first == KIND_SHOW }.mapNotNull { store.show(it.second) }
                writeBack.write(fs, movies, shows, store::lockedFields)
            }
            val summary = buildString {
                append("认出 ${report.movies + report.shows} 部")
                if (report.unmatched > 0) append("，待确认 ${report.unmatched}")
                if (report.errors.isNotEmpty()) append("，出错 ${report.errors.size}")
            }
            rootsDao.markScanned(rootId, now(), summary)
            drives.markOk(root.driveId)
            val errorEvents = report.errors.take(50).map { ScanItemEvent(ScanItemStatus.Error, MediaPaths.name(it.path).ifEmpty { it.path }, it.message) }
            updateScan(rootId) {
                it.copy(running = false, phase = ScanPhase.Done, report = report, errors = report.errors.size, events = (errorEvents + it.events).take(MAX_EVENTS))
            }
        } catch (e: CancellationException) {
            updateScan(rootId) { it.copy(running = false, paused = true) }
            throw e
        } catch (e: Exception) {
            if (e is MediaException) runCatching { drives.markError(root.driveId, e) }
            updateScan(rootId) { it.copy(running = false, message = e.message ?: "刮削失败") }
        } finally {
            jobs.remove(rootId)
        }
    }

    /** 记住的规则：片名含关键字的待确认条目直接认成那一部。 */
    private suspend fun applyRules(scanner: LibraryScanner, root: LibraryRootEntity) {
        val rules = dao.rules()
        if (rules.isEmpty()) return
        for (row in dao.allUnmatched()) {
            if (row.ignored || row.sourceId != root.driveId) continue
            val item = runCatching { RoomLibraryStore.decodeUnmatched(row.data) }.getOrNull() ?: continue
            val name = normalize(item.parsedTitle + " " + item.files.joinToString(" ") { MediaPaths.name(it.ref.path) })
            val rule = rules.firstOrNull { name.contains(normalize(it.keyword)) } ?: continue
            val type = if (rule.type == TmdbType.Tv.path) TmdbType.Tv else TmdbType.Movie
            runCatching { scanner.resolve(item, type, rule.tmdbId) }
        }
    }

    // ------------------------------------------------------------------------------------ 待确认

    private suspend fun scannerFor(sourceId: String, tmdb: TmdbClient?): LibraryScanner =
        LibraryScanner(drives.fileSystem(sourceId), store, tmdb, ScanOptions(), now, enricherFor(settings.current()))

    /** 搜候选（需要 TMDB）。 */
    suspend fun search(query: String, year: Int?, episode: Boolean): List<MatchCandidate> {
        val tmdb = tmdbClient() ?: throw MediaException("没有设置 TMDB 密钥，只能手动填写片名", MediaErrorKind.Unsupported)
        val parsed = ParsedName(title = query.trim(), year = year, guess = if (episode) MediaGuess.Episode else MediaGuess.Movie)
        val matcher = TmdbMatcher(tmdb)
        val primary = matcher.match(parsed, if (episode) TmdbType.Tv else TmdbType.Movie).candidates
        val other = runCatching { matcher.match(parsed, if (episode) TmdbType.Movie else TmdbType.Tv).candidates }.getOrDefault(emptyList())
        return (primary + other).distinctBy { it.type to it.tmdbId }.sortedByDescending { it.confidence }
    }

    /** 选了一个候选；[remember] 时记住规则。 */
    suspend fun resolve(item: UnmatchedItem, candidate: MatchCandidate, remember: String? = null) {
        val tmdb = tmdbClient() ?: throw MediaException("没有设置 TMDB 密钥", MediaErrorKind.Unsupported)
        scannerFor(item.sourceId, tmdb).resolve(item, candidate.type, candidate.tmdbId)
        val newId = "tmdb-${candidate.type.path}-${candidate.tmdbId}"
        finishFix(item, newId)
        if (!remember.isNullOrBlank()) {
            dao.putRule(RuleRow(remember.trim(), candidate.type.path, candidate.tmdbId, candidate.title, candidate.year, now()))
        }
    }

    /** 粘贴链接（TMDB / IMDb / TheTVDB / 豆瓣 / Bangumi）。 */
    suspend fun resolveLink(item: UnmatchedItem, text: String) {
        resolve(item, linkCandidate(text, item.kind == MediaGuess.Episode))
    }

    /**
     * 链接 → 候选。豆瓣 / Bangumi 没有 TMDB id：先用它们的公开接口取片名、年份，再回 TMDB 搜。
     * 只在「粘贴链接 / 手机扫码搜索」时调用，失败会给出明确原因。
     */
    suspend fun linkCandidate(text: String, episode: Boolean): MatchCandidate {
        val link = ExternalLinks.parse(text)
            ?: throw MediaException("认不出这个链接；支持 TMDB、IMDb、TheTVDB、豆瓣、Bangumi 的作品链接", MediaErrorKind.Other)
        val tmdb = tmdbClient() ?: throw MediaException("按链接取信息需要 TMDB 密钥", MediaErrorKind.Unsupported)
        val matcher = TmdbMatcher(tmdb)
        val type = if (episode) TmdbType.Tv else TmdbType.Movie
        return when (link.provider) {
            com.github.mytv.box.media.scrape.ExternalProvider.Tmdb,
            com.github.mytv.box.media.scrape.ExternalProvider.Imdb,
            com.github.mytv.box.media.scrape.ExternalProvider.Tvdb -> matcher.resolveLink(link, type)
            com.github.mytv.box.media.scrape.ExternalProvider.Douban -> {
                val hit = DoubanClient(okHttp).subject(link.id) ?: throw MediaException("豆瓣上没有取到这个条目", MediaErrorKind.NotFound)
                matchByTitle(matcher, ParsedName(title = hit.title.orEmpty(), year = hit.year, guess = if (episode) MediaGuess.Episode else MediaGuess.Movie), type)
            }
            com.github.mytv.box.media.scrape.ExternalProvider.Bangumi -> {
                val hit = BangumiClient(okHttp).subject(link.id) ?: throw MediaException("Bangumi 上没有取到这个条目", MediaErrorKind.NotFound)
                matchByTitle(matcher, ParsedName(title = hit.title.orEmpty(), year = hit.year, guess = if (episode) MediaGuess.Episode else MediaGuess.Movie), type)
            }
        }
    }

    private suspend fun matchByTitle(matcher: TmdbMatcher, parsed: ParsedName, type: TmdbType): MatchCandidate {
        if (parsed.title.isBlank()) throw MediaException("链接里没有读出片名", MediaErrorKind.NotFound)
        val result = matcher.match(parsed, type)
        return when (result) {
            is com.github.mytv.box.media.scrape.MatchResult.Matched -> result.best
            else -> result.candidates.firstOrNull() ?: throw MediaException("TMDB 上找不到「${parsed.title}」", MediaErrorKind.NotFound)
        }
    }

    /** 不用 TMDB：用户自己填片名、年份（字段锁定，以后重新刮削不覆盖）。 */
    suspend fun resolveManually(item: UnmatchedItem, title: String, year: Int?, asShow: Boolean) {
        val t = title.trim()
        require(t.isNotEmpty()) { "片名不能为空" }
        val locked = setOf(LockableField.Title, LockableField.Year)
        val newId: String
        if (!asShow) {
            newId = "manual-movie-" + sha1(item.sourceId + ":" + item.files.first().ref.path).take(16)
            store.replaceMovie(LibraryMovie(newId, t, year = year, files = item.files, source = MetadataSource.Manual, updatedAt = now()), locked)
        } else {
            val folderPath = item.folder ?: MediaPaths.parent(item.files.first().ref.path)
            newId = "manual-tv-" + sha1(item.sourceId + ":" + folderPath).take(16)
            val episodes = item.files.mapIndexed { i, f ->
                val p = FilenameParser.parse(f.ref.path)
                LibraryEpisode(season = p.season ?: 1, episode = p.episode ?: (i + 1), episodeEnd = p.episodeEnd, title = p.episodeTitle, files = listOf(f), source = MetadataSource.Manual)
            }
            val seasons = episodes.groupBy { it.season }.map { (n, eps) -> LibrarySeason(n, episodes = eps.sortedBy { it.episode }) }.sortedBy { it.number }
            val show = LibraryShow(newId, t, year = year, folder = MediaFileRef(item.sourceId, folderPath), seasons = seasons, source = MetadataSource.Manual, updatedAt = now())
            if (store.show(newId) == null) store.replaceShow(show, locked) else store.saveShow(show)
        }
        store.removeUnmatched(item.id)
        finishFix(item, newId)
    }

    suspend fun ignore(item: UnmatchedItem) {
        if (item.id.startsWith(FIX_PREFIX)) return
        store.setIgnored(item.id, true)
    }

    suspend fun deleteRule(keyword: String) = dao.deleteRule(keyword)

    /**
     * 「认错了」：把已有条目临时变成一个待确认项（搜索框预填当前片名），
     * 处理完由 [finishFix] 删除原条目。
     */
    suspend fun fixItem(kind: String, id: String): UnmatchedItem? = when (kind) {
        KIND_MOVIE -> store.movie(id)?.let { m ->
            UnmatchedItem(
                id = "$FIX_PREFIX$KIND_MOVIE:$id",
                sourceId = m.files.firstOrNull()?.ref?.sourceId ?: return@let null,
                kind = MediaGuess.Movie,
                files = m.files,
                parsedTitle = m.title,
                parsedOriginalTitle = m.originalTitle,
                parsedYear = m.year,
                reason = "当前认成「${m.title}」",
                candidates = emptyList(),
            )
        }
        else -> store.show(id)?.let { s ->
            val files = s.seasons.flatMap { season -> season.episodes.flatMap { it.files } }
            UnmatchedItem(
                id = "$FIX_PREFIX$KIND_SHOW:$id",
                sourceId = files.firstOrNull()?.ref?.sourceId ?: return@let null,
                kind = MediaGuess.Episode,
                files = files,
                folder = s.folder?.path,
                parsedTitle = s.title,
                parsedOriginalTitle = s.originalTitle,
                parsedYear = s.year,
                reason = "当前认成「${s.title}」",
                candidates = emptyList(),
            )
        }
    }

    private suspend fun finishFix(item: UnmatchedItem, newId: String) {
        if (!item.id.startsWith(FIX_PREFIX)) return
        val (kind, oldId) = item.id.removePrefix(FIX_PREFIX).split(':', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        if (oldId == newId) return
        when (kind) {
            KIND_MOVIE -> store.deleteMovie(oldId)
            KIND_SHOW -> store.deleteShow(oldId)
        }
    }

    /** 待确认的条目（包括「认错了」临时生成的）。 */
    suspend fun unmatched(id: String): UnmatchedItem? {
        if (id.startsWith(FIX_PREFIX)) {
            val (kind, oldId) = id.removePrefix(FIX_PREFIX).split(':', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            return fixItem(kind, oldId)
        }
        return store.unmatched(id)
    }

    // ------------------------------------------------------------------------------------ 编辑

    /** 手动改字段：改了的字段锁住（S21「锁定」）。 */
    suspend fun edit(kind: String, id: String, edit: FieldEdit) {
        val locked = store.lockedFields(kind, id).toMutableSet()
        when (kind) {
            KIND_MOVIE -> {
                var m = store.movie(id) ?: return
                edit.title?.let { if (it != m.title) { m = m.copy(title = it, sortTitle = null); locked += LockableField.Title } }
                edit.originalTitle?.let { if (it != m.originalTitle) { m = m.copy(originalTitle = it.ifBlank { null }); locked += LockableField.OriginalTitle } }
                edit.year?.let { if (it != m.year) { m = m.copy(year = it); locked += LockableField.Year } }
                edit.plot?.let { if (it != m.plot) { m = m.copy(plot = it.ifBlank { null }); locked += LockableField.Plot } }
                edit.genres?.let { if (it != m.genres) { m = m.copy(genres = it); locked += LockableField.Genres } }
                edit.rating?.let { if (it != m.rating) { m = m.copy(rating = it); locked += LockableField.Rating } }
                store.replaceMovie(m.copy(source = MetadataSource.Manual.takeIf { m.source == MetadataSource.FileName } ?: m.source), locked)
            }
            KIND_SHOW -> {
                var s = store.show(id) ?: return
                edit.title?.let { if (it != s.title) { s = s.copy(title = it, sortTitle = null); locked += LockableField.Title } }
                edit.originalTitle?.let { if (it != s.originalTitle) { s = s.copy(originalTitle = it.ifBlank { null }); locked += LockableField.OriginalTitle } }
                edit.year?.let { if (it != s.year) { s = s.copy(year = it); locked += LockableField.Year } }
                edit.plot?.let { if (it != s.plot) { s = s.copy(plot = it.ifBlank { null }); locked += LockableField.Plot } }
                edit.genres?.let { if (it != s.genres) { s = s.copy(genres = it); locked += LockableField.Genres } }
                edit.rating?.let { if (it != s.rating) { s = s.copy(rating = it); locked += LockableField.Rating } }
                store.replaceShow(s, locked)
            }
        }
    }

    suspend fun setLocked(kind: String, id: String, field: LockableField, locked: Boolean) {
        val current = store.lockedFields(kind, id)
        store.setLocked(kind, id, if (locked) current + field else current - field)
    }

    /** 换海报：TMDB 地址或 NAS 上的图片，换完锁住海报。 */
    suspend fun setPoster(kind: String, id: String, url: String?, file: MediaFileRef?) {
        val locked = store.lockedFields(kind, id) + LockableField.Poster
        when (kind) {
            KIND_MOVIE -> store.movie(id)?.let { store.replaceMovie(it.copy(artwork = it.artwork.copy(posterUrl = url, posterFile = file)), locked) }
            KIND_SHOW -> store.show(id)?.let { store.replaceShow(it.copy(artwork = it.artwork.copy(posterUrl = url, posterFile = file)), locked) }
        }
    }

    /** 重新刮削一个条目：忘掉它的文件指纹，再扫一遍它所在的根目录。 */
    suspend fun rescanItem(kind: String, id: String) {
        val files = when (kind) {
            KIND_MOVIE -> store.movie(id)?.files?.map { it.ref }
            else -> store.show(id)?.let(com.github.mytv.box.library.db.LibraryMerge::showFiles)
        }.orEmpty()
        val first = files.firstOrNull() ?: return
        files.forEach { store.forgetFingerprints(it.sourceId, it.path) }
        val root = rootsDao.forDrive(first.sourceId).firstOrNull { MediaPaths.isUnder(first.path, it.path) } ?: return
        scan(root.id)
    }

    // ------------------------------------------------------------------------------------ NFO 写回

    private suspend fun itemsUnder(root: LibraryRootEntity): Pair<List<LibraryMovie>, List<LibraryShow>> {
        fun MediaFileRef.inRoot() = sourceId == root.driveId && MediaPaths.isUnder(path, root.path)
        val movies = dao.allMovies().mapNotNull { runCatching { RoomLibraryStore.decodeMovie(it.data) }.getOrNull() }.filter { m -> m.files.any { it.ref.inRoot() } }
        val shows = dao.allShows().mapNotNull { runCatching { RoomLibraryStore.decodeShow(it.data) }.getOrNull() }
            .filter { s -> com.github.mytv.box.library.db.LibraryMerge.showFiles(s).any { it.inRoot() } }
        return movies to shows
    }

    suspend fun nfoPlan(rootId: String): NfoPlan {
        val root = rootsDao.get(rootId) ?: throw MediaException("影视库不存在", MediaErrorKind.NotFound)
        val (movies, shows) = itemsUnder(root)
        val reason = writableReason(root.driveId, root.path)
        val fs = drives.fileSystem(root.driveId)
        return writeBack.plan(fs, root.path, movies, shows, reason)
    }

    suspend fun writeNfo(rootId: String, onProgress: (Int, Int) -> Unit = { _, _ -> }): Int {
        val root = rootsDao.get(rootId) ?: return 0
        val (movies, shows) = itemsUnder(root)
        val fs = drives.fileSystem(root.driveId)
        if (!root.writeNfo) rootsDao.put(root.copy(writeNfo = true))
        return writeBack.write(fs, movies, shows, store::lockedFields, onProgress)
    }

    companion object {
        const val FIX_PREFIX = "fix:"
        private const val MAX_EVENTS = 300

        fun sha1(text: String): String = MessageDigest.getInstance("SHA-1").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

        fun normalize(text: String): String = text.lowercase().filter { it.isLetterOrDigit() }

        fun sourceLabel(source: MetadataSource): String = when (source) {
            MetadataSource.Tmdb -> "TMDB"
            MetadataSource.Nfo -> "NFO"
            MetadataSource.Manual -> "手动"
            MetadataSource.FileName -> "文件名"
        }
    }
}

/** 扫描器写库时顺便发出进度事件（S21 刮削进度页的逐行结果）。 */
private class ObservedStore(
    private val delegate: RoomLibraryStore,
    private val onEvent: (ScanItemEvent, Pair<String, String>?) -> Unit,
) : LibraryStore by delegate {
    override suspend fun saveMovie(movie: LibraryMovie) {
        delegate.saveMovie(movie)
        val file = movie.files.lastOrNull()?.ref?.path?.let(MediaPaths::name).orEmpty()
        onEvent(
            ScanItemEvent(ScanItemStatus.Matched, movie.title + (movie.year?.let { " ($it)" } ?: ""), file, sources(movie.source, movie.files.any { it.nfoPath != null })),
            KIND_MOVIE to movie.id,
        )
    }

    override suspend fun saveShow(show: LibraryShow) {
        delegate.saveShow(show)
        val eps = show.seasons.flatMap { it.episodes }
        val label = when {
            eps.size == 1 -> " 第 ${eps[0].season} 季第 ${eps[0].episode} 集"
            eps.size > 1 -> "，${eps.size} 集"
            else -> ""
        }
        val file = eps.firstOrNull()?.files?.firstOrNull()?.ref?.path?.let(MediaPaths::name).orEmpty()
        onEvent(
            ScanItemEvent(ScanItemStatus.Matched, show.title + label, file, sources(show.source, eps.any { e -> e.files.any { it.nfoPath != null } })),
            KIND_SHOW to show.id,
        )
    }

    override suspend fun saveUnmatched(item: UnmatchedItem) {
        delegate.saveUnmatched(item)
        val ambiguous = item.candidates.size >= 2
        val title = item.parsedTitle.ifBlank { item.files.firstOrNull()?.ref?.path?.let(MediaPaths::name).orEmpty() }
        val detail = if (ambiguous) "有 ${item.candidates.size} 部都像，等你选" else item.reason
        onEvent(ScanItemEvent(if (ambiguous) ScanItemStatus.Ambiguous else ScanItemStatus.NotFound, title, detail, unmatchedId = item.id), null)
    }

    private fun sources(source: MetadataSource, hasNfo: Boolean): List<String> = buildList {
        if (hasNfo || source == MetadataSource.Nfo) add("NFO")
        if (source == MetadataSource.Tmdb) add("TMDB")
        if (source == MetadataSource.FileName) add("文件名")
        if (source == MetadataSource.Manual) add("手动")
    }
}
