@file:OptIn(ExperimentalSerializationApi::class)

package com.github.mytv.box.media.emby

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy

// ---------------------------------------------------------------------------------------------
// Emby / Jellyfin 的数据模型（§10.4）。两家 JSON 都是 PascalCase：Kotlin 属性用 camelCase，
// 由 [EmbyJson] 的命名策略把首字母大写（`imageTags` ↔ `ImageTags`、`eTag` ↔ `ETag`）。
// 只收客户端用得到的字段；未知字段一律忽略，类型不符时回落默认值。
// ---------------------------------------------------------------------------------------------

/** Emby / Jellyfin 专用的宽松 JSON（PascalCase）。 */
val EmbyJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
    encodeDefaults = false
    namingStrategy = JsonNamingStrategy { _, _, name -> name.replaceFirstChar { it.uppercaseChar() } }
}

/** `GET /System/Info/Public`（无需认证）。 */
@Serializable
data class PublicSystemInfo(
    val localAddress: String? = null,
    val serverName: String? = null,
    val version: String? = null,
    val productName: String? = null,
    val operatingSystem: String? = null,
    val id: String? = null,
    val startupWizardCompleted: Boolean? = null,
)

/** 用户（`/Users/Public`、登录结果里的 `User`）。 */
@Serializable
data class EmbyUser(
    val name: String = "",
    val id: String = "",
    val serverId: String? = null,
    val primaryImageTag: String? = null,
    val hasPassword: Boolean = true,
    val hasConfiguredPassword: Boolean? = null,
    val lastLoginDate: String? = null,
    val lastActivityDate: String? = null,
    val policy: EmbyUserPolicy? = null,
)

@Serializable
data class EmbyUserPolicy(
    val isAdministrator: Boolean = false,
    val isHidden: Boolean = false,
    val isDisabled: Boolean = false,
    val enableMediaPlayback: Boolean = true,
    val enableLiveTvAccess: Boolean = true,
    val enableVideoPlaybackTranscoding: Boolean = true,
)

/** `POST /Users/AuthenticateByName` 的响应（`AuthenticationResult`）。 */
@Serializable
data class AuthenticationResult(
    val user: EmbyUser? = null,
    val accessToken: String? = null,
    val serverId: String? = null,
)

/** Jellyfin 快速连接状态（`QuickConnectResult`）。 */
@Serializable
data class QuickConnectState(
    val authenticated: Boolean = false,
    val secret: String = "",
    /** 6 位数字码，给用户念 / 输入。 */
    val code: String = "",
    val deviceId: String? = null,
    val deviceName: String? = null,
    val appName: String? = null,
    val dateAdded: String? = null,
)

@Serializable
data class NameIdPair(val name: String = "", val id: String = "")

/** 演职员（`BaseItemPerson`）。 */
@Serializable
data class EmbyPerson(
    val name: String = "",
    val id: String = "",
    val role: String? = null,
    /** `Actor` / `Director` / `Writer` / `Producer` / `GuestStar`…… */
    val type: String? = null,
    val primaryImageTag: String? = null,
)

/** 用户数据（已看 / 进度 / 收藏）。时间单位：ticks（100 ns，1 秒 = 10,000,000）。 */
@Serializable
data class EmbyUserData(
    val playbackPositionTicks: Long = 0,
    val playCount: Int = 0,
    val isFavorite: Boolean = false,
    val played: Boolean = false,
    val lastPlayedDate: String? = null,
    val unplayedItemCount: Int? = null,
    val playedPercentage: Double? = null,
    val key: String? = null,
) {
    val positionMillis: Long get() = EmbyTicks.toMillis(playbackPositionTicks)
}

@Serializable
data class EmbyMediaUrl(val name: String? = null, val url: String = "")

@Serializable
data class EmbyChapter(val startPositionTicks: Long = 0, val name: String? = null, val imageTag: String? = null)

/** 媒体轨道（`MediaStream`）。 */
@Serializable
data class EmbyMediaStream(
    /** `Video` / `Audio` / `Subtitle` / `EmbeddedImage` / `Data`。 */
    val type: String = "",
    val index: Int = -1,
    val codec: String? = null,
    val codecTag: String? = null,
    val language: String? = null,
    val title: String? = null,
    val displayTitle: String? = null,
    val isDefault: Boolean = false,
    val isForced: Boolean = false,
    val isHearingImpaired: Boolean = false,
    val isExternal: Boolean = false,
    val isTextSubtitleStream: Boolean = false,
    val supportsExternalStream: Boolean = false,
    /** `Encode`（烧录）/ `Embed`（容器内）/ `External`（单独地址）/ `Hls`（在清单里）/ `Drop`。 */
    val deliveryMethod: String? = null,
    val deliveryUrl: String? = null,
    val isExternalUrl: Boolean? = null,
    val path: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val bitRate: Long? = null,
    val bitDepth: Int? = null,
    val channels: Int? = null,
    val channelLayout: String? = null,
    val sampleRate: Int? = null,
    val profile: String? = null,
    val level: Double? = null,
    val averageFrameRate: Double? = null,
    val realFrameRate: Double? = null,
    val isInterlaced: Boolean = false,
    /** `SDR` / `HDR`。 */
    val videoRange: String? = null,
    /** `SDR` / `HDR10` / `HDR10Plus` / `HLG` / `DOVI` / `DOVIWithHDR10`……（Jellyfin）。 */
    val videoRangeType: String? = null,
    /** Emby 的 HDR 细分。 */
    val extendedVideoType: String? = null,
    val aspectRatio: String? = null,
)

/** 播放源（`MediaSourceInfo`）：同一集的一个文件 / 版本。 */
@Serializable
data class EmbyMediaSource(
    val id: String = "",
    /** `File` / `Http` / `Rtmp` / `Rtsp` / `Udp` / `Rtp` / `Ftp`。 */
    val protocol: String = "File",
    val path: String? = null,
    val type: String? = null,
    val container: String? = null,
    val size: Long? = null,
    val name: String? = null,
    val isRemote: Boolean = false,
    val eTag: String? = null,
    val runTimeTicks: Long? = null,
    val bitrate: Long? = null,
    val supportsDirectPlay: Boolean = false,
    val supportsDirectStream: Boolean = false,
    val supportsTranscoding: Boolean = false,
    val transcodingUrl: String? = null,
    val transcodingSubProtocol: String? = null,
    val transcodingContainer: String? = null,
    /** Emby 才有：服务端算好的直接串流地址。 */
    val directStreamUrl: String? = null,
    val mediaStreams: List<EmbyMediaStream> = emptyList(),
    val requiredHttpHeaders: Map<String, String> = emptyMap(),
    val liveStreamId: String? = null,
    val openToken: String? = null,
    val requiresOpening: Boolean = false,
    val requiresClosing: Boolean = false,
    val isInfiniteStream: Boolean = false,
    val defaultAudioStreamIndex: Int? = null,
    val defaultSubtitleStreamIndex: Int? = null,
    val videoType: String? = null,
)

/** 条目（`BaseItemDto`）：电影、剧、季、集、媒体库视图、频道、节目…… */
@Serializable
data class EmbyItem(
    val id: String = "",
    val name: String = "",
    val originalTitle: String? = null,
    val serverId: String? = null,
    /** `Movie` / `Series` / `Season` / `Episode` / `CollectionFolder` / `BoxSet` / `TvChannel` / `Program`…… */
    val type: String = "",
    val mediaType: String? = null,
    /** 媒体库视图的类型：`movies` / `tvshows` / `music` / `homevideos` / `livetv`…… */
    val collectionType: String? = null,
    val overview: String? = null,
    val taglines: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val studios: List<NameIdPair> = emptyList(),
    val genreItems: List<NameIdPair> = emptyList(),
    val people: List<EmbyPerson> = emptyList(),
    val productionYear: Int? = null,
    val premiereDate: String? = null,
    val endDate: String? = null,
    val dateCreated: String? = null,
    val communityRating: Double? = null,
    val criticRating: Double? = null,
    val officialRating: String? = null,
    val runTimeTicks: Long? = null,
    val parentId: String? = null,
    val seriesId: String? = null,
    val seriesName: String? = null,
    val seasonId: String? = null,
    val seasonName: String? = null,
    /** 季号（集的 `ParentIndexNumber`）。 */
    val parentIndexNumber: Int? = null,
    /** 集号 / 季号。 */
    val indexNumber: Int? = null,
    val indexNumberEnd: Int? = null,
    val isFolder: Boolean = false,
    val childCount: Int? = null,
    val recursiveItemCount: Int? = null,
    val container: String? = null,
    val status: String? = null,
    val imageTags: Map<String, String> = emptyMap(),
    val backdropImageTags: List<String> = emptyList(),
    val parentBackdropItemId: String? = null,
    val parentBackdropImageTags: List<String> = emptyList(),
    val parentLogoItemId: String? = null,
    val parentLogoImageTag: String? = null,
    val parentThumbItemId: String? = null,
    val parentThumbImageTag: String? = null,
    val seriesPrimaryImageTag: String? = null,
    val primaryImageAspectRatio: Double? = null,
    val imageBlurHashes: Map<String, Map<String, String>> = emptyMap(),
    val userData: EmbyUserData? = null,
    val mediaSources: List<EmbyMediaSource> = emptyList(),
    val mediaStreams: List<EmbyMediaStream> = emptyList(),
    val providerIds: Map<String, String> = emptyMap(),
    val remoteTrailers: List<EmbyMediaUrl> = emptyList(),
    val chapters: List<EmbyChapter> = emptyList(),
    val channelId: String? = null,
    val channelName: String? = null,
    val channelNumber: String? = null,
    val channelPrimaryImageTag: String? = null,
    val currentProgram: EmbyItem? = null,
    val startDate: String? = null,
    val isLive: Boolean? = null,
    val path: String? = null,
    val locationType: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val sortName: String? = null,
    val playAccess: String? = null,
    val canDelete: Boolean? = null,
    val canDownload: Boolean? = null,
    val specialFeatureCount: Int? = null,
    val localTrailerCount: Int? = null,
) {
    val runtimeMillis: Long? get() = runTimeTicks?.let(EmbyTicks::toMillis)
    val isPlayed: Boolean get() = userData?.played == true
    val isFavorite: Boolean get() = userData?.isFavorite == true

    /** 看了一半（有进度且没看完）。 */
    val isResumable: Boolean get() = (userData?.playbackPositionTicks ?: 0) > 0 && !isPlayed

    /** 已看百分比（0..100），没有返回 null。 */
    val playedPercent: Double? get() = userData?.playedPercentage
        ?: runTimeTicks?.takeIf { it > 0 }?.let { total -> userData?.playbackPositionTicks?.takeIf { it > 0 }?.let { it * 100.0 / total } }

    /** 「第 1 季第 8 集」/「第 8 集」/「特别篇」；不是集返回 null。 */
    val episodeLabel: String? get() {
        if (type != EmbyItemTypes.EPISODE) return null
        val s = parentIndexNumber
        val e = indexNumber ?: return null
        val end = indexNumberEnd?.takeIf { it > e }?.let { "-$it" }.orEmpty()
        return when {
            s == 0 -> "特别篇第 $e$end 集"
            s != null -> "第 $s 季第 $e$end 集"
            else -> "第 $e$end 集"
        }
    }

    /** `ProviderIds` 里的 TMDB / IMDb / TVDB 编号（键名大小写不一，统一取）。 */
    fun providerId(name: String): String? = providerIds.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.takeIf(String::isNotBlank)
}

/** 分页结果（`BaseItemDtoQueryResult`）。 */
@Serializable
data class EmbyPage(
    val items: List<EmbyItem> = emptyList(),
    val totalRecordCount: Int = 0,
    val startIndex: Int = 0,
)

/** `POST /Items/{id}/PlaybackInfo` 的响应。 */
@Serializable
data class PlaybackInfoResponse(
    val mediaSources: List<EmbyMediaSource> = emptyList(),
    val playSessionId: String? = null,
    /** `NotAllowed` / `NoCompatibleStream` / `RateLimitExceeded`。 */
    val errorCode: String? = null,
)

@Serializable
internal data class LiveStreamResponse(val mediaSource: EmbyMediaSource? = null)

/** 常用的条目类型名。 */
object EmbyItemTypes {
    const val MOVIE = "Movie"
    const val SERIES = "Series"
    const val SEASON = "Season"
    const val EPISODE = "Episode"
    const val BOX_SET = "BoxSet"
    const val COLLECTION_FOLDER = "CollectionFolder"
    const val VIDEO = "Video"
    const val MUSIC_VIDEO = "MusicVideo"
    const val TV_CHANNEL = "TvChannel"
    const val PROGRAM = "Program"
    const val LIVE_TV_PROGRAM = "LiveTvProgram"
    const val AUDIO = "Audio"
    const val PERSON = "Person"
}

/** 排序字段（`SortBy`）。 */
object EmbySortBy {
    const val SORT_NAME = "SortName"
    const val DATE_CREATED = "DateCreated"
    const val PREMIERE_DATE = "PremiereDate"
    const val PRODUCTION_YEAR = "ProductionYear"
    const val COMMUNITY_RATING = "CommunityRating"
    const val CRITIC_RATING = "CriticRating"
    const val DATE_PLAYED = "DatePlayed"
    const val RUNTIME = "Runtime"
    const val PLAY_COUNT = "PlayCount"
    const val RANDOM = "Random"
}

/** ticks 换算：1 tick = 100 ns，1 秒 = 10,000,000 ticks。 */
object EmbyTicks {
    const val PER_MILLISECOND = 10_000L
    const val PER_SECOND = 10_000_000L

    fun toMillis(ticks: Long): Long = ticks / PER_MILLISECOND

    fun fromMillis(millis: Long): Long = millis * PER_MILLISECOND
}
