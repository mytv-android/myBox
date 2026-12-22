package com.github.mytv.box.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.github.mytv.box.tvbox.Live
import com.github.mytv.box.tvbox.LocalFiles
import com.github.mytv.box.tvbox.live.EpgLoader
import com.github.mytv.box.tvbox.live.EpgNowNext
import com.github.mytv.box.tvbox.live.EpgProgramme
import com.github.mytv.box.tvbox.live.EpgSchedule
import com.github.mytv.box.tvbox.live.EpgTemplates
import com.github.mytv.box.tvbox.live.LiveChannel
import com.github.mytv.box.tvbox.live.LiveLoader
import com.github.mytv.box.tvbox.live.LivePlaylist
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/** 频道在本地数据（收藏、最近、上次观看）里的键：直播源名 + 分组 + 频道名（列表刷新后下标会变，名字不会）。 */
@Serializable
data class LiveChannelKey(val live: String, val group: String, val channel: String)

private val Context.liveStore by preferencesDataStore(name = "live")

/**
 * 直播数据入口（规范 §6，设计稿 S12 / S13）：
 * - 列表由 [LiveLoader] 拉取解析（txt / m3u / 内联分组 / `proxy://`），按直播源缓存 10 分钟；
 * - 节目单由共享的 [EpgLoader] 加载（XMLTV 整包按地址缓存），换台、换日期都不会重复下载；
 * - 收藏、最近观看、上次频道（`last_live_channel_name`）、记住的分组密码存在 DataStore `live` 里。
 */
class LiveRepository(private val context: Context, private val http: MediaHttp) {
    private val cache = ConcurrentHashMap<Live, Pair<Long, LivePlaylist>>()
    private val json = Json { ignoreUnknownKeys = true }
    private val keyList = ListSerializer(LiveChannelKey.serializer())
    private val passwordMap = MapSerializer(String.serializer(), String.serializer())

    /** 节目单加载器（所有直播界面共用一份缓存）。 */
    val epg: EpgLoader by lazy { EpgLoader(http.client()) }

    /** 用户在设置里指定的节目单地址（`epg_url`）；空 = 跟随直播源。由 AppContainer 从播放器设置同步过来。 */
    @Volatile var epgOverride: String = ""

    /** 切源面板 / 新添加源要切换到的下标；已打开的直播页也会收到，选中后清掉。 */
    private val _pendingLiveIndex = MutableStateFlow<Int?>(null)
    val pendingLiveIndex: StateFlow<Int?> = _pendingLiveIndex.asStateFlow()

    fun rememberLiveIndex(index: Int) {
        _pendingLiveIndex.value = index
    }

    fun takePendingLiveIndex(): Int? = _pendingLiveIndex.value.also { _pendingLiveIndex.value = null }

    private fun epgFor(live: Live): String? = epgOverride.takeIf { it.isNotBlank() } ?: live.epg ?: http.config?.epg

    private object Keys {
        val favourites = stringPreferencesKey("favourites")
        val recents = stringPreferencesKey("recents")
        val last = stringPreferencesKey("last_live_channel_name")
        val passwords = stringPreferencesKey("group_passwords")
    }

    suspend fun load(live: Live, refresh: Boolean = false): LivePlaylist {
        val hit = cache[live]
        if (!refresh && hit != null && System.currentTimeMillis() - hit.first < CACHE_MS) return hit.second
        val playlist = LiveLoader(http.client(), contentReader = AndroidLiveContentReader(context)).load(live)
        if (playlist.isEmpty) error("直播列表里没有频道")
        cache[live] = System.currentTimeMillis() to playlist
        return playlist
    }

    /** 已缓存的列表（不发请求）。 */
    fun cached(live: Live): LivePlaylist? = cache[live]?.second

    /**
     * 按路径读这个地址还缺的授权（「所有文件访问」/ 存储权限）；不缺，或者不是按路径读的本机文件（`content://`、网址）时返回 null。
     * 直播列表因为权限读不出来时，界面用它决定要不要给「去授权」的入口。
     */
    fun missingStorageGrant(address: String): LocalFileAccess.StorageGrant? {
        if (LocalFiles.pathOf(address) == null) return null
        return LocalFileAccess.storageGrant(context).takeUnless { it is LocalFileAccess.StorageGrant.Granted }
    }

    fun clearCache() {
        cache.clear()
        epg.clearCache()
    }

    // ---- 节目单 ----

    fun zone(live: Live): ZoneId = EpgSchedule.zoneOf(live.timeZone)

    suspend fun nowNext(live: Live, playlist: LivePlaylist, channel: LiveChannel, atMs: Long = System.currentTimeMillis()): EpgNowNext =
        runCatching { epg.nowNext(channel, atMs, epgFor(live), playlist.epgUrls, zone(live), live.headers) }
            .getOrDefault(EpgNowNext.EMPTY)

    suspend fun programmes(live: Live, playlist: LivePlaylist, channel: LiveChannel, date: LocalDate): List<EpgProgramme> =
        runCatching { epg.load(channel, date, epgFor(live), playlist.epgUrls, zone(live), live.headers) }
            .getOrDefault(emptyList())

    /** 台标：频道自己的 http 台标 → 源级 `logo` 模板（规范 §6.5）→ 已缓存 XMLTV 的 `<icon>`。 */
    fun logo(live: Live, playlist: LivePlaylist?, channel: LiveChannel): String? {
        channel.logo?.takeIf { it.startsWith("http", ignoreCase = true) }?.let { return it }
        live.logo?.takeIf { EpgTemplates.isTemplate(it) }?.let { return EpgTemplates.logoUrl(it, channel) }
        return epg.cachedIcon(channel, playlist?.epgUrls.orEmpty())
    }

    // ---- 收藏 / 最近 / 上次频道 / 分组密码 ----

    val favourites: Flow<List<LiveChannelKey>> = context.liveStore.data.map { decodeKeys(it[Keys.favourites]) }
    val recents: Flow<List<LiveChannelKey>> = context.liveStore.data.map { decodeKeys(it[Keys.recents]) }
    val lastChannel: Flow<LiveChannelKey?> = context.liveStore.data.map { prefs ->
        prefs[Keys.last]?.let { runCatching { json.decodeFromString(LiveChannelKey.serializer(), it) }.getOrNull() }
    }

    /** 记住的分组密码：键 = 「直播源名|分组名」。 */
    val passwords: Flow<Map<String, String>> = context.liveStore.data.map { prefs ->
        prefs[Keys.passwords]?.let { runCatching { json.decodeFromString(passwordMap, it) }.getOrNull() }.orEmpty()
    }

    suspend fun toggleFavourite(key: LiveChannelKey) {
        context.liveStore.edit { prefs ->
            val list = decodeKeys(prefs[Keys.favourites]).toMutableList()
            if (!list.removeAll { it.live == key.live && it.channel == key.channel }) list.add(0, key)
            prefs[Keys.favourites] = json.encodeToString(keyList, list)
        }
    }

    /** 换台时调用：记进「最近」（最多 [MAX_RECENTS] 个）并作为下次打开的频道。 */
    suspend fun markWatched(key: LiveChannelKey) {
        context.liveStore.edit { prefs ->
            val list = decodeKeys(prefs[Keys.recents]).filterNot { it.live == key.live && it.channel == key.channel }
            prefs[Keys.recents] = json.encodeToString(keyList, (listOf(key) + list).take(MAX_RECENTS))
            prefs[Keys.last] = json.encodeToString(LiveChannelKey.serializer(), key)
        }
    }

    suspend fun rememberPassword(live: Live, group: String, password: String) {
        context.liveStore.edit { prefs ->
            val map = prefs[Keys.passwords]?.let { runCatching { json.decodeFromString(passwordMap, it) }.getOrNull() }.orEmpty()
            prefs[Keys.passwords] = json.encodeToString(passwordMap, map + (passwordKey(live, group) to password))
        }
    }

    private fun decodeKeys(raw: String?): List<LiveChannelKey> =
        raw?.let { runCatching { json.decodeFromString(keyList, it) }.getOrNull() }.orEmpty()

    companion object {
        const val CACHE_MS = 10 * 60_000L
        const val MAX_RECENTS = 12

        fun passwordKey(live: Live, group: String) = "${live.name}|$group"
    }
}
