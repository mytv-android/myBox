package com.github.mytv.box.vod

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** 最近用过的配置地址（设计稿 S02「最近用过」，对应 `api_history`）。 */
@Serializable
data class RecentConfig(val url: String, val name: String = "", val time: Long = 0)

/** 搜索结果视图：按影片合并 / 按站点。 */
enum class SearchGrouping { ByVod, BySite }

private val Context.vodStore by preferencesDataStore(name = "vod_prefs")

/** 点播侧的小块状态（DataStore `vod_prefs`）。 */
class VodPrefs(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val apiHistory = stringPreferencesKey("api_history")
        val recentSites = stringPreferencesKey("recent_sites")
        val fastSearch = booleanPreferencesKey("fast_search_mode")
        val searchView = intPreferencesKey("search_view")
        val searchGrouping = stringPreferencesKey("search_grouping")
        val depotLines = stringPreferencesKey("depot_lines")
        val dismissedNotice = stringPreferencesKey("dismissed_notice")
        val sourceTipShown = booleanPreferencesKey("source_tip_shown")
        val storagePromptShown = booleanPreferencesKey("storage_prompt_shown")
        val detailGrid = booleanPreferencesKey("detail_episode_grid")
        val siteSort = stringPreferencesKey("site_sort")
    }

    private val data: Flow<Preferences> = context.vodStore.data

    val apiHistory: Flow<List<RecentConfig>> = data.map { p ->
        p[Keys.apiHistory]?.let { runCatching { json.decodeFromString(ListSerializer(RecentConfig.serializer()), it) }.getOrNull() }.orEmpty()
    }.distinctUntilChanged()

    suspend fun rememberConfig(url: String, name: String) {
        val clean = url.trim()
        if (clean.isEmpty()) return
        val list = apiHistory.first().filterNot { it.url == clean }
        val next = (listOf(RecentConfig(clean, name, System.currentTimeMillis())) + list).take(MAX_HISTORY)
        context.vodStore.edit { it[Keys.apiHistory] = json.encodeToString(ListSerializer(RecentConfig.serializer()), next) }
    }

    suspend fun forgetConfig(url: String) {
        val next = apiHistory.first().filterNot { it.url == url }
        context.vodStore.edit { it[Keys.apiHistory] = json.encodeToString(ListSerializer(RecentConfig.serializer()), next) }
    }

    suspend fun clearConfigHistory() = context.vodStore.edit { it.remove(Keys.apiHistory) }

    /** 最近用过的站点 key（最多 [MAX_RECENT_SITES] 个，最近的在前），对应源胶囊左右滑动的顺序。 */
    val recentSites: Flow<List<String>> = data.map { p ->
        p[Keys.recentSites]?.split('\n')?.filter(String::isNotEmpty).orEmpty()
    }.distinctUntilChanged()

    suspend fun touchSite(key: String) {
        val next = (listOf(key) + recentSites.first().filterNot { it == key }).take(MAX_RECENT_SITES)
        context.vodStore.edit { it[Keys.recentSites] = next.joinToString("\n") }
    }

    val fastSearch: Flow<Boolean> = data.map { it[Keys.fastSearch] ?: false }.distinctUntilChanged()
    suspend fun setFastSearch(on: Boolean) = context.vodStore.edit { it[Keys.fastSearch] = on }

    /** `search_view`：0 列表、1 缩略图。 */
    val searchGrid: Flow<Boolean> = data.map { (it[Keys.searchView] ?: 1) == 1 }.distinctUntilChanged()
    suspend fun setSearchGrid(grid: Boolean) = context.vodStore.edit { it[Keys.searchView] = if (grid) 1 else 0 }

    val searchGrouping: Flow<SearchGrouping> = data.map { p ->
        p[Keys.searchGrouping]?.let { n -> SearchGrouping.entries.firstOrNull { it.name == n } } ?: SearchGrouping.ByVod
    }.distinctUntilChanged()
    suspend fun setSearchGrouping(g: SearchGrouping) = context.vodStore.edit { it[Keys.searchGrouping] = g.name }

    /** 多仓订阅里用户手动选过的线路：订阅地址 → 线路地址。 */
    val depotLines: Flow<Map<String, String>> = data.map { p ->
        p[Keys.depotLines]?.let { runCatching { json.decodeFromString(MapSerializer(String.serializer(), String.serializer()), it) }.getOrNull() }.orEmpty()
    }.distinctUntilChanged()

    suspend fun setDepotLine(subscription: String, line: String?) {
        val next = depotLines.first().toMutableMap().apply { if (line == null) remove(subscription) else put(subscription, line) }
        context.vodStore.edit { it[Keys.depotLines] = json.encodeToString(MapSerializer(String.serializer(), String.serializer()), next) }
    }

    /** 关掉的公告（内容的 hash）：公告内容变了会重新出现（设计稿 S20）。 */
    val dismissedNotice: Flow<String?> = data.map { it[Keys.dismissedNotice] }.distinctUntilChanged()
    suspend fun dismissNotice(hash: String) = context.vodStore.edit { it[Keys.dismissedNotice] = hash }

    val sourceTipShown: Flow<Boolean> = data.map { it[Keys.sourceTipShown] ?: false }.distinctUntilChanged()
    suspend fun markSourceTipShown() = context.vodStore.edit { it[Keys.sourceTipShown] = true }

    /** 首页「授予存储权限」的提示只出一次。 */
    val storagePromptShown: Flow<Boolean> = data.map { it[Keys.storagePromptShown] ?: false }.distinctUntilChanged()
    suspend fun markStoragePromptShown() = context.vodStore.edit { it[Keys.storagePromptShown] = true }

    /** 详情页选集用网格（true）还是列表。 */
    val detailGrid: Flow<Boolean> = data.map { it[Keys.detailGrid] ?: true }.distinctUntilChanged()
    suspend fun setDetailGrid(grid: Boolean) = context.vodStore.edit { it[Keys.detailGrid] = grid }

    /** 源中心站点排序方式。 */
    val siteSort: Flow<SiteSort> = data.map { p -> p[Keys.siteSort]?.let { n -> SiteSort.entries.firstOrNull { it.name == n } } ?: SiteSort.Config }.distinctUntilChanged()
    suspend fun setSiteSort(sort: SiteSort) = context.vodStore.edit { it[Keys.siteSort] = sort.name }

    companion object {
        const val MAX_HISTORY = 12
        const val MAX_RECENT_SITES = 3
    }
}

/** 源中心站点排序（设计稿 S05）：配置顺序、按延迟、按名称、自定义（拖动过）。 */
enum class SiteSort(val label: String) { Config("配置顺序"), Latency("按延迟"), Name("按名称"), Custom("自定义") }
