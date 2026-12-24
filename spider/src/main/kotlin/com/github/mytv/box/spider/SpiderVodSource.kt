package com.github.mytv.box.spider

import com.github.catvod.crawler.Spider
import com.github.mytv.box.tvbox.PlayTarget
import com.github.mytv.box.tvbox.Site
import com.github.mytv.box.tvbox.SourceEnv
import com.github.mytv.box.tvbox.SUB_TYPE_FILTER_KEY
import com.github.mytv.box.tvbox.TvBoxException
import com.github.mytv.box.tvbox.VodDetail
import com.github.mytv.box.tvbox.VodHome
import com.github.mytv.box.tvbox.VodItem
import com.github.mytv.box.tvbox.VodPage
import com.github.mytv.box.tvbox.VodSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/**
 * type 3 爬虫站点（jar / JS / drpy2 / Python）的 [VodSource]。
 *
 * - 爬虫实例懒加载：第一次调用时在 IO 线程下载 / 编译 / init（最长 [LOAD_TIMEOUT_MS]，
 *   Python 运行时的首次下载另算 [PREPARE_TIMEOUT_MS]），之后复用；
 * - 每次调用都在 IO 线程执行并受站点超时约束（`timeout` 钳制到 5..60 秒，未配置 30 秒）；超时立即返回错误，
 *   仍在跑的那次调用（JS 专属线程 / Python / 阻塞网络读）在后台自然结束；
 * - 首页 `homeContent(true)` + `homeVideoContent()`，后者非空时覆盖推荐列表（§4.3.4）；
 * - 文件夹卡片（`vod_tag = folder`）点击时由调用方以 `category(typeId = vodId)` 进入下一级；
 * - [close] 销毁爬虫实例（JS 上下文 / Python 对象 / jar 实例）。
 */
class SpiderVodSource internal constructor(
    override val site: Site,
    val kind: SpiderKind,
    private val env: SourceEnv,
    private val registry: SpiderRegistry,
) : VodSource {

    private val mutex = Mutex()

    @Volatile
    private var spider: Spider? = null
    private val callTimeoutMs = SpiderSpecs.timeoutMillis(site)
    private val siteHeaders: Map<String, String> by lazy { SpiderSpecs.siteHeaders(site) }

    /**
     * 设计稿 S03：`homeContent` 与 `homeVideoContent` 并发请求。
     * 两个调用各自受站点超时约束；推荐失败不影响分类（[homeVideoContent] 的异常吞掉，只留空）。
     */
    override suspend fun home(): VodHome = coroutineScope {
        val s = spider()
        val home = async { onSpider(s, "首页") { it.homeContent(true) } }
        val video = async {
            try {
                onSpider(s, "推荐") { it.homeVideoContent() }
            } catch (e: InterruptedException) {
                throw e
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                null // 推荐失败不影响分类
            }
        }
        SpiderResultParser.home(home.await(), video.await(), site.categories)
    }

    override suspend fun category(typeId: String, page: Int, filters: Map<String, String>): VodPage = call("分类") { s ->
        val pg = page.coerceAtLeast(1)
        // 「分类」组的值是二级分类的 type_id：换作 tid，不混进 extend
        val requestType = filters[SUB_TYPE_FILTER_KEY]?.trim()?.takeIf(String::isNotEmpty) ?: typeId
        val extend = HashMap(filters).apply { remove(SUB_TYPE_FILTER_KEY) }
        SpiderResultParser.page(s.categoryContent(requestType, pg.toString(), true, extend), pg)
    }

    override suspend fun detail(vodId: String): VodDetail? = call("详情") { s ->
        SpiderResultParser.detail(s.detailContent(listOf(vodId)), vodId)
    }

    override suspend fun search(keyword: String, quick: Boolean): List<VodItem> = search(keyword, quick, 1).items

    /** 分页搜索：第 1 页调两参 `searchContent`，其余页调三参（§4.3.4）。 */
    suspend fun search(keyword: String, quick: Boolean, page: Int): VodPage = call("搜索") { s ->
        val pg = page.coerceAtLeast(1)
        val json = if (pg == 1) s.searchContent(keyword, quick) else s.searchContent(keyword, quick, pg.toString())
        SpiderResultParser.page(json, pg)
    }

    override suspend fun play(flag: String, episodeUrl: String, vipFlags: List<String>): PlayTarget = call("播放") { s ->
        val json = s.playerContent(flag, episodeUrl, vipFlags)
        val target = SpiderResultParser.play(json, flag, episodeUrl, vipFlags, site.playUrl, siteHeaders)
        if (target.url.isEmpty() && !target.needsParse) {
            throw TvBoxException("「${site.name}」" + (target.message ?: "没有返回播放地址"))
        }
        target
    }

    override suspend fun action(action: String): String? = call("动作") { s -> SpiderResultParser.action(s.action(action)) }

    /** type 3 直播（`lives[]` 里 `api` 指向爬虫时）：返回 TXT / M3U 文本或 JSON 频道数组（§4.3.5）。 */
    suspend fun live(url: String): String = call("直播") { s -> s.liveContent(url).orEmpty() }

    /** 爬虫自定义嗅探：是否手动判断视频（`manualVideoCheck`）。 */
    suspend fun manualVideoCheck(): Boolean = call("嗅探") { s -> s.manualVideoCheck() }

    /** 爬虫自定义嗅探：该地址是否为视频（`isVideoFormat`）。 */
    suspend fun isVideoFormat(url: String): Boolean = call("嗅探") { s -> s.isVideoFormat(url) }

    override fun close() {
        val s = spider ?: return
        spider = null
        registry.release(site, env, kind, s)
    }

    // ------------------------------------------------------------------------------------------

    private suspend fun spider(): Spider {
        spider?.let { return it }
        return mutex.withLock {
            spider ?: try {
                prepareRuntime()
                detached(LOAD_TIMEOUT_MS, interrupt = false, onAbandoned = { s -> registry.release(site, env, kind, s) }) {
                    registry.create(site, env, kind)
                }
            } catch (e: TimeoutCancellationException) {
                throw TvBoxException("「${site.name}」爬虫加载超时", e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: TvBoxException) {
                throw TvBoxException("「${site.name}」${e.message}", e.cause ?: e)
            } catch (t: Throwable) {
                throw TvBoxException("「${site.name}」爬虫加载失败：${t.message ?: t.javaClass.simpleName}", t)
            }.also { spider = it }
        }
    }

    override suspend fun prepare() {
        if (kind == SpiderKind.PY) spider()
    }

    /** Python 运行时第一次要下载十几 MB：单独计时，超时后下载仍在后台继续，重试时接着用。 */
    private suspend fun prepareRuntime() {
        if (kind != SpiderKind.PY) return
        try {
            detached(PREPARE_TIMEOUT_MS, interrupt = false) { registry.prepare(kind) }
        } catch (e: TimeoutCancellationException) {
            throw TvBoxException("Python 运行时还没下载完，下载会在后台继续，请稍后重试", e)
        }
    }

    private suspend fun <T> call(what: String, block: (Spider) -> T): T = onSpider(spider(), what, block)

    /** 在已经拿到的实例上执行一次阻塞调用（首页的两次请求可以并发复用）。 */
    private suspend fun <T> onSpider(s: Spider, what: String, block: (Spider) -> T): T = try {
        detached(callTimeoutMs, interrupt = true) { block(s) }
    } catch (e: TimeoutCancellationException) {
        throw TvBoxException("「${site.name}」${what}超时", e)
    } catch (e: CancellationException) {
        throw e
    } catch (e: TvBoxException) {
        throw e
    } catch (t: Throwable) {
        // 坏 jar 常见 NoClassDefFoundError / NoSuchMethodError / UnsatisfiedLinkError；单个站点失败不能拖垮整个 App
        throw TvBoxException("「${site.name}」${what}失败：${t.message ?: t.javaClass.simpleName}", t)
    }

    /**
     * 在独立的 IO 协程里跑阻塞调用，超时（或调用方取消）后**不等它结束**就返回——
     * 爬虫里的原生调用（Python、无视中断的网络读）不响应中断，`runInterruptible` 会一直卡到它返回。
     * [interrupt] = true 时顺带中断执行线程；加载类任务不中断，完成后交给 [onAbandoned] 回收。
     */
    private suspend fun <T> detached(timeoutMs: Long, interrupt: Boolean, onAbandoned: (T) -> Unit = {}, block: () -> T): T {
        val job = WORKERS.async { if (interrupt) runInterruptible { block() } else block() }
        try {
            return withTimeout(timeoutMs) { job.await() }
        } catch (e: CancellationException) {
            if (interrupt) {
                job.cancel()
            } else {
                job.invokeOnCompletion { cause ->
                    @OptIn(ExperimentalCoroutinesApi::class)
                    if (cause == null) runCatching { onAbandoned(job.getCompleted()) }
                }
            }
            throw e
        }
    }

    companion object {
        /** 首次加载（下载 jar / JS 库、编译、init）的上限。 */
        const val LOAD_TIMEOUT_MS = 90_000L

        /** 首次下载 Python 运行时的上限。 */
        const val PREPARE_TIMEOUT_MS = 300_000L

        /** 爬虫阻塞调用的执行域：与调用方的协程解耦，超时后调用方立即返回。 */
        private val WORKERS = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
