package com.github.mytv.box.media.scrape

import com.github.mytv.box.media.ArtworkType
import com.github.mytv.box.media.MediaEntry
import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.MediaFileRef
import com.github.mytv.box.media.MediaFileSystem
import com.github.mytv.box.media.MediaFiles
import com.github.mytv.box.media.MediaPaths
import com.github.mytv.box.media.SidecarArtwork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** 媒体库类型（S21「添加媒体库：自动判断 / 电影 / 剧集 / 动画」）。 */
enum class LibraryContentType { Mixed, Movies, Shows, Animation }

data class ScanOptions(
    /** 扫描的目录（位置内路径）。 */
    val roots: List<String> = listOf("/"),
    val contentType: LibraryContentType = LibraryContentType.Mixed,
    /** 忽略指纹，全部重新识别。 */
    val force: Boolean = false,
    /** 相对扫描根目录的最大深度。 */
    val maxDepth: Int = 12,
    /** 同时识别的条目数（TMDB 另有每秒限速）。 */
    val concurrency: Int = 4,
    /** 读取 NFO（已有 NFO 优先）。 */
    val useNfo: Boolean = true,
    /** 从 TMDB 识别后在视频旁写 NFO（位置支持写入时）。已有的非 myBox NFO 只补空缺，不覆盖。 */
    val writeNfo: Boolean = false,
    /** 用户的忽略词（S21「忽略文件夹 / 文件名含……」）。 */
    val ignoreWords: List<String> = emptyList(),
    /** 小于这个大小的视频跳过（样片、广告）；0 = 不限。大小未知的不跳过。 */
    val minVideoBytes: Long = 0,
)

enum class ScanPhase { Walking, Matching, Done }

/** 进度回调（可能在后台线程调用）。Walking 阶段 [total] 为 0。 */
data class ScanProgress(val phase: ScanPhase, val done: Int, val total: Int, val current: String? = null)

data class ScanError(val path: String, val message: String)

data class ScanReport(
    val directories: Int,
    val videoFiles: Int,
    /** 本次新识别 / 更新的电影数。 */
    val movies: Int,
    val shows: Int,
    val episodes: Int,
    val unmatched: Int,
    /** 指纹没变、跳过的文件数。 */
    val unchanged: Int,
    /** 已不存在、从库里移除的文件数。 */
    val removed: Int,
    val errors: List<ScanError>,
)

/**
 * 媒体库扫描（S21）：遍历 → 按目录 / 片名分组 → 解析文件名 → NFO 优先，其次 TMDB → 写入 [LibraryStore]。
 *
 * - 增量：按「路径 + 大小 + 修改时间」跳过没变的文件；不存在的文件从库里移除（列目录失败的子树不动，
 *   避免 NAS 掉线时把整个库清空）；
 * - 识别：目录名 / 文件名里的 `[tmdbid-603]`、NFO 里的 id 直接用；否则 [TmdbMatcher] 搜索，
 *   拿不准的进「未识别」列表（[UnmatchedItem]），由 [resolve] 手动指定；
 * - 不配 TMDB（[tmdb] 为 null）时只用 NFO 和文件名；
 * - 取消：协程取消即停，已写入的条目保留，没处理完的文件下次扫描继续。
 */
class LibraryScanner(
    private val fs: MediaFileSystem,
    private val store: LibraryStore,
    private val tmdb: TmdbClient? = null,
    private val options: ScanOptions = ScanOptions(),
    private val now: () -> Long = System::currentTimeMillis,
    /** S21 多数据源：TMDB / NFO 认出后补豆瓣、Bangumi 评分；null 时不联网补。 */
    private val enricher: ScrapeEnricher? = null,
) {
    private val matcher = tmdb?.let { TmdbMatcher(it) }
    private val sourceId get() = fs.id

    // 一次扫描内的缓存
    private val tvCache = ConcurrentHashMap<Int, TmdbTv>()
    /** 值包一层：TMDB 上没有的季也要缓存（ConcurrentHashMap 不能存 null）。 */
    private class SeasonSlot(val season: TmdbSeason?)

    private val seasonCache = ConcurrentHashMap<Pair<Int, Int>, SeasonSlot>()
    private val listingCache = ConcurrentHashMap<String, List<MediaEntry>>()

    suspend fun scan(onProgress: (ScanProgress) -> Unit = {}): ScanReport {
        tvCache.clear()
        seasonCache.clear()
        listingCache.clear()
        val errors = java.util.Collections.synchronizedList(mutableListOf<ScanError>())
        val roots = options.roots.map(MediaPaths::normalize).distinct()

        // ---- 1. 遍历
        val walk = walk(roots, errors, onProgress)
        val previous = store.fingerprints(sourceId)
        val inScope = previous.keys.filter { p -> roots.any { MediaPaths.isUnder(p, it) } }
        val baseline = HashMap(previous)
        val current = ConcurrentHashMap<String, FileFingerprint>()
        // 用这次列目录拿到的大小 / 修改时间；只有两者都没变时才沿用旧指纹（含头尾哈希）
        for (e in walk.videos) {
            val old = previous[e.path]
            current[e.path] = if (old != null && old.size == e.size && old.modified == e.modified) old else FileFingerprint(e.size, e.modified)
        }

        // ---- 1b. 改名 / 挪目录恢复：旧路径不见了，按「大小 + 头尾 64 KB 哈希」找回
        val missing = inScope.filter { !current.containsKey(it) && walk.failed.none { dir -> MediaPaths.isUnder(it, dir) } }
        val added = walk.videos.filter { it.path !in previous }
        val moved = recoverMoves(added, missing, previous, current)
        if (moved.isNotEmpty()) {
            // 先把库里的文件引用换到新路径，观看进度、手动匹配、锁定字段都跟着走
            store.renameFiles(sourceId, moved)
            for ((old, new) in moved) {
                val oldPrint = previous[old] ?: continue
                val entry = walk.videos.firstOrNull { it.path == new } ?: continue
                val movedPrint = FileFingerprint(entry.size, entry.modified, oldPrint.headHash, oldPrint.tailHash)
                baseline.remove(old)
                baseline[new] = movedPrint
                current[new] = movedPrint
            }
        }

        // 列目录失败的子树（NAS 掉线、截断）不当成文件被删，避免整库被清空
        val removed = missing.filter { it !in moved }.toSet()
        val changed = current.filter { (path, fp) -> path in baseline && baseline[path] != fp }.keys
        val toProcess = walk.videos.filter { options.force || it.path !in baseline || it.path in changed }
        val unchanged = walk.videos.size - toProcess.size
        val stale = removed + (if (options.force) toProcess.map { it.path }.filter { it in baseline } else changed)

        // 补头尾哈希：新 / 改过的文件，以及升级前还没有哈希的旧文件（只读指纹，不重新识别）。
        // 改名恢复和以后的挪目录都靠它。
        hashFingerprints(walk.videos.filter { current[it.path]?.headHash == null }, current)
        if (stale.isNotEmpty()) store.removeFiles(sourceId, stale)

        // ---- 2. 分组
        val groups = group(toProcess, roots)

        // ---- 3. 识别
        val handled = ConcurrentHashMap.newKeySet<String>()
        val counts = Counts()
        val done = AtomicInteger()
        onProgress(ScanProgress(ScanPhase.Matching, 0, groups.size))
        val semaphore = Semaphore(options.concurrency.coerceAtLeast(1))
        coroutineScope {
            groups.map { group ->
                async {
                    semaphore.withPermit {
                        currentCoroutineContext().ensureActive()
                        try {
                            when (group) {
                                is Group.Movie -> processMovie(group, counts)
                                is Group.Show -> processShow(group, counts)
                            }
                            handled += group.items.map { it.entry.path }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: MediaException) {
                            errors += ScanError(group.items.first().entry.path, e.message ?: "识别失败")
                            // TMDB Key 无效时后面的也不用试了
                            if (e.kind == MediaErrorKind.Unauthorized) throw e
                        } catch (e: Exception) {
                            errors += ScanError(group.items.first().entry.path, e.message ?: e.javaClass.simpleName)
                        }
                        onProgress(ScanProgress(ScanPhase.Matching, done.incrementAndGet(), groups.size, group.label))
                    }
                }
            }.awaitAll()
        }

        // ---- 4. 指纹：没处理成功的不记，下次再试
        val prints = HashMap(previous)
        stale.forEach { prints.remove(it) }
        moved.keys.forEach { prints.remove(it) }
        val processing = toProcess.mapTo(HashSet()) { it.path }
        for (entry in walk.videos) {
            val fp = current[entry.path] ?: continue
            if (entry.path in handled || (entry.path !in processing && entry.path in baseline)) prints[entry.path] = fp
        }
        store.saveFingerprints(sourceId, prints)
        onProgress(ScanProgress(ScanPhase.Done, groups.size, groups.size))
        return ScanReport(
            directories = walk.directories,
            videoFiles = walk.videos.size,
            movies = counts.movies.get(),
            shows = counts.shows.get(),
            episodes = counts.episodes.get(),
            unmatched = counts.unmatched.get(),
            unchanged = unchanged,
            removed = removed.size,
            errors = errors.toList(),
        )
    }

    /**
     * 手动指定（S21「需要确认」→ 选候选 / 粘贴链接）：按 TMDB 条目重建并写入，移出未识别列表。
     * 剧集按 [UnmatchedItem.files] 的文件名重新解析季集。
     */
    suspend fun resolve(item: UnmatchedItem, type: TmdbType, tmdbId: Int) {
        val client = tmdb ?: throw MediaException("未设置 TMDB", MediaErrorKind.Unsupported)
        val entries = item.files.map { f -> MediaEntry(f.ref.path, MediaPaths.name(f.ref.path), false, f.ref.size, f.ref.modified) }
        val roots = listOf(item.folder?.let(MediaPaths::parent) ?: MediaPaths.parent(item.files.first().ref.path))
        val items = entries.map { Item(it, roots.first(), parse(it, roots.first(), forceType = if (type == TmdbType.Tv) MediaGuess.Episode else MediaGuess.Movie)) }
        val counts = Counts()
        if (type == TmdbType.Movie) {
            val group = Group.Movie(items, MediaPaths.parent(items.first().entry.path))
            saveMovie(buildMovieFromTmdb(client.movie(tmdbId), group, MetadataSource.Manual), group)
        } else {
            val group = Group.Show(items, item.folder, items.first().parsed.title)
            saveTmdbShow(client, tmdbId, group, nfo = null, counts = counts, source = MetadataSource.Manual)
        }
        store.removeUnmatched(item.id)
    }

    /** 粘贴链接的手动指定。 */
    suspend fun resolve(item: UnmatchedItem, link: ExternalLink) {
        val m = matcher ?: throw MediaException("未设置 TMDB", MediaErrorKind.Unsupported)
        val candidate = m.resolveLink(link, if (item.kind == MediaGuess.Episode) TmdbType.Tv else TmdbType.Movie)
        resolve(item, candidate.type, candidate.tmdbId)
    }

    // ============================================================================================ 指纹与改名恢复

    /**
     * 旧路径消失、新路径出现时，按「大小 + 开头 / 结尾各 64 KB 的哈希」配对（S21「文件改名或挪目录后还能找回」）。
     * 只有旧指纹里已经有哈希（升级后扫过至少一次）时才能恢复；找不到就当普通新文件处理。
     */
    private suspend fun recoverMoves(
        added: List<MediaEntry>,
        missing: List<String>,
        previous: Map<String, FileFingerprint>,
        current: MutableMap<String, FileFingerprint>,
    ): Map<String, String> {
        if (added.isEmpty() || missing.isEmpty()) return emptyMap()
        val bySize = missing.mapNotNull { path ->
            previous[path]?.takeIf { it.headHash != null && it.tailHash != null }?.let { it.size to path }
        }.groupBy({ it.first }, { it.second })
        if (bySize.isEmpty()) return emptyMap()
        val mapping = LinkedHashMap<String, String>()
        val used = HashSet<String>()
        for (entry in added) {
            val candidates = bySize[entry.size].orEmpty().filter { it !in used }
            if (candidates.isEmpty()) continue
            val fp = current[entry.path]?.takeIf { it.headHash != null } ?: fingerprint(entry).also { current[entry.path] = it }
            val match = candidates.firstOrNull { previous[it]?.sameContent(fp) == true } ?: continue
            mapping[match] = entry.path
            used += match
        }
        return mapping
    }

    /** 给要重新识别的文件补头尾哈希（最多 4 个并发）；不支持分段读取的位置只留大小 / 修改时间。 */
    private suspend fun hashFingerprints(entries: List<MediaEntry>, current: MutableMap<String, FileFingerprint>) = coroutineScope {
        val semaphore = Semaphore(4)
        entries.map { entry ->
            async {
                semaphore.withPermit {
                    currentCoroutineContext().ensureActive()
                    if (current[entry.path]?.headHash == null) current[entry.path] = fingerprint(entry)
                }
            }
        }.awaitAll()
    }

    private suspend fun fingerprint(entry: MediaEntry): FileFingerprint {
        val head = runCatching { fs.readAt(entry.path, 0, HASH_WINDOW) }.getOrNull()
        val tail = if (entry.size > HASH_WINDOW) {
            runCatching { fs.readAt(entry.path, entry.size - HASH_WINDOW, HASH_WINDOW) }.getOrNull()
        } else {
            head
        }
        return FileFingerprint(entry.size, entry.modified, head?.let(::sha256), tail?.let(::sha256))
    }

    // ============================================================================================ 遍历

    private class Walk(val videos: List<MediaEntry>, val failed: Set<String>, val directories: Int)

    private suspend fun walk(roots: List<String>, errors: MutableList<ScanError>, onProgress: (ScanProgress) -> Unit): Walk {
        val videos = mutableListOf<MediaEntry>()
        val failed = mutableSetOf<String>()
        val queue = ArrayDeque(roots.map { it to 0 })
        val seen = HashSet<String>()
        var directories = 0
        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val (dir, depth) = queue.removeFirst()
            if (!seen.add(dir)) continue
            val listing = try {
                fs.list(dir)
            } catch (e: CancellationException) {
                throw e
            } catch (e: MediaException) {
                failed += dir
                errors += ScanError(dir, e.message ?: "无法列出目录")
                continue
            }
            directories++
            if (listing.truncated) {
                // 截断的目录不知道哪些文件不在了，不参与移除
                failed += dir
                errors += ScanError(dir, "目录项过多，只扫描了前 ${listing.entries.size} 项")
            }
            listingCache[dir] = listing.entries
            for (e in listing.entries) {
                if (e.isDirectory) {
                    // 文件系统里的虚拟入口（如手机存储的「浏览全部」）只是浏览用的，不参与刮削遍历
                    if (e.isHidden || e.extra["virtual"] == "1" || MediaFiles.isIgnoredDirectory(e.name, options.ignoreWords)) continue
                    if (depth + 1 <= options.maxDepth) queue += e.path to depth + 1
                } else if (MediaFiles.isVideo(e.name) && !e.isHidden && !MediaFiles.isIgnoredVideo(e.name, options.ignoreWords)) {
                    if (options.minVideoBytes > 0 && e.size in 0 until options.minVideoBytes) continue
                    videos += e
                }
            }
            onProgress(ScanProgress(ScanPhase.Walking, directories, 0, dir))
        }
        return Walk(videos, failed, directories)
    }

    private suspend fun listing(dir: String): List<MediaEntry> = listingCache[dir] ?: try {
        fs.list(dir).entries.also { listingCache[dir] = it }
    } catch (e: MediaException) {
        emptyList()
    }

    // ============================================================================================ 分组

    private class Item(val entry: MediaEntry, val root: String, val parsed: ParsedName)

    private sealed class Group {
        abstract val items: List<Item>
        abstract val label: String

        class Movie(override val items: List<Item>, val folder: String) : Group() {
            override val label: String get() = items.first().parsed.title.ifEmpty { items.first().entry.name }
        }

        class Show(override val items: List<Item>, val folder: String?, val title: String) : Group() {
            override val label: String get() = title
        }
    }

    private fun parse(entry: MediaEntry, root: String, forceType: MediaGuess? = null): ParsedName {
        val rootDepth = MediaPaths.segments(root).size
        val parsed = FilenameParser.parse(entry.path, rootDepth)
        return when (forceType ?: options.contentType.forced) {
            MediaGuess.Movie -> parsed.copy(guess = MediaGuess.Movie, season = null, episode = null, episodeEnd = null, episodeTitle = null)
            MediaGuess.Episode -> if (parsed.isEpisode) parsed else trailingEpisode(parsed)?.let { (title, ep) ->
                parsed.copy(title = title, episode = ep, guess = MediaGuess.Episode)
            } ?: parsed
            null -> parsed
        }
    }

    private val LibraryContentType.forced: MediaGuess?
        get() = when (this) {
            LibraryContentType.Movies -> MediaGuess.Movie
            LibraryContentType.Shows -> MediaGuess.Episode
            // 动画既可能是电影也可能是剧集：不强行改类型，只给认出来的条目打上「动画」标记
            LibraryContentType.Mixed, LibraryContentType.Animation -> null
        }

    /** 手动选了「动画」的位置：给所有认出来的条目补一个「动画」类型，海报墙据此分类。 */
    private val animated: Boolean get() = options.contentType == LibraryContentType.Animation

    private fun addAnimation(genres: List<String>): List<String> =
        if (!animated || genres.any { it.contains("动画") || it.contains("Animation", ignoreCase = true) }) genres else genres + "动画"

    private fun group(videos: List<MediaEntry>, roots: List<String>): List<Group> {
        val items = videos.map { e ->
            val root = roots.filter { MediaPaths.isUnder(e.path, it) }.maxByOrNull { it.length } ?: "/"
            Item(e, root, parse(e, root))
        }.filter { !it.parsed.isPersonalVideo || options.contentType != LibraryContentType.Mixed }
            .let(::promoteNumberedSiblings)

        val groups = mutableListOf<Group>()
        // 剧集：按剧集目录（没有专属目录时按片名）
        items.filter { it.parsed.isEpisode }.groupBy { showKey(it) }.forEach { (key, list) ->
            val folder = key.takeIf { it.startsWith('/') }
            val title = list.groupingBy { it.parsed.title }.eachCount().maxByOrNull { it.value }?.key ?: list.first().parsed.title
            groups += Group.Show(list.sortedWith(compareBy({ it.parsed.season ?: 1 }, { it.parsed.episode ?: 0 })), folder, title)
        }
        // 电影：同目录同片名同年份的是一部（多版本 / 分段）；光盘结构整张盘是一部，取最大的流文件
        items.filter { !it.parsed.isEpisode }.groupBy { movieKey(it) }.forEach { (_, list) ->
            val disc = discRoot(list.first().entry.path)
            val members = if (disc != null) listOf(list.maxBy { it.entry.size }) else list.sortedWith(compareBy({ it.parsed.part ?: 0 }, { it.entry.name }))
            groups += Group.Movie(members, disc ?: MediaPaths.parent(list.first().entry.path))
        }
        return groups
    }

    /**
     * 同一目录里「同名 + 不同序号」的多个文件（`繁花01.mp4`、`繁花02.mp4`）当成剧集的各集；
     * 剧集库里单个带序号的也算。
     */
    private fun promoteNumberedSiblings(items: List<Item>): List<Item> {
        if (options.contentType == LibraryContentType.Movies) return items
        val byDir = items.filter { !it.parsed.isEpisode && it.parsed.part == null }.groupBy { MediaPaths.parent(it.entry.path) }
        val promoted = HashMap<String, ParsedName>()
        for ((_, list) in byDir) {
            val numbered = list.mapNotNull { item -> trailingEpisode(item.parsed)?.let { item to it } }
            val byTitle = numbered.groupBy { TmdbMatcher.normalize(it.second.first) }
            for ((_, same) in byTitle) {
                val years = same.mapNotNull { it.first.parsed.year }.toSet()
                if (same.map { it.second.second }.toSet().size >= 2 && years.size <= 1) {
                    for ((item, te) in same) promoted[item.entry.path] = item.parsed.copy(title = te.first, episode = te.second, guess = MediaGuess.Episode)
                }
            }
        }
        if (promoted.isEmpty()) return items
        return items.map { item -> promoted[item.entry.path]?.let { Item(item.entry, item.root, it) } ?: item }
    }

    /** 片名末尾的序号（`繁花 01` → 繁花, 1）。片名剩下的部分必须有文字。 */
    private fun trailingEpisode(parsed: ParsedName): Pair<String, Int>? {
        val m = TRAILING_NUMBER.matchEntire(parsed.title) ?: return null
        val title = m.groupValues[1].trim()
        if (title.none(Char::isLetter)) return null
        return title to (m.groupValues[2].toIntOrNull() ?: return null)
    }

    /** 剧集目录：文件所在目录往上，跳过季目录、光盘结构目录，第一个在扫描根目录之下的目录。 */
    private fun showFolder(item: Item): String? {
        var dir = MediaPaths.parent(item.entry.path)
        while (MediaPaths.isUnder(dir, item.root) && dir != item.root) {
            val name = MediaPaths.name(dir)
            if (FilenameParser.seasonOfFolder(name) == null) {
                val folder = FilenameParser.parseFolder(name)
                // 季包目录（`Game.of.Thrones.S03.1080p`）：上一级是同名剧集目录时用上一级，否则不算专属目录
                if (folder.season != null) {
                    val parent = MediaPaths.parent(dir)
                    val parentTitle = FilenameParser.parseFolder(MediaPaths.name(parent)).title
                    return if (parent != item.root && MediaPaths.isUnder(parent, item.root) && TmdbMatcher.normalize(parentTitle) == TmdbMatcher.normalize(folder.title)) parent else null
                }
                return dir
            }
            dir = MediaPaths.parent(dir)
        }
        return null
    }

    private fun showKey(item: Item): String = showFolder(item) ?: ("title:" + TmdbMatcher.normalize(item.parsed.title) + ":" + item.root)

    private fun movieKey(item: Item): String =
        discRoot(item.entry.path) ?: (MediaPaths.parent(item.entry.path) + "|" + TmdbMatcher.normalize(item.parsed.title) + "|" + (item.parsed.year ?: ""))

    /** 光盘结构（`…/BDMV/STREAM/00001.m2ts`、`…/VIDEO_TS/VTS_01_1.VOB`）的盘根目录。 */
    private fun discRoot(path: String): String? {
        val segments = MediaPaths.segments(path)
        val index = segments.indexOfFirst { it.equals("BDMV", true) || it.equals("VIDEO_TS", true) }
        if (index <= 0) return null
        return "/" + segments.take(index).joinToString("/")
    }

    // ============================================================================================ 电影

    private suspend fun processMovie(group: Group.Movie, counts: Counts) {
        val main = group.items.first()
        val dir = MediaPaths.parent(main.entry.path)
        val siblings = listing(dir)
        val nfoEntry = if (options.useNfo) findMovieNfo(main.entry, siblings) else null
        val nfo = nfoEntry?.let { readNfo(it) }?.firstOrNull { it.kind == NfoKind.Movie || it.urls.isNotEmpty() }
            ?.takeUnless { isStale(it, main.entry) }

        // 1. 有内容的 NFO 优先
        if (nfo != null && nfo.hasMetadata && nfo.kind == NfoKind.Movie) {
            saveMovie(buildMovieFromNfo(nfo, group), group)
            counts.movies.incrementAndGet()
            return
        }
        val client = tmdb
        val matcher = matcher
        if (client == null || matcher == null) {
            // 2. 没配 TMDB：用文件名（录像这类认不出片名的用文件名本身）
            saveMovie(buildMovieFromFileName(group), group)
            counts.movies.incrementAndGet()
            return
        }
        // 3. NFO / 目录名里的 id
        val linked = idFromLinks(nfo?.links.orEmpty() + linksInPath(main), TmdbType.Movie)
        val tmdbId = linked ?: run {
            if (main.parsed.title.isEmpty()) return saveUnmatched(group.items, null, MediaGuess.Movie, "认不出片名", emptyList(), counts)
            when (val result = matcher.match(main.parsed, TmdbType.Movie)) {
                is MatchResult.Matched -> if (result.best.type == TmdbType.Movie) {
                    result.best.tmdbId
                } else {
                    // 电影库外的「电影」搜到的是剧：当一部只有一集的剧不合适，交给用户
                    return saveUnmatched(group.items, null, MediaGuess.Movie, "搜到的是剧集", result.candidates, counts)
                }
                is MatchResult.Ambiguous -> return saveUnmatched(group.items, null, MediaGuess.Movie, result.reason, result.candidates, counts)
                is MatchResult.NotFound -> return saveUnmatched(group.items, null, MediaGuess.Movie, "TMDB 上没有找到", result.candidates, counts)
            }
        }
        val movie = buildMovieFromTmdb(client.movie(tmdbId), group, MetadataSource.Tmdb)
        val saved = saveMovie(movie, group)
        counts.movies.incrementAndGet()
        if (options.writeNfo && fs.supportsWrite) writeMovieNfo(saved, group, nfoEntry)
    }

    private fun findMovieNfo(main: MediaEntry, siblings: List<MediaEntry>): MediaEntry? {
        MediaFiles.findNfo(main, siblings)?.let { return it }
        // 光盘：盘根目录下的 movie.nfo / <目录名>.nfo
        val disc = discRoot(main.path) ?: return null
        val discListing = listingCache[disc].orEmpty()
        return discListing.firstOrNull { it.name.equals("movie.nfo", true) || MediaPaths.baseName(it.name).equals(MediaPaths.name(disc), true) && it.extension == "nfo" }
    }

    /** 入库前补「动画」标记与豆瓣 / Bangumi 评分（S21）；返回真正写进库的版本，NFO 写回也用它。 */
    private suspend fun saveMovie(movie: LibraryMovie, group: Group.Movie): LibraryMovie {
        val marked = movie.copy(genres = addAnimation(movie.genres))
        val enriched = enricher?.movie(marked) ?: marked
        store.saveMovie(enriched)
        group.items.forEach { store.removeUnmatched(unmatchedId(it.entry.path)) }
        return enriched
    }

    private suspend fun files(group: Group): List<LibraryFile> = group.items.map { item ->
        val siblings = listing(MediaPaths.parent(item.entry.path))
        LibraryFile(
            ref = ref(item.entry),
            part = item.parsed.part,
            versionLabel = versionLabel(item.parsed),
            resolution = item.parsed.resolution,
            subtitles = MediaFiles.findSubtitles(item.entry, siblings).map { it.entry.path },
            nfoPath = MediaFiles.findNfo(item.entry, siblings)?.path,
        )
    }

    /** 本地图片：视频旁的同名图片，目录是这部片专属时再加目录级图片。 */
    private suspend fun localArtwork(main: MediaEntry, folder: String): LibraryArtwork {
        val siblings = listing(MediaPaths.parent(main.path))
        val art = MediaFiles.findArtwork(main, siblings) + if (folder != MediaPaths.parent(main.path)) MediaFiles.findFolderArtwork(listing(folder)) else emptyList()
        return artworkFrom(art)
    }

    private fun artworkFrom(art: List<SidecarArtwork>): LibraryArtwork {
        fun pick(type: ArtworkType) = art.firstOrNull { it.type == type }?.entry?.let(::ref)
        return LibraryArtwork(posterFile = pick(ArtworkType.Poster), backdropFile = pick(ArtworkType.Fanart), logoFile = pick(ArtworkType.Logo), thumbFile = pick(ArtworkType.Thumb))
    }

    private suspend fun buildMovieFromNfo(nfo: NfoData, group: Group.Movie): LibraryMovie {
        val main = group.items.first()
        return LibraryMovie(
            id = nfo.tmdbId?.let { "tmdb-movie-$it" } ?: nfo.imdbId?.let { "imdb-$it" } ?: pathId("movie", main.entry.path),
            title = nfo.title ?: main.parsed.title,
            originalTitle = nfo.originalTitle?.takeIf { it != nfo.title },
            sortTitle = nfo.sortTitle,
            year = nfo.year ?: main.parsed.year,
            releaseDate = nfo.premiered,
            plot = nfo.plot ?: nfo.outline,
            tagline = nfo.tagline,
            runtimeMinutes = nfo.runtimeMinutes,
            rating = nfo.defaultRating?.let { it.value * 10.0 / it.max },
            voteCount = nfo.defaultRating?.votes,
            contentRating = nfo.mpaa,
            genres = nfo.genres,
            countries = nfo.countries,
            studios = nfo.studios,
            directors = nfo.directors,
            writers = nfo.writers,
            cast = nfo.actors.mapIndexed { i, a -> LibraryPerson(a.name, a.role, a.thumb, a.order ?: i, a.tmdbId) },
            artwork = localArtwork(main.entry, group.folder).orElse(LibraryArtwork(posterUrl = nfo.posterUrl, backdropUrl = nfo.fanart.firstOrNull())),
            ids = LibraryIds(tmdb = nfo.tmdbId, imdb = nfo.imdbId, tvdb = nfo.tvdbId),
            collection = nfo.setName,
            files = files(group),
            source = MetadataSource.Nfo,
            updatedAt = now(),
        )
    }

    private suspend fun buildMovieFromFileName(group: Group.Movie): LibraryMovie {
        val main = group.items.first()
        return LibraryMovie(
            id = pathId("movie", main.entry.path),
            title = main.parsed.title.ifEmpty { MediaPaths.baseName(main.entry.name) },
            originalTitle = main.parsed.originalTitle,
            year = main.parsed.year,
            artwork = localArtwork(main.entry, group.folder),
            files = files(group),
            source = MetadataSource.FileName,
            updatedAt = now(),
        )
    }

    private suspend fun buildMovieFromTmdb(m: TmdbMovie, group: Group.Movie, source: MetadataSource): LibraryMovie {
        val client = tmdb!!
        val main = group.items.first()
        val crew = m.credits?.crew.orEmpty()
        return LibraryMovie(
            id = "tmdb-movie-${m.id}",
            title = m.title?.takeIf(String::isNotBlank) ?: main.parsed.title,
            originalTitle = m.originalTitle?.takeIf { it != m.title },
            year = m.year ?: main.parsed.year,
            releaseDate = m.releaseDate?.takeIf(String::isNotBlank),
            plot = m.overview?.takeIf(String::isNotBlank),
            tagline = m.tagline?.takeIf(String::isNotBlank),
            runtimeMinutes = m.runtime?.takeIf { it > 0 },
            rating = m.voteAverage.takeIf { it > 0 },
            voteCount = m.voteCount.takeIf { it > 0 },
            contentRating = m.certification(client.config.region),
            genres = m.genres.map { it.name }.filter(String::isNotBlank),
            countries = m.productionCountries.map { it.name }.filter(String::isNotBlank),
            studios = m.productionCompanies.take(3).map { it.name },
            directors = crew.filter { it.job == "Director" }.map { it.name }.distinct(),
            writers = crew.filter { it.department == "Writing" }.map { it.name }.distinct().take(5),
            cast = cast(m.credits),
            artwork = localArtwork(main.entry, group.folder).orElse(
                LibraryArtwork(
                    posterUrl = client.imageUrl(m.posterPath, TmdbImageSize.POSTER),
                    backdropUrl = client.imageUrl(m.backdropPath, TmdbImageSize.BACKDROP),
                    logoUrl = client.imageUrl(pickLogo(m.images), TmdbImageSize.LOGO),
                ),
            ),
            ids = LibraryIds(tmdb = m.id, imdb = m.imdbId ?: m.externalIds?.imdbId),
            collection = m.belongsToCollection?.name,
            files = files(group),
            source = source,
            updatedAt = now(),
        )
    }

    private fun cast(credits: TmdbCredits?): List<LibraryPerson> = credits?.cast.orEmpty().sortedBy { it.order }.take(MAX_CAST).map {
        LibraryPerson(it.name, it.character?.takeIf(String::isNotBlank), tmdb?.imageUrl(it.profilePath, TmdbImageSize.PROFILE), it.order, it.id)
    }

    /** 标志图：界面语言的优先，其次英文，再其次无语言。 */
    private fun pickLogo(images: TmdbImages?): String? {
        val logos = images?.logos.orEmpty()
        if (logos.isEmpty()) return null
        val lang = tmdb?.config?.language?.substringBefore('-')?.lowercase()
        return (logos.filter { it.iso6391 == lang } .ifEmpty { logos.filter { it.iso6391 == "en" } }.ifEmpty { logos })
            .maxByOrNull { it.voteAverage }?.filePath
    }

    private suspend fun writeMovieNfo(movie: LibraryMovie, group: Group.Movie, existing: MediaEntry?) {
        val main = group.items.first().entry
        val path = existing?.path ?: MediaPaths.join(MediaPaths.parent(main.path), MediaPaths.baseName(main.name) + ".nfo")
        val data = NfoData(
            kind = NfoKind.Movie,
            title = movie.title,
            originalTitle = movie.originalTitle,
            year = movie.year,
            premiered = movie.releaseDate,
            plot = movie.plot,
            tagline = movie.tagline,
            runtimeMinutes = movie.runtimeMinutes,
            mpaa = movie.contentRating,
            ratings = listOfNotNull(movie.rating?.let { NfoRating("themoviedb", it, movie.voteCount, 10, true) }),
            genres = movie.genres,
            countries = movie.countries,
            studios = movie.studios,
            directors = movie.directors,
            writers = movie.writers,
            actors = movie.cast.map { NfoActor(it.name, it.role, it.order, it.profileUrl, it.tmdbId) },
            uniqueIds = listOfNotNull(movie.ids.tmdb?.let { "tmdb" to it.toString() }, movie.ids.imdb?.let { "imdb" to it }).toMap(),
            setName = movie.collection,
            thumbs = listOfNotNull(movie.artwork.posterUrl?.let { NfoArtwork(it, "poster") }, movie.artwork.logoUrl?.let { NfoArtwork(it, "clearlogo") }),
            fanart = listOfNotNull(movie.artwork.backdropUrl),
            stamp = stamp(main),
        )
        writeNfo(path, data, existing)
    }

    // ============================================================================================ 剧集

    private suspend fun processShow(group: Group.Show, counts: Counts) {
        val first = group.items.first()
        val folder = group.folder
        val showNfo = if (options.useNfo && folder != null) {
            MediaFiles.findTvShowNfo(listing(folder))?.let { readNfo(it) }?.firstOrNull { it.kind == NfoKind.TvShow || it.urls.isNotEmpty() }
        } else {
            null
        }
        val client = tmdb
        val matcher = matcher
        // 1. tvshow.nfo 有内容：剧集信息用 NFO；有 TMDB id 时集信息仍可从 TMDB 补
        if (showNfo != null && showNfo.hasMetadata && showNfo.kind == NfoKind.TvShow) {
            saveNfoShow(showNfo, group, counts)
            return
        }
        if (client == null || matcher == null) {
            if (group.title.isEmpty()) return saveUnmatched(group.items, folder, MediaGuess.Episode, "认不出剧名", emptyList(), counts)
            saveFileNameShow(group, counts)
            return
        }
        // 2. 增量：这个目录之前认过
        val known = folder?.let { store.showForFolder(sourceId, it) }?.ids?.tmdb
        // 3. NFO 链接 / 目录名里的 id
        val linked = known ?: idFromLinks(showNfo?.links.orEmpty() + linksInPath(first), TmdbType.Tv)
        val tmdbId = linked ?: run {
            if (group.title.isEmpty()) return saveUnmatched(group.items, folder, MediaGuess.Episode, "认不出剧名", emptyList(), counts)
            when (val result = matcher.match(showQuery(group), TmdbType.Tv)) {
                is MatchResult.Matched -> if (result.best.type == TmdbType.Tv) {
                    result.best.tmdbId
                } else {
                    return saveUnmatched(group.items, folder, MediaGuess.Episode, "搜到的是电影", result.candidates, counts)
                }
                is MatchResult.Ambiguous -> return saveUnmatched(group.items, folder, MediaGuess.Episode, result.reason, result.candidates, counts)
                is MatchResult.NotFound -> return saveUnmatched(group.items, folder, MediaGuess.Episode, "TMDB 上没有找到", result.candidates, counts)
            }
        }
        saveTmdbShow(client, tmdbId, group, showNfo, counts, MetadataSource.Tmdb)
    }

    /** 搜索用的片名：组里最常见的片名，加上各文件的其它名字；年份取最早的（首播年份）。 */
    private fun showQuery(group: Group.Show): ParsedName {
        val base = group.items.firstOrNull { it.parsed.title == group.title }?.parsed ?: group.items.first().parsed
        val alternatives = group.items.flatMap { listOfNotNull(it.parsed.originalTitle) + it.parsed.alternativeTitles }.distinct()
        val year = group.items.mapNotNull { it.parsed.year }.minOrNull()
        return base.copy(alternativeTitles = (base.alternativeTitles + alternatives).distinct(), year = year)
    }

    private suspend fun saveTmdbShow(client: TmdbClient, tmdbId: Int, group: Group.Show, nfo: NfoData?, counts: Counts, source: MetadataSource) {
        val tv = tvCache[tmdbId] ?: client.tv(tmdbId).also { tvCache[tmdbId] = it }
        val episodes = episodeFiles(group, tv)
        val seasons = episodes.keys.map { it.first }.distinct().sorted().map { number ->
            val season = seasonOf(client, tmdbId, number)
            val summary = tv.seasons.firstOrNull { it.seasonNumber == number }
            val eps = episodes.filterKeys { it.first == number }.map { (key, items) ->
                val meta = season?.episodes?.firstOrNull { it.episodeNumber == key.second }
                val epNfo = episodeNfo(items.first(), key)
                episodeFrom(key, items, epNfo, meta, client)
            }.sortedBy { it.episode }
            LibrarySeason(
                number = number,
                title = season?.name ?: summary?.name,
                plot = (season?.overview ?: summary?.overview)?.takeIf(String::isNotBlank),
                airDate = season?.airDate ?: summary?.airDate,
                posterUrl = client.imageUrl(season?.posterPath ?: summary?.posterPath, TmdbImageSize.POSTER),
                posterFile = seasonPosterFile(group.folder, number),
                totalEpisodes = summary?.episodeCount?.takeIf { it > 0 } ?: season?.episodes?.size,
                episodes = eps,
            )
        }
        val crewCast = cast(tv.credits)
        val show = LibraryShow(
            id = "tmdb-tv-${tv.id}",
            title = tv.name?.takeIf(String::isNotBlank) ?: group.title,
            originalTitle = tv.originalName?.takeIf { it != tv.name },
            year = tv.year,
            firstAirDate = tv.firstAirDate?.takeIf(String::isNotBlank),
            lastAirDate = tv.lastAirDate?.takeIf(String::isNotBlank),
            status = tv.status,
            plot = tv.overview?.takeIf(String::isNotBlank),
            rating = tv.voteAverage.takeIf { it > 0 },
            voteCount = tv.voteCount.takeIf { it > 0 },
            contentRating = tv.contentRating(client.config.region),
            genres = tv.genres.map { it.name },
            studios = (tv.networks.map { it.name } + tv.productionCompanies.map { it.name }).distinct().take(4),
            countries = tv.originCountry,
            cast = crewCast,
            artwork = showArtwork(group.folder).orElse(
                LibraryArtwork(
                    posterUrl = client.imageUrl(tv.posterPath, TmdbImageSize.POSTER),
                    backdropUrl = client.imageUrl(tv.backdropPath, TmdbImageSize.BACKDROP),
                    logoUrl = client.imageUrl(pickLogo(tv.images), TmdbImageSize.LOGO),
                ),
            ),
            ids = LibraryIds(tmdb = tv.id, imdb = tv.externalIds?.imdbId, tvdb = tv.externalIds?.tvdbId),
            folder = group.folder?.let { MediaFileRef(sourceId, it) },
            seasons = seasons,
            source = source,
            updatedAt = now(),
        )
        saveShow(show, group, counts)
        if (options.writeNfo && fs.supportsWrite && group.folder != null && source != MetadataSource.Nfo) writeShowNfos(show, group, nfo)
    }

    private suspend fun seasonOf(client: TmdbClient, tvId: Int, number: Int): TmdbSeason? {
        seasonCache[tvId to number]?.let { return it.season }
        val season = try {
            client.season(tvId, number)
        } catch (e: MediaException) {
            if (e.kind == MediaErrorKind.NotFound) null else throw e
        }
        seasonCache[tvId to number] = SeasonSlot(season)
        return season
    }

    /**
     * (季, 集) → 文件。没写季号的：只有一季时就是第 1 季；集号超过第 1 季集数而各季合计够的，
     * 按绝对集号换算（动画常见：TMDB 分季、字幕组连续编号）。
     */
    private fun episodeFiles(group: Group.Show, tv: TmdbTv?): Map<Pair<Int, Int>, List<Item>> {
        val regular = tv?.seasons.orEmpty().filter { it.seasonNumber >= 1 }.sortedBy { it.seasonNumber }
        val result = LinkedHashMap<Pair<Int, Int>, MutableList<Item>>()
        for (item in group.items) {
            val episode = item.parsed.episode ?: continue
            var season = item.parsed.season ?: 1
            var number = episode
            if (item.parsed.season == null) {
                val first = regular.firstOrNull()
                if (first != null && episode > first.episodeCount && first.episodeCount > 0 && regular.sumOf { it.episodeCount } >= episode) {
                    var rest = episode
                    for (s in regular) {
                        if (rest <= s.episodeCount) {
                            season = s.seasonNumber
                            number = rest
                            break
                        }
                        rest -= s.episodeCount
                    }
                }
            }
            result.getOrPut(season to number) { mutableListOf() } += item
        }
        return result
    }

    private suspend fun episodeNfo(item: Item, key: Pair<Int, Int>): NfoData? {
        if (!options.useNfo) return null
        val entry = MediaFiles.findNfo(item.entry, listing(MediaPaths.parent(item.entry.path))) ?: return null
        val all = readNfo(entry).filter { it.kind == NfoKind.Episode && it.hasMetadata }
        return all.firstOrNull { it.season == key.first && it.episode == key.second } ?: all.singleOrNull()?.takeUnless { isStale(it, item.entry) }
    }

    private suspend fun episodeFrom(key: Pair<Int, Int>, items: List<Item>, nfo: NfoData?, meta: TmdbEpisode?, client: TmdbClient?): LibraryEpisode {
        val first = items.first()
        val still = MediaFiles.findArtwork(first.entry, listing(MediaPaths.parent(first.entry.path))).firstOrNull { it.type == ArtworkType.Thumb || it.type == ArtworkType.Poster }
        val episodeEnd = items.mapNotNull { it.parsed.episodeEnd }.maxOrNull()?.let { it - first.parsed.episode!! + key.second }
        val fileList = items.map { item ->
            val siblings = listing(MediaPaths.parent(item.entry.path))
            LibraryFile(
                ref = ref(item.entry),
                part = item.parsed.part,
                versionLabel = versionLabel(item.parsed),
                resolution = item.parsed.resolution,
                subtitles = MediaFiles.findSubtitles(item.entry, siblings).map { it.entry.path },
                nfoPath = MediaFiles.findNfo(item.entry, siblings)?.path,
            )
        }
        if (nfo != null) {
            return LibraryEpisode(
                season = key.first,
                episode = key.second,
                episodeEnd = episodeEnd,
                title = nfo.title,
                plot = nfo.plot ?: meta?.overview?.takeIf(String::isNotBlank),
                airDate = nfo.aired ?: nfo.premiered ?: meta?.airDate,
                runtimeMinutes = nfo.runtimeMinutes ?: meta?.runtime,
                rating = nfo.defaultRating?.let { it.value * 10.0 / it.max },
                stillUrl = nfo.posterUrl ?: client?.imageUrl(meta?.stillPath, TmdbImageSize.STILL),
                stillFile = still?.entry?.let(::ref),
                tmdbId = meta?.id,
                directors = nfo.directors,
                writers = nfo.writers,
                files = fileList,
                source = MetadataSource.Nfo,
            )
        }
        return LibraryEpisode(
            season = key.first,
            episode = key.second,
            episodeEnd = episodeEnd,
            title = meta?.name?.takeUnless { TmdbClient.isPlaceholderEpisodeName(it) } ?: first.parsed.episodeTitle ?: meta?.name,
            plot = meta?.overview?.takeIf(String::isNotBlank),
            airDate = meta?.airDate?.takeIf(String::isNotBlank),
            runtimeMinutes = meta?.runtime?.takeIf { it > 0 },
            rating = meta?.voteAverage?.takeIf { it > 0 },
            stillUrl = client?.imageUrl(meta?.stillPath, TmdbImageSize.STILL),
            stillFile = still?.entry?.let(::ref),
            tmdbId = meta?.id,
            directors = meta?.crew.orEmpty().filter { it.job == "Director" }.map { it.name },
            writers = meta?.crew.orEmpty().filter { it.department == "Writing" }.map { it.name }.distinct(),
            guestStars = meta?.guestStars.orEmpty().sortedBy { it.order }.take(10).map {
                LibraryPerson(it.name, it.character, client?.imageUrl(it.profilePath, TmdbImageSize.PROFILE), it.order, it.id)
            },
            files = fileList,
            source = if (meta != null) MetadataSource.Tmdb else MetadataSource.FileName,
        )
    }

    private suspend fun saveNfoShow(nfo: NfoData, group: Group.Show, counts: Counts) {
        val client = tmdb
        val tmdbId = nfo.tmdbId
        val tv = if (client != null && tmdbId != null) runCatching { tvCache[tmdbId] ?: client.tv(tmdbId).also { tvCache[tmdbId] = it } }.getOrNull() else null
        val episodes = episodeFiles(group, tv)
        val seasons = episodes.keys.map { it.first }.distinct().sorted().map { number ->
            val season = if (client != null && tmdbId != null) runCatching { seasonOf(client, tmdbId, number) }.getOrNull() else null
            val eps = episodes.filterKeys { it.first == number }.map { (key, items) ->
                episodeFrom(key, items, episodeNfo(items.first(), key), season?.episodes?.firstOrNull { it.episodeNumber == key.second }, client)
            }.sortedBy { it.episode }
            LibrarySeason(
                number = number,
                title = season?.name,
                plot = season?.overview?.takeIf(String::isNotBlank),
                airDate = season?.airDate,
                posterUrl = nfo.thumbs.firstOrNull { it.season == number }?.url ?: client?.imageUrl(season?.posterPath, TmdbImageSize.POSTER),
                posterFile = seasonPosterFile(group.folder, number),
                totalEpisodes = tv?.seasons?.firstOrNull { it.seasonNumber == number }?.episodeCount,
                episodes = eps,
            )
        }
        val show = LibraryShow(
            id = tmdbId?.let { "tmdb-tv-$it" } ?: nfo.tvdbId?.let { "tvdb-$it" } ?: pathId("show", group.folder ?: group.items.first().entry.path),
            title = nfo.title ?: group.title,
            originalTitle = nfo.originalTitle?.takeIf { it != nfo.title },
            sortTitle = nfo.sortTitle,
            year = nfo.year,
            firstAirDate = nfo.premiered,
            status = nfo.status,
            plot = nfo.plot ?: nfo.outline,
            rating = nfo.defaultRating?.let { it.value * 10.0 / it.max },
            voteCount = nfo.defaultRating?.votes,
            contentRating = nfo.mpaa,
            genres = nfo.genres,
            studios = nfo.studios,
            countries = nfo.countries,
            cast = nfo.actors.mapIndexed { i, a -> LibraryPerson(a.name, a.role, a.thumb, a.order ?: i, a.tmdbId) },
            artwork = showArtwork(group.folder).orElse(LibraryArtwork(posterUrl = nfo.posterUrl, backdropUrl = nfo.fanart.firstOrNull())),
            ids = LibraryIds(tmdb = tmdbId, imdb = nfo.imdbId, tvdb = nfo.tvdbId),
            folder = group.folder?.let { MediaFileRef(sourceId, it) },
            seasons = seasons,
            source = MetadataSource.Nfo,
            updatedAt = now(),
        )
        saveShow(show, group, counts)
    }

    private suspend fun saveFileNameShow(group: Group.Show, counts: Counts) {
        val episodes = episodeFiles(group, null)
        val seasons = episodes.keys.map { it.first }.distinct().sorted().map { number ->
            LibrarySeason(
                number = number,
                posterFile = seasonPosterFile(group.folder, number),
                episodes = episodes.filterKeys { it.first == number }.map { (key, items) -> episodeFrom(key, items, episodeNfo(items.first(), key), null, null) }.sortedBy { it.episode },
            )
        }
        val query = showQuery(group)
        val show = LibraryShow(
            id = pathId("show", group.folder ?: ("title:" + TmdbMatcher.normalize(group.title))),
            title = group.title,
            originalTitle = query.originalTitle,
            year = query.year,
            artwork = showArtwork(group.folder),
            folder = group.folder?.let { MediaFileRef(sourceId, it) },
            seasons = seasons,
            source = MetadataSource.FileName,
            updatedAt = now(),
        )
        saveShow(show, group, counts)
    }

    private suspend fun saveShow(show: LibraryShow, group: Group.Show, counts: Counts) {
        val marked = show.copy(genres = addAnimation(show.genres))
        store.saveShow(enricher?.show(marked) ?: marked)
        store.removeUnmatched(unmatchedId(group.folder ?: group.items.first().entry.path))
        counts.shows.incrementAndGet()
        counts.episodes.addAndGet(show.episodeCount)
    }

    private suspend fun showArtwork(folder: String?): LibraryArtwork = if (folder == null) LibraryArtwork() else artworkFrom(MediaFiles.findFolderArtwork(listing(folder)))

    private suspend fun seasonPosterFile(folder: String?, season: Int): MediaFileRef? {
        if (folder == null) return null
        val name = if (season == 0) "season-specials" else "season%02d".format(season)
        return listing(folder).firstOrNull { !it.isDirectory && MediaPaths.baseName(it.name).lowercase().let { b -> b == name || b == "$name-poster" } }?.let(::ref)
    }

    private suspend fun writeShowNfos(show: LibraryShow, group: Group.Show, existing: NfoData?) {
        val folder = group.folder ?: return
        val showListing = listing(folder)
        val nfoEntry = MediaFiles.findTvShowNfo(showListing)
        if (existing == null || !existing.hasMetadata) {
            val data = NfoData(
                kind = NfoKind.TvShow,
                title = show.title,
                originalTitle = show.originalTitle,
                year = show.year,
                premiered = show.firstAirDate,
                plot = show.plot,
                mpaa = show.contentRating,
                status = show.status,
                ratings = listOfNotNull(show.rating?.let { NfoRating("themoviedb", it, show.voteCount, 10, true) }),
                genres = show.genres,
                studios = show.studios,
                countries = show.countries,
                actors = show.cast.map { NfoActor(it.name, it.role, it.order, it.profileUrl, it.tmdbId) },
                uniqueIds = listOfNotNull(show.ids.tmdb?.let { "tmdb" to it.toString() }, show.ids.imdb?.let { "imdb" to it }, show.ids.tvdb?.let { "tvdb" to it.toString() }).toMap(),
                thumbs = listOfNotNull(show.artwork.posterUrl?.let { NfoArtwork(it, "poster") }, show.artwork.logoUrl?.let { NfoArtwork(it, "clearlogo") }) +
                    show.seasons.mapNotNull { s -> s.posterUrl?.let { NfoArtwork(it, "poster", s.number) } },
                fanart = listOfNotNull(show.artwork.backdropUrl),
                stamp = NfoStamp("tmdb", Instant.ofEpochMilli(now()).toString()),
            )
            writeNfo(nfoEntry?.path ?: MediaPaths.join(folder, "tvshow.nfo"), data, nfoEntry)
        }
        for (season in show.seasons) for (ep in season.episodes) {
            if (ep.source != MetadataSource.Tmdb) continue
            for (file in ep.files) {
                val siblings = listing(MediaPaths.parent(file.ref.path))
                val video = siblings.firstOrNull { it.path == file.ref.path } ?: continue
                val existingEntry = MediaFiles.findNfo(video, siblings)?.takeIf { MediaPaths.baseName(it.name).equals(MediaPaths.baseName(video.name), true) }
                val data = NfoData(
                    kind = NfoKind.Episode,
                    title = ep.title,
                    showTitle = show.title,
                    season = ep.season,
                    episode = ep.episode,
                    plot = ep.plot,
                    aired = ep.airDate,
                    runtimeMinutes = ep.runtimeMinutes,
                    ratings = listOfNotNull(ep.rating?.let { NfoRating("themoviedb", it, null, 10, true) }),
                    directors = ep.directors,
                    writers = ep.writers,
                    uniqueIds = listOfNotNull(ep.tmdbId?.let { "tmdb" to it.toString() }).toMap(),
                    thumbs = listOfNotNull(ep.stillUrl?.let { NfoArtwork(it) }),
                    stamp = stamp(video),
                )
                writeNfo(existingEntry?.path ?: MediaPaths.join(MediaPaths.parent(video.path), MediaPaths.baseName(video.name) + ".nfo"), data, existingEntry)
            }
        }
    }

    // ============================================================================================ 公共

    private class Counts {
        val movies = AtomicInteger()
        val shows = AtomicInteger()
        val episodes = AtomicInteger()
        val unmatched = AtomicInteger()
    }

    private suspend fun saveUnmatched(items: List<Item>, folder: String?, kind: MediaGuess, reason: String, candidates: List<MatchCandidate>, counts: Counts) {
        val first = items.first()
        val group = if (kind == MediaGuess.Movie) Group.Movie(items, MediaPaths.parent(first.entry.path)) else Group.Show(items, folder, first.parsed.title)
        store.saveUnmatched(
            UnmatchedItem(
                id = unmatchedId(folder ?: first.entry.path),
                sourceId = sourceId,
                kind = kind,
                files = files(group),
                folder = folder,
                parsedTitle = first.parsed.title,
                parsedOriginalTitle = first.parsed.originalTitle,
                parsedYear = first.parsed.year,
                reason = reason,
                candidates = candidates,
                updatedAt = now(),
            ),
        )
        counts.unmatched.incrementAndGet()
    }

    /** NFO / 路径里的外部 id → TMDB id（IMDb / TVDB 经 `/find` 换算）。 */
    private suspend fun idFromLinks(links: List<ExternalLink>, type: TmdbType): Int? {
        val client = tmdb ?: return null
        links.firstOrNull { it.provider == ExternalProvider.Tmdb && (it.type == null || it.type == type) }?.id?.toIntOrNull()?.let { return it }
        for (link in links) {
            if (link.provider != ExternalProvider.Imdb && link.provider != ExternalProvider.Tvdb) continue
            val found = try {
                if (link.provider == ExternalProvider.Imdb) client.findByImdb(link.id) else client.findByTvdb(link.id.toInt())
            } catch (e: MediaException) {
                if (e.kind == MediaErrorKind.NotFound) continue else throw e
            }
            (if (type == TmdbType.Movie) found.movieResults else found.tvResults).firstOrNull()?.let { return it.id }
        }
        return null
    }

    /** 文件名与上级目录名里的 `[tmdbid-603]`、`{imdb-tt0133093}` 等（Jellyfin / Emby 的命名约定）。 */
    private fun linksInPath(item: Item): List<ExternalLink> {
        val names = MediaPaths.segments(item.entry.path).drop(MediaPaths.segments(item.root).size)
        return names.reversed().flatMap { name -> ID_TAG.findAll(name).flatMap { ExternalLinks.parseAll(it.value) } }
    }

    private suspend fun readNfo(entry: MediaEntry): List<NfoData> = try {
        Nfo.read(fs.readBytes(entry.path, MAX_NFO_BYTES))
    } catch (e: MediaException) {
        emptyList()
    }

    /** myBox 写的 NFO 但文件已经换了（大小不同）：作废，重新识别。 */
    private fun isStale(nfo: NfoData, video: MediaEntry): Boolean {
        val size = nfo.stamp?.fileSize ?: return false
        return video.size >= 0 && size != video.size
    }

    private fun stamp(video: MediaEntry) = NfoStamp("tmdb", Instant.ofEpochMilli(now()).toString(), video.size.takeIf { it >= 0 }, video.modified)

    private val nfoLock = Mutex()

    private suspend fun writeNfo(path: String, data: NfoData, existing: MediaEntry?) {
        nfoLock.withLock {
            try {
                val old = existing?.let { fs.readBytes(it.path, MAX_NFO_BYTES) }
                val bytes = Nfo.write(data, old) ?: return
                fs.writeBytes(path, bytes)
            } catch (e: MediaException) {
                // 写 NFO 失败不影响入库（只读共享、权限不够都很常见）
            }
        }
    }

    private fun ref(entry: MediaEntry) = MediaFileRef(sourceId, entry.path, entry.size, entry.modified)

    private fun versionLabel(parsed: ParsedName): String? =
        listOfNotNull(parsed.resolution, parsed.hdr, parsed.source, parsed.videoCodec).joinToString(" ").takeIf(String::isNotEmpty)

    private fun pathId(prefix: String, path: String) = "$prefix-" + sha1("$sourceId:$path").take(16)

    private fun unmatchedId(path: String) = "unmatched-" + sha1("$sourceId:$path").take(16)

    companion object {
        private const val MAX_CAST = 20
        private const val MAX_NFO_BYTES = 2L * 1024 * 1024

        /** 文件指纹取开头 / 结尾各 64 KB（S21）。 */
        private const val HASH_WINDOW = 64 * 1024
        private val TRAILING_NUMBER = Regex("""^(.*?\D)[\s._-]*(\d{1,3})$""")
        private val ID_TAG = Regex("""[\[{(](?:tmdb|tmdbid|imdb|imdbid|tvdb|tvdbid)[-=:\s][^\]})]+[\]})]""", RegexOption.IGNORE_CASE)

        private fun sha1(text: String): String =
            MessageDigest.getInstance("SHA-1").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

        private fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
