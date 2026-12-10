package com.github.mytv.box.media.emby

import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.internal.NetResponse
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import java.time.Instant

enum class SortOrder { Ascending, Descending }

/** 条目筛选（`Filters`）。 */
enum class ItemFilter { IsPlayed, IsUnplayed, IsFavorite, IsResumable, IsFolder, IsNotFolder, Likes, Dislikes }

/**
 * `GET /Items` 的查询（§10.5）：分页（[startIndex] + [limit]）、排序、筛选。
 * 列表参数用逗号拼接；null / 空列表的参数不发送。
 */
data class EmbyItemQuery(
    val parentId: String? = null,
    val includeItemTypes: List<String> = emptyList(),
    val excludeItemTypes: List<String> = emptyList(),
    val mediaTypes: List<String> = emptyList(),
    val recursive: Boolean = true,
    val sortBy: List<String> = listOf(EmbySortBy.SORT_NAME),
    val sortOrder: SortOrder = SortOrder.Ascending,
    val startIndex: Int = 0,
    val limit: Int? = 60,
    val filters: List<ItemFilter> = emptyList(),
    val genres: List<String> = emptyList(),
    val years: List<Int> = emptyList(),
    val tags: List<String> = emptyList(),
    val studioIds: List<String> = emptyList(),
    val personIds: List<String> = emptyList(),
    val searchTerm: String? = null,
    val nameStartsWith: String? = null,
    val isPlayed: Boolean? = null,
    val isFavorite: Boolean? = null,
    val hasSubtitles: Boolean? = null,
    val is4K: Boolean? = null,
    val isHd: Boolean? = null,
    val fields: List<String> = EmbyClient.LIST_FIELDS,
    val enableImageTypes: List<String> = listOf("Primary", "Backdrop", "Logo", "Thumb"),
    val imageTypeLimit: Int = 1,
    /** 其它原样透传的参数。 */
    val extra: Map<String, String> = emptyMap(),
) {
    internal fun toQuery(): Map<String, String?> = buildMap {
        put("parentId", parentId)
        put("includeItemTypes", includeItemTypes.joinOrNull())
        put("excludeItemTypes", excludeItemTypes.joinOrNull())
        put("mediaTypes", mediaTypes.joinOrNull())
        put("recursive", recursive.toString())
        put("sortBy", sortBy.joinOrNull())
        put("sortOrder", sortOrder.name)
        put("startIndex", startIndex.toString())
        put("limit", limit?.toString())
        put("filters", filters.joinToString(",") { it.name }.ifEmpty { null })
        put("genres", genres.takeIf { it.isNotEmpty() }?.joinToString("|"))
        put("years", years.takeIf { it.isNotEmpty() }?.joinToString(","))
        put("tags", tags.takeIf { it.isNotEmpty() }?.joinToString("|"))
        put("studioIds", studioIds.joinOrNull())
        put("personIds", personIds.joinOrNull())
        put("searchTerm", searchTerm?.takeIf(String::isNotBlank))
        put("nameStartsWith", nameStartsWith?.takeIf(String::isNotBlank))
        put("isPlayed", isPlayed?.toString())
        put("isFavorite", isFavorite?.toString())
        put("hasSubtitles", hasSubtitles?.toString())
        put("is4K", is4K?.toString())
        put("isHd", isHd?.toString())
        put("fields", fields.joinOrNull())
        put("enableImageTypes", enableImageTypes.joinOrNull())
        put("imageTypeLimit", imageTypeLimit.toString())
        put("enableUserData", "true")
        putAll(extra)
    }

    private fun List<String>.joinOrNull(): String? = takeIf { it.isNotEmpty() }?.joinToString(",")
}

enum class EmbyImageType { Primary, Backdrop, Logo, Thumb, Banner, Art, Disc, Box, Screenshot, Chapter, Profile }

/** 图片参数（§10.6）。 */
data class ImageOptions(
    val maxWidth: Int? = null,
    val maxHeight: Int? = null,
    val fillWidth: Int? = null,
    val fillHeight: Int? = null,
    val quality: Int? = 90,
    /** 缓存标签（`ImageTags`）；带上后服务器返回长缓存头。 */
    val tag: String? = null,
    /** `Jpg` / `Png` / `Webp`。 */
    val format: String? = null,
    /** 已看进度角标（0..100）。 */
    val percentPlayed: Double? = null,
    /** 未看集数角标。 */
    val unplayedCount: Int? = null,
    val blur: Int? = null,
    val index: Int? = null,
)

/**
 * 已登录的 Emby / Jellyfin 客户端（§10.5–§10.10）。两家的路由差异在这里抹平：
 * | 能力 | Jellyfin ≥ 10.9 | Emby / 老 Jellyfin |
 * | --- | --- | --- |
 * | 媒体库视图 | `/UserViews?userId=` | `/Users/{uid}/Views` |
 * | 条目列表 | `/Items?userId=` | `/Users/{uid}/Items` |
 * | 单项 | `/Items/{id}?userId=` | `/Users/{uid}/Items/{id}` |
 * | 继续观看 | `/UserItems/Resume?userId=` | `/Users/{uid}/Items/Resume` |
 * | 最近添加 | `/Items/Latest?userId=` | `/Users/{uid}/Items/Latest` |
 * | 已看 / 收藏 | `/UserPlayedItems/{id}`、`/UserFavoriteItems/{id}` | `/Users/{uid}/PlayedItems/{id}`、`/Users/{uid}/FavoriteItems/{id}` |
 * | URL 令牌 | `ApiKey=` | `api_key=` |
 * | WebSocket | `/socket` | `/embywebsocket` |
 */
class EmbyClient(val session: EmbySession, identity: ClientIdentity, client: OkHttpClient) {

    val server: EmbyServer get() = session.server
    private val identity = identity.copy(deviceId = session.deviceId)
    internal val http = EmbyHttp(session.server, this.identity, session.accessToken, client)
    private val userId = session.userId
    private val modern = session.server.usesModernJellyfinApi

    /** 请求图片 / 流媒体时要带的头（ExoPlayer、Coil 用）。 */
    fun authHeaders(): Map<String, String> = http.authHeaders()

    // ------------------------------------------------------------------ 媒体库与首页

    /** 媒体库视图（S15「媒体库」）。 */
    suspend fun userViews(): List<EmbyItem> {
        val page = if (server.isJellyfin) {
            try {
                getPage("UserViews", mapOf("userId" to userId))
            } catch (e: MediaException) {
                if (e.kind != MediaErrorKind.NotFound) throw e
                getPage("Users/$userId/Views")
            }
        } else {
            getPage("Users/$userId/Views")
        }
        return page.items
    }

    /** 某个媒体库里某类条目的数量（「电影 486 部」）。 */
    suspend fun count(parentId: String?, includeItemTypes: List<String>): Int =
        items(EmbyItemQuery(parentId = parentId, includeItemTypes = includeItemTypes, limit = 0, fields = emptyList(), enableImageTypes = emptyList())).totalRecordCount

    /** 继续观看。 */
    suspend fun resume(limit: Int = 16, parentId: String? = null, mediaTypes: List<String> = listOf("Video")): List<EmbyItem> {
        val query = mapOf(
            "limit" to limit.toString(),
            "parentId" to parentId,
            "mediaTypes" to mediaTypes.joinToString(",").ifEmpty { null },
            "fields" to LIST_FIELDS.joinToString(","),
            "enableImageTypes" to "Primary,Backdrop,Thumb,Logo",
            "imageTypeLimit" to "1",
            "enableUserData" to "true",
        )
        return if (modern) getPage("UserItems/Resume", query + ("userId" to userId)).items else getPage("Users/$userId/Items/Resume", query).items
    }

    /** 下一集（S15「下一集」）；[seriesId] 给定时只查这部剧（详情页的续播按钮）。 */
    suspend fun nextUp(limit: Int = 16, seriesId: String? = null, parentId: String? = null): List<EmbyItem> = getPage(
        "Shows/NextUp",
        mapOf(
            "userId" to userId,
            "limit" to limit.toString(),
            "seriesId" to seriesId,
            "parentId" to parentId,
            "fields" to LIST_FIELDS.joinToString(","),
            "enableImageTypes" to "Primary,Backdrop,Thumb,Logo",
            "imageTypeLimit" to "1",
            "enableUserData" to "true",
        ),
    ).items

    /** 最近添加（按媒体库分别取：传视图 id 作 [parentId]）。 */
    suspend fun latest(parentId: String? = null, limit: Int = 16, includeItemTypes: List<String> = emptyList(), groupItems: Boolean = true): List<EmbyItem> {
        val query = mapOf(
            "parentId" to parentId,
            "limit" to limit.toString(),
            "includeItemTypes" to includeItemTypes.joinToString(",").ifEmpty { null },
            "groupItems" to groupItems.toString(),
            "fields" to LIST_FIELDS.joinToString(","),
            "enableImageTypes" to "Primary,Backdrop,Thumb,Logo",
            "imageTypeLimit" to "1",
            "enableUserData" to "true",
        )
        val response = if (modern) http.get("Items/Latest", query + ("userId" to userId)) else http.get("Users/$userId/Items/Latest", query)
        return http.decode(response, ListSerializer(EmbyItem.serializer()))
    }

    /** 分页、排序、筛选的条目列表（海报墙）。 */
    suspend fun items(query: EmbyItemQuery): EmbyPage =
        if (server.isJellyfin) getPage("Items", query.toQuery() + ("userId" to userId)) else getPage("Users/$userId/Items", query.toQuery())

    /** 搜索电影、剧集、集。 */
    suspend fun search(
        term: String,
        includeItemTypes: List<String> = listOf(EmbyItemTypes.MOVIE, EmbyItemTypes.SERIES, EmbyItemTypes.EPISODE),
        limit: Int = 50,
    ): List<EmbyItem> = items(
        EmbyItemQuery(searchTerm = term, includeItemTypes = includeItemTypes, recursive = true, limit = limit, sortBy = listOf(EmbySortBy.SORT_NAME)),
    ).items

    /** 单项详情（含演职员、版本、轨道、外部 id）。 */
    suspend fun item(itemId: String): EmbyItem {
        val query = mapOf("fields" to DETAIL_FIELDS.joinToString(","))
        val response = if (modern) http.get("Items/$itemId", query + ("userId" to userId)) else http.get("Users/$userId/Items/$itemId", query)
        return http.decode(response, EmbyItem.serializer())
    }

    /** 剧的所有季（`UserData.UnplayedItemCount` 是未看集数）。 */
    suspend fun seasons(seriesId: String): List<EmbyItem> = getPage(
        "Shows/$seriesId/Seasons",
        mapOf("userId" to userId, "fields" to LIST_FIELDS.joinToString(","), "enableUserData" to "true", "enableImages" to "true"),
    ).items

    /** 一季的集（[seasonId] 为 null 时返回全剧所有集）。 */
    suspend fun episodes(seriesId: String, seasonId: String? = null, startIndex: Int? = null, limit: Int? = null): List<EmbyItem> = getPage(
        "Shows/$seriesId/Episodes",
        mapOf(
            "userId" to userId,
            "seasonId" to seasonId,
            "startIndex" to startIndex?.toString(),
            "limit" to limit?.toString(),
            "fields" to (LIST_FIELDS + listOf("MediaSources", "MediaStreams")).joinToString(","),
            "enableUserData" to "true",
            "enableImages" to "true",
        ),
    ).items

    /** 相似内容。 */
    suspend fun similar(itemId: String, limit: Int = 12): List<EmbyItem> =
        getPage("Items/$itemId/Similar", mapOf("userId" to userId, "limit" to limit.toString(), "fields" to LIST_FIELDS.joinToString(","))).items

    /** 花絮（特别收录）。 */
    suspend fun specialFeatures(itemId: String): List<EmbyItem> {
        val response = if (modern) http.get("Items/$itemId/SpecialFeatures", mapOf("userId" to userId)) else http.get("Users/$userId/Items/$itemId/SpecialFeatures")
        return http.decode(response, ListSerializer(EmbyItem.serializer()))
    }

    /** 某媒体库下的类型（筛选用）。 */
    suspend fun genres(parentId: String? = null, includeItemTypes: List<String> = emptyList()): List<EmbyItem> = getPage(
        "Genres",
        mapOf("userId" to userId, "parentId" to parentId, "includeItemTypes" to includeItemTypes.joinToString(",").ifEmpty { null }, "sortBy" to "SortName"),
    ).items

    private suspend fun getPage(path: String, query: Map<String, String?> = emptyMap()): EmbyPage = decodePage(http.get(path, query))

    /** 有的端点直接回数组，有的回 `{Items, TotalRecordCount}`，两种都认。 */
    private fun decodePage(response: NetResponse): EmbyPage {
        val text = response.text().trimStart()
        return if (text.startsWith("[")) {
            val items = http.decode(response, ListSerializer(EmbyItem.serializer()))
            EmbyPage(items, items.size, 0)
        } else {
            http.decode(response, EmbyPage.serializer())
        }
    }

    // ------------------------------------------------------------------ 图片

    /**
     * 图片地址 `/Items/{id}/Images/{type}[/{index}]`（§10.6）。[withToken] = true 时把令牌放进 URL
     * （给不能带请求头的加载器；Jellyfin 用 `ApiKey`，Emby 用 `api_key`）。
     */
    fun imageUrl(itemId: String, type: EmbyImageType, options: ImageOptions = ImageOptions(), withToken: Boolean = false): String {
        val path = buildString {
            append("Items/").append(itemId).append("/Images/").append(type.name)
            options.index?.let { append('/').append(it) }
        }
        val query = buildMap {
            put("maxWidth", options.maxWidth?.toString())
            put("maxHeight", options.maxHeight?.toString())
            put("fillWidth", options.fillWidth?.toString())
            put("fillHeight", options.fillHeight?.toString())
            put("quality", options.quality?.toString())
            put("tag", options.tag)
            put("format", options.format)
            put("percentPlayed", options.percentPlayed?.let { "%.1f".format(java.util.Locale.ROOT, it) })
            put("unplayedCount", options.unplayedCount?.toString())
            put("blur", options.blur?.toString())
            if (withToken) put(server.tokenQueryName, session.accessToken)
        }
        return http.url(path, query).toString()
    }

    /**
     * 按条目挑图：没有自己的图时用父级（集 → 剧，季 → 剧）。没有可用图返回 null（界面用占位图，不去猜）。
     * - Primary：自身 → 剧（`SeriesPrimaryImageTag`）；
     * - Backdrop：自身 → `ParentBackdropItemId`；
     * - Logo：自身 → `ParentLogoItemId`；
     * - Thumb：自身 → `ParentThumbItemId` → Backdrop。
     */
    fun imageFor(item: EmbyItem, type: EmbyImageType, maxWidth: Int? = null, withToken: Boolean = false): String? {
        fun url(id: String, tag: String, index: Int? = null) =
            imageUrl(id, type, ImageOptions(maxWidth = maxWidth, tag = tag, index = index), withToken)
        return when (type) {
            EmbyImageType.Primary -> item.imageTags["Primary"]?.let { url(item.id, it) }
                ?: item.seriesPrimaryImageTag?.let { tag -> item.seriesId?.let { url(it, tag) } }
            EmbyImageType.Backdrop -> item.backdropImageTags.firstOrNull()?.let { url(item.id, it, 0) }
                ?: item.parentBackdropImageTags.firstOrNull()?.let { tag -> item.parentBackdropItemId?.let { url(it, tag, 0) } }
            EmbyImageType.Logo -> item.imageTags["Logo"]?.let { url(item.id, it) }
                ?: item.parentLogoImageTag?.let { tag -> item.parentLogoItemId?.let { url(it, tag) } }
            EmbyImageType.Thumb -> item.imageTags["Thumb"]?.let { url(item.id, it) }
                ?: item.parentThumbImageTag?.let { tag -> item.parentThumbItemId?.let { url(it, tag) } }
                ?: imageFor(item, EmbyImageType.Backdrop, maxWidth, withToken)
            else -> item.imageTags[type.name]?.let { url(item.id, it) }
        }
    }

    /** 演职员头像。 */
    fun personImageUrl(person: EmbyPerson, maxWidth: Int = 300, withToken: Boolean = false): String? =
        person.primaryImageTag?.let { imageUrl(person.id, EmbyImageType.Primary, ImageOptions(maxWidth = maxWidth, tag = it), withToken) }

    // ------------------------------------------------------------------ 播放

    /** 播放协商（§10.7）。返回各版本及其将采用的播放方式。 */
    suspend fun playbackInfo(request: PlaybackRequest): EmbyPlaybackInfo {
        val body = buildJsonObject {
            put("UserId", userId)
            put("DeviceProfile", DeviceProfiles.exoPlayer(request.capabilities, server.kind, identity.client))
            put("MaxStreamingBitrate", request.maxStreamingBitrate ?: request.capabilities.maxStreamingBitrate)
            put("StartTimeTicks", EmbyTicks.fromMillis(request.startPositionMillis))
            request.audioStreamIndex?.let { put("AudioStreamIndex", it) }
            request.subtitleStreamIndex?.let { put("SubtitleStreamIndex", it) }
            request.mediaSourceId?.let { put("MediaSourceId", it) }
            request.liveStreamId?.let { put("LiveStreamId", it) }
            put("MaxAudioChannels", request.capabilities.maxAudioChannels)
            put("EnableDirectPlay", request.enableDirectPlay)
            put("EnableDirectStream", request.enableDirectStream)
            put("EnableTranscoding", request.enableTranscoding)
            put("AllowVideoStreamCopy", true)
            put("AllowAudioStreamCopy", true)
            put("AutoOpenLiveStream", true)
            put("AlwaysBurnInSubtitleWhenTranscoding", false)
            request.playSessionId?.let { put("PlaySessionId", it) }
        }
        val response = http.post("Items/${request.itemId}/PlaybackInfo", mapOf("userId" to userId), body)
        val info = http.decode(response, PlaybackInfoResponse.serializer())
        info.errorCode?.let { code ->
            val message = when (code) {
                "NotAllowed" -> "服务器不允许这个账号播放"
                "NoCompatibleStream" -> "没有可播放的版本（服务器未开启转码且设备不支持）"
                "RateLimitExceeded" -> "服务器限制了同时播放数"
                else -> "服务器拒绝播放：$code"
            }
            throw MediaException(message, if (code == "NotAllowed") MediaErrorKind.Forbidden else MediaErrorKind.Unsupported)
        }
        if (info.mediaSources.isEmpty()) throw MediaException("这个条目没有可播放的文件", MediaErrorKind.NotFound)
        val playSessionId = info.playSessionId?.takeIf(String::isNotBlank) ?: request.playSessionId ?: java.util.UUID.randomUUID().toString().replace("-", "")
        return EmbyPlaybackInfo(request.itemId, playSessionId, info.mediaSources.map(EmbyPlayback::version), request)
    }

    /**
     * 选定版本后得到最终地址（S15「版本与播放方式」）。需要打开的直播流（`RequiresOpening`）在这里打开。
     * 播放方式优先级：直接播放 > 直接串流 > 转码（§10.7）。
     */
    suspend fun resolve(info: EmbyPlaybackInfo, version: EmbyVersion? = info.preferred): EmbyStream {
        val chosen = version ?: throw MediaException("没有可播放的版本", MediaErrorKind.Unsupported)
        var source = chosen.source
        if (source.requiresOpening && source.liveStreamId.isNullOrBlank()) {
            source = openLiveStream(source.openToken.orEmpty(), info.playSessionId, info.itemId, info.request)
        }
        return EmbyPlayback.resolve(this, info, source)
    }

    /** 协商 + 选默认版本 + 解析地址，一步到位。 */
    suspend fun play(request: PlaybackRequest): EmbyStream {
        val info = playbackInfo(request)
        val version = request.mediaSourceId?.let { id -> info.versions.firstOrNull { it.source.id == id } } ?: info.preferred
        return resolve(info, version)
    }

    /** 打开直播流（`POST /LiveStreams/Open`），返回可播放的 MediaSource。 */
    suspend fun openLiveStream(openToken: String, playSessionId: String, itemId: String, request: PlaybackRequest): EmbyMediaSource {
        val body = buildJsonObject {
            put("OpenToken", openToken)
            put("UserId", userId)
            put("PlaySessionId", playSessionId)
            put("ItemId", itemId)
            put("MaxStreamingBitrate", request.maxStreamingBitrate ?: request.capabilities.maxStreamingBitrate)
            put("StartTimeTicks", EmbyTicks.fromMillis(request.startPositionMillis))
            put("DeviceProfile", DeviceProfiles.exoPlayer(request.capabilities, server.kind, identity.client))
            put("EnableDirectPlay", request.enableDirectPlay)
            put("EnableDirectStream", request.enableDirectStream)
            put("AlwaysBurnInSubtitleWhenTranscoding", false)
        }
        val query = mapOf("userId" to userId, "playSessionId" to playSessionId, "itemId" to itemId, "openToken" to openToken)
        val response = http.post("LiveStreams/Open", query, body)
        return http.decode(response, LiveStreamResponse.serializer()).mediaSource
            ?: throw MediaException("直播流打开失败", MediaErrorKind.Server)
    }

    /** 关闭直播流（播放结束必须调，否则服务端 FFmpeg 不释放）。 */
    suspend fun closeLiveStream(liveStreamId: String) {
        http.post("LiveStreams/Close", mapOf("liveStreamId" to liveStreamId))
    }

    // ------------------------------------------------------------------ 进度上报

    /** 开始播放（`POST /Sessions/Playing`）。 */
    suspend fun reportPlaybackStart(stream: EmbyStream, positionMillis: Long, audioStreamIndex: Int? = null, subtitleStreamIndex: Int? = null) {
        http.post("Sessions/Playing", body = progressBody(stream, positionMillis, false, audioStreamIndex, subtitleStreamIndex, null))
    }

    /** 周期上报（约 10 秒一次；暂停 / 继续 / 换轨时立即报一次）。 */
    suspend fun reportPlaybackProgress(
        stream: EmbyStream,
        positionMillis: Long,
        isPaused: Boolean,
        audioStreamIndex: Int? = null,
        subtitleStreamIndex: Int? = null,
        eventName: String? = "TimeUpdate",
    ) {
        http.post("Sessions/Playing/Progress", body = progressBody(stream, positionMillis, isPaused, audioStreamIndex, subtitleStreamIndex, eventName))
    }

    /** 停止（`POST /Sessions/Playing/Stopped`）；转码时顺便让服务端结束编码，直播流随之关闭。 */
    suspend fun reportPlaybackStopped(stream: EmbyStream, positionMillis: Long, failed: Boolean = false) {
        val body = buildJsonObject {
            put("ItemId", stream.itemId)
            put("MediaSourceId", stream.mediaSourceId)
            put("PlaySessionId", stream.playSessionId)
            put("PositionTicks", EmbyTicks.fromMillis(positionMillis))
            stream.liveStreamId?.let { put("LiveStreamId", it) }
            put("Failed", failed)
        }
        http.post("Sessions/Playing/Stopped", body = body)
        if (stream.playMethod == PlayMethod.Transcode) {
            runCatching { http.delete("Videos/ActiveEncodings", mapOf("deviceId" to identity.deviceId, "playSessionId" to stream.playSessionId)) }
        }
        stream.liveStreamId?.takeIf { stream.source.requiresClosing }?.let { runCatching { closeLiveStream(it) } }
    }

    private fun progressBody(stream: EmbyStream, positionMillis: Long, isPaused: Boolean, audio: Int?, subtitle: Int?, eventName: String?) = buildJsonObject {
        put("ItemId", stream.itemId)
        put("MediaSourceId", stream.mediaSourceId)
        put("PlaySessionId", stream.playSessionId)
        put("PositionTicks", EmbyTicks.fromMillis(positionMillis))
        put("CanSeek", !stream.source.isInfiniteStream)
        put("IsPaused", isPaused)
        put("IsMuted", false)
        put("PlayMethod", stream.playMethod.name)
        put("RepeatMode", "RepeatNone")
        (audio ?: stream.defaultAudioIndex)?.let { put("AudioStreamIndex", it) }
        (subtitle ?: stream.defaultSubtitleIndex)?.let { put("SubtitleStreamIndex", it) }
        stream.liveStreamId?.let { put("LiveStreamId", it) }
        eventName?.let { put("EventName", it) }
    }

    // ------------------------------------------------------------------ 用户数据

    /** 标记已看 / 取消已看；返回新的用户数据（解析不出时为 null）。界面先改、失败再回滚。 */
    suspend fun setPlayed(itemId: String, played: Boolean): EmbyUserData? {
        val response = if (modern) {
            if (played) http.post("UserPlayedItems/$itemId", mapOf("userId" to userId)) else http.delete("UserPlayedItems/$itemId", mapOf("userId" to userId))
        } else {
            if (played) http.post("Users/$userId/PlayedItems/$itemId") else http.delete("Users/$userId/PlayedItems/$itemId")
        }
        return runCatching { http.decode(response, EmbyUserData.serializer()) }.getOrNull()
    }

    /** 收藏 / 取消收藏。 */
    suspend fun setFavorite(itemId: String, favorite: Boolean): EmbyUserData? {
        val response = if (modern) {
            if (favorite) http.post("UserFavoriteItems/$itemId", mapOf("userId" to userId)) else http.delete("UserFavoriteItems/$itemId", mapOf("userId" to userId))
        } else {
            if (favorite) http.post("Users/$userId/FavoriteItems/$itemId") else http.delete("Users/$userId/FavoriteItems/$itemId")
        }
        return runCatching { http.decode(response, EmbyUserData.serializer()) }.getOrNull()
    }

    // ------------------------------------------------------------------ 直播电视

    /** 频道列表（带当前节目）。 */
    suspend fun liveChannels(startIndex: Int = 0, limit: Int = 300, addCurrentProgram: Boolean = true): EmbyPage = getPage(
        "LiveTv/Channels",
        mapOf(
            "userId" to userId,
            "startIndex" to startIndex.toString(),
            "limit" to limit.toString(),
            "addCurrentProgram" to addCurrentProgram.toString(),
            "enableImages" to "true",
            "enableUserData" to "true",
            "fields" to "PrimaryImageAspectRatio,ChannelInfo,Overview",
        ),
    )

    /** 节目单：[channelIds] 的节目，开始时间在 [minStartMillis, maxStartMillis] 之间。 */
    suspend fun programs(
        channelIds: List<String>,
        minStartMillis: Long? = null,
        maxStartMillis: Long? = null,
        limit: Int = 500,
        isAiring: Boolean? = null,
    ): EmbyPage = getPage(
        "LiveTv/Programs",
        mapOf(
            "userId" to userId,
            "channelIds" to channelIds.joinToString(",").ifEmpty { null },
            "minStartDate" to minStartMillis?.let { Instant.ofEpochMilli(it).toString() },
            "maxStartDate" to maxStartMillis?.let { Instant.ofEpochMilli(it).toString() },
            "isAiring" to isAiring?.toString(),
            "limit" to limit.toString(),
            "sortBy" to "StartDate",
            "enableImages" to "true",
            "fields" to "Overview",
        ),
    )

    // ------------------------------------------------------------------ 其它

    /** 注销（服务端作废令牌）。 */
    suspend fun logout() {
        http.post("Sessions/Logout")
    }

    /**
     * WebSocket 地址（§10.11）：Jellyfin `/socket`，Emby `/embywebsocket`，令牌与设备 id 放查询串。
     * 连上后按 [EmbySocketMessages] 订阅与保活。
     */
    fun webSocketUrl(): String {
        val path = if (server.isJellyfin) "socket" else "embywebsocket"
        val url = http.url(path, mapOf(server.tokenQueryName to session.accessToken, "deviceId" to identity.deviceId)).toString()
        return url.replaceFirst("https://", "wss://").replaceFirst("http://", "ws://")
    }

    companion object {
        /** 列表页字段：Jellyfin 忽略它不认识的（如 `BasicSyncInfo`、`ProductionYear`），Emby 需要显式请求这些。 */
        val LIST_FIELDS: List<String> = listOf(
            "PrimaryImageAspectRatio", "Overview", "Genres", "ProductionYear", "PremiereDate", "DateCreated", "OriginalTitle",
            "ProviderIds", "ChildCount", "RecursiveItemCount", "MediaSourceCount", "BasicSyncInfo", "Status", "EndDate",
            "CommunityRating", "OfficialRating",
        )

        /** 详情页字段。 */
        val DETAIL_FIELDS: List<String> = LIST_FIELDS + listOf(
            "People", "Studios", "Taglines", "Tags", "GenreItems", "MediaSources", "MediaStreams", "Chapters", "RemoteTrailers",
            "ExternalUrls", "Path", "CriticRating", "Width", "Height", "SpecialFeatureCount", "LocalTrailerCount", "SeasonUserData",
        )
    }
}

/** WebSocket 消息（§10.11）。 */
object EmbySocketMessages {
    /** 客户端保活。 */
    const val KEEP_ALIVE = """{"MessageType":"KeepAlive","Data":0}"""

    fun start(messageType: String, period: String = "0,1500"): String = """{"MessageType":"${messageType}Start","Data":"$period"}"""

    fun stop(messageType: String): String = """{"MessageType":"${messageType}Stop"}"""

    /** 取出 `MessageType`（`LibraryChanged`、`UserDataChanged`、`ForceKeepAlive`……）；不是 JSON 返回 null。 */
    fun messageType(text: String): String? = runCatching {
        val element = EmbyJson.parseToJsonElement(text)
        (element as? kotlinx.serialization.json.JsonObject)?.get("MessageType")?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
    }.getOrNull()
}
