package com.github.mytv.box.library

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.github.mytv.box.library.crypto.SecretCipher
import com.github.mytv.box.media.scrape.TmdbConfig
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** 媒体库自己的设置（与点播设置分开存，文件 `media_library.preferences_pb`）。 */
data class MediaPrefs(
    /** 当前选中的 Emby / Jellyfin 账号。 */
    val currentAccount: String? = null,
    /** 媒体库页面上次停在哪个分段：servers / drives / library。 */
    val lastSegment: String = "servers",
    /** TMDB：用户自己填的 API Key（v3）或读访问令牌（v4），都存密文。 */
    val tmdbKeyEnc: String = "",
    val tmdbTokenEnc: String = "",
    val tmdbLanguage: String = "zh-CN",
    /** 接口和图片地址可改（国内直连常常不通，S21「TMDB 接口」）。 */
    val tmdbApiBase: String = TmdbConfig.DEFAULT_API_BASE,
    val tmdbImageBase: String = TmdbConfig.DEFAULT_IMAGE_BASE,
    /** 定期检查新文件（WorkManager）。 */
    val periodicScan: Boolean = true,
    /** 手机上只在 Wi-Fi + 充电时后台刮削（S21「手机上后台刮削」）；电视没有限制。 */
    val periodicScanRequiresCharging: Boolean = true,
    /** 忽略词（逗号分隔）：命中的文件 / 文件夹不参加刮削。 */
    val ignoreWords: String = "",
    /** 登录时没勾「保持登录」的账号（令牌仍持久化，但重启后不自动进入）。 */
    val ephemeralAccounts: Set<String> = emptySet(),
    /** S21 多数据源开关。 */
    val scrapeDouban: Boolean = true,
    val scrapeBangumi: Boolean = true,
    /** 来源优先级，逗号分隔：nfo,tmdb,douban,bangumi。 */
    val scrapePriority: String = "nfo,tmdb,douban,bangumi",
    /** 文件浏览器：只看视频、列表 / 网格、排序。 */
    val browseVideosOnly: Boolean = false,
    val browseGrid: Boolean = false,
    val browseSort: String = "Name",
    val browseAscending: Boolean = true,
)

class MediaSettings(context: Context, private val cipher: SecretCipher) {
    private val appContext = context.applicationContext
    private val store = PreferenceDataStoreFactory.create { appContext.preferencesDataStoreFile("media_library") }

    private object Keys {
        val deviceId = stringPreferencesKey("device_id")
        val currentAccount = stringPreferencesKey("current_account")
        val lastSegment = stringPreferencesKey("last_segment")
        val tmdbKey = stringPreferencesKey("tmdb_key_enc")
        val tmdbToken = stringPreferencesKey("tmdb_token_enc")
        val tmdbLanguage = stringPreferencesKey("tmdb_language")
        val tmdbApiBase = stringPreferencesKey("tmdb_api_base")
        val tmdbImageBase = stringPreferencesKey("tmdb_image_base")
        val periodicScan = booleanPreferencesKey("periodic_scan")
        val periodicCharging = booleanPreferencesKey("periodic_scan_charging")
        val ignoreWords = stringPreferencesKey("ignore_words")
        val ephemeralAccounts = stringPreferencesKey("ephemeral_accounts")
        val scrapeDouban = booleanPreferencesKey("scrape_douban")
        val scrapeBangumi = booleanPreferencesKey("scrape_bangumi")
        val scrapePriority = stringPreferencesKey("scrape_priority")
        val browseVideosOnly = booleanPreferencesKey("browse_videos_only")
        val browseGrid = booleanPreferencesKey("browse_grid")
        val browseSort = stringPreferencesKey("browse_sort")
        val browseAscending = booleanPreferencesKey("browse_ascending")
    }

    val prefs: Flow<MediaPrefs> = store.data.map { p ->
        MediaPrefs(
            currentAccount = p[Keys.currentAccount],
            lastSegment = p[Keys.lastSegment] ?: "servers",
            tmdbKeyEnc = p[Keys.tmdbKey].orEmpty(),
            tmdbTokenEnc = p[Keys.tmdbToken].orEmpty(),
            tmdbLanguage = p[Keys.tmdbLanguage] ?: "zh-CN",
            tmdbApiBase = p[Keys.tmdbApiBase] ?: TmdbConfig.DEFAULT_API_BASE,
            tmdbImageBase = p[Keys.tmdbImageBase] ?: TmdbConfig.DEFAULT_IMAGE_BASE,
            periodicScan = p[Keys.periodicScan] ?: true,
            periodicScanRequiresCharging = p[Keys.periodicCharging] ?: true,
            ignoreWords = p[Keys.ignoreWords].orEmpty(),
            ephemeralAccounts = p[Keys.ephemeralAccounts].orEmpty().split(',').map(String::trim).filter(String::isNotEmpty).toSet(),
            scrapeDouban = p[Keys.scrapeDouban] ?: true,
            scrapeBangumi = p[Keys.scrapeBangumi] ?: true,
            scrapePriority = p[Keys.scrapePriority] ?: "nfo,tmdb,douban,bangumi",
            browseVideosOnly = p[Keys.browseVideosOnly] ?: false,
            browseGrid = p[Keys.browseGrid] ?: false,
            browseSort = p[Keys.browseSort] ?: "Name",
            browseAscending = p[Keys.browseAscending] ?: true,
        )
    }

    suspend fun current(): MediaPrefs = prefs.first()

    /**
     * 这台设备在服务器上的 id：第一次用时生成并记住。Jellyfin 的令牌绑定设备 id，
     * 换了 id 旧令牌就失效，所以不能每次启动都变。
     */
    suspend fun deviceId(): String {
        store.data.first()[Keys.deviceId]?.let { return it }
        val id = "mybox-" + UUID.randomUUID().toString().replace("-", "").take(20)
        store.edit { if (it[Keys.deviceId] == null) it[Keys.deviceId] = id }
        return store.data.first()[Keys.deviceId] ?: id
    }

    /** 服务器设备列表里显示的名字（S15「这台设备会以『林的手机』出现」）。 */
    fun deviceName(): String {
        val custom = runCatching { Settings.Global.getString(appContext.contentResolver, "device_name") }.getOrNull()
        return custom?.takeIf(String::isNotBlank)
            ?: listOf(Build.MANUFACTURER, Build.MODEL).filter { !it.isNullOrBlank() }.joinToString(" ")
                .ifBlank { "Android" }
    }

    suspend fun setCurrentAccount(id: String?) = store.edit { if (id == null) it.remove(Keys.currentAccount) else it[Keys.currentAccount] = id }

    suspend fun setLastSegment(segment: String) = store.edit { it[Keys.lastSegment] = segment }

    /** TMDB 凭据：明文只在内存里，落盘的是密文。空串表示清除。 */
    suspend fun setTmdb(apiKey: String, bearerToken: String, language: String, apiBase: String, imageBase: String) = store.edit {
        it[Keys.tmdbKey] = cipher.encryptOrEmpty(apiKey.trim())
        it[Keys.tmdbToken] = cipher.encryptOrEmpty(bearerToken.trim())
        it[Keys.tmdbLanguage] = language.trim().ifEmpty { "zh-CN" }
        it[Keys.tmdbApiBase] = apiBase.trim().ifEmpty { TmdbConfig.DEFAULT_API_BASE }.let { u -> if (u.endsWith('/')) u else "$u/" }
        it[Keys.tmdbImageBase] = imageBase.trim().ifEmpty { TmdbConfig.DEFAULT_IMAGE_BASE }.let { u -> if (u.endsWith('/')) u else "$u/" }
    }

    /** 解密后的 TMDB 配置；没有填密钥（或密钥解不开）时为 null，刮削只用 NFO 和文件名。 */
    fun tmdbConfig(p: MediaPrefs): TmdbConfig? {
        val key = cipher.decryptOrNull(p.tmdbKeyEnc).orEmpty()
        val token = cipher.decryptOrNull(p.tmdbTokenEnc).orEmpty()
        val config = TmdbConfig(apiKey = key, bearerToken = token, language = p.tmdbLanguage, apiBaseUrl = p.tmdbApiBase, imageBaseUrl = p.tmdbImageBase)
        return config.takeIf { it.hasCredentials }
    }

    fun tmdbSecrets(p: MediaPrefs): Pair<String, String> =
        cipher.decryptOrNull(p.tmdbKeyEnc).orEmpty() to cipher.decryptOrNull(p.tmdbTokenEnc).orEmpty()

    suspend fun setPeriodicScan(enabled: Boolean, requiresCharging: Boolean) = store.edit {
        it[Keys.periodicScan] = enabled
        it[Keys.periodicCharging] = requiresCharging
    }

    suspend fun setIgnoreWords(words: String) = store.edit { it[Keys.ignoreWords] = words }

    /** 勾了「保持登录」的账号从临时名单里去掉；没勾的加进去（重启后不自动进入）。 */
    suspend fun setAccountEphemeral(id: String, ephemeral: Boolean) = store.edit { p ->
        val ids = p[Keys.ephemeralAccounts].orEmpty().split(',').map(String::trim).filter(String::isNotEmpty).toMutableSet()
        if (ephemeral) ids += id else ids -= id
        p[Keys.ephemeralAccounts] = ids.joinToString(",")
    }

    suspend fun setScrapeSources(douban: Boolean, bangumi: Boolean, priority: String) = store.edit {
        it[Keys.scrapeDouban] = douban
        it[Keys.scrapeBangumi] = bangumi
        it[Keys.scrapePriority] = priority
    }

    suspend fun setBrowse(videosOnly: Boolean? = null, grid: Boolean? = null, sort: String? = null, ascending: Boolean? = null) = store.edit {
        videosOnly?.let { v -> it[Keys.browseVideosOnly] = v }
        grid?.let { v -> it[Keys.browseGrid] = v }
        sort?.let { v -> it[Keys.browseSort] = v }
        ascending?.let { v -> it[Keys.browseAscending] = v }
    }
}
