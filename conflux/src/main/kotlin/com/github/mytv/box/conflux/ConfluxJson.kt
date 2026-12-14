package com.github.mytv.box.conflux

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.time.Instant
import java.time.OffsetDateTime

/** Conflux 的 JSON 入口：宽松读取脚本返回值，严格校验订阅目录。 */
object ConfluxJson {

    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        isLenient = true
    }

    val pretty = Json { prettyPrint = true; explicitNulls = false }

    /** 逐条解析展示型结果：一条坏数据不影响其他条目。 */
    fun items(value: JsonElement?): List<ConfluxListItem> {
        val array = when (value) {
            is JsonArray -> value
            is JsonObject -> value["items"] as? JsonArray
            else -> null
        } ?: return emptyList()
        return array.mapNotNull { element ->
            runCatching { json.decodeFromJsonElement(ConfluxListItem.serializer(), element) }.getOrNull()
                ?.takeIf { it.ref.id.isNotBlank() && it.ref.source.isNotBlank() }
        }
    }

    fun page(value: JsonElement?): ConfluxPage {
        val obj = value as? JsonObject ?: return ConfluxPage()
        return ConfluxPage(
            items = items(obj),
            next = obj["next"]?.takeIf { it !is JsonNull },
        )
    }

    fun detail(value: JsonElement?): ConfluxDetail? {
        if (value == null || value is JsonNull) return null
        return runCatching { json.decodeFromJsonElement(ConfluxDetail.serializer(), value) }.getOrNull()
    }

    fun playbackSources(value: JsonElement?): List<ConfluxPlaybackSource> {
        val array = value as? JsonArray ?: return emptyList()
        return array.mapNotNull {
            runCatching { json.decodeFromJsonElement(ConfluxPlaybackSource.serializer(), it) }.getOrNull()
                ?.takeIf { s -> s.url.isNotBlank() }
        }
    }

    fun subtitleHits(value: JsonElement?): List<ConfluxSubtitleHit> {
        val array = value as? JsonArray ?: return emptyList()
        return array.mapNotNull { runCatching { json.decodeFromJsonElement(ConfluxSubtitleHit.serializer(), it) }.getOrNull() }
    }

    fun subtitleFile(value: JsonElement?): ConfluxSubtitleFile? {
        val obj = value as? JsonObject ?: return null
        return runCatching { json.decodeFromJsonElement(ConfluxSubtitleFile.serializer(), obj) }.getOrNull()
            ?.takeIf { it.url.isNotBlank() }
    }

    fun danmuMatches(value: JsonElement?): List<ConfluxDanmuMatch> {
        val array = value as? JsonArray ?: return emptyList()
        return array.mapNotNull { runCatching { json.decodeFromJsonElement(ConfluxDanmuMatch.serializer(), it) }.getOrNull() }
    }

    fun danmuEpisodes(value: JsonElement?): List<ConfluxDanmuEpisode> {
        val array = value as? JsonArray ?: return emptyList()
        return array.mapNotNull { runCatching { json.decodeFromJsonElement(ConfluxDanmuEpisode.serializer(), it) }.getOrNull() }
    }

    fun danmuCues(value: JsonElement?): List<ConfluxDanmuCue> {
        val array = value as? JsonArray ?: return emptyList()
        return array.mapNotNull { runCatching { json.decodeFromJsonElement(ConfluxDanmuCue.serializer(), it) }.getOrNull() }
            .filter { it.text.isNotBlank() }
    }

    fun timeline(value: JsonElement?): List<ConfluxTimelineSegment> {
        val array = value as? JsonArray ?: return emptyList()
        return array.mapNotNull { runCatching { json.decodeFromJsonElement(ConfluxTimelineSegment.serializer(), it) }.getOrNull() }
            .filter { it.end > it.start && it.start >= 0 }
            .sortedBy { it.start }
    }

    /**
     * 解析订阅目录（协议 · 订阅）。整份目录的必填字段缺失或类型不对时抛异常；单条包不合法时静默丢弃。
     */
    fun catalog(text: String): ConfluxCatalog {
        val root = json.parseToJsonElement(text) as? JsonObject ?: throw ConfluxException.invalid("订阅目录不是 JSON 对象")
        val format = root.int("format") ?: throw ConfluxException.invalid("订阅目录缺少 format")
        if (format != 1) throw ConfluxException.invalid("不支持的订阅目录 format：$format")
        root.string("title") ?: throw ConfluxException.invalid("订阅目录缺少 title")
        root["updated"]?.let { updated ->
            val v = (updated as? JsonPrimitive)?.contentOrNull ?: throw ConfluxException.invalid("updated 不是字符串")
            if (!isIso8601(v)) throw ConfluxException.invalid("updated 不是有效的 ISO 8601 时间")
        }
        val packages = root["packages"] as? JsonArray ?: throw ConfluxException.invalid("订阅目录缺少 packages")

        val parsed = packages.mapNotNull { element ->
            val obj = element as? JsonObject ?: throw ConfluxException.invalid("packages 里有非对象项")
            val id = obj.string("id") ?: throw ConfluxException.invalid("packages[].id 缺失")
            val title = obj.string("title") ?: throw ConfluxException.invalid("packages[].title 缺失")
            val version = obj.string("version") ?: throw ConfluxException.invalid("packages[].version 缺失")
            val engine = obj.int("engine") ?: throw ConfluxException.invalid("packages[].engine 缺失")
            val types = (obj["types"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                ?: throw ConfluxException.invalid("packages[].types 缺失")
            val url = obj.string("url") ?: throw ConfluxException.invalid("packages[].url 缺失")
            // engine / url 不合法的条目静默丢弃，其余照常使用
            if (engine != 1) return@mapNotNull null
            if (!isHttpUrl(url)) return@mapNotNull null
            ConfluxCatalogPackage(
                id = id,
                title = title,
                description = obj.string("description"),
                author = obj.string("author"),
                icon = obj.string("icon"),
                version = version,
                engine = engine,
                changelog = obj.string("changelog"),
                types = types,
                url = url,
            )
        }
        return ConfluxCatalog(
            format = format,
            title = root.string("title").orEmpty(),
            description = root.string("description"),
            updated = root.string("updated"),
            packages = parsed,
        )
    }

    fun isHttpUrl(url: String): Boolean = runCatching {
        val u = url.toHttpUrl()
        u.scheme == "http" || u.scheme == "https"
    }.getOrDefault(false)

    private fun isIso8601(value: String): Boolean =
        runCatching { Instant.parse(value) }.isSuccess || runCatching { OffsetDateTime.parse(value) }.isSuccess

    private fun JsonObject.string(name: String): String? = when (val v = this[name]) {
        is JsonPrimitive -> v.contentOrNull
        else -> null
    }

    private fun JsonObject.int(name: String): Int? = when (val v = this[name]) {
        is JsonPrimitive -> v.intOrNull
        else -> null
    }
}
