package com.github.mytv.box.harness

import android.content.Context
import android.net.Uri
import android.os.Process as AndroidProcess
import com.github.mytv.box.AppContainer
import com.github.mytv.box.BuildConfig
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.data.db.VodCollect
import com.github.mytv.box.data.db.VodRecord
import com.github.mytv.box.diag.AppLog
import com.github.mytv.box.diag.DiagItem
import com.github.mytv.box.diag.DiagnosticBundle
import com.github.mytv.box.diag.DiagnosticInputs
import com.github.mytv.box.diag.LogcatReader
import com.github.mytv.box.diag.Redactor
import com.github.mytv.box.playback.PlaybackInfo
import com.github.mytv.box.playback.PlaybackPanel
import com.github.mytv.box.ui.feedback.collectDiagnostics
import com.github.mytv.box.ui.player.PlaybackTrace
import com.github.mytv.box.ui.theme.isTelevision
import com.github.mytv.box.vod.SiteKind
import com.github.mytv.box.vod.db.DownloadState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** 白名单页面入口：工具返回 nextAction，由界面按钮执行，模型不能直接触发导航。 */
object HarnessOpenTargets {
    val staticLabels: Map<String, String> = mapOf(
        "home" to "首页",
        "live" to "直播",
        "search" to "搜索",
        "discover" to "发现",
        "library" to "媒体库",
        "mine" to "我的",
        "sources" to "源中心",
        "history" to "观看历史",
        "favorites" to "收藏",
        "follows" to "追更",
        "downloads" to "下载",
        "feedback" to "问题反馈",
        "netdisk" to "网盘与配置中心",
        "conflux" to "扩展",
        "local_data" to "本机数据",
        "harness" to "myHarness",
    )
    val settingsGroups: Map<String, String> = mapOf(
        "sources" to "源与配置",
        "playback" to "播放",
        "videoTags" to "视频标签",
        "parse" to "解析",
        "live" to "直播",
        "subtitle" to "字幕与弹幕",
        "network" to "网络",
        "appearance" to "外观",
        "search" to "搜索",
        "library" to "影视库",
        "data" to "数据",
        "about" to "关于与更新",
    )

    /** 校验并规范化 app.open 目标；返回（规范 target，按钮文案）或 null。 */
    fun canonical(raw: String): Pair<String, String>? {
        val target = raw.trim()
        staticLabels[target]?.let { return target to "打开$it" }
        if (target == "settings") return target to "打开设置"
        if (target.startsWith("settings:")) {
            val group = target.removePrefix("settings:")
            settingsGroups[group]?.let { return target to "打开设置 › $it" }
        }
        if (target.startsWith("vod|")) {
            val parts = target.split("|", limit = 4)
            if (parts.size == 4 && parts[1].isNotBlank() && parts[2].isNotBlank()) {
                val name = parts[3].replace(Regex("[\\r\\n\\t]+"), " ").trim().take(40).ifBlank { "影片" }
                return "vod|${parts[1]}|${parts[2]}|$name" to "查看《$name》"
            }
        }
        return null
    }
}

private fun stringListSchema(description: String, minItems: Int? = null, maxItems: Int? = null): JsonElement = buildJsonObject {
    put("type", "array")
    put("description", description)
    putJsonObject("items") { put("type", "string") }
    if (minItems != null) put("minItems", minItems)
    if (maxItems != null) put("maxItems", maxItems)
}

private fun objectArraySchema(description: String, itemSchema: JsonObject, minItems: Int? = null, maxItems: Int? = null): JsonElement = buildJsonObject {
    put("type", "array")
    put("description", description)
    put("items", itemSchema)
    if (minItems != null) put("minItems", minItems)
    if (maxItems != null) put("maxItems", maxItems)
}

private fun JsonObject.strings(key: String): List<String> =
    (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }.orEmpty()

private fun JsonObject.objects(key: String): List<JsonObject> =
    (this[key] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

private fun redact(text: String?): String? = text?.let { Redactor.redact(it).replace(Regex("\\s+"), " ").take(300) }

private fun hostOnly(url: String?): String? {
    if (url.isNullOrBlank()) return null
    return runCatching { Uri.parse(url).host }.getOrNull()?.takeIf { it.isNotBlank() }
}

private fun encodeObject(build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): JsonObject = buildJsonObject { build() }

private fun epochText(ms: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(Date(ms))

/**
 * Android 侧工具实现。所有工具都只接受 schema 校验后的参数；个人记录类工具要求显式范围并限制返回条数，
 * 敏感值（完整地址、请求头、本地路径、凭据）不进入工具结果。
 */
class HarnessTools(private val context: Context, private val container: AppContainer) {
    val gateway = HarnessSettingsGateway(container)
    val registry = ToolRegistry()

    @Volatile
    var pageContext: String = "应用"

    private val historyTitles = ConcurrentHashMap<String, String>()
    private val favoriteTitles = ConcurrentHashMap<String, String>()
    private val historyUndo = ConcurrentHashMap<String, List<VodRecord>>()

    private val tv: Boolean get() = context.isTelevision()

    init {
        registry.register(AppContextTool(), 20_000)
        registry.register(SourcesListTool(), 20_000)
        registry.register(VodSearchTool(), 45_000)
        registry.register(VodDetailTool(), 30_000)
        registry.register(LibrarySearchTool(), 20_000)
        registry.register(LibraryHealthTool(), 30_000)
        registry.register(LiveSearchTool(), 60_000)
        registry.register(HistoryQueryTool(), 20_000)
        registry.register(HistoryAggregateTool(), 20_000)
        registry.register(FavoritesListTool(), 20_000)
        registry.register(DownloadsListTool(), 20_000)
        registry.register(SettingsSearchTool(), 20_000)
        registry.register(SettingsGetTool(), 20_000)
        registry.register(SettingsPreviewTool(), 20_000)
        registry.register(SettingsApplyTool(), 20_000)
        registry.register(PlaybackSnapshotTool(), 20_000)
        registry.register(ParseTraceTool(), 20_000)
        registry.register(DiagnosticsReadTool(), 30_000)
        registry.register(LogsReadTool(), 20_000)
        registry.register(AppOpenTool(), 10_000)
        registry.register(PlaybackControlTool(), 20_000)
        registry.register(FavoritesUpdateTool(), 20_000)
        registry.register(HistoryDeleteTool(), 20_000)
    }

    suspend fun undoHistory(token: String): Int {
        val records = historyUndo.remove(token) ?: return 0
        records.forEach { container.history.record(it) }
        return records.size
    }

    private fun keyOf(sourceKey: String, vodId: String) = "$sourceKey\u0000$vodId"

    // ------------------------------------------------------------------ 应用状态

    private inner class AppContextTool : ToolHandler {
        override val spec = ToolSpec(
            name = ToolNames.APP_CONTEXT,
            description = "读取当前页面、应用版本、设备形态、当前点播配置与站点概况、是否有正在播放；不含设备永久标识或完整配置地址。",
            inputSchema = objectSchema("include" to stringSchema("brief 只返回概况，full 额外返回站点摘要", enum = listOf("brief", "full"))),
            risk = RiskLevel.ReadApp,
            label = "读取应用上下文",
        )

        override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
            val full = args.str("include") == "full"
            val ready = container.sources.state.value as? ConfigState.Ready
            val sites = container.sites.value
            val playing = container.remote.bridge.current()
            val data = buildJsonObject {
                put("app", "myBox")
                put("version", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                put("device", deviceKindLabel())
                put("currentScreen", pageContext)
                put("configLoaded", ready != null)
                put("configHost", hostOnly(ready?.url))
                put("siteCount", ready?.config?.sites?.size ?: 0)
                put("searchableSiteCount", sites.searchable.size)
                put("liveSourceCount", (ready?.config?.lives?.size ?: 0) + runCatching { container.userLives.all().size }.getOrDefault(0))
                put("hasPlayback", playing != null)
                put("hasLivePlayback", playing?.live == true)
                put("harnessOverlayEnabled", container.harness.store.state.value.overlayEnabled)
                if (full) {
                    putJsonArray("sites") {
                        sites.entries.take(30).forEach { e ->
                            addJsonObject {
                                put("key", e.key)
                                put("name", e.site.name)
                                put("kind", e.kind.label)
                                put("searchable", e.searchable)
                                put("hidden", e.hidden)
                                put("supported", e.supported)
                            }
                        }
                    }
                    ready?.config?.parses?.let { parses ->
                        put("parseCount", parses.size)
                        putJsonArray("parseNames") { parses.take(15).forEach { add(it.name) } }
                    }
                }
            }
            return ToolResult.ok(
                summary = "当前在$pageContext；已加载 ${ready?.config?.sites?.size ?: 0} 个站点，${sites.searchable.size} 个可搜索；${if (playing != null) "正在播放" else "没有正在播放"}。",
                data = data,
            )
        }
    }

    private fun deviceKindLabel(): String = when {
        tv -> "电视"
        context.resources.configuration.smallestScreenWidthDp >= 600 -> "平板"
        else -> "手机"
    }

    // ------------------------------------------------------------------ 站点

    private inner class SourcesListTool : ToolHandler {
        override val spec = ToolSpec(
            name = ToolNames.SOURCES_LIST,
            description = "列出当前配置的站点：名称、类型、是否可搜索 / 隐藏 / 受支持以及最近测速健康。不返回配置地址、站点接口地址或 ext。",
            inputSchema = objectSchema(
                "includeHidden" to boolSchema("是否包含隐藏站点，默认 false"),
                "limit" to intSchema("最多返回多少个站点，默认 40，最大 80", 1, 80),
            ),
            risk = RiskLevel.ReadApp,
            label = "查看站点列表",
        )

        override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
            val includeHidden = args.bool("includeHidden") ?: false
            val limit = args.int("limit") ?: 40
            val state = container.sites.value
            val entries = state.entries.filter { includeHidden || !it.hidden }.take(limit)
            val ready = container.sources.state.value as? ConfigState.Ready
            val data = buildJsonObject {
                put("configLoaded", ready != null)
                put("activeSiteKey", state.entries.firstOrNull { it.searchable && it.site.hide != 1 }?.key)
                put("total", state.entries.size)
                put("searchable", state.searchable.size)
                putJsonArray("sites") {
                    entries.forEach { e ->
                        addJsonObject {
                            put("key", e.key)
                            put("name", e.site.name)
                            put("kind", e.kind.label)
                            put("supported", e.supported)
                            put("searchable", e.searchable)
                            put("quickSearch", e.quickSearch)
                            put("hidden", e.hidden)
                            put("pinned", e.pinned)
                            val h = e.health
                            if (h != null) {
                                putJsonObject("health") {
                                    put("ok", h.ok)
                                    put("latencyMs", h.latencyMs)
                                    put("checkedAt", h.checkedAt)
                                    h.error?.takeIf { it.isNotBlank() }?.let { put("error", redact(it).orEmpty()) }
                                }
                            }
                        }
                    }
                }
                putJsonArray("liveSources") {
                    (ready?.config?.lives.orEmpty()).take(20).forEach { l ->
                        addJsonObject {
                            put("name", l.name.ifBlank { "未命名直播源" })
                            put("kind", l.kind.name)
                        }
                    }
                }
            }
            return ToolResult.ok("当前配置有 ${state.entries.size} 个站点，其中 ${state.searchable.size} 个可搜索；列出 ${entries.size} 个。", data)
        }
    }

    // ------------------------------------------------------------------ 点播搜索与详情

    private inner class VodSearchTool : ToolHandler {
        override val spec = ToolSpec(
            name = ToolNames.VOD_SEARCH,
            description = "在当前配置的可搜索站点里聚合搜索片名。可指定站点 key、快速搜索与返回上限。只返回片名、年份、备注等最小字段，不返回播放地址。",
            inputSchema = objectSchema(
                "query" to stringSchema("要搜索的片名或关键词"),
                "siteKeys" to stringListSchema("只在这些站点里搜索（来自 sources.list）", maxItems = 12),
                "quick" to boolSchema("是否只使用支持快速搜索的站点"),
                "limit" to intSchema("最多返回多少个候选，默认 10，最大 30", 1, 30),
                "timeoutSec" to intSchema("等待搜索的总秒数，默认 20，最大 40", 5, 40),
                required = listOf("query"),
            ),
            risk = RiskLevel.ReadApp,
            label = "跨站点搜索",
        )

        override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
            val query = args.str("query").orEmpty().trim()
            if (query.isEmpty()) return ToolResult.error("INVALID_ARGUMENTS", "搜索词不能为空")
            val quick = args.bool("quick") ?: false
            val limit = args.int("limit") ?: 10
            val timeoutSec = args.int("timeoutSec") ?: 20
            val all = container.vod.searchableSites(quick)
            val wanted = args.strings("siteKeys")
            val targets = if (wanted.isEmpty()) all else all.filter { it.key in wanted }
            if (targets.isEmpty()) return ToolResult.ok("当前没有匹配的可搜索站点（可能还没加载配置或站点被关闭）。", buildJsonObject { put("results", buildJsonArray { }) })
            val collected = mutableListOf<com.github.mytv.box.data.SiteResults>()
            val timedOut = withTimeoutOrNull(timeoutSec * 1000L) {
                container.vod.search(query, quick, targets).collect { collected += it }
            } == null
            var remaining = limit
            val resultsJson = buildJsonArray {
                collected.forEach { r ->
                    val take = remaining.coerceAtLeast(0).coerceAtMost(8)
                    val items = r.items.take(take)
                    remaining -= items.size
                    addJsonObject {
                        put("siteKey", r.site.key)
                        put("siteName", r.site.name)
                        put("error", r.error?.let(::redact))
                        putJsonArray("items") {
                            items.forEach { v ->
                                addJsonObject {
                                    put("vodId", v.vodId)
                                    put("name", v.vodName)
                                    v.vodYear?.let { put("year", it) }
                                    v.vodRemarks?.let { put("remarks", it) }
                                    v.typeName?.let { put("typeName", it) }
                                    v.vodArea?.let { put("area", it) }
                                    v.vodContent?.let { put("content", Redactor.redact(it).take(160)) }
                                }
                            }
                        }
                    }
                }
            }
            val actions = buildList {
                collected.flatMap { r -> r.items.take(3).map { r.site.key to it } }.take(3).forEach { (siteKey, item) ->
                    val name = item.vodName.replace(Regex("[\\r\\n\\t|]+"), " ").trim().take(40)
                    add(NextAction("app.open", "查看《$name》", "vod|$siteKey|${item.vodId}|$name"))
                }
            }
            val okSites = collected.count { it.error == null }
            val failedSites = collected.count { it.error != null }
            val shown = collected.sumOf { r -> minOf(r.items.size, 8) }.coerceAtMost(limit)
            val data = buildJsonObject {
                put("query", query)
                put("timedOut", timedOut)
                put("queriedSites", targets.size)
                put("returnedSites", collected.size)
                put("resultCount", shown)
                put("results", resultsJson)
            }
            return ToolResult.ok(
                "搜索「$query」：${collected.size}/${targets.size} 个站点返回，${okSites} 个成功、${failedSites} 个失败，共展示约 $shown 个候选${if (timedOut) "（已到等待上限）" else ""}。",
                data,
                actions,
            )
        }
    }

    private inner class VodDetailTool : ToolHandler {
        override val spec = ToolSpec(
            name = ToolNames.VOD_DETAIL,
            description = "读取某个站点上一部影片的详情、线路与选集名称；不返回选集播放地址。",
            inputSchema = objectSchema(
                "siteKey" to stringSchema("站点 key（来自 sources.list 或 vod.search）"),
                "vodId" to stringSchema("影片 id（来自 vod.search）"),
                required = listOf("siteKey", "vodId"),
            ),
            risk = RiskLevel.ReadApp,
            label = "查看影片详情",
        )

        override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
            val siteKey = args.str("siteKey").orEmpty().trim()
            val vodId = args.str("vodId").orEmpty().trim()
            if (siteKey.isEmpty() || vodId.isEmpty()) return ToolResult.error("INVALID_ARGUMENTS", "siteKey 与 vodId 不能为空")
            val detail = try {
                container.vod.detail(siteKey, vodId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return ToolResult.error("SITE_ERROR", "读取详情失败：${redact(e.message) ?: e.javaClass.simpleName}")
            } ?: return ToolResult.error("NOT_FOUND", "站点没有返回这部影片的详情")
            val data = buildJsonObject {
                put("siteKey", siteKey)
                put("vodId", detail.vodId)
                put("name", detail.vodName)
                detail.vodYear?.let { put("year", it) }
                detail.typeName?.let { put("typeName", it) }
                detail.vodArea?.let { put("area", it) }
                detail.vodRemarks?.let { put("remarks", it) }
                detail.vodActor?.let { put("actors", Redactor.redact(it).take(160)) }
                detail.vodDirector?.let { put("directors", Redactor.redact(it).take(120)) }
                detail.vodContent?.let { put("content", Redactor.redact(it).take(700)) }
                putJsonArray("lines") {
                    detail.lines.take(6).forEach { line ->
                        addJsonObject {
                            put("flag", line.flag)
                            put("episodeCount", line.episodes.size)
                            putJsonArray("episodes") {
                                line.episodes.take(40).forEachIndexed { i, ep ->
                                    addJsonObject {
                                        put("index", i)
                                        put("name", ep.name.take(80))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            val name = detail.vodName.replace(Regex("[\\r\\n\\t|]+"), " ").trim().take(40)
            return ToolResult.ok(
                "《${detail.vodName}》${detail.vodYear?.let { "（$it）" }.orEmpty()}：${detail.lines.size} 条线路，最长 ${detail.lines.maxOfOrNull { it.episodes.size } ?: 0} 集。",
                data,
                listOf(NextAction("app.open", "查看《$name》", "vod|$siteKey|${detail.vodId}|$name")),
            )
        }
    }

    // ------------------------------------------------------------------ 媒体库

    private inner class LibrarySearchTool : ToolHandler {
        override val spec = ToolSpec(
            name = ToolNames.LIBRARY_SEARCH,
            description = "在本地媒体库里按片名搜索电影与剧集，也列出匹配的待确认条目。不返回文件路径、账号或海报地址。",
            inputSchema = objectSchema(
                "query" to stringSchema("片名关键词；为空时列出最近入库的条目"),
                "limit" to intSchema("最多返回多少条，默认 20，最大 50", 1, 50),
            ),
            risk = RiskLevel.ReadPersonal,
            label = "搜索媒体库",
        )

        override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
            val query = args.str("query").orEmpty().trim()
            val limit = args.int("limit") ?: 20
            val dao = container.media.db.library()
            val movies = dao.allMovies().filter { query.isEmpty() || it.title.contains(query, true) }.sortedByDescending { it.addedAt }
            val shows = dao.allShows().filter { query.isEmpty() || it.title.contains(query, true) }.sortedByDescending { it.addedAt }
            val unmatched = dao.allUnmatched().filter { !it.ignored && (query.isEmpty() || it.title.contains(query, true)) }
            val combined = buildList {
                movies.forEach { m -> add(Triple(m.addedAt, "movie", buildJsonObject {
                    put("kind", "movie")
                    put("id", m.id)
                    put("title", m.title)
                    m.year?.let { put("year", it) }
                    m.rating?.let { put("rating", it) }
                    put("source", m.source)
                    put("genres", m.genres)
                    put("quality", m.quality)
                    put("fileCount", m.fileCount)
                })) }
                shows.forEach { s -> add(Triple(s.addedAt, "show", buildJsonObject {
                    put("kind", "show")
                    put("id", s.id)
                    put("title", s.title)
                    s.year?.let { put("year", it) }
                    s.rating?.let { put("rating", it) }
                    put("source", s.source)
                    put("genres", s.genres)
                    put("quality", s.quality)
                    put("seasonCount", s.seasonCount)
                    put("episodeCount", s.episodeCount)
                })) }
            }.sortedByDescending { it.first }.take(limit).map { it.third }
            val data = buildJsonObject {
                put("query", query)
                put("movieCount", movies.size)
                put("showCount", shows.size)
                put("items", buildJsonArray { combined.forEach { add(it) } })
                put("unmatchedCount", unmatched.size)
                putJsonArray("unmatched") {
                    unmatched.take(10).forEach { u ->
                        addJsonObject {
                            put("id", u.id)
                            put("title", u.title)
                            put("reason", redact(u.reason))
                            put("candidateCount", u.candidateCount)
                        }
                    }
                }
            }
            return ToolResult.ok(
                if (query.isEmpty()) "媒体库有 ${movies.size} 部电影、${shows.size} 部剧集、${unmatched.size} 个待确认条目。"
                else "「$query」匹配 ${movies.size} 部电影、${shows.size} 部剧集、${unmatched.size} 个待确认条目。",
                data,
                listOf(NextAction("app.open", "打开媒体库", "library")),
            )
        }
    }

    private inner class LibraryHealthTool : ToolHandler {
        override val spec = ToolSpec(
            name = ToolNames.LIBRARY_HEALTH,
            description = "汇总媒体库健康状态：电影 / 剧集 / 待确认数量、根目录最近扫描摘要、存储位置连接状态、正在进行的扫描与下载概况。不返回路径或凭据。",
            inputSchema = objectSchema(),
            risk = RiskLevel.ReadPersonal,
            label = "媒体库体检",
        )

        override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
            val dao = container.media.db.library()
            val rootsDao = container.media.db.roots()
            val movies = dao.allMovies().size
            val shows = dao.allShows().size
            val unmatched = dao.allUnmatched().filterNot { it.ignored }
            val roots = rootsDao.all()
            val drives = runCatching { container.media.drives.all() }.getOrElse { emptyList() }
            val scans = container.media.library.scans.value.values
            val tasks = runCatching { container.downloads.tasks.first() }.getOrElse { emptyList() }
            val data = buildJsonObject {
                put("movieCount", movies)
                put("showCount", shows)
                put("unmatchedCount", unmatched.size)
                put("rootCount", roots.size)
                put ("driveCount", drives.size)
                putJsonArray("roots") {
                    roots.take(20).forEach { r ->
                        addJsonObject {
                            put("name", r.name)
                            put("contentType", r.contentType)
                            put("autoScan", r.autoScan)
                            put("lastScanAt", r.lastScanAt)
                            put("lastScanSummary", r.lastScanSummary?.let(::redact))
                        }
                    }
                }
                putJsonArray("drives") {
                    drives.take(20).forEach { d ->
                        addJsonObject {
                            put("name", d.name)
                            put("type", d.type.label)
                            put("group", d.group.name)
                            put("lastOkAt", d.lastOkAt)
                            put("summary", redact(d.summary))
                            d.lastError?.takeIf { it.isNotBlank() }?.let { put("lastError", redact(it)) }
                        }
                    }
                }
                putJsonArray("scans") {
                    scans.take(20).forEach { s ->
                        addJsonObject {
                            put("rootId", s.rootId)
                            put("title", s.title)
                            put("running", s.running)
                            put("paused", s.paused)
                            put("phase", s.phase.name)
                            put("done", s.done)
                            put("total", s.total)
                            put("matched", s.matched)
                            put("ambiguous", s.ambiguous)
                            put("notFound", s.notFound)
                            put("errors", s.errors)
                            s.message?.let { put("message", redact(it)) }
                        }
                    }
                }
                putJsonObject("downloads") {
                    put("total", tasks.size)
                    put("active", tasks.count { it.state == DownloadState.QUEUED || it.state == DownloadState.RUNNING })
                    put("done", tasks.count { it.state == DownloadState.DONE })
                    put("failed", tasks.count { it.state == DownloadState.FAILED })
                    put("paused", tasks.count { it.state == DownloadState.PAUSED })
                }
                putJsonArray("unmatchedSamples") {
                    unmatched.take(8).forEach { u ->
                        addJsonObject {
                            put("id", u.id)
                            put("title", u.title)
                            put("reason", redact(u.reason))
                        }
                    }
                }
            }
            val down = tasks.count { it.state == DownloadState.FAILED }
            return ToolResult.ok(
                "媒体库：${movies} 部电影、${shows} 部剧集、${unmatched.size} 个待确认；${roots.size} 个根目录、${scans.count { it.running }} 个扫描进行中；下载失败 ${down} 个。",
                data,
                listOf(NextAction("app.open", "打开媒体库", "library"), NextAction("app.open", "打开下载", "downloads")),
            )
        }
    }

    // ------------------------------------------------------------------ 直播

    private inner class LiveSearchTool : ToolHandler {
        override val spec = ToolSpec(
            name = ToolNames.LIVE_SEARCH,
            description = "在当前配置与用户添加的直播源里按频道名或分组名查找频道；不返回直播地址。",
            inputSchema = objectSchema(
                "query" to stringSchema("频道名或分组关键词"),
                "limit" to intSchema("最多返回多少条，默认 20，最大 50", 1, 50),
                required = listOf("query"),
            ),
            risk = RiskLevel.ReadApp,
            label = "搜索直播频道",
        )

        override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
            val query = args.str("query").orEmpty().trim()
            if (query.isEmpty()) return ToolResult.error("INVALID_ARGUMENTS", "直播搜索词不能为空")
            val limit = args.int("limit") ?: 20
            val ready = container.sources.state.value as? ConfigState.Ready
            val configLives = ready?.config?.lives.orEmpty().map { it.name.ifBlank { "未命名直播源" } to it }
            val userLives = runCatching { container.userLives.all() }.getOrDefault(emptyList()).map { it.name to com.github.mytv.box.data.UserLiveSources.toLive(it) }
            val sources = (configLives + userLives).distinctBy { it.second.name + "|" + it.second.url }
            if (sources.isEmpty()) return ToolResult.ok("当前没有配置直播源。", buildJsonObject { putJsonArray("matches") {} })
            val matches = ArrayList<Triple<String, String, String>>()
            val errors = ArrayList<Pair<String, String>>()
            for ((name, live) in sources) {
                if (matches.size >= limit) break
                val playlist = try {
                    withTimeoutOrNull(7_000) { container.live.load(live) } ?: run {
                        errors += name to "超时"
                        null
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errors += name to (redact(e.message) ?: e.javaClass.simpleName)
                    null
                } ?: continue
                for (group in playlist.visibleGroups) {
                    for (channel in group.channels) {
                        if (channel.name.contains(query, true) || group.name.contains(query, true)) {
                            matches += Triple(name, group.name, channel.name)
                            if (matches.size >= limit) break
                        }
                    }
                    if (matches.size >= limit) break
                }
            }
            val data = buildJsonObject {
                put("query", query)
                put("sourceCount", sources.size)
                putJsonArray("matches") {
                    matches.forEach { (source, group, channel) ->
                        addJsonObject {
                            put("source", source)
                            put("group", group)
                            put("channel", channel)
                        }
                    }
                }
                putJsonArray("errors") {
                    errors.forEach { (source, error) ->
                        addJsonObject {
                            put("source", source)
                            put("error", error)
                        }
                    }
                }
            }
            return ToolResult.ok(
                "在 ${sources.size} 个直播源找到 ${matches.size} 个匹配「$query」的频道${if (errors.isNotEmpty()) "，${errors.size} 个源读取失败" else ""}。",
                data,
                listOf(NextAction("app.open", "打开直播", "live")),
            )
        }
    }

    // ------------------------------------------------------------------ 观看记录

    private suspend fun filteredHistory(sinceDays: Int?): List<VodRecord> {
        val cutoff = sinceDays?.takeIf { it > 0 }?.let { System.currentTimeMillis() - it * 86_400_000L } ?: 0L
        return container.db.history().all().filter { it.updateTime >= cutoff }
    }

    private inner class HistoryQueryTool : ToolHandler {
        override val spec = ToolSpec(
            name = ToolNames.HISTORY_QUERY,
            description = "查询本机观看历史。可显式指定最近天数、来源、完成状态和上限；返回片名、进度与时间，不返回完整播放地址。",
            inputSchema = objectSchema(
                "sinceDays" to intSchema("只看最近多少天，0 表示全部，默认 90", 0, 3650),
                "sourceKey" to stringSchema("只看某个来源 key（例如站点 key 或 drive:<id>）"),
                "completed" to stringSchema("完成状态", enum = listOf("all", "completed", "in_progress")),
                "limit" to intSchema("最多返回多少条，默认 20，最大 100", 1, 100),
            ),
            risk = RiskLevel.ReadPersonal,
            label = "查询观看历史",
        )

        override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
            val sinceDays = args.int("sinceDays") ?: 90
            val status = args.str("completed") ?: "all"
            val limit = args.int("limit") ?: 20
            val sourceKey = args.str("sourceKey")
            val list = filteredHistory(sinceDays).filter { r ->
                (sourceKey.isNullOrBlank() || r.sourceKey == sourceKey) &&
                    when (status) {
                        "completed" -> r.finished
                        "in_progress" -> !r.finished && r.positionMs > 0
                        else -> true
                    }
            }.take(limit)
            list.forEach { historyTitles[keyOf(it.sourceKey, it.vodId)] = it.vodName }
            val data = buildJsonObject {
                put("sinceDays", sinceDays)
                put("completed", status)
                put("count", list.size)
                putJsonArray("items") {
                    list.forEach { r ->
                        addJsonObject {
                            put("sourceKey", r.sourceKey)
                            put("vodId", r.vodId)
                            put("siteName", r.siteName)
                            put("name", r.vodName)
                            put("episodeIndex", r.episodeIndex)
                            put("episodeName", r.episodeName)
                            put("positionMs", r.positionMs)
                            put("durationMs", r.durationMs)
                            put("finished", r.finished)
                            put("progress", if (r.durationMs > 0) (r.positionMs.toDouble() / r.durationMs).coerceIn(0.0, 1.0) else null)
                            put("updatedAt", r.updateTime)
                            put("updatedText", epochText(r.updateTime))
                            put("remarks", r.vodRemarks)
                        }
                    }
                }
            }
            return ToolResult.ok("返回最近 $sinceDays 天内的 ${list.size} 条观看历史（上限 $limit）。", data, listOf(NextAction("app.open", "打开观看历史", "history")))
        }
    }

    private inner class HistoryAggregateTool : ToolHandler {
        override val spec = ToolSpec(
            name = ToolNames.HISTORY_AGGREGATE,
            description = "在本机聚合观看历史：数量、完成 / 未完成、累计进度时长、完成比例、活跃天数、来源分布、最近条目，以及收藏 / 追更 / 搜索记录 / 下载概况。",
            inputSchema = objectSchema(
                "sinceDays" to intSchema("统计最近多少天，0 表示全部，默认 90", 0, 3650),
            ),
            risk = RiskLevel.ReadPersonal,
            label = "聚合观影记录",
        )

        override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
            val sinceDays = args.int("sinceDays") ?: 90
            val records = filteredHistory(sinceDays)
            val completed = records.count { it.finished }
            val withDuration = records.filter { it.durationMs > 0 }
            val inProgress = records.count { !it.finished && it.positionMs > 0 }
            val watchedMs = records.sumOf { r -> if (r.durationMs > 0) r.positionMs.coerceIn(0, r.durationMs) else r.positionMs.coerceAtLeast(0) }
            val totalDurationMs = withDuration.sumOf { it.durationMs }
            val bySource = records.groupBy { it.siteName.ifBlank { "未知来源" } }
            val activeDays = records.map { SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(it.updateTime)) }.toSet().size
            val cutoff7 = System.currentTimeMillis() - 7 * 86_400_000L
            val favorites = runCatching { container.favorites.observe().first() }.getOrDefault(emptyList())
            val searches = runCatching { container.db.search().observe(50).first() }.getOrDefault(emptyList())
            val downloads = runCatching { container.downloads.tasks.first() }.getOrDefault(emptyList())
            val data = buildJsonObject {
                put("sinceDays", sinceDays)
                put("total", records.size)
                put("completed", completed)
                put("inProgress", inProgress)
                put("unknownDuration", records.size - withDuration.size)
                put("watchedMs", watchedMs)
                put("totalDurationMs", totalDurationMs)
                put("completionRatio", if (totalDurationMs > 0) (watchedMs.toDouble() / totalDurationMs).coerceIn(0.0, 1.0) else null)
                put("activeDays", activeDays)
                put("last7DaysCount", records.count { it.updateTime >= cutoff7 })
                putJsonObject("bySource") {
                    bySource.entries.sortedByDescending { it.value.size }.take(12).forEach { (source, list) ->
                        putJsonObject(source) {
                            put("count", list.size)
                            put("watchedMs", list.sumOf { it.positionMs.coerceAtLeast(0) })
                        }
                    }
                }
                putJsonArray("recentTitles") {
                    records.sortedByDescending { it.updateTime }.take(10).forEach { r ->
                        add(buildJsonObject {
                            put("name", r.vodName)
                            put("siteName", r.siteName)
                            put("finished", r.finished)
                            put("updatedAt", r.updateTime)
                        })
                    }
                }
                putJsonObject("favorites") {
                    put("total", favorites.size)
                    put("followed", favorites.count { it.follow })
                    put("withUpdates", favorites.count { it.hasUpdate })
                }
                putJsonObject("searchHistory") {
                    put("recentCount", searches.size)
                    putJsonArray("topKeywords") { searches.take(8).forEach { add(it.keyword) } }
                }
                putJsonObject("downloads") {
                    put("total", downloads.size)
                    put("active", downloads.count { it.state == DownloadState.QUEUED || it.state == DownloadState.RUNNING })
                    put("done", downloads.count { it.state == DownloadState.DONE })
                    put("failed", downloads.count { it.state == DownloadState.FAILED })
                }
            }
            val watchedMin = watchedMs / 60_000
            return ToolResult.ok(
                "最近 $sinceDays 天：${records.size} 部记录（完成 $completed、未完成 $inProgress），累计观看进度约 $watchedMin 分钟，活跃 $activeDays 天；收藏 ${favorites.size} 部、追更 ${favorites.count { it.follow }} 部。",
                data,
                listOf(NextAction("app.open", "打开观看历史", "history"), NextAction("app.open", "打开收藏", "favorites")),
            )
        }
    }

    private inner class FavoritesListTool : ToolHandler {
        override val spec = ToolSpec(
            name = ToolNames.FAVORITES_LIST,
            description = "列出本机收藏与追更（来源、片名、是否有更新），不含播放地址。",
            inputSchema = objectSchema(
                "followOnly" to boolSchema("只看追更"),
                "limit" to intSchema("最多返回多少条，默认 50，最大 100", 1, 100),
            ),
            risk = RiskLevel.ReadPersonal,
            label = "查看收藏与追更",
        )

        override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
            val followOnly = args.bool("followOnly") ?: false
            val limit = args.int("limit") ?: 50
            val list = container.favorites.observe().first().filter { !followOnly || it.follow }.take(limit)
            list.forEach { favoriteTitles[keyOf(it.sourceKey, it.vodId)] = it.name }
            val data = buildJsonObject {
                put("count", list.size)
                putJsonArray("items") {
                    list.forEach { f ->
                        addJsonObject {
                            put("sourceKey", f.sourceKey)
                            put("vodId", f.vodId)
                            put("name", f.name)
                            put("siteName", f.siteName)
                            put("follow", f.follow)
                            put("hasUpdate", f.hasUpdate)
                            put("remarks", f.remarks)
                            put("updatedAt", f.updateTime)
                        }
                    }
                }
            }
            return ToolResult.ok("返回 ${list.size} 条${if (followOnly) "追更" else "收藏"}记录。", data, listOf(NextAction("app.open", "打开收藏", if (followOnly) "follows" else "favorites")))
        }
    }

    private inner class DownloadsListTool : ToolHandler {
        override val spec = ToolSpec(
            name = ToolNames.DOWNLOADS_LIST,
            description = "列出点播下载任务的状态与进度；不返回媒体地址、请求头或本地路径。",
            inputSchema = objectSchema(
                "state" to stringSchema("任务状态筛选", enum = listOf("all", "active", "done", "failed", "paused")),
                "limit" to intSchema("最多返回多少条，默认 50，最大 100", 1, 100),
            ),
            risk = RiskLevel.ReadPersonal,
            label = "查看下载任务",
        )

        override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
            val state = args.str("state") ?: "all"
            val limit = args.int("limit") ?: 50
            val all = container.downloads.tasks.first()
            val list = all.filter {
                when (state) {
                    "active" -> it.state == DownloadState.QUEUED || it.state == DownloadState.RUNNING
                    "done" -> it.state == DownloadState.DONE
                    "failed" -> it.state == DownloadState.FAILED
                    "paused" -> it.state == DownloadState.PAUSED
                    else -> true
                }
            }.take(limit)
            val data = buildJsonObject {
                put("filter", state)
                put("total", all.size)
                put("returned", list.size)
                putJsonArray("items") {
                    list.forEach { t ->
                        addJsonObject {
                            put("id", t.id)
                            put("siteName", t.siteName)
                            put("name", t.vodName)
                            put("episodeIndex", t.episodeIndex)
                            put("episodeName", t.episodeName)
                            put("state", t.state.name)
                            put("progress", t.progress.toDouble())
                            put("downloadedBytes", t.downloadedBytes)
                            put("totalBytes", t.totalBytes)
                            t.error?.takeIf { it.isNotBlank() }?.let { put("error", redact(it)) }
                            put("updatedAt", t.updatedAt)
                        }
                    }
                }
            }
            return ToolResult.ok("共 ${all.size} 个下载任务，筛选「$state」返回 ${list.size} 个。", data, listOf(NextAction("app.open", "打开下载", "downloads")))
        }
    }

    // ------------------------------------------------------------------ 设置

    private inner class SettingsSearchTool : ToolHandler {
        override val spec = ToolSpec(
            name = ToolNames.SETTINGS_SEARCH,
            description = "按名称、说明、当前值或关键词搜索可修改的设置项。返回设置键、当前值、可选值与所在设置分组；凭据 / 网络代理类设置不会出现。",
            inputSchema = objectSchema(
                "query" to stringSchema("设置名称或关键词，例如 字幕 偏移、倍速、HDR"),
                "limit" to intSchema("最多返回多少项，默认 15，最大 40", 1, 40),
                required = listOf("query"),
            ),
            risk = RiskLevel.ReadApp,
            label = "搜索设置",
        )

        override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
            val query = args.str("query").orEmpty().trim()
            val limit = args.int("limit") ?: 15
            val list = gateway.search(query, limit)
            val data = buildJsonObject {
                put("query", query)
                put("count", list.size)
                putJsonArray("settings") { list.forEach { add(settingJson(it)) } }
            }
            return ToolResult.ok("找到 ${list.size} 项与「$query」相关的设置。", data, listOf(NextAction("app.open", "打开设置", "settings")))
        }
    }

    private inner class SettingsGetTool : ToolHandler {
        override val spec = ToolSpec(
            name = ToolNames.SETTINGS_GET,
            description = "读取白名单设置项的当前值、可选值与说明。",
            inputSchema = objectSchema(
                "keys" to stringListSchema("要读取的设置键；为空时返回全部白名单设置", maxItems = 60),
            ),
            risk = RiskLevel.ReadApp,
            label = "读取设置",
        )

        override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
            val keys = args.strings("keys").distinct()
            val all = gateway.catalog()
            val map = all.associateBy { it.key }
            val selected = if (keys.isEmpty()) all.take(120) else keys.mapNotNull { map[it] }
            val missing = keys.filter { it !in map }
            val data = buildJsonObject {
                put("count", selected.size)
                putJsonArray("settings") { selected.forEach { add(settingJson(it)) } }
                putJsonArray("missing") { missing.forEach { add(it) } }
            }
            return ToolResult.ok("读取 ${selected.size} 项设置${if (missing.isNotEmpty()) "，${missing.size} 项不存在或不允许读取" else ""}。", data)
        }
    }

    private fun settingJson(e: SettingEntry): JsonObject = buildJsonObject {
        put("key", e.key)
        put("title", e.title)
        put("description", e.description)
        put("group", e.group)
        put("route", "settings:${e.routeGroup}")
        put("value", e.value.contentOrNull)
        put("displayValue", e.displayValue)
        put("effective", e.effective)
        when (val k = e.kind) {
            is SettingValueKind.Choice -> putJsonArray("options") { k.options.forEach { add(it.second) } }
            is SettingValueKind.IntRange -> {
                put("min", k.min)
                put("max", k.max)
            }
            is SettingValueKind.NumberRange -> {
                put("min", k.min)
                put("max", k.max)
            }
            SettingValueKind.Toggle -> put("boolean", true)
        }
    }

    private inner class SettingsPreviewTool : ToolHandler {
        override val spec = ToolSpec(
            name = ToolNames.SETTINGS_PREVIEW,
            description = "生成设置修改预览（不可变 changeId、前后值 diff、版本号），不立即写入。只允许 settings.search 返回的白名单键；一次最多 20 项。",
            inputSchema = objectSchema(
                "changes" to buildJsonObject {
                    put("type", "object")
                    put("description", "设置键 → 目标值；例如 {\"playback.subtitleDelayMs\": 500}")
                    put("additionalProperties", true)
                },
                required = listOf("changes"),
            ),
            risk = RiskLevel.ReadApp,
            label = "预览设置修改",
        )

        override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
            val changes = args.obj("changes") ?: return ToolResult.error("INVALID_ARGUMENTS", "缺少 changes 对象")
            val outcome = gateway.preview(changes).getOrElse { return ToolResult.error("INVALID_ARGUMENTS", it.message ?: "无法生成预览") }
            val data = buildJsonObject {
                put("changeId", outcome.changeId)
                put("expectedRevision", outcome.expectedRevision)
                put("effective", outcome.diffs.map { it.effective }.distinct().joinToString("；"))
                put("diffs", outcome.diffs.toJson())
            }
            val summary = "准备修改 ${outcome.diffs.size} 项设置：" + outcome.diffs.joinToString("；") { "${it.title} ${it.before} → ${it.after}" }
            return ToolResult.ok(summary, data)
        }
    }

    private inner class SettingsApplyTool : ToolHandler {
        override val spec = ToolSpec(
            name = ToolNames.SETTINGS_APPLY,
            description = "应用一个已经由 settings.preview_change 生成并在界面确认过的设置修改。只接受 changeId 与 expectedRevision，不接受直接传入参数值。",
            inputSchema = objectSchema(
                "changeId" to stringSchema("预览返回的 changeId"),
                "expectedRevision" to intSchema("预览返回的 expectedRevision", 0, Int.MAX_VALUE),
                required = listOf("changeId", "expectedRevision"),
            ),
            risk = RiskLevel.Write,
            label = "应用设置修改",
        )

        override fun approvalPreview(args: JsonObject): ApprovalPreview? {
            val id = args.str("changeId") ?: return null
            val diffs = gateway.pendingPreview(id)
            val title = if (diffs.isNullOrEmpty()) "允许应用这项设置修改？" else "允许修改这 ${diffs.size} 项设置？"
            val detail = if (diffs.isNullOrEmpty()) "只修改预览中的设置，其它设置不变。"
            else diffs.joinToString("；") { "${it.title}：${it.before} → ${it.after}（${it.effective}）" } + "。只影响当前设备，应用后可以撤销一次。"
            return ApprovalPreview(title, detail)
        }

        override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
            val id = args.str("changeId").orEmpty()
            val revision = args.int("expectedRevision") ?: return ToolResult.error("INVALID_ARGUMENTS", "缺少 expectedRevision")
            val outcome = gateway.apply(id, revision.toLong()).getOrElse { return ToolResult.error("APPLY_FAILED", it.message ?: "应用失败") }
            val data = buildJsonObject {
                put("revision", outcome.revision)
                put("changed", outcome.count)
                put("undoId", outcome.undoId)
            }
            return ToolResult.ok(
                "已修改 ${outcome.count} 项设置（设置版本 ${outcome.revision}）。",
                data,
                listOf(NextAction("harness.undo_settings", "撤销本次修改", outcome.undoId)),
            )
        }
    }

    // ------------------------------------------------------------------ 播放与诊断

    private inner class PlaybackSnapshotTool : ToolHandler {
        override val spec = ToolSpec(
            name = ToolNames.PLAYBACK_SNAPSHOT,
            description = "读取当前或最近一次播放的快照：标题、线路、进度、状态、主机名（不含完整地址与请求头）、最近解析轨迹和播放器相关设置。",
            inputSchema = objectSchema(
                "includeParses" to boolSchema("是否附带解析器最近成功率"),
            ),
            risk = RiskLevel.ReadApp,
            label = "读取播放快照",
        )

        override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
            val bridge = container.remote.bridge
            val current = bridge.current()
            val info = current ?: bridge.last.value
            val sessionId = bridge.session.value?.let { if (current != null) it.id.toString() else null }
            val trace = PlaybackTrace.last
            val settings = container.playerSettings.settings.first()
            val parses = container.parseStats.current()
            val data = buildJsonObject {
                put("sessionId", sessionId)
                put("isCurrent", current != null)
                if (info == null) put("playback", JsonNull) else putJsonObject("playback") {
                    put("title", info.title)
                    put("episodeName", info.episodeName)
                    put("siteName", info.siteName)
                    put("siteKey", info.siteKey)
                    put("vodId", info.vodId)
                    put("flag", info.flag)
                    put("episodeIndex", info.episodeIndex)
                    put("episodeCount", info.episodeCount)
                    put("positionMs", info.positionMs)
                    put("durationMs", info.durationMs)
                    put("playing", info.playing)
                    put("buffering", info.buffering)
                    put("ended", info.ended)
                    put("ready", info.ready)
                    put("live", info.live)
                    put("urlHost", hostOnly(info.url))
                    put("sourceHost", hostOnly(info.sourceUrl))
                    put("headerCount", info.headers.size)
                    put("subtitleCount", info.subtitles.size)
                }
                if (trace == null) put("trace", JsonNull) else put("trace", traceJson(trace))
                putJsonObject("playerSettings") {
                    put("kernel", settings.kernel.label)
                    put("decoder", settings.decoder.label)
                    put("render", settings.render.label)
                    put("aspect", settings.aspect.label)
                    put("speed", settings.speed.toDouble())
                    put("audioPassthrough", settings.audioPassthrough)
                    put("subtitleSize", settings.subtitleSize)
                    put("subtitleDelayMs", settings.subtitleDelayMs)
                    put("autoChangeMode", settings.autoChangeMode.label)
                    put("parseDefault", settings.parseDefault)
                    put("backgroundListen", settings.backgroundListen)
                    put("danmakuOpen", settings.danmaku.open)
                    put("liveKernel", settings.live.kernel.label)
                }
                if (args.bool("includeParses") ?: false) {
                    putJsonArray("parseStats") {
                        parses.entries.sortedByDescending { it.value.count }.take(10).forEach { (name, stat) ->
                            addJsonObject {
                                put("name", name)
                                put("successRate", stat.successRate.toDouble())
                                put("count", stat.count)
                                put("failureStreak", stat.failureStreak)
                                put("avgMs", stat.avgMs)
                            }
                        }
                    }
                }
            }
            val summary = if (info == null) "当前与最近都没有播放记录。"
            else {
                val state = when {
                    info.buffering -> "缓冲中"
                    info.playing -> "播放中"
                    info.ended -> "已播完"
                    info.ready -> "已暂停 / 就绪"
                    else -> "准备中"
                }
                "《${info.fullTitle}》${info.siteName?.let { "（$it）" }.orEmpty()} $state，${info.positionMs / 1000}s / ${info.durationMs / 1000}s；最近解析阶段：${trace?.phase ?: "无记录"}。"
            }
            return ToolResult.ok(summary, data)
        }
    }

    private fun traceJson(t: PlaybackTrace.Snapshot): JsonObject = buildJsonObject {
        put("at", t.at)
        put("route", t.route)
        put("title", t.title)
        put("episodeName", t.episodeName)
        put("siteName", t.siteName)
        put("lineFlag", t.lineFlag)
        put("episodeIndex", t.episodeIndex)
        put("phase", t.phase)
        put("phaseMessage", t.phaseMessage)
        put("siteMessage", t.siteMessage)
        put("parseReason", t.parseReason)
        put("chosenParse", t.chosenParse)
        put("pageCount", t.pageCount)
        t.diagnostics?.let { put("diagnostics", it) }
        putJsonArray("steps") {
            t.steps.forEach { s ->
                addJsonObject {
                    put("name", s.name)
                    put("detail", s.detail)
                    put("status", s.status)
                    put("reason", s.reason)
                    put("elapsedMs", s.elapsedMs)
                    put("urlHost", s.urlHost)
                }
            }
        }
    }

    private inner class ParseTraceTool : ToolHandler {
        override val spec = ToolSpec(
            name = ToolNames.PARSE_TRACE,
            description = "读取最近一次播放的解析轨迹：阶段、解析原因、每一步的名称、状态、耗时、失败原因与脱敏后的请求主机。",
            inputSchema = objectSchema(),
            risk = RiskLevel.ReadApp,
            label = "读取解析轨迹",
        )

        override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
            val t = PlaybackTrace.last ?: return ToolResult.ok("还没有播放解析记录。", buildJsonObject { put("trace", JsonNull) })
            val failed = t.steps.count { it.status == "Failed" || it.status == "Skipped" }
            return ToolResult.ok(
                "最近一次解析（${t.route}《${t.title}${if (t.episodeName.isNotBlank()) " ${t.episodeName}" else ""}》）：阶段 ${t.phase}，${t.steps.size} 步${if (failed > 0) "，$failed 步失败 / 跳过" else ""}。",
                buildJsonObject { put("trace", traceJson(t)) },
            )
        }
    }

    private inner class DiagnosticsReadTool : ToolHandler {
        override val spec = ToolSpec(
            name = ToolNames.DIAGNOSTICS_READ,
            description = "按类别读取脱敏后的诊断信息：device（设备与界面）、config（配置摘要，只有名称/类型/域名）、logs（应用内运行日志 AppLog）、crash（上次崩溃报告）、speed（站点测速）。需要本应用 logcat 时请用 logs.read。",
            inputSchema = objectSchema(
                "categories" to stringListSchema("类别列表，留空默认 device + logs", maxItems = 5),
                "logLines" to intSchema("最多返回多少行日志，默认 80，最大 200", 10, 200),
            ),
            risk = RiskLevel.ReadApp,
            label = "读取诊断信息",
        )

        override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
            val names = args.strings("categories").map { it.lowercase() }.ifEmpty { listOf("device", "logs") }
            val itemMap = mapOf("device" to DiagItem.Device, "config" to DiagItem.Config, "logs" to DiagItem.Logs, "crash" to DiagItem.Crash, "speed" to DiagItem.Speed)
            val unknown = names.filter { it !in itemMap }
            if (unknown.isNotEmpty()) return ToolResult.error("INVALID_ARGUMENTS", "未知诊断类别：${unknown.joinToString()}")
            val items = names.map { itemMap.getValue(it) }.toSet()
            val logLines = args.int("logLines") ?: 80
            val inputs = withContext(Dispatchers.IO) {
                val base = collectDiagnostics(context, container, tv)
                if (DiagItem.Logs in items) base.copy(logs = base.logs.takeLast(logLines)) else base
            }
            val sections = withContext(Dispatchers.IO) { DiagnosticBundle.entries(items, inputs) }
            val data = buildJsonObject {
                put("categories", buildJsonArray { names.forEach { add(it) } })
                putJsonObject("sections") {
                    items.forEach { item ->
                        val text = sections.firstOrNull { it.first == item.fileName }?.second
                        if (text != null) put(item.name.lowercase(), Redactor.redact(text).take(12_000))
                    }
                }
                putJsonArray("missing") {
                    DiagItem.entries.filter { it in items && inputs.available(it) == false }.forEach { add(it.name.lowercase()) }
                }
            }
            val available = sections.size
            return ToolResult.ok("读取 $available 个诊断类别（${items.joinToString(" / ") { it.title }}），已二次脱敏。", data)
        }
    }

    private inner class LogsReadTool : ToolHandler {
        override val spec = ToolSpec(
            name = ToolNames.LOGS_READ,
            description = "读取用于诊断的日志：source=app 读取应用内运行日志（AppLog），source=logcat 读取本应用进程的 Android 系统 logcat（可含播放器、网络与崩溃输出），both 两者都读。可按最低级别和关键词过滤，返回最近条目并自动脱敏；不读取其它应用日志，不返回凭据、完整网址参数或本地路径。",
            inputSchema = objectSchema(
                "source" to stringSchema(
                    "日志来源：app 应用内日志、logcat 本应用系统日志、both 两者（默认）",
                    enum = listOf("app", "logcat", "both"),
                ),
                "lines" to intSchema("每个来源最多返回多少行，默认 60，最大 120", 10, 120),
                "minLevel" to stringSchema("最低日志级别，默认 info", enum = listOf("debug", "info", "warn", "error")),
                "keyword" to stringSchema("只保留标签或消息包含该关键词的条目，不区分大小写，最多 40 字"),
            ),
            risk = RiskLevel.ReadApp,
            label = "读取日志",
        )

        override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
            val source = args.str("source") ?: "both"
            val lines = args.int("lines") ?: 60
            val levelName = args.str("minLevel") ?: "info"
            val minLevel = LogcatReader.parseLevel(levelName) ?: return ToolResult.error("INVALID_ARGUMENTS", "未知日志级别：$levelName")
            val keyword = args.str("keyword")?.trim()?.takeIf { it.isNotEmpty() }?.take(40)
            val (appLines, logcat) = withContext(Dispatchers.IO) {
                val app = if (source != "logcat") {
                    AppLog.snapshot()
                        .filter { entry ->
                            LogcatReader.levelValue(entry.level) >= LogcatReader.levelValue(minLevel) &&
                                (keyword == null ||
                                    entry.tag.contains(keyword, ignoreCase = true) ||
                                    entry.message.contains(keyword, ignoreCase = true))
                        }
                        .map { LogcatReader.sanitizeLine(it.format()) }
                        .takeLast(lines)
                } else {
                    emptyList()
                }
                val device = if (source != "app") {
                    LogcatReader.read(
                        pid = AndroidProcess.myPid(),
                        minLevel = minLevel,
                        keyword = keyword,
                        limit = lines,
                    )
                } else {
                    LogcatReader.Result()
                }
                app to device
            }
            val logcatError = logcat.error?.let { LogcatReader.sanitizeLine(it, 200) }
            if (source == "logcat" && logcat.entries.isEmpty() && logcatError != null) {
                return ToolResult.error("LOGCAT_UNAVAILABLE", "读取 logcat 失败：$logcatError")
            }
            val logcatLines = logcat.entries.map { LogcatReader.sanitizeLine(it.format()) }
            val data = buildJsonObject {
                put("source", source)
                put("minLevel", levelName.lowercase())
                keyword?.let { put("keyword", it) }
                put("appLogEnabled", AppLog.enabled)
                put("appLogCount", appLines.size)
                put("logcatCount", logcatLines.size)
                put("logcatPidFiltered", logcat.pidFiltered)
                logcatError?.let { put("logcatError", it) }
                putJsonArray("appLogs") { appLines.forEach { add(it) } }
                putJsonArray("logcat") { logcatLines.forEach { add(it) } }
            }
            val parts = buildList {
                if (source != "logcat") {
                    add(if (AppLog.enabled) "应用日志 ${appLines.size} 条" else "应用日志已关闭")
                }
                if (source != "app") {
                    add(if (logcatError != null) "logcat 读取失败（${logcatLines.size} 条）" else "logcat ${logcatLines.size} 条")
                }
            }
            val summary = buildString {
                append("读取日志（最低级别 $levelName")
                if (keyword != null) append("，关键词「$keyword」")
                append("）：")
                append(parts.joinToString("、"))
                append("。")
            }
            return ToolResult.ok(summary, data)
        }
    }

    private inner class AppOpenTool : ToolHandler {
        override val spec = ToolSpec(
            name = ToolNames.APP_OPEN,
            description = "为白名单页面生成一个可点击的打开动作（按钮由用户自己点击，不会自动跳转）。目标示例：settings:subtitle、settings:playback、settings:network、history、favorites、follows、downloads、library、sources、feedback、netdisk。",
            inputSchema = objectSchema(
                "target" to stringSchema("白名单页面目标，例如 settings:playback、history、library"),
                required = listOf("target"),
            ),
            risk = RiskLevel.ReadApp,
            label = "准备打开页面",
        )

        override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
            val raw = args.str("target").orEmpty()
            val (target, label) = HarnessOpenTargets.canonical(raw)
                ?: return ToolResult.error("INVALID_ARGUMENTS", "「$raw」不在可打开页面白名单里")
            return ToolResult.ok(
                "已准备好入口：$label（需要用户点击才会打开）。",
                buildJsonObject { put("target", target) },
                listOf(NextAction("app.open", label, target)),
            )
        }
    }

    private inner class PlaybackControlTool : ToolHandler {
        override val spec = ToolSpec(
            name = ToolNames.PLAYBACK_CONTROL,
            description = "控制当前播放器，或打开线路 / 选集 / 字幕面板。命令绑定当前 sessionId；先读取 playback.get_snapshot 获取 sessionId。seek_to / seek_by 需要 value（毫秒）。",
            inputSchema = objectSchema(
                "action" to stringSchema(
                    "播放控制动作",
                    enum = listOf("play", "pause", "seek_to", "seek_by", "next", "previous", "show_episodes", "show_sources", "show_subtitles"),
                ),
                "value" to numberSchema("seek_to 的目标毫秒或 seek_by 的增量毫秒", -3_600_000.0, 86_400_000.0),
                "sessionId" to stringSchema("playback.get_snapshot 返回的 sessionId；不匹配时拒绝执行"),
                required = listOf("action"),
            ),
            risk = RiskLevel.Controlled,
            label = "控制播放器",
        )

        private fun labelOf(action: String): String = when (action) {
            "play" -> "继续播放"
            "pause" -> "暂停播放"
            "seek_to" -> "跳转进度"
            "seek_by" -> "快进 / 快退"
            "next" -> "下一集"
            "previous" -> "上一集"
            "show_episodes" -> "打开选集面板"
            "show_sources" -> "打开线路面板"
            "show_subtitles" -> "打开字幕面板"
            else -> action
        }

        override fun approvalPreview(args: JsonObject): ApprovalPreview? {
            val action = args.str("action").orEmpty()
            val current = container.remote.bridge.current()
            val title = "允许${labelOf(action)}？"
            val detail = buildString {
                if (current != null) append("当前播放《${current.fullTitle}」。")
                val value = args["value"]?.let { (it as? JsonPrimitive)?.doubleOrNull }
                if (value != null) append("数值 ${value.toLong()} 毫秒。")
                append("只执行这一次播放器控制，不修改设置。")
            }
            return ApprovalPreview(title, detail)
        }

        override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
            val action = args.str("action").orEmpty()
            val bridge = container.remote.bridge
            val session = bridge.session.value ?: return ToolResult.error("NO_PLAYER", "当前没有正在播放的页面")
            val provided = args.str("sessionId")
            if (!provided.isNullOrBlank() && provided != session.id.toString()) {
                return ToolResult.error("STALE_SESSION", "播放会话已变化，请重新读取 playback.get_snapshot")
            }
            val value = args["value"]?.let { (it as? JsonPrimitive)?.doubleOrNull }
            val result: Boolean? = bridge.call(1_500) { control ->
                when (action) {
                    "play" -> { control.play(); true }
                    "pause" -> { control.pause(); true }
                    "seek_to" -> {
                        val target = value?.let { v -> v.toLong().coerceAtLeast(0) }
                        if (target != null) { control.seekTo(target); true } else false
                    }
                    "seek_by" -> {
                        if (value != null) { control.seekBy(value.toLong()); true } else false
                    }
                    "next" -> control.next()
                    "previous" -> control.previous()
                    "show_episodes" -> control.showPanel(PlaybackPanel.Episodes)
                    "show_sources" -> control.showPanel(PlaybackPanel.Sources)
                    "show_subtitles" -> control.showPanel(PlaybackPanel.Subtitles)
                    else -> false
                }
            }
            if (result == null) return ToolResult.error("NO_PLAYER", "播放页已经离开或没有响应")
            if ((action == "seek_to" || action == "seek_by") && value == null) return ToolResult.error("INVALID_ARGUMENTS", "$action 需要 value（毫秒）")
            if (!result) return ToolResult.error("ACTION_UNAVAILABLE", "当前播放器不支持${labelOf(action)}（例如已是最后一集或面板未打开）")
            return ToolResult.ok("已执行：${labelOf(action)}" + (value?.let { "（${it.toLong()} ms）" } ?: "") + "。", buildJsonObject { put("action", action); put("sessionId", session.id.toString()) })
        }
    }

    // ------------------------------------------------------------------ 收藏 / 历史写操作

    private inner class FavoritesUpdateTool : ToolHandler {
        override val spec = ToolSpec(
            name = ToolNames.FAVORITES_UPDATE,
            description = "修改收藏：add（新增收藏，需要 sourceKey、vodId 与 name）、remove（移除收藏）、follow（设为追更）、unfollow（取消追更）。每次只操作指定的一部，必须由用户确认。",
            inputSchema = objectSchema(
                "action" to stringSchema("收藏动作", enum = listOf("add", "remove", "follow", "unfollow")),
                "sourceKey" to stringSchema("来源 key（来自 favorites.list 或 vod 结果）"),
                "vodId" to stringSchema("影片 id"),
                "name" to stringSchema("片名（add 时提供）"),
                "pic" to stringSchema("海报地址（可选，仅本机保存）"),
                "siteName" to stringSchema("来源名称（可选）"),
                "remarks" to stringSchema("备注 / 集数说明（可选）"),
                required = listOf("action", "sourceKey", "vodId"),
            ),
            risk = RiskLevel.Write,
            label = "修改收藏",
        )

        private fun labelOf(action: String) = when (action) {
            "add" -> "加入收藏"
            "remove" -> "移除收藏"
            "follow" -> "设为追更"
            "unfollow" -> "取消追更"
            else -> action
        }

        override fun approvalPreview(args: JsonObject): ApprovalPreview? {
            val action = args.str("action").orEmpty()
            val sk = args.str("sourceKey").orEmpty()
            val vid = args.str("vodId").orEmpty()
            val name = args.str("name")?.takeIf { it.isNotBlank() } ?: favoriteTitles[keyOf(sk, vid)] ?: vid
            return ApprovalPreview("允许${labelOf(action)}「$name」？", "只修改这一部影片的收藏 / 追更状态，不删除观看记录或文件。")
        }

        override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
            val action = args.str("action").orEmpty()
            val sourceKey = args.str("sourceKey").orEmpty().trim()
            val vodId = args.str("vodId").orEmpty().trim()
            if (sourceKey.isEmpty() || vodId.isEmpty()) return ToolResult.error("INVALID_ARGUMENTS", "sourceKey 与 vodId 不能为空")
            val key = keyOf(sourceKey, vodId)
            return when (action) {
                "add" -> {
                    val existing = container.favorites.get(sourceKey, vodId)
                    if (existing != null) return ToolResult.ok("「${existing.name}」已经在收藏里。", buildJsonObject { put("alreadyExists", true) })
                    val name = args.str("name")?.trim().orEmpty().ifBlank { favoriteTitles[key].orEmpty() }
                    if (name.isEmpty()) return ToolResult.error("INVALID_ARGUMENTS", "加入收藏需要 name（片名）")
                    container.favorites.add(
                        VodCollect(
                            sourceKey = sourceKey,
                            vodId = vodId,
                            updateTime = System.currentTimeMillis(),
                            name = name,
                            pic = args.str("pic"),
                            siteName = args.str("siteName").orEmpty(),
                            remarks = args.str("remarks"),
                            follow = false,
                        )
                    )
                    favoriteTitles[key] = name
                    ToolResult.ok("已把「$name」加入收藏。", buildJsonObject { put("action", action); put("name", name) }, listOf(NextAction("app.open", "打开收藏", "favorites")))
                }
                "remove" -> {
                    val existing = container.favorites.get(sourceKey, vodId) ?: return ToolResult.error("NOT_FOUND", "这部影片不在收藏里")
                    container.favorites.remove(sourceKey, vodId)
                    favoriteTitles.remove(key)
                    ToolResult.ok("已从收藏移除「${existing.name}」。", buildJsonObject { put("action", action); put("name", existing.name) }, listOf(NextAction("app.open", "打开收藏", "favorites")))
                }
                "follow", "unfollow" -> {
                    val existing = container.favorites.get(sourceKey, vodId) ?: return ToolResult.error("NOT_FOUND", "请先把这部影片加入收藏，再设置追更")
                    val follow = action == "follow"
                    container.favorites.update(existing.copy(follow = follow))
                    ToolResult.ok(if (follow) "已把「${existing.name}」设为追更。" else "已取消「${existing.name}」的追更。", buildJsonObject { put("action", action); put("name", existing.name); put("follow", follow) }, listOf(NextAction("app.open", "打开追更", "follows")))
                }
                else -> ToolResult.error("INVALID_ARGUMENTS", "未知收藏动作：$action")
            }
        }
    }

    private inner class HistoryDeleteTool : ToolHandler {
        override val spec = ToolSpec(
            name = ToolNames.HISTORY_DELETE,
            description = "删除明确指定的观看历史条目（最多 20 条，不能模糊全删）。只删除本机历史记录，不删除收藏、下载或文件；由用户确认，并可在结果卡片撤销一次。",
            inputSchema = objectSchema(
                "items" to objectArraySchema(
                    "要删除的历史条目，每项必须给出 sourceKey 与 vodId（来自 history.query）",
                    objectSchema(
                        "sourceKey" to stringSchema("来源 key"),
                        "vodId" to stringSchema("影片 id"),
                        required = listOf("sourceKey", "vodId"),
                    ),
                    minItems = 1,
                    maxItems = 20,
                ),
                required = listOf("items"),
            ),
            risk = RiskLevel.Write,
            label = "删除观看历史",
        )

        override fun approvalPreview(args: JsonObject): ApprovalPreview? {
            val items = args.objects("items")
            if (items.isEmpty()) return null
            val names = items.map { o ->
                val key = keyOf(o.str("sourceKey").orEmpty(), o.str("vodId").orEmpty())
                historyTitles[key] ?: o.str("vodId").orEmpty().ifBlank { "未知条目" }
            }
            return ApprovalPreview(
                "允许删除这 ${items.size} 条观看历史？",
                "将删除：${names.distinct().take(8).joinToString("、")}${if (names.size > 8) " 等 ${names.size} 条" else ""}。只删除本机观看历史，不删除收藏、下载或文件；删除后可在结果卡片撤销一次。",
            )
        }

        override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
            val items = args.objects("items")
            if (items.isEmpty()) return ToolResult.error("INVALID_ARGUMENTS", "至少指定一条历史记录")
            if (items.size > 20) return ToolResult.error("INVALID_ARGUMENTS", "一次最多删除 20 条历史记录")
            val seen = HashSet<String>()
            val pairs = items.mapNotNull { o ->
                val sk = o.str("sourceKey").orEmpty().trim()
                val vid = o.str("vodId").orEmpty().trim()
                if (sk.isEmpty() || vid.isEmpty()) return ToolResult.error("INVALID_ARGUMENTS", "每条记录都要有 sourceKey 与 vodId")
                (sk to vid).takeIf { seen.add("$sk\u0000$vid") }
            }
            if (seen.size != items.size) return ToolResult.error("INVALID_ARGUMENTS", "条目里有重复记录")
            val records = pairs.mapNotNull { (sk, vid) -> container.history.get(sk, vid) }.distinctBy { it.id }
            if (records.isEmpty()) return ToolResult.error("NOT_FOUND", "这些记录已经不在观看历史里")
            container.history.delete(records.map { it.id })
            records.forEach { historyTitles.remove(keyOf(it.sourceKey, it.vodId)) }
            val token = "undo_" + UUID.randomUUID().toString().replace("-", "").take(10)
            historyUndo[token] = records
            while (historyUndo.size > 4) historyUndo.keys.firstOrNull()?.let { historyUndo.remove(it) }
            val data = buildJsonObject {
                put("deleted", records.size)
                put("requested", items.size)
                put("skipped", items.size - records.size)
                put("undoToken", token)
                putJsonArray("titles") { records.take(10).forEach { add(it.vodName) } }
            }
            return ToolResult.ok(
                "已删除 ${records.size} 条观看历史${if (items.size > records.size) "（${items.size - records.size} 条已不存在）" else ""}。",
                data,
                listOf(NextAction("harness.undo_history", "撤销本次删除", token), NextAction("app.open", "打开观看历史", "history")),
            )
        }
    }
}
