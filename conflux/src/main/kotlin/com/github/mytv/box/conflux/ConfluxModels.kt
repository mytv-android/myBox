package com.github.mytv.box.conflux

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive

// ---------------------------------------------------------------------------------------------
// Conflux 扩展协议模型（https://docs.conflux.one/）。
// 字段与文档一一对应；展示型扩展产出 ListItem，服务型扩展按 MediaRef 工作。
// 所有 DTO 都允许缺省，脚本返回的字段多出来会被忽略。
// ---------------------------------------------------------------------------------------------

@Serializable
data class ConfluxCache(val ttlSeconds: Long = 0, val staleWhileRevalidateSeconds: Long? = null)

@Serializable
data class ConfluxAccepts(
    val sources: List<String> = emptyList(),
    val mediaTypes: List<String>? = null,
)

@Serializable
data class ConfluxFieldOption(val title: String = "", val value: String = "")

/** 包 settings 与 widget / search params 共用的用户字段（数据模型 · 用户字段）。 */
@Serializable
data class ConfluxField(
    val name: String,
    val title: String = "",
    /** text / number / boolean / select；未知值按 text 渲染。 */
    val type: String = "text",
    val description: String? = null,
    val default: JsonElement? = null,
    val options: List<ConfluxFieldOption>? = null,
    val required: Boolean = false,
    val visibleWhen: ConfluxVisibleWhen? = null,
)

@Serializable
data class ConfluxVisibleWhen(val field: String = "", @SerialName("in") val values: List<String> = emptyList())

@Serializable
data class ConfluxRequestRule(val host: String = "", val headers: Map<String, String> = emptyMap())

@Serializable
data class ConfluxPermissions(val network: List<String> = emptyList())

/**
 * 一个扩展的声明。脚本里的 handler 是函数，JSON.stringify 时会被丢掉，所以清单里只有声明字段；
 * 运行时按 [type] + [id] 找到 extensions 数组里的同一项再取函数。
 */
@Serializable
data class ConfluxExtension(
    val type: String,
    val id: String,
    val title: String = "",
    val description: String? = null,
    val cache: ConfluxCache? = null,
    val accepts: ConfluxAccepts? = null,
    // widget
    val template: String? = null,
    val header: String? = null,
    val headerIntent: String? = null,
    val ref: MediaRef? = null,
    val families: List<String>? = null,
    val params: List<ConfluxField>? = null,
    val constants: JsonObject? = null,
    val placeholderData: JsonElement? = null,
    // list
    val style: String? = null,
    val search: ConfluxListSearch? = null,
) {
    /** 完全限定 ID：`{packageId}/{type}/{id}`。 */
    fun qualified(packageId: String): String = "$packageId/$type/$id"
}

@Serializable
data class ConfluxListSearch(val id: String = "", val params: JsonObject? = null)

@Serializable
data class ConfluxPackageManifest(
    val id: String,
    val title: String = "",
    val version: String = "",
    val engine: Int = 0,
    val description: String? = null,
    val author: String? = null,
    val site: String? = null,
    val icon: String? = null,
    val permissions: ConfluxPermissions? = null,
    val requestRules: List<ConfluxRequestRule>? = null,
    val settings: List<ConfluxField> = emptyList(),
    val extensions: List<ConfluxExtension> = emptyList(),
) {
    fun extensionsOf(type: String): List<ConfluxExtension> = extensions.filter { it.type == type }

    /** 按 type + id 找扩展；同一个包里 id 只在 type 内唯一。 */
    fun extension(type: String, id: String): ConfluxExtension? = extensions.firstOrNull { it.type == type && it.id == id }
}

// ---- 数据模型 -------------------------------------------------------------------------------

@Serializable
data class MediaRef(
    /** tmdb / imdb / douban / url / custom。 */
    val source: String,
    val id: String,
    val mediaType: String? = null,
)

@Serializable
data class ConfluxEpisodeRef(val season: Int = 0, val episode: Int = 0)

@Serializable
data class ConfluxImages(
    val poster: String? = null,
    val backdrop: String? = null,
    val cover: String? = null,
    val detailPoster: String? = null,
    val stills: List<String>? = null,
)

@Serializable
data class ConfluxListItem(
    val ref: MediaRef,
    val title: String = "",
    val subtitle: String? = null,
    val description: String? = null,
    val overview: String? = null,
    val rating: Double? = null,
    val releaseDate: String? = null,
    val genre: String? = null,
    val images: ConfluxImages? = null,
    /** detail（默认）/ play / list。 */
    val intent: String? = null,
    val episode: ConfluxEpisodeRef? = null,
)

@Serializable
data class ConfluxPage(val items: List<ConfluxListItem> = emptyList(), val next: JsonElement? = null)

@Serializable
data class ConfluxGenre(val id: String = "", val title: String = "")

@Serializable
data class ConfluxPerson(val id: String = "", val title: String = "", val avatar: String? = null, val role: String? = null)

@Serializable
data class ConfluxTrailer(val title: String? = null, val url: String = "", val cover: String? = null)

@Serializable
data class ConfluxBadge(val title: String = "", val color: String? = null)

@Serializable
data class ConfluxEpisode(
    val season: Int = 0,
    val episode: Int = 0,
    val title: String? = null,
    val overview: String? = null,
    val ref: MediaRef? = null,
    val still: String? = null,
    val badges: List<ConfluxBadge>? = null,
)

@Serializable
data class ConfluxDetail(
    val title: String = "",
    val subtitle: String? = null,
    val description: String? = null,
    val overview: String? = null,
    val rating: Double? = null,
    val releaseDate: String? = null,
    val genre: String? = null,
    val images: ConfluxImages? = null,
    val genres: List<ConfluxGenre>? = null,
    val people: List<ConfluxPerson>? = null,
    val trailers: List<ConfluxTrailer>? = null,
    val episodes: List<ConfluxEpisode>? = null,
    val related: List<ConfluxListItem>? = null,
    val runtimeSeconds: Long? = null,
)

@Serializable
data class ConfluxPlaybackSource(
    val id: String,
    val name: String = "",
    val url: String,
    val description: String? = null,
    val headers: Map<String, String>? = null,
    /** system / app。 */
    val player: String? = null,
    val skipRedirectProbe: Boolean? = null,
    val options: ConfluxPlaybackOptions? = null,
)

@Serializable
data class ConfluxPlaybackOptions(val decryptionKey: String? = null)

// ---- 播放器服务（字幕 / 弹幕 / 时间轴）-------------------------------------------------------

@Serializable
data class ConfluxSubtitleHit(val id: String, val title: String = "", val language: String = "")

@Serializable
data class ConfluxSubtitleFile(val url: String, val fileName: String? = null)

@Serializable
data class ConfluxDanmuEpisode(
    val id: String,
    val title: String = "",
    val season: Int? = null,
    val episode: Int? = null,
)

@Serializable
data class ConfluxDanmuMatch(
    val id: String,
    val title: String = "",
    /** movie / series。 */
    val kind: String? = null,
    val episode: ConfluxDanmuEpisode? = null,
)

@Serializable
data class ConfluxDanmuCue(
    val time: Double = 0.0,
    val text: String = "",
    /** rtl / top / bottom。 */
    val mode: String? = null,
    val color: String? = null,
    val id: String? = null,
)

@Serializable
data class ConfluxTimelineSegment(
    /** intro / recap / credits / preview / other。 */
    val type: String,
    val title: String? = null,
    val start: Double = 0.0,
    val end: Double = 0.0,
)

// ---- 订阅目录 -------------------------------------------------------------------------------

@Serializable
data class ConfluxCatalog(
    val format: Int = 0,
    val title: String = "",
    val description: String? = null,
    val updated: String? = null,
    val packages: List<ConfluxCatalogPackage> = emptyList(),
)

@Serializable
data class ConfluxCatalogPackage(
    val id: String,
    val title: String = "",
    val description: String? = null,
    val author: String? = null,
    val icon: String? = null,
    val version: String = "",
    val engine: Int = 0,
    val changelog: String? = null,
    val types: List<String> = emptyList(),
    val url: String = "",
)

// ---- 存储记录 -------------------------------------------------------------------------------

/** 一个 widget 实例；[id] 由 App 生成并保持稳定，`input.instanceId` 就是它。 */
@Serializable
data class ConfluxInstance(
    val id: String,
    val extensionId: String,
    /** 用户给这块实例写的标题；为空时用 resolveTitle / 声明里的 title。 */
    val title: String? = null,
    val params: Map<String, JsonElement> = emptyMap(),
)

@Serializable
data class ConfluxPackageRecord(
    val manifest: ConfluxPackageManifest,
    val sourceUrl: String? = null,
    val installedAt: Long = 0,
    /** 包级 settings：字段名 → 用户值。 */
    val settings: Map<String, JsonElement> = emptyMap(),
    val instances: List<ConfluxInstance> = emptyList(),
    /** 服务型扩展（subtitle / danmu / timeline）的启用状态，键是 `{type}/{id}`。 */
    val enabled: Map<String, Boolean> = emptyMap(),
    /** search / list 等没有实例的扩展的 params，键是 `{type}/{id}`。 */
    val extensionParams: Map<String, Map<String, JsonElement>> = emptyMap(),
) {
    val id: String get() = manifest.id

    fun extension(type: String, id: String): ConfluxExtension? = manifest.extension(type, id)

    fun extensionKey(ext: ConfluxExtension): String = "${ext.type}/${ext.id}"

    fun instancesOf(extId: String): List<ConfluxInstance> = instances.filter { it.extensionId == extId }

    fun isEnabled(ext: ConfluxExtension): Boolean = enabled[extensionKey(ext)] ?: false
}

@Serializable
data class ConfluxSubscription(
    val url: String,
    val name: String = "",
    val enabled: Boolean = true,
    val catalog: ConfluxCatalog? = null,
    val fetchedAt: Long = 0,
    /** 上次刷新里下载失败的包：`id: 错误信息`。 */
    val failures: List<String> = emptyList(),
)

@Serializable
data class ConfluxStateFile(
    val packages: List<ConfluxPackageRecord> = emptyList(),
    val subscriptions: List<ConfluxSubscription> = emptyList(),
) {
    fun packageById(id: String): ConfluxPackageRecord? = packages.firstOrNull { it.id == id }
}

// ---- 纯逻辑：版本比较、字段合并、accepts 匹配 ------------------------------------------------

object ConfluxRules {

    /** 目录版本比较：取 `-` 之前的部分按点拆整数，不足三段补 0；无法比较时返回 null。 */
    fun compareVersion(a: String, b: String): Int? {
        val pa = numericParts(a) ?: return null
        val pb = numericParts(b) ?: return null
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    private fun numericParts(version: String): List<Int>? {
        val core = version.substringBefore('-').trim()
        if (core.isEmpty()) return null
        val parts = core.split('.')
        val out = ArrayList<Int>(parts.size)
        for (p in parts) {
            val n = p.toIntOrNull() ?: return null
            out.add(n)
        }
        return out
    }

    /** 是否需要在订阅详情里提示更新：只比较双方都能解析的版本。 */
    fun isNewer(candidate: String, installed: String): Boolean = (compareVersion(candidate, installed) ?: 0) > 0

    /**
     * 合并出 handler 的 `ctx.settings` / `input.params`：字段 default → 用户值 → constants。
     * 空白字符串按未填写处理（保留 default）。
     */
    fun mergeFields(fields: List<ConfluxField>, values: Map<String, JsonElement>, constants: JsonObject? = null): JsonObject {
        val out = LinkedHashMap<String, JsonElement>()
        for (field in fields) {
            val raw = values[field.name]
            val useUser = raw != null && !(raw is JsonPrimitive && raw.isString && raw.content.isBlank())
            if (useUser) out[field.name] = raw
            else field.default?.let { out[field.name] = it }
        }
        constants?.forEach { (k, v) -> out[k] = v }
        return JsonObject(out)
    }

    /** 服务解析：`accepts` 的 sources 命中 ref.source，并（若声明）命中 mediaType。 */
    fun accepts(ext: ConfluxExtension, ref: MediaRef): Boolean {
        val a = ext.accepts ?: return false
        if (ref.source !in a.sources) return false
        val types = a.mediaTypes
        if (!types.isNullOrEmpty()) {
            val type = ref.mediaType ?: return false
            if (type !in types) return false
        }
        return true
    }

    /** 未知模板不能添加；当前 runtime 已注册的模板。 */
    val templates = setOf(
        "poster-grid", "poster-ranked", "poster-pager", "poster-rail", "ranked-rail",
        "backdrop-rail", "backdrop-hero", "ranked-list", "schedule-day",
    )

    val listStyles = setOf("list", "grid", "backdrop-grid")

    /** 缓存默认值（协议 · 运行时 · 缓存）。 */
    fun defaultTtl(type: String, method: String): Long = when (type) {
        "widget" -> 3600
        "search" -> 3600
        "list" -> 3600
        "detail" -> 60
        "playback" -> 0
        "subtitle" -> if (method == "file") 0 else 3600
        "danmu" -> if (method == "comments") 0 else 3600
        "timeline" -> 86400
        else -> 0
    }

    fun ttlOf(ext: ConfluxExtension, method: String): Long = ext.cache?.ttlSeconds ?: defaultTtl(ext.type, method)

    /** 用户字段的值转成提交给脚本的 JSON（boolean / number 保持类型）。 */
    fun valueOf(field: ConfluxField, text: String, checked: Boolean): JsonElement = when (field.type) {
        "boolean" -> JsonPrimitive(checked)
        "number" -> JsonPrimitive(text.trim().toDoubleOrNull() ?: 0.0)
        else -> JsonPrimitive(text)
    }

    /** required 且可见字段是否缺值（只用于界面提示，不阻止调用）。 */
    fun missingRequired(fields: List<ConfluxField>, values: Map<String, JsonElement>): List<ConfluxField> {
        val visible = fields.filter { isVisible(it, values) }
        return visible.filter { f ->
            if (!f.required) return@filter false
            val v = values[f.name] ?: f.default
            when (f.type) {
                "boolean" -> v == null
                "number" -> v == null || (v as? JsonPrimitive)?.doubleOrNull == null
                else -> v == null || (v is JsonPrimitive && v.isString && v.content.isBlank())
            }
        }
    }

    fun isVisible(field: ConfluxField, values: Map<String, JsonElement>): Boolean {
        val cond = field.visibleWhen ?: return true
        if (cond.field.isEmpty() || cond.values.isEmpty()) return true
        val v = values[cond.field]
        val text = when {
            v == null -> ""
            v is JsonPrimitive && v.isString -> v.content
            v is JsonPrimitive && v.booleanOrNull != null -> v.content
            else -> v.toString()
        }
        return text in cond.values
    }
}
