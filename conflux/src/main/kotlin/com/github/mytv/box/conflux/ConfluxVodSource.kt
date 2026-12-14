package com.github.mytv.box.conflux

import com.github.mytv.box.tvbox.Episode
import com.github.mytv.box.tvbox.PlayLine
import com.github.mytv.box.tvbox.PlayTarget
import com.github.mytv.box.tvbox.Site
import com.github.mytv.box.tvbox.SourceEnv
import com.github.mytv.box.tvbox.VodClass
import com.github.mytv.box.tvbox.VodDetail
import com.github.mytv.box.tvbox.VodHome
import com.github.mytv.box.tvbox.VodItem
import com.github.mytv.box.tvbox.VodPage
import com.github.mytv.box.tvbox.VodSource
import com.github.mytv.box.tvbox.VodSourceProvider
import com.github.mytv.box.tvbox.VodStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okio.ByteString.Companion.toByteString
import okio.ByteString.Companion.decodeBase64

/**
 * 把一个 Conflux 扩展包接成 TVBox 的虚拟站点：widget 实例是分类，标签页切换实例；
 * list 意图的条目用文件夹卡片打开；详情与播放走同源包的 detail / playback 扩展。
 */
class ConfluxVodSource(
    override val site: Site,
    private val repo: ConfluxRepository,
) : VodSource {

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; isLenient = true }

    private fun record(): ConfluxPackageRecord? = repo.recordForSite(site.key)

    override suspend fun home(): VodHome = withContext(Dispatchers.IO) {
        val record = record() ?: return@withContext VodHome(emptyList(), emptyList())
        val instances = record.instances.mapNotNull { instance ->
            val ext = record.extension("widget", instance.extensionId) ?: return@mapNotNull null
            instance to ext
        }
        val classes = instances.map { (instance, ext) ->
            VodClass(typeId = instance.id, typeName = instanceTitle(record, instance, ext))
        }
        val first = instances.firstOrNull() ?: return@withContext VodHome(classes, emptyList())
        val (instance, ext) = first
        val page = runCatching {
            repo.widgetPage(record, ext, instance, FAMILY_HOME, tokenKey(record, "w", instance.id))
        }.getOrElse { e ->
            throw e.toUserError("首页加载失败")
        }
        VodHome(classes, page.items.map { listItem(record, it, ext.id, instance.id) })
    }

    override suspend fun category(typeId: String, page: Int, filters: Map<String, String>): VodPage = withContext(Dispatchers.IO) {
        val record = record() ?: return@withContext VodPage(page, page, emptyList())
        val instance = record.instances.firstOrNull { it.id == typeId }
        if (instance != null) {
            val ext = record.extension("widget", instance.extensionId)
                ?: return@withContext VodPage(page, page, emptyList())
            val key = tokenKey(record, "w", instance.id)
            if (page <= 1) repo.clearToken(key)
            val result = runCatching { repo.widgetPage(record, ext, instance, FAMILY_HOME, key) }
                .getOrElse { e -> throw e.toUserError("加载失败") }
            return@withContext VodPage(
                page = page,
                pageCount = if (result.next != null) page + 1 else page,
                items = result.items.map { listItem(record, it, ext.id, instance.id) },
            )
        }

        // intent: "list" 打开的文件夹：typeId 就是条目 vodId 里的 list 描述
        val payload = decodePayload(typeId) ?: return@withContext VodPage(page, page, emptyList())
        val list = payload.listId?.let { record.extension("list", it) }
            ?: repo.listExtension(record, payload.ref)
            ?: return@withContext VodPage(page, page, emptyList())
        val key = tokenKey(record, "l", "${list.id}:${payload.instanceId.orEmpty()}:${payload.ref.source}:${payload.ref.id}")
        if (page <= 1) {
            repo.clearToken(key)
            repo.setListTab(key, resolveDefaultTab(record, list, payload))
        }
        val result = runCatching {
            repo.listPage(record, list, payload.ref, payload.instanceId, repo.listTab(key), key)
        }.getOrElse { e -> throw e.toUserError("加载列表失败") }
        VodPage(
            page = page,
            pageCount = if (result.next != null) page + 1 else page,
            items = result.items.map { listItem(record, it, list.id, payload.instanceId) },
        )
    }

    override suspend fun detail(vodId: String): VodDetail? = withContext(Dispatchers.IO) {
        val payload = decodePayload(vodId) ?: return@withContext null
        val record = repo.state.value.packageById(payload.packageId) ?: return@withContext null
        val detailExt = repo.detailExtension(record, payload.ref)
        val detail = detailExt?.let { ext ->
            repo.detail(record, ext, payload.ref, payload.instanceId)
        }
        val playback = repo.playbackExtension(record, payload.ref)
        val episodes = detail?.episodes.orEmpty()
        val first = episodes.firstOrNull()

        var sources = emptyList<ConfluxPlaybackSource>()
        if (playback != null) {
            sources = runCatching {
                repo.sources(record, playback, payload.ref, payload.instanceId, first?.season, first?.episode)
            }.getOrElse { emptyList() }
            if (sources.isEmpty() && first != null) {
                sources = runCatching {
                    repo.sources(record, playback, payload.ref, payload.instanceId)
                }.getOrElse { emptyList() }
            }
        }

        val episodeList = if (episodes.isNotEmpty()) {
            episodes.map { ep ->
                Episode(
                    name = episodeName(ep),
                    url = encodeEpisode(payload, ep.season, ep.episode, ep.ref ?: payload.ref),
                )
            }
        } else {
            listOf(Episode("正片", encodeEpisode(payload, null, null, payload.ref)))
        }
        val lines = sources.mapIndexed { index, source ->
            PlayLine(flag = sourceLabel(source, index), episodes = episodeList)
        }.distinctBy { it.flag }

        val title = detail?.title?.takeIf { it.isNotBlank() } ?: payload.title.ifBlank { payload.ref.id }
        return@withContext VodDetail(
            vodId = vodId,
            vodName = title,
            vodPic = imageOf(detail) ?: payload.pic,
            typeName = detail?.genres?.joinToString(" ") { it.title }?.takeIf { it.isNotBlank() } ?: detail?.genre,
            vodYear = detail?.releaseDate?.take(4),
            vodRemarks = detail?.subtitle,
            vodActor = detail?.people?.joinToString(" / ") { it.title }?.takeIf { it.isNotBlank() },
            vodContent = detail?.overview ?: detail?.description,
            lines = lines,
        )
    }

    override suspend fun search(keyword: String, quick: Boolean): List<VodItem> = withContext(Dispatchers.IO) {
        val record = record() ?: return@withContext emptyList()
        repo.searchHits(record, keyword).map { hit -> listItem(record, hit.item, hit.extension.id, null) }
    }

    override suspend fun play(flag: String, episodeUrl: String, vipFlags: List<String>): PlayTarget = withContext(Dispatchers.IO) {
        val episode = decodeEpisode(episodeUrl) ?: throw ConfluxException.invalid("播放地址无效")
        val record = repo.state.value.packageById(episode.payload.packageId)
            ?: throw ConfluxException.notFound("扩展包已卸载")
        val playback = repo.playbackExtension(record, episode.ref)
            ?: throw ConfluxException.notFound("没有可用的播放扩展")
        val sources = repo.sources(
            record, playback, episode.ref, episode.payload.instanceId, episode.season, episode.episode,
        )
        if (sources.isEmpty()) throw ConfluxException.notFound("没有可用线路")
        val chosen = sources.firstOrNull { sourceLabel(it, 0) == flag || it.id == flag }
            ?: sources.firstOrNull { it.name == flag }
            ?: sources.first()

        // 播放器服务：字幕 / 弹幕 / 时间轴由用户在扩展管理里启用，与条目来自哪个小组件无关
        val title = episode.payload.title
        val subtitles = ArrayList<com.github.mytv.box.tvbox.Subtitle>()
        for (ext in repo.enabledExtensions(record, "subtitle")) {
            runCatching {
                val hit = repo.subtitleMatch(record, ext, episode.ref, title, episode.season, episode.episode).firstOrNull()
                    ?: return@runCatching
                val file = repo.subtitleFile(record, ext, hit) ?: return@runCatching
                val name = file.fileName ?: file.url
                subtitles += com.github.mytv.box.tvbox.Subtitle(
                    url = file.url,
                    name = hit.title,
                    lang = hit.language,
                    mimeType = subtitleMime(name),
                )
            }
        }

        val skips = ArrayList<com.github.mytv.box.tvbox.SkipSegment>()
        for (ext in repo.enabledExtensions(record, "timeline")) {
            val segments = runCatching {
                repo.timeline(record, ext, episode.ref, title, episode.season, episode.episode)
            }.getOrDefault(emptyList())
            if (segments.isNotEmpty()) {
                for (segment in segments) {
                    val type = when (segment.type) {
                        "intro" -> "opening"
                        "credits" -> "ending"
                        else -> "middle"
                    }
                    skips += com.github.mytv.box.tvbox.SkipSegment(
                        type = type,
                        startMs = (segment.start * 1000).toLong(),
                        endMs = (segment.end * 1000).toLong(),
                    )
                }
                break
            }
        }

        val cues = ArrayList<com.github.mytv.box.tvbox.danmaku.DanmakuItem>()
        for (ext in repo.enabledExtensions(record, "danmu")) {
            runCatching {
                val match = repo.danmuMatch(record, ext, episode.ref, title, episode.season, episode.episode).firstOrNull()
                    ?: return@runCatching
                val danmuEpisode = match.episode
                    ?: runCatching { repo.danmuEpisodes(record, ext, match) }.getOrDefault(emptyList())
                        .let { list -> list.firstOrNull { it.season == episode.season && it.episode == episode.episode } ?: list.firstOrNull() }
                val list = repo.danmuComments(record, ext, match, danmuEpisode)
                for (cue in list) {
                    cues += com.github.mytv.box.tvbox.danmaku.DanmakuItem(
                        timeMs = (cue.time * 1000).toLong().coerceAtLeast(0),
                        mode = when (cue.mode) {
                            "top" -> com.github.mytv.box.tvbox.danmaku.DanmakuItem.MODE_TOP
                            "bottom" -> com.github.mytv.box.tvbox.danmaku.DanmakuItem.MODE_BOTTOM
                            else -> com.github.mytv.box.tvbox.danmaku.DanmakuItem.MODE_SCROLL
                        },
                        color = colorOf(cue.color),
                        text = cue.text,
                    )
                }
            }
        }

        PlayTarget(
            url = chosen.url,
            headers = chosen.headers.orEmpty(),
            needsParse = false,
            flag = sourceLabel(chosen, 0),
            subtitles = subtitles,
            skips = skips,
            danmakuItems = cues.distinctBy { it.timeMs to it.text },
        )
    }

    override fun close() {}

    // ---- 映射 -----------------------------------------------------------------------------------

    private fun listItem(
        record: ConfluxPackageRecord,
        item: ConfluxListItem,
        extensionId: String,
        instanceId: String?,
    ): VodItem {
        val openList = if (item.intent == "list") repo.listExtension(record, item.ref) else null
        val payload = ConfluxRefPayload(
            ref = item.ref,
            packageId = record.id,
            extensionId = extensionId,
            instanceId = instanceId,
            title = item.title,
            pic = item.images?.poster ?: item.images?.backdrop ?: item.images?.cover,
            kind = if (openList != null) KIND_LIST else KIND_DETAIL,
            listId = openList?.id,
        )
        return VodItem(
            vodId = encodePayload(payload),
            vodName = item.title.ifBlank { item.ref.id },
            vodPic = item.images?.poster ?: item.images?.backdrop ?: item.images?.cover,
            vodRemarks = item.subtitle,
            vodYear = item.releaseDate?.take(4),
            vodTag = if (openList != null) "folder" else null,
            style = if (openList != null) VodStyle(type = "list") else null,
            typeName = item.genre,
            vodContent = item.overview ?: item.description ?: item.subtitle,
        )
    }

    private fun instanceTitle(record: ConfluxPackageRecord, instance: ConfluxInstance, ext: ConfluxExtension): String =
        instance.title?.takeIf { it.isNotBlank() }
            ?: ext.title.ifBlank { ext.id }

    private fun imageOf(detail: ConfluxDetail?): String? =
        detail?.images?.detailPoster
            ?: detail?.images?.poster
            ?: detail?.images?.backdrop
            ?: detail?.images?.cover

    private fun episodeName(ep: ConfluxEpisode): String {
        val base = ep.title?.takeIf { it.isNotBlank() }
            ?: "第 ${ep.episode} 集"
        return if (ep.season > 0) "S${ep.season} $base" else base
    }

    private fun sourceLabel(source: ConfluxPlaybackSource, index: Int): String =
        source.name.ifBlank { source.id.ifBlank { "线路 ${index + 1}" } }

    private suspend fun resolveDefaultTab(
        record: ConfluxPackageRecord,
        ext: ConfluxExtension,
        payload: ConfluxRefPayload,
    ): String? = runCatching {
        repo.listTabs(record, ext, payload.ref, payload.instanceId)?.let { (tabs, default) ->
            tabs.firstOrNull { it.id == default }?.id ?: tabs.firstOrNull()?.id
        }
    }.getOrNull()

    // ---- 编码 -----------------------------------------------------------------------------------

    private fun tokenKey(record: ConfluxPackageRecord, kind: String, id: String): String =
        "${record.id}\u0000$kind\u0000$id"

    private fun encodePayload(payload: ConfluxRefPayload): String =
        PAYLOAD_PREFIX + json.encodeToString(ConfluxRefPayload.serializer(), payload).toByteArray(Charsets.UTF_8).toByteString().base64Url()

    private fun decodePayload(value: String): ConfluxRefPayload? {
        if (!value.startsWith(PAYLOAD_PREFIX)) return null
        val text = value.removePrefix(PAYLOAD_PREFIX).decodeBase64()?.utf8() ?: return null
        return runCatching { json.decodeFromString(ConfluxRefPayload.serializer(), text) }.getOrNull()
    }

    private fun encodeEpisode(payload: ConfluxRefPayload, season: Int?, episode: Int?, ref: MediaRef): String {
        val body = ConfluxEpisodePayload(payload = payload, season = season, episode = episode, ref = ref)
        return EPISODE_PREFIX + json.encodeToString(ConfluxEpisodePayload.serializer(), body).toByteArray(Charsets.UTF_8).toByteString().base64Url()
    }

    private fun decodeEpisode(value: String): ConfluxEpisodePayload? {
        if (!value.startsWith(EPISODE_PREFIX)) return null
        val text = value.removePrefix(EPISODE_PREFIX).decodeBase64()?.utf8() ?: return null
        return runCatching { json.decodeFromString(ConfluxEpisodePayload.serializer(), text) }.getOrNull()
    }

    private fun subtitleMime(name: String): String? = when (name.substringAfterLast('.', "").lowercase()) {
        "vtt" -> "text/vtt"
        "srt" -> "application/x-subrip"
        "ass", "ssa" -> "text/x-ssa"
        "sup" -> "application/x-ps-pgs"
        "sub" -> "application/x-subviewer"
        "ttml" -> "application/ttml+xml"
        else -> null
    }

    private fun colorOf(value: String?): Int {
        val hex = value?.trim()?.removePrefix("#") ?: return com.github.mytv.box.tvbox.danmaku.DanmakuItem.DEFAULT_COLOR
        if (hex.length != 6) return com.github.mytv.box.tvbox.danmaku.DanmakuItem.DEFAULT_COLOR
        return hex.toIntOrNull(16) ?: com.github.mytv.box.tvbox.danmaku.DanmakuItem.DEFAULT_COLOR
    }

    private fun Throwable.toUserError(prefix: String): ConfluxException = when (this) {
        is ConfluxException -> this
        else -> ConfluxException.unavailable("$prefix：${message ?: "未知错误"}", this)
    }

    companion object {
        const val FAMILY_HOME = "large"
        private const val PAYLOAD_PREFIX = "cfx:"
        private const val EPISODE_PREFIX = "cfxe:"
        private const val KIND_DETAIL = "detail"
        private const val KIND_LIST = "list"
    }
}

/** 条目 / 列表入口的身份：ref + 产出它的包与实例。 */
@Serializable
data class ConfluxRefPayload(
    val ref: MediaRef,
    val packageId: String,
    val extensionId: String,
    val instanceId: String? = null,
    val title: String = "",
    val pic: String? = null,
    val kind: String = "detail",
    val listId: String? = null,
)

@Serializable
data class ConfluxEpisodePayload(
    val payload: ConfluxRefPayload,
    val season: Int? = null,
    val episode: Int? = null,
    /** 选集可能带自己的 ref；缺省沿用详情的 ref。 */
    val ref: MediaRef,
)

/** 站点工厂：把 `conflux:` 开头的虚拟站点交给 [ConfluxVodSource]。 */
class ConfluxVodSourceProvider(private val repo: ConfluxRepository) : VodSourceProvider {

    override fun supports(site: Site): Boolean = site.key.startsWith(ConfluxRepository.SITE_PREFIX)

    override fun create(site: Site, env: SourceEnv): VodSource = ConfluxVodSource(site, repo)
}
