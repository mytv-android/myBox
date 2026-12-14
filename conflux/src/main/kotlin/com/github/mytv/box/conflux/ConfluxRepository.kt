package com.github.mytv.box.conflux

import android.content.Context
import android.util.Log
import com.github.mytv.box.tvbox.Site
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.InputStream
import java.util.UUID

/**
 * Conflux 扩展仓库：扩展包安装 / 订阅刷新 / 用户配置，以及按协议调用扩展 handler。
 * 一个包对应一个 [ConfluxRuntime]（同一份 JavaScript），多个 widget 实例共享它。
 */
class ConfluxRepository(
    context: Context,
    private val okHttp: OkHttpClient,
) {

    val store = ConfluxStore(context.applicationContext)
    private val http = ConfluxHttp(okHttp)
    private val json = ConfluxJson.json

    private val runtimes = HashMap<String, RuntimeHolder>()
    private val cache = LinkedHashMap<String, CacheEntry>()
    private val pageTokens = HashMap<String, JsonElement>()
    private val listTabsMap = HashMap<String, String?>()

    val state = store.state
    val changes: Flow<Unit> = store.state.map { }

    private data class RuntimeHolder(val version: String, val installedAt: Long, val runtime: ConfluxRuntime)

    private data class CacheEntry(val expiresAt: Long, val value: JsonElement)

    // ---- 站点映射 -------------------------------------------------------------------------------

    /** 有 widget / search 的包会成为一个虚拟站点，接进首页切源与聚合搜索。 */
    fun sites(snapshot: ConfluxStateFile = store.snapshot()): List<Site> = snapshot.packages.mapNotNull { record ->
        val manifest = record.manifest
        val hasWidget = manifest.extensions.any { it.type == "widget" }
        val hasSearch = manifest.extensions.any { it.type == "search" }
        if (!hasWidget && !hasSearch) return@mapNotNull null
        Site(
            key = siteKey(record.id),
            name = manifest.title.ifBlank { record.id },
            type = 3,
            api = "conflux:${record.id}",
            searchable = if (hasSearch) 1 else 0,
            quickSearch = if (hasSearch) 1 else 0,
            filterable = 0,
        )
    }

    fun recordForSite(siteKey: String): ConfluxPackageRecord? {
        if (!siteKey.startsWith(SITE_PREFIX)) return null
        return store.snapshot().packageById(siteKey.removePrefix(SITE_PREFIX))
    }

    fun instance(record: ConfluxPackageRecord, instanceId: String?): ConfluxInstance? =
        instanceId?.let { id -> record.instances.firstOrNull { it.id == id } }

    fun paramsOf(record: ConfluxPackageRecord, ext: ConfluxExtension, instanceId: String?): JsonObject {
        val fields = ext.params.orEmpty()
        val values = instance(record, instanceId)?.params
            ?: record.extensionParams["${ext.type}/${ext.id}"].orEmpty()
        return ConfluxRules.mergeFields(fields, values, ext.constants)
    }

    fun settingsOf(record: ConfluxPackageRecord): JsonObject = ConfluxRules.mergeFields(record.manifest.settings, record.settings)

    // ---- 安装 / 订阅 ----------------------------------------------------------------------------

    suspend fun installFromUrl(url: String): ConfluxPackageRecord = withContext(Dispatchers.IO) {
        val text = fetchText(url, MAX_SCRIPT_BYTES, "扩展包")
        installFromText(text, url)
    }

    suspend fun installFromStream(input: InputStream, sourceUrl: String? = null): ConfluxPackageRecord = withContext(Dispatchers.IO) {
        installFromText(readLimited(input, MAX_SCRIPT_BYTES), sourceUrl)
    }

    suspend fun installFromText(text: String, sourceUrl: String? = null): ConfluxPackageRecord = withContext(Dispatchers.IO) {
        installText(text, sourceUrl)
    }

    private fun installText(text: String, sourceUrl: String?): ConfluxPackageRecord {
        if (text.isBlank()) throw ConfluxException.invalid("扩展脚本是空的")
        if (text.length > MAX_SCRIPT_BYTES) throw ConfluxException.invalid("扩展脚本过大")
        val manifest = try {
            ConfluxRuntime.manifestOf(text, "install-preview", store, http)
        } catch (e: ConfluxException) {
            throw e
        } catch (e: Throwable) {
            throw ConfluxException.internal("扩展包加载失败：${e.message}", e)
        }
        if (manifest.id.isBlank()) throw ConfluxException.invalid("扩展包缺少 id")
        if (manifest.version.isBlank()) throw ConfluxException.invalid("扩展包缺少 version")
        if (manifest.engine != 1) throw ConfluxException.invalid("不支持的扩展引擎版本：${manifest.engine}")

        val snapshot = store.snapshot()
        val existing = snapshot.packageById(manifest.id)
        var record = if (existing != null) {
            existing.copy(manifest = manifest, sourceUrl = sourceUrl ?: existing.sourceUrl, installedAt = System.currentTimeMillis())
        } else {
            ConfluxPackageRecord(manifest = manifest, sourceUrl = sourceUrl, installedAt = System.currentTimeMillis())
        }
        record = autoEnable(record)
        store.writeScript(manifest.id, text)
        store.upsertPackage(record)
        invalidate(manifest.id)
        Log.i(TAG, "已安装扩展包 ${manifest.id} ${manifest.version}")
        return record
    }

    suspend fun removePackage(packageId: String) = withContext(Dispatchers.IO) {
        invalidate(packageId)
        store.removePackage(packageId)
        cache.keys.removeAll { it.startsWith("$packageId\u0000") }
    }

    /** 添加订阅：立即拉取目录；失败时不保存（协议 · 订阅 · 刷新）。 */
    suspend fun addSubscription(url: String): ConfluxSubscription = withContext(Dispatchers.IO) {
        val clean = url.trim()
        if (!ConfluxJson.isHttpUrl(clean)) throw ConfluxException.invalid("订阅地址必须是 http(s) 地址")
        val catalog = fetchCatalog(clean)
        val subscription = ConfluxSubscription(url = clean, name = catalog.title, enabled = true, catalog = catalog, fetchedAt = System.currentTimeMillis())
        store.upsertSubscription(subscription)
        installMissing(catalog)
        store.snapshot().subscriptions.firstOrNull { it.url == clean } ?: subscription
    }

    suspend fun refreshSubscription(url: String): ConfluxSubscription = withContext(Dispatchers.IO) {
        val existing = store.snapshot().subscriptions.firstOrNull { it.url == url }
            ?: throw ConfluxException.notFound("订阅不存在")
        val catalog = fetchCatalog(url)
        val failures = installMissing(catalog)
        val updated = existing.copy(
            name = catalog.title,
            catalog = catalog,
            fetchedAt = System.currentTimeMillis(),
            failures = failures,
        )
        store.upsertSubscription(updated)
        updated
    }

    fun setSubscriptionEnabled(url: String, enabled: Boolean) {
        val existing = store.snapshot().subscriptions.firstOrNull { it.url == url } ?: return
        store.upsertSubscription(existing.copy(enabled = enabled))
    }

    fun removeSubscription(url: String) = store.removeSubscription(url)

    /** 目录里尚未安装的包按顺序下载安装；返回 `id: 错误信息`。 */
    private suspend fun installMissing(catalog: ConfluxCatalog): List<String> {
        val failures = ArrayList<String>()
        val installed = store.snapshot().packages.map { it.id }.toSet()
        for (entry in catalog.packages) {
            if (entry.id in installed) continue
            try {
                installFromUrl(entry.url)
            } catch (e: Exception) {
                failures.add("${entry.id}: ${e.message ?: "安装失败"}")
            }
        }
        return failures
    }

    private fun fetchCatalog(url: String): ConfluxCatalog {
        val text = fetchText(url, MAX_CATALOG_BYTES, "订阅目录")
        return try {
            ConfluxJson.catalog(text)
        } catch (e: ConfluxException) {
            throw e
        } catch (e: Exception) {
            throw ConfluxException.invalid("订阅目录解析失败：${e.message}")
        }
    }

    private fun fetchText(url: String, limit: Int, what: String): String {
        val request = Request.Builder().url(url).get().build()
        return okHttp.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw ConfluxException.unavailable("$what 下载失败：HTTP ${response.code}")
            val bytes = response.body.bytes()
            if (bytes.size > limit) throw ConfluxException.invalid("$what 过大")
            val charset = runCatching { response.body.contentType()?.charset() }.getOrNull() ?: Charsets.UTF_8
            String(bytes, charset)
        }
    }

    private fun readLimited(input: InputStream, limit: Int): String = input.use { stream ->
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = stream.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > limit) throw ConfluxException.invalid("扩展脚本过大")
        }
        out.toString(Charsets.UTF_8.name())
    }

    // ---- 用户配置 -------------------------------------------------------------------------------

    fun setSettings(packageId: String, values: Map<String, JsonElement>) {
        val record = store.snapshot().packageById(packageId) ?: return
        store.upsertPackage(record.copy(settings = values))
    }

    fun setExtensionParams(packageId: String, extensionId: String, values: Map<String, JsonElement>) {
        val record = store.snapshot().packageById(packageId) ?: return
        val map = record.extensionParams.toMutableMap()
        map[extensionId] = values
        store.upsertPackage(record.copy(extensionParams = map))
    }

    fun setEnabled(packageId: String, extensionKey: String, enabled: Boolean) {
        val record = store.snapshot().packageById(packageId) ?: return
        store.upsertPackage(record.copy(enabled = record.enabled + (extensionKey to enabled)))
    }

    fun addInstance(packageId: String, extensionId: String, title: String?, params: Map<String, JsonElement>): ConfluxInstance? {
        val record = store.snapshot().packageById(packageId) ?: return null
        val ext = record.extension("widget", extensionId) ?: return null
        if (ext.template !in ConfluxRules.templates) throw ConfluxException.invalid("未知的 widget 模板：${ext.template}")
        val instance = ConfluxInstance(
            id = "cfx-" + UUID.randomUUID().toString().replace("-", "").take(12),
            extensionId = extensionId,
            title = title?.takeIf { it.isNotBlank() },
            params = params,
        )
        store.upsertPackage(record.copy(instances = record.instances + instance))
        return instance
    }

    fun updateInstance(packageId: String, instanceId: String, title: String?, params: Map<String, JsonElement>) {
        val record = store.snapshot().packageById(packageId) ?: return
        store.upsertPackage(
            record.copy(
                instances = record.instances.map {
                    if (it.id == instanceId) it.copy(title = title?.takeIf { t -> t.isNotBlank() }, params = params) else it
                },
            ),
        )
    }

    fun removeInstance(packageId: String, instanceId: String) {
        val record = store.snapshot().packageById(packageId) ?: return
        store.upsertPackage(record.copy(instances = record.instances.filterNot { it.id == instanceId }))
        pageTokens.keys.removeAll { it.contains(instanceId) }
    }

    // ---- 协议调用 -------------------------------------------------------------------------------

    /** widget.load；[tokenKey] 用来保存上一页返回的 next（省略 next 即末页）。 */
    suspend fun widgetPage(
        record: ConfluxPackageRecord,
        ext: ConfluxExtension,
        instance: ConfluxInstance,
        family: String,
        tokenKey: String,
    ): ConfluxPage = withContext(Dispatchers.IO) {
        val page = pageTokens[tokenKey]
        val input = buildJsonObject {
            put("instanceId", instance.id)
            put("params", paramsOf(record, ext, instance.id))
            put("family", family)
            if (page != null) put("page", page)
        }
        val result = cached(record, ext, "load", input) { invoke(record, ext, "load", input) }
        val parsed = ConfluxJson.page(result)
        val next = parsed.next
        if (next == null || next is JsonNull) pageTokens.remove(tokenKey) else pageTokens[tokenKey] = next
        parsed
    }

    /** 一个搜索结果连同产出它的 search 扩展（详情 / 播放的同源包解析需要这份 origin）。 */
    data class SearchHit(val item: ConfluxListItem, val extension: ConfluxExtension)

    suspend fun searchHits(record: ConfluxPackageRecord, query: String): List<SearchHit> = withContext(Dispatchers.IO) {
        val out = ArrayList<SearchHit>()
        for (ext in record.manifest.extensionsOf("search")) {
            val input = buildJsonObject {
                put("query", query)
                put("params", paramsOf(record, ext, null))
            }
            val result = runCatching { cached(record, ext, "search", input) { invoke(record, ext, "search", input) } }
                .getOrElse { e ->
                    Log.w(TAG, "搜索扩展 ${record.id}/${ext.id} 失败：${e.message}")
                    JsonNull
                }
            out.addAll(ConfluxJson.items(result).map { SearchHit(it, ext) })
        }
        out.distinctBy { it.item.ref.source + "\u0000" + it.item.ref.id + "\u0000" + it.item.ref.mediaType }
    }

    suspend fun search(record: ConfluxPackageRecord, query: String): List<ConfluxListItem> =
        searchHits(record, query).map { it.item }

    fun detailExtension(record: ConfluxPackageRecord, ref: MediaRef): ConfluxExtension? =
        record.manifest.extensionsOf("detail").firstOrNull { ConfluxRules.accepts(it, ref) }

    fun playbackExtension(record: ConfluxPackageRecord, ref: MediaRef): ConfluxExtension? =
        record.manifest.extensionsOf("playback").firstOrNull { ConfluxRules.accepts(it, ref) }

    fun listExtension(record: ConfluxPackageRecord, ref: MediaRef): ConfluxExtension? =
        record.manifest.extensionsOf("list").firstOrNull {
            it.style != null && it.style in ConfluxRules.listStyles && ConfluxRules.accepts(it, ref)
        }

    suspend fun detail(
        record: ConfluxPackageRecord,
        ext: ConfluxExtension,
        ref: MediaRef,
        instanceId: String?,
    ): ConfluxDetail? = withContext(Dispatchers.IO) {
        val input = buildJsonObject {
            put("ref", refJson(ref))
            if (instanceId != null) {
                put("instanceId", instanceId)
                val instance = instance(record, instanceId)
                if (instance != null) put("params", paramsOf(record, ext, instanceId))
            }
        }
        val result = cached(record, ext, "load", input) { invoke(record, ext, "load", input) }
        ConfluxJson.detail(result)
    }

    suspend fun sources(
        record: ConfluxPackageRecord,
        ext: ConfluxExtension,
        ref: MediaRef,
        instanceId: String?,
        season: Int? = null,
        episode: Int? = null,
    ): List<ConfluxPlaybackSource> = withContext(Dispatchers.IO) {
        val input = buildJsonObject {
            put("ref", refJson(ref))
            if (instanceId != null) {
                put("instanceId", instanceId)
                val instance = instance(record, instanceId)
                if (instance != null) put("params", paramsOf(record, ext, instanceId))
            }
            if (season != null) put("season", season)
            if (episode != null) put("episode", episode)
        }
        val result = cached(record, ext, "sources", input) { invoke(record, ext, "sources", input) }
        ConfluxJson.playbackSources(result)
    }

    suspend fun listTabs(
        record: ConfluxPackageRecord,
        ext: ConfluxExtension,
        ref: MediaRef,
        instanceId: String?,
    ): Pair<List<ConfluxListTab>, String?>? = withContext(Dispatchers.IO) {
        val input = buildJsonObject {
            put("ref", refJson(ref))
            if (instanceId != null) {
                put("instanceId", instanceId)
                val instance = instance(record, instanceId)
                if (instance != null) put("params", paramsOf(record, ext, instanceId))
            }
        }
        val result = runCatching { cached(record, ext, "tabs", input) { invoke(record, ext, "tabs", input) } }.getOrNull()
        val obj = result as? JsonObject ?: return@withContext null
        val tabs = (obj["tabs"] as? JsonArray).orEmpty()
            .mapNotNull { element ->
                val item = element as? JsonObject ?: return@mapNotNull null
                val id = (item["id"] as? JsonPrimitive)?.content?.trim().orEmpty()
                val title = (item["title"] as? JsonPrimitive)?.content?.trim().orEmpty()
                if (id.isEmpty() || title.isEmpty()) null else ConfluxListTab(id, title)
            }
            .distinctBy { it.id }
        if (tabs.isEmpty()) null else tabs to (obj["default"] as? JsonPrimitive)?.content
    }

    suspend fun listPage(
        record: ConfluxPackageRecord,
        ext: ConfluxExtension,
        ref: MediaRef,
        instanceId: String?,
        tab: String?,
        tokenKey: String,
    ): ConfluxPage = withContext(Dispatchers.IO) {
        val page = pageTokens[tokenKey]
        val input = buildJsonObject {
            put("ref", refJson(ref))
            if (instanceId != null) {
                put("instanceId", instanceId)
                val instance = instance(record, instanceId)
                if (instance != null) put("params", paramsOf(record, ext, instanceId))
            }
            if (page != null) put("page", page)
            if (tab != null) put("tab", tab)
        }
        val result = cached(record, ext, "load", input) { invoke(record, ext, "load", input) }
        val parsed = ConfluxJson.page(result)
        val next = parsed.next
        if (next == null || next is JsonNull) pageTokens.remove(tokenKey) else pageTokens[tokenKey] = next
        parsed
    }

    fun clearPageTokens() = pageTokens.clear()

    // ---- 播放器服务（字幕 / 弹幕 / 时间轴）-----------------------------------------------------

    fun enabledExtensions(record: ConfluxPackageRecord, type: String): List<ConfluxExtension> =
        record.manifest.extensionsOf(type).filter { record.isEnabled(it) }

    suspend fun subtitleMatch(
        record: ConfluxPackageRecord,
        ext: ConfluxExtension,
        ref: MediaRef?,
        title: String?,
        season: Int?,
        episode: Int?,
    ): List<ConfluxSubtitleHit> = withContext(Dispatchers.IO) {
        val input = mediaInput(ref, title, season, episode)
        ConfluxJson.subtitleHits(call(record, ext, "match", input))
    }

    suspend fun subtitleSearch(
        record: ConfluxPackageRecord,
        ext: ConfluxExtension,
        query: String,
        ref: MediaRef?,
        season: Int?,
        episode: Int?,
    ): List<ConfluxSubtitleHit> = withContext(Dispatchers.IO) {
        val input = buildJsonObject {
            put("query", query)
            ref?.let { put("ref", refJson(it)) }
            if (season != null) put("season", season)
            if (episode != null) put("episode", episode)
        }
        ConfluxJson.subtitleHits(call(record, ext, "search", input))
    }

    suspend fun subtitleFile(
        record: ConfluxPackageRecord,
        ext: ConfluxExtension,
        hit: ConfluxSubtitleHit,
    ): ConfluxSubtitleFile? = withContext(Dispatchers.IO) {
        val input = buildJsonObject {
            put("hit", hitJson(hit))
        }
        ConfluxJson.subtitleFile(call(record, ext, "file", input))
    }

    suspend fun timeline(
        record: ConfluxPackageRecord,
        ext: ConfluxExtension,
        ref: MediaRef?,
        title: String?,
        season: Int?,
        episode: Int?,
    ): List<ConfluxTimelineSegment> = withContext(Dispatchers.IO) {
        val mediaType = ref?.mediaType
        val input = buildJsonObject {
            if (mediaType != null) put("mediaType", mediaType)
            ref?.let { r ->
                val ids = buildJsonObject {
                    when (r.source) {
                        "tmdb" -> put("tmdb", r.id)
                        "imdb" -> put("imdb", r.id)
                    }
                }
                if (ids.isNotEmpty()) put("ids", ids)
            }
            if (title != null) put("title", title)
            if (season != null) put("season", season)
            if (episode != null) put("episode", episode)
        }
        ConfluxJson.timeline(call(record, ext, "segments", input))
    }

    suspend fun danmuMatch(
        record: ConfluxPackageRecord,
        ext: ConfluxExtension,
        ref: MediaRef?,
        title: String?,
        season: Int?,
        episode: Int?,
    ): List<ConfluxDanmuMatch> = withContext(Dispatchers.IO) {
        ConfluxJson.danmuMatches(call(record, ext, "match", mediaInput(ref, title, season, episode)))
    }

    suspend fun danmuEpisodes(
        record: ConfluxPackageRecord,
        ext: ConfluxExtension,
        match: ConfluxDanmuMatch,
    ): List<ConfluxDanmuEpisode> = withContext(Dispatchers.IO) {
        val input = buildJsonObject { put("match", matchJson(match)) }
        ConfluxJson.danmuEpisodes(call(record, ext, "episodes", input))
    }

    suspend fun danmuComments(
        record: ConfluxPackageRecord,
        ext: ConfluxExtension,
        match: ConfluxDanmuMatch,
        episode: ConfluxDanmuEpisode?,
    ): List<ConfluxDanmuCue> = withContext(Dispatchers.IO) {
        val input = buildJsonObject {
            put("match", matchJson(match))
            episode?.let { put("episode", episodeJson(it)) }
        }
        ConfluxJson.danmuCues(call(record, ext, "comments", input))
    }

    private fun mediaInput(ref: MediaRef?, title: String?, season: Int?, episode: Int?): JsonObject = buildJsonObject {
        ref?.let { put("ref", refJson(it)) }
        if (!title.isNullOrBlank()) put("title", title)
        if (season != null) put("season", season)
        if (episode != null) put("episode", episode)
    }

    private suspend fun call(record: ConfluxPackageRecord, ext: ConfluxExtension, method: String, input: JsonObject): JsonElement =
        cached(record, ext, method, input) { invoke(record, ext, method, input) }

    fun clearToken(key: String) {
        pageTokens.remove(key)
        listTabsMap.remove(key)
    }

    fun setListTab(key: String, tab: String?) {
        listTabsMap[key] = tab
    }

    fun listTab(key: String): String? = listTabsMap[key]

    private fun hitJson(hit: ConfluxSubtitleHit): JsonObject = buildJsonObject {
        put("id", hit.id)
        put("title", hit.title)
        put("language", hit.language)
    }

    private fun matchJson(match: ConfluxDanmuMatch): JsonObject = buildJsonObject {
        put("id", match.id)
        put("title", match.title)
        match.kind?.let { put("kind", it) }
        match.episode?.let { put("episode", episodeJson(it)) }
    }

    private fun episodeJson(episode: ConfluxDanmuEpisode): JsonObject = buildJsonObject {
        put("id", episode.id)
        put("title", episode.title)
        episode.season?.let { put("season", it) }
        episode.episode?.let { put("episode", it) }
    }

    private fun refJson(ref: MediaRef): JsonObject = buildJsonObject {
        put("source", ref.source)
        put("id", ref.id)
        ref.mediaType?.let { put("mediaType", it) }
    }

    // ---- 运行时与缓存 ---------------------------------------------------------------------------

    private fun runtime(record: ConfluxPackageRecord): ConfluxRuntime = synchronized(runtimes) {
        val holder = runtimes[record.id]
        if (holder != null && holder.version == record.manifest.version && holder.installedAt == record.installedAt) return holder.runtime
        holder?.runtime?.close()
        val script = store.readScript(record.id) ?: throw ConfluxException.internal("扩展脚本文件不存在")
        val runtime = ConfluxRuntime(record.id, script, store, http)
        val manifest = runtime.start()
        if (manifest.id != record.id) {
            runtime.close()
            throw ConfluxException.internal("扩展 id 不一致：${manifest.id}")
        }
        runtimes[record.id] = RuntimeHolder(record.manifest.version, record.installedAt, runtime)
        runtime
    }

    private fun invoke(record: ConfluxPackageRecord, ext: ConfluxExtension, method: String, input: JsonObject): JsonElement {
        val index = record.manifest.extensions.indexOfFirst { it.type == ext.type && it.id == ext.id }
        if (index < 0) throw ConfluxException.internal("扩展不存在：${ext.type}/${ext.id}")
        val settings = settingsOf(record)
        val runtime = runtime(record)
        val result = runtime.invoke(index, method, input, settings)
        return if (result is JsonNull) JsonNull else result
    }

    private fun cached(record: ConfluxPackageRecord, ext: ConfluxExtension, method: String, input: JsonObject, block: () -> JsonElement): JsonElement {
        val ttl = ConfluxRules.ttlOf(ext, method)
        if (ttl <= 0) return block()
        val key = buildString {
            append(record.id).append('\u0000')
            append(record.manifest.version).append('\u0000')
            append(ext.type).append('/').append(ext.id).append('\u0000')
            append(method).append('\u0000')
            append(input.toString())
        }
        synchronized(cache) {
            val hit = cache[key]
            if (hit != null && hit.expiresAt > System.currentTimeMillis()) return hit.value
            if (hit != null) cache.remove(key)
        }
        val value = block()
        synchronized(cache) {
            if (cache.size > 200) cache.keys.firstOrNull()?.let { cache.remove(it) }
            cache[key] = CacheEntry(System.currentTimeMillis() + ttl * 1000, value)
        }
        return value
    }

    fun invalidate(packageId: String) {
        synchronized(runtimes) { runtimes.remove(packageId)?.runtime?.close() }
        synchronized(cache) { cache.keys.removeAll { it.startsWith("$packageId\u0000") } }
        pageTokens.keys.removeAll { it.startsWith("$packageId\u0000") }
        listTabsMap.keys.removeAll { it.startsWith("$packageId\u0000") }
    }

    fun closeAll() {
        synchronized(runtimes) {
            runtimes.values.forEach { runCatching { it.runtime.close() } }
            runtimes.clear()
        }
        synchronized(cache) { cache.clear() }
        pageTokens.clear()
        listTabsMap.clear()
    }

    private fun autoEnable(record: ConfluxPackageRecord): ConfluxPackageRecord {
        if (ConfluxRules.missingRequired(record.manifest.settings, record.settings).isNotEmpty()) return record
        var enabled = record.enabled
        for (type in listOf("subtitle", "danmu", "timeline")) {
            val ext = record.manifest.extensionsOf(type).firstOrNull { it.params.isNullOrEmpty() } ?: continue
            val key = "${ext.type}/${ext.id}"
            if (record.enabled[key] == null) enabled = enabled + (key to true)
        }
        return record.copy(enabled = enabled)
    }

    fun siteKey(packageId: String): String = "$SITE_PREFIX$packageId"

    companion object {
        private const val TAG = "Conflux"
        const val SITE_PREFIX = "conflux:"
        const val MAX_SCRIPT_BYTES = 4 * 1024 * 1024
        const val MAX_CATALOG_BYTES = 2 * 1024 * 1024
    }
}

data class ConfluxListTab(val id: String, val title: String)
