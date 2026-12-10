package com.github.mytv.box.vod.catalog

import android.content.Context
import com.github.mytv.box.data.DiscoverProvider
import com.github.mytv.box.data.DiscoverPrefs
import com.github.mytv.box.library.MediaSettings
import com.github.mytv.box.media.scrape.TmdbClient
import com.github.mytv.box.media.scrape.TmdbImageSize
import com.github.mytv.box.media.scrape.TmdbSearchItem
import com.github.mytv.box.media.scrape.TmdbType
import com.github.mytv.box.tvbox.VodItem
import com.github.mytv.box.vod.DoubanHot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File

/**
 * 发现页目录（S24）。只取元数据，不提供播放地址；TMDB 复用 S21 的 [TmdbClient]（凭据、语言、反代、
 * 限速与冷却都在那里），豆瓣复用 [DoubanHot] 的抓取与解析（额外加了全局 3 秒闸门）。
 *
 * 每一行独立缓存、独立超时、独立失败：一行的错误只隐藏这一行，不阻断其它内容区。
 * 缓存是整个页面的一份快照，但每行带自己的抓取时间，过期的是哪行就只重取哪行。
 */
class CatalogRepository(
    context: Context,
    private val okHttp: OkHttpClient,
    private val mediaSettings: MediaSettings,
) {
    private val cache = DiscoverCache(File(context.cacheDir, "discover/snapshot.json"))

    @Volatile
    private var memory: DiscoverSnapshot? = null

    /** 首页目录频道的豆瓣榜单（设计稿 S03）：每个「类型 + 标签」一行，和发现页快照分开存。 */
    private val boardCache = DiscoverCache(File(context.cacheDir, "discover/boards.json"))
    private val boardLock = Mutex()

    @Volatile
    private var boardMemory: Map<String, CatalogSection>? = null

    suspend fun cached(): DiscoverSnapshot? = withContext(Dispatchers.IO) {
        memory ?: cache.read()?.also { memory = it }
    }

    /**
     * 刷新快照。先返回缓存由调用方处理；这里只做「过期的行重取」，每完成一行就回调一次。
     * [force] 时忽略 TTL（下拉刷新、点重试）。
     */
    suspend fun refresh(
        prefs: DiscoverPrefs,
        existing: DiscoverSnapshot?,
        force: Boolean,
        onSection: (CatalogSection) -> Unit,
    ): DiscoverSnapshot = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val old = existing ?: cached()
        val oldById = old?.sections?.associateBy { it.id }.orEmpty()
        val tmdbResult = if (DiscoverProvider.Tmdb in prefs.providers) attempt { tmdbClient() } else Result.failure(CatalogException("TMDB 已关闭"))
        val tmdb = tmdbResult.getOrNull()
        val tmdbError = tmdbResult.exceptionOrNull()?.message ?: "TMDB 不可用"

        coroutineScope {
            val doubanMovie = if (DiscoverProvider.Douban in prefs.providers) async { attempt { DoubanHot.fetch(okHttp, "movie") } } else null
            val doubanTv = if (DiscoverProvider.Douban in prefs.providers) async { attempt { DoubanHot.fetch(okHttp, "tv") } } else null
            // 精选与豆瓣热榜取到的就是「热门」榜单：顺手存成首页的热门电影 / 热门剧集频道，不再多请求一次豆瓣
            launch { doubanMovie?.await()?.getOrNull()?.let { seedBoard("movie", HOT_TAG, it) } }
            launch { doubanTv?.await()?.getOrNull()?.let { seedBoard("tv", HOT_TAG, it) } }
            val specs = specs(tmdb, tmdbError, doubanMovie, doubanTv)

            val done = LinkedHashMap<String, CatalogSection>()
            val channel = Channel<CatalogSection>(Channel.UNLIMITED)
            specs.forEach { spec ->
                launch {
                    val prev = oldById[spec.id]
                    val fresh = prev != null && prev.fetchedAt > 0 && !force && now - prev.fetchedAt < spec.ttl
                    val section = if (fresh) {
                        prev!!
                    } else {
                        try {
                            spec.load()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            // 有旧快照就保留条目，只把错误写上去；没有才给出空行
                            prev?.takeIf { it.hasContent }?.copy(error = e.message ?: "加载失败")
                                ?: CatalogSection(
                                    id = spec.id, title = spec.title, subtitle = spec.subtitle,
                                    layout = spec.layout, fetchedAt = 0, error = e.message ?: "加载失败",
                                )
                        }
                    }
                    channel.send(section)
                }
            }
            repeat(specs.size) {
                val section = channel.receive()
                done[section.id] = section
                onSection(section)
            }
            channel.close()

            // 首页顶部的「X 小时前的数据」按最旧的一行算：只要有一行是旧快照，就不能说整页都是新的。
            val savedAt = specs.mapNotNull { done[it.id]?.fetchedAt?.takeIf { t -> t > 0 } }.minOrNull() ?: now
            val snapshot = DiscoverSnapshot(specs.mapNotNull { done[it.id] }, savedAt = savedAt)
            memory = snapshot
            cache.write(snapshot)
            snapshot
        }
    }

    /** 豆瓣榜单的上次快照：首页目录频道先出它，再按 TTL 刷新（设计稿 S03「先本地后网络」）。 */
    suspend fun cachedBoard(type: String, tag: String): CatalogSection? = boards()[boardId(type, tag)]

    /**
     * 一个豆瓣榜单（设计稿 S03 热门电影 / 热门剧集 / 综艺 / 动漫频道与它们的二级标签）。
     * 一小时内的快照直接返回；失败时有旧快照就带着错误返回旧条目，从未成功过才抛出，由频道决定隐藏。
     */
    suspend fun board(type: String, tag: String, force: Boolean = false): CatalogSection {
        val id = boardId(type, tag)
        val prev = boards()[id]
        val now = System.currentTimeMillis()
        if (!force && prev != null && prev.hasContent && now - prev.fetchedAt < BOARD_TTL) return prev
        val items = try {
            DoubanHot.fetch(okHttp, type, tag).mapNotNull { it.toCatalogItem(type) }.distinctBy { it.id }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            prev?.takeIf { it.hasContent }?.let { return it.copy(error = e.message ?: "加载失败") }
            throw CatalogException(e.message ?: "豆瓣榜单取不到")
        }
        if (items.isEmpty()) {
            prev?.takeIf { it.hasContent }?.let { return it.copy(error = "豆瓣没有返回内容") }
            throw CatalogException("豆瓣没有返回内容")
        }
        return boardSection(type, tag, items, now).also { storeBoard(it) }
    }

    private fun boardSection(type: String, tag: String, items: List<CatalogItem>, now: Long) = CatalogSection(
        id = boardId(type, tag), title = tag, subtitle = "豆瓣",
        layout = CatalogLayout.Portrait, items = items, fetchedAt = now,
    )

    private suspend fun seedBoard(type: String, tag: String, list: List<VodItem>) {
        val items = list.mapNotNull { it.toCatalogItem(type) }.distinctBy { it.id }
        if (items.isNotEmpty()) storeBoard(boardSection(type, tag, items, System.currentTimeMillis()))
    }

    private suspend fun boards(): Map<String, CatalogSection> = boardMemory ?: withContext(Dispatchers.IO) {
        boardCache.read()?.sections?.associateBy { it.id }.orEmpty()
    }.also { if (boardMemory == null) boardMemory = it }

    private suspend fun storeBoard(section: CatalogSection) = boardLock.withLock {
        val map = boards() + (section.id to section)
        boardMemory = map
        withContext(Dispatchers.IO) { boardCache.write(DiscoverSnapshot(map.values.toList(), savedAt = System.currentTimeMillis())) }
    }

    /** 精选 Hero 的中文简介：豆瓣榜单接口不带简介，按片名 + 年份单独取（失败返回 null）。 */
    suspend fun intro(item: CatalogItem): String? =
        if (item.provider == "douban") DoubanIntro.find(okHttp, item.title, item.year) else null

    /** 目录搜索（S24 顶栏搜索）：只搜 TMDB 元数据，不触碰用户站点。豆瓣没有公开搜索接口。 */
    suspend fun searchCatalog(query: String): List<CatalogItem> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) return@withContext emptyList()
        val client = tmdbClient()
        client.searchMulti(q).results.mapNotNull { it.toCatalogItem(client) }.take(30)
    }

    // ------------------------------------------------------------------ 内容区

    private fun specs(
        tmdb: TmdbClient?,
        tmdbError: String,
        doubanMovie: Deferred<Result<List<VodItem>>>?,
        doubanTv: Deferred<Result<List<VodItem>>>?,
    ): List<Spec> = listOf(
        Spec("featured", "精选推荐", "本周精选", CatalogLayout.Hero, ttl = minutes(30)) {
            val douban = doubanMovie?.await()?.getOrNull().orEmpty().mapNotNull { it.toCatalogItem("movie") }
            if (douban.isNotEmpty()) {
                CatalogSection(
                    "featured", "精选推荐", "本周精选 · 豆瓣电影榜", CatalogLayout.Hero,
                    items = douban.distinctBy { it.title }.take(8), fetchedAt = System.currentTimeMillis(),
                )
            } else {
                val client = tmdb ?: throw CatalogException(combinedError(tmdbError, doubanMovie))
                val page = client.trending(TmdbType.Movie, "week")
                val items = page.results.mapNotNull { it.toCatalogItem(client) }.take(8)
                if (items.isEmpty()) throw CatalogException("这一周没有取到精选")
                CatalogSection(
                    "featured", "精选推荐", "本周精选 · TMDB 趋势", CatalogLayout.Hero,
                    items = items, fetchedAt = System.currentTimeMillis(),
                )
            }
        },
        Spec("airing", "本周播出", "本周播出", CatalogLayout.Airing, ttl = hours(12)) {
            val client = tmdb ?: throw CatalogException(tmdbError)
            val page = client.onTheAir()
            val items = coroutineScope {
                page.results.take(8).map { item ->
                    async {
                        val detail = attempt { client.tvSummary(item.id) }.getOrNull()
                        val next = detail?.nextEpisodeToAir
                        val airDate = next?.airDate ?: detail?.lastEpisodeToAir?.airDate
                        item.toCatalogItem(client)?.copy(
                            title = detail?.name?.takeIf { it.isNotBlank() } ?: item.displayTitle,
                            overview = detail?.overview?.takeIf { it.isNotBlank() } ?: item.overview,
                            genres = detail?.genres?.map { it.name }.orEmpty(),
                            rating = detail?.voteAverage?.takeIf { it > 0 } ?: item.voteAverage.takeIf { it > 0 },
                            airDate = airDate,
                            episodeLabel = next?.let { "第 ${it.episodeNumber} 集" } ?: "热播中",
                        )
                    }
                }.awaitAll()
            }.filterNotNull()
            if (items.isEmpty()) throw CatalogException("这一周没有播出日期")
            CatalogSection("airing", "本周播出", "本周播出", CatalogLayout.Airing, items = items, fetchedAt = System.currentTimeMillis())
        },
        Spec("douban", "豆瓣热播剧集", "评分来自豆瓣", CatalogLayout.Portrait, ttl = minutes(60)) {
            val result = doubanTv ?: throw CatalogException("豆瓣已关闭")
            val items = result.await().getOrThrow().mapNotNull { it.toCatalogItem("tv") }.take(30)
            if (items.isEmpty()) throw CatalogException("豆瓣没有返回内容")
            CatalogSection("douban", "豆瓣热播剧集", "榜单与评分来自豆瓣", CatalogLayout.Portrait, items = items, fetchedAt = System.currentTimeMillis())
        },
        Spec("trending", "本周趋势", "TMDB 本周趋势", CatalogLayout.Landscape, ttl = hours(6)) {
            val client = tmdb ?: throw CatalogException(tmdbError)
            val page = client.trending(TmdbType.Movie, "week")
            val items = page.results.mapNotNull { it.toCatalogItem(client) }.take(20)
            if (items.isEmpty()) throw CatalogException("这一周没有趋势内容")
            CatalogSection("trending", "本周趋势", "TMDB 本周趋势", CatalogLayout.Landscape, items = items, fetchedAt = System.currentTimeMillis())
        },
        Spec("genres", "按题材逛逛", "海报扇面入口", CatalogLayout.Genre, ttl = hours(24)) {
            val client = tmdb ?: throw CatalogException(tmdbError)
            val labels = mapOf(9648 to "悬疑推理", 878 to "科幻想象", 16 to "动画世界")
            val cards = coroutineScope {
                labels.map { (genreId, label) ->
                    async {
                        attempt {
                            client.discover(TmdbType.Movie, genres = genreId.toString(), voteCountGte = 50)
                        }.getOrNull()?.let { page ->
                            val items = page.results.mapNotNull { it.toCatalogItem(client) }.take(20)
                            if (items.isEmpty()) null else CatalogGenreCard(
                                id = genreId.toString(), name = label, count = page.totalResults,
                                posters = items.take(3).mapNotNull { it.poster }, items = items,
                            )
                        }
                    }
                }.awaitAll()
            }.filterNotNull()
            if (cards.isEmpty()) throw CatalogException("题材目录暂时不可用")
            CatalogSection("genres", "按题材逛逛", "TMDB Discover", CatalogLayout.Genre, genres = cards, fetchedAt = System.currentTimeMillis())
        },
        Spec("top", "高分榜", "TMDB 高分电影", CatalogLayout.Portrait, ttl = hours(6)) {
            val client = tmdb ?: throw CatalogException(tmdbError)
            val page = client.topRated(TmdbType.Movie)
            val items = page.results.mapNotNull { it.toCatalogItem(client) }.take(20)
            if (items.isEmpty()) throw CatalogException("没有取到高分榜")
            CatalogSection("top", "高分榜", "TMDB 高分电影", CatalogLayout.Portrait, items = items, fetchedAt = System.currentTimeMillis())
        },
    )

    // ------------------------------------------------------------------ 映射

    private fun TmdbSearchItem.toCatalogItem(client: TmdbClient): CatalogItem? {
        val title = displayTitle.trim().takeIf { it.isNotEmpty() } ?: return null
        val type = type
        return CatalogItem(
            id = "tmdb:${type.path}:$id",
            mediaType = type.path,
            title = title,
            originalTitle = displayOriginalTitle?.takeIf { it.isNotBlank() && !it.equals(title, true) },
            year = year,
            poster = client.imageUrl(posterPath, TmdbImageSize.POSTER_SMALL),
            backdrop = client.imageUrl(backdropPath, TmdbImageSize.BACKDROP),
            overview = overview?.takeIf { it.isNotBlank() },
            rating = voteAverage.takeIf { it > 0 },
            ratingSource = "TMDB",
            provider = "tmdb",
            airDate = date,
        )
    }

    private fun VodItem.toCatalogItem(mediaType: String): CatalogItem? {
        val title = vodName.trim().takeIf { it.isNotEmpty() } ?: return null
        val score = DOUBAN_SCORE.find(vodRemarks.orEmpty())?.groupValues?.get(1)?.toDoubleOrNull()
        return CatalogItem(
            id = "douban:$mediaType:$title",
            mediaType = mediaType,
            title = title,
            year = vodYear?.toIntOrNull(),
            // 豆瓣图床不带 Referer 会回 418；UA 是 okhttp 时即使带 Referer 也回 403。
            // 后缀由 ImageUrlHeadersInterceptor 剥掉并转成请求头（正常地址里不会有 `@名称=` 段）。
            poster = vodPic?.takeIf { it.startsWith("http") }
                ?.let { if (it.contains("@")) it else "$it@Referer=https://movie.douban.com/@User-Agent=PC_UA" },
            rating = score,
            ratingSource = "豆瓣",
            provider = "douban",
            remark = vodRemarks,
        )
    }

    private suspend fun tmdbClient(): TmdbClient {
        val config = mediaSettings.tmdbConfig(mediaSettings.current())
            ?: throw CatalogException("未设置 TMDB API Key（设置 › 影视库 › 刮削设置）")
        return TmdbClient(config, okHttp)
    }

    private fun combinedError(tmdbError: String, doubanMovie: Deferred<Result<List<VodItem>>>?): String {
        val doubanError = if (doubanMovie == null) "豆瓣已关闭" else "豆瓣没有返回内容"
        return "$doubanError；$tmdbError"
    }

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private class Spec(
        val id: String,
        val title: String,
        val subtitle: String?,
        val layout: CatalogLayout,
        val ttl: Long,
        val load: suspend () -> CatalogSection,
    )

    private companion object {
        const val HOT_TAG = "热门"
        val BOARD_TTL = 60 * 60_000L
        val DOUBAN_SCORE = Regex("""豆瓣\s*([0-9]+(?:\.[0-9]+)?)""")
        fun minutes(n: Int): Long = n * 60_000L
        fun hours(n: Int): Long = n * 60 * 60_000L
    }
}

class CatalogException(message: String) : Exception(message)
