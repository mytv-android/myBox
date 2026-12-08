package com.mytv.box.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.mytv.box.tvbox.ConfigDocument
import com.mytv.box.tvbox.Depot
import com.mytv.box.tvbox.Site
import com.mytv.box.tvbox.TvBoxConfig
import com.mytv.box.tvbox.TvBoxConfigLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File
import java.security.MessageDigest

/** 用户添加的一条配置地址（设计稿 S02 / S03 的「配置」）。 */
@Serializable
data class Subscription(val name: String, val url: String)

/** 当前配置的加载状态。多仓地址先停在 [Depots]，由用户挑一个仓再加载。 */
sealed interface ConfigState {
    data object Empty : ConfigState
    data class Loading(val url: String) : ConfigState
    data class Depots(val subscription: Subscription, val depots: List<Depot>) : ConfigState
    data class Ready(val url: String, val config: TvBoxConfig, val fromCache: Boolean) : ConfigState
    data class Failed(val url: String, val message: String) : ConfigState
}

private val Context.sourceStore by preferencesDataStore(name = "sources")

class SourceRepository(
    private val context: Context,
    okHttp: OkHttpClient,
    private val scope: CoroutineScope,
    /** 站点是否有可用实现（[VodProviders.isSupported]）。 */
    private val isSupported: (Site) -> Boolean,
) {
    private val loader = TvBoxConfigLoader(okHttp)
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val cacheDir = File(context.filesDir, "config")

    private object Keys {
        val subscriptions = stringPreferencesKey("subscriptions")
        /** 正在使用的配置地址：可能是某条订阅，也可能是多仓里选中的那个仓。 */
        val activeUrl = stringPreferencesKey("active_url")
        val activeSiteKey = stringPreferencesKey("active_site")
    }

    val subscriptions: Flow<List<Subscription>> = context.sourceStore.data.map { prefs ->
        prefs[Keys.subscriptions]?.let { runCatching { json.decodeFromString(ListSerializer(Subscription.serializer()), it) }.getOrNull() }.orEmpty()
    }
    val activeUrl: Flow<String?> = context.sourceStore.data.map { it[Keys.activeUrl] }
    val activeSiteKey: Flow<String?> = context.sourceStore.data.map { it[Keys.activeSiteKey] }

    private val _state = MutableStateFlow<ConfigState>(ConfigState.Empty)
    val state: StateFlow<ConfigState> = _state.asStateFlow()

    init {
        // 冷启动：先用上次成功的缓存把界面立起来，再在后台刷新
        scope.launch {
            val url = activeUrl.first() ?: return@launch
            readCache(url)?.let { _state.value = ConfigState.Ready(url, it, fromCache = true) }
            load(url, keepCacheOnError = true)
        }
    }

    suspend fun addSubscription(name: String, url: String) {
        val clean = url.trim()
        val sub = Subscription(name.trim().ifEmpty { defaultName(clean) }, clean)
        val current = subscriptions.first()
        saveSubscriptions(current.filterNot { it.url == clean } + sub)
        select(sub)
    }

    suspend fun removeSubscription(sub: Subscription) {
        saveSubscriptions(subscriptions.first().filterNot { it.url == sub.url })
        if (activeUrl.first() == sub.url) {
            context.sourceStore.edit { it.remove(Keys.activeUrl); it.remove(Keys.activeSiteKey) }
            _state.value = ConfigState.Empty
        }
        cacheFile(sub.url).delete()
    }

    /** 切换到某条订阅：如果它是多仓地址，状态会停在 [ConfigState.Depots]。 */
    fun select(sub: Subscription) {
        scope.launch {
            _state.value = ConfigState.Loading(sub.url)
            val doc = runCatching { loader.load(sub.url) }
            doc.onFailure { _state.value = ConfigState.Failed(sub.url, it.message ?: "配置加载失败") }
            when (val d = doc.getOrNull()) {
                is ConfigDocument.Depots -> _state.value = ConfigState.Depots(sub, d.depots)
                is ConfigDocument.Single -> apply(sub.url, d.config)
                null -> Unit
            }
        }
    }

    fun selectDepot(depot: Depot) {
        scope.launch { load(depot.url, keepCacheOnError = false) }
    }

    fun reload() {
        val url = when (val s = _state.value) {
            is ConfigState.Ready -> s.url
            is ConfigState.Failed -> s.url
            is ConfigState.Loading -> return
            else -> null
        } ?: return
        scope.launch { load(url, keepCacheOnError = true) }
    }

    suspend fun setActiveSite(key: String) {
        context.sourceStore.edit { it[Keys.activeSiteKey] = key }
    }

    /** 当前站点：记住的那个，失效时退回第一个能用的。 */
    fun pickSite(config: TvBoxConfig, remembered: String?): Site? {
        val visible = config.sites.filter { it.hide != 1 }
        return visible.firstOrNull { it.key == remembered && isSupported(it) }
            ?: visible.firstOrNull { isSupported(it) }
    }

    private suspend fun load(url: String, keepCacheOnError: Boolean) {
        val previous = _state.value
        if (previous !is ConfigState.Ready || previous.url != url) _state.value = ConfigState.Loading(url)
        runCatching { loader.load(url) }
            .onSuccess { doc ->
                when (doc) {
                    is ConfigDocument.Single -> apply(url, doc.config)
                    is ConfigDocument.Depots -> {
                        val sub = subscriptions.first().firstOrNull { it.url == url } ?: Subscription(defaultName(url), url)
                        _state.value = ConfigState.Depots(sub, doc.depots)
                    }
                }
            }
            .onFailure { e ->
                if (keepCacheOnError && previous is ConfigState.Ready && previous.url == url) {
                    _state.value = previous
                } else {
                    _state.value = ConfigState.Failed(url, e.message ?: "配置加载失败")
                }
            }
    }

    private suspend fun apply(url: String, config: TvBoxConfig) {
        context.sourceStore.edit { it[Keys.activeUrl] = url }
        writeCache(url, config)
        _state.value = ConfigState.Ready(url, config, fromCache = false)
    }

    private suspend fun saveSubscriptions(list: List<Subscription>) {
        context.sourceStore.edit { it[Keys.subscriptions] = json.encodeToString(ListSerializer(Subscription.serializer()), list) }
    }

    private fun cacheFile(url: String) = File(cacheDir, sha1(url) + ".json")

    private suspend fun readCache(url: String): TvBoxConfig? = withContext(Dispatchers.IO) {
        val f = cacheFile(url)
        if (!f.isFile) null else runCatching { json.decodeFromString(TvBoxConfig.serializer(), f.readText()) }.getOrNull()
    }

    private suspend fun writeCache(url: String, config: TvBoxConfig) = withContext(Dispatchers.IO) {
        runCatching {
            cacheDir.mkdirs()
            cacheFile(url).writeText(json.encodeToString(TvBoxConfig.serializer(), config))
        }
    }

    companion object {
        fun defaultName(url: String): String =
            runCatching { java.net.URI(url).host }.getOrNull()?.removePrefix("www.") ?: "配置"

        private fun sha1(s: String): String =
            MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
