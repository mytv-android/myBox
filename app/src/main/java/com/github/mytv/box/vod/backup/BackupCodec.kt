package com.github.mytv.box.vod.backup

import com.github.mytv.box.data.HistoryRepository
import com.github.mytv.box.data.Subscription
import com.github.mytv.box.data.db.CacheEntry
import com.github.mytv.box.data.db.SearchKeyword
import com.github.mytv.box.data.db.VodCollect
import com.github.mytv.box.data.db.VodRecord
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import java.util.zip.GZIPInputStream

// ---------------------------------------------------------------------------------------------
// 备份格式（设计稿 S14「本机数据」）：一个 JSON，字段与 vodRecord、vodCollect、cache 三张表一一对应，
// 另带搜索记录与配置地址。导入时还认得 TVBox 家族的两种备份：
// - FongMi 影视（CatVod TV）的 `tv.backup`：`{"history":[…],"keep":[…],"config":[…]}`，可能是 gzip；
// - TVBox OSC / M3 / DV 版的 Room 库（`tvbox.v3.db` 等）：vodRecord.dataJson 是 Gson 序列化的 VodInfo，
//   cache 表里是 md5(progressKey) → Java 序列化的 Long（读库在 [BackupManager]，这里只做行解析）。
// ---------------------------------------------------------------------------------------------

@Serializable
data class BackupFile(
    val app: String = APP,
    val format: Int = FORMAT,
    val createdAt: Long = 0,
    val vodRecord: List<RecordJson> = emptyList(),
    val vodCollect: List<CollectJson> = emptyList(),
    val cache: List<CacheJson> = emptyList(),
    val searchHistory: List<KeywordJson> = emptyList(),
    val subscriptions: List<SubscriptionJson> = emptyList(),
) {
    companion object {
        const val APP = "myBox"
        const val FORMAT = 1
    }
}

@Serializable
data class RecordJson(
    val sourceKey: String,
    val vodId: String,
    val updateTime: Long = 0,
    val siteName: String = "",
    val vodName: String = "",
    val vodPic: String? = null,
    val vodRemarks: String? = null,
    val flag: String = "",
    val episodeIndex: Int = 0,
    val episodeName: String = "",
    val positionMs: Long = 0,
    val durationMs: Long = 0,
)

@Serializable
data class CollectJson(
    val sourceKey: String,
    val vodId: String,
    val updateTime: Long = 0,
    val name: String = "",
    val pic: String? = null,
    val siteName: String = "",
    val remarks: String? = null,
    val follow: Boolean = false,
    val episodeCount: Int = 0,
    val hasUpdate: Boolean = false,
    val lastCheck: Long = 0,
)

/** [data] 为 Base64。 */
@Serializable
data class CacheJson(val key: String, val data: String)

@Serializable
data class KeywordJson(val keyword: String, val updateTime: Long = 0)

@Serializable
data class SubscriptionJson(val name: String = "", val url: String)

/** 从备份里读出来、准备写进本地库的数据。[format] 是给用户看的来源格式名。 */
data class ImportedData(
    val format: String,
    val records: List<VodRecord> = emptyList(),
    val collects: List<VodCollect> = emptyList(),
    val cache: List<CacheEntry> = emptyList(),
    val keywords: List<SearchKeyword> = emptyList(),
    val subscriptions: List<Subscription> = emptyList(),
) {
    val isEmpty: Boolean get() = records.isEmpty() && collects.isEmpty() && cache.isEmpty() && keywords.isEmpty() && subscriptions.isEmpty()
}

class BackupFormatException(message: String) : Exception(message)

object BackupCodec {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; prettyPrint = true; isLenient = true; encodeDefaults = true }

    /** FongMi 的 key 分隔符（`AppDatabase.SYMBOL`）。 */
    const val FONGMI_SYMBOL = "@@@"

    fun encode(
        records: List<VodRecord>,
        collects: List<VodCollect>,
        cache: List<CacheEntry>,
        keywords: List<SearchKeyword>,
        subscriptions: List<Subscription>,
        now: Long = System.currentTimeMillis(),
    ): String = json.encodeToString(
        BackupFile.serializer(),
        BackupFile(
            createdAt = now,
            vodRecord = records.map { it.toJson() },
            vodCollect = collects.map { it.toJson() },
            cache = cache.map { CacheJson(it.key, it.data.toByteString().base64()) },
            searchHistory = keywords.map { KeywordJson(it.keyword, it.updateTime) },
            subscriptions = subscriptions.map { SubscriptionJson(it.name, it.url) },
        ),
    )

    /** 认格式并解析：myBox JSON、FongMi `tv.backup`（明文或 gzip）。SQLite 库由调用方先识别（[isSqlite]）。 */
    fun decode(bytes: ByteArray): ImportedData {
        val raw = if (isGzip(bytes)) gunzip(bytes) else bytes
        val text = String(raw, Charsets.UTF_8).trimStart('﻿').trim()
        if (text.isEmpty()) throw BackupFormatException("文件是空的")
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull()
            ?: throw BackupFormatException("不是可以识别的备份文件（不是 JSON，也不是 TVBox 数据库）")
        val obj = root as? JsonObject ?: throw BackupFormatException("备份内容不是 JSON 对象")
        return when {
            obj["app"].str() == BackupFile.APP || "vodRecord" in obj || "vodCollect" in obj -> decodeMyBox(text)
            "history" in obj || "keep" in obj -> decodeFongMi(obj)
            else -> throw BackupFormatException("没有在文件里找到观看历史或收藏")
        }
    }

    fun isSqlite(bytes: ByteArray): Boolean =
        bytes.size >= 16 && String(bytes, 0, 15, Charsets.ISO_8859_1) == "SQLite format 3"

    fun isGzip(bytes: ByteArray): Boolean = bytes.size >= 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()

    private fun gunzip(bytes: ByteArray): ByteArray = GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }

    private fun decodeMyBox(text: String): ImportedData {
        val file = try {
            json.decodeFromString(BackupFile.serializer(), text)
        } catch (e: Exception) {
            throw BackupFormatException("myBox 备份已损坏：${e.message}")
        }
        if (file.format > BackupFile.FORMAT) throw BackupFormatException("这是更新版本的 myBox 导出的备份（格式 ${file.format}），请先更新应用")
        return ImportedData(
            format = "myBox 备份",
            records = file.vodRecord.map { it.toEntity() },
            collects = file.vodCollect.map { it.toEntity() },
            cache = file.cache.mapNotNull { c -> c.data.decodeBase64()?.let { CacheEntry(c.key, it.toByteArray()) } },
            keywords = file.searchHistory.filter { it.keyword.isNotBlank() }.map { SearchKeyword(it.keyword, it.updateTime) },
            subscriptions = file.subscriptions.filter { it.url.isNotBlank() }.map { Subscription(it.name, it.url) },
        )
    }

    /** FongMi：History / Keep 的 key 是 `站点key@@@vodId`（部分版本后面还跟 `@@@cid`）。 */
    private fun decodeFongMi(obj: JsonObject): ImportedData {
        val records = (obj["history"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val (siteKey, vodId) = splitFongMiKey(o["key"].str()) ?: return@mapNotNull null
            val position = o["position"].long() ?: 0
            val duration = o["duration"].long() ?: 0
            val remarks = o["vodRemarks"].str().orEmpty()
            VodRecord(
                sourceKey = siteKey,
                vodId = vodId,
                updateTime = o["createTime"].long() ?: 0,
                vodName = o["vodName"].str().orEmpty(),
                vodPic = o["vodPic"].str(),
                flag = o["vodFlag"].str().orEmpty(),
                // FongMi 只记集名（vodRemarks）与地址，不记集序号；集号认得出时用它
                episodeIndex = ((com.github.mytv.box.vod.TitleMatcher.episodeNumber(remarks) ?: 1) - 1).coerceAtLeast(0),
                episodeName = remarks,
                positionMs = position.coerceAtLeast(0),
                durationMs = duration.coerceAtLeast(0),
            )
        }.distinctBy { it.sourceKey to it.vodId }
        val collects = (obj["keep"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            // type 1 是直播频道收藏，myBox 的收藏只放点播
            if ((o["type"].long() ?: 0L) != 0L) return@mapNotNull null
            val (siteKey, vodId) = splitFongMiKey(o["key"].str()) ?: return@mapNotNull null
            VodCollect(
                sourceKey = siteKey,
                vodId = vodId,
                updateTime = o["createTime"].long() ?: 0,
                name = o["vodName"].str().orEmpty(),
                pic = o["vodPic"].str(),
                siteName = o["siteName"].str().orEmpty(),
            )
        }.distinctBy { it.sourceKey to it.vodId }
        val subs = (obj["config"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            if ((o["type"].long() ?: 0L) != 0L) return@mapNotNull null
            val url = o["url"].str() ?: return@mapNotNull null
            Subscription(o["name"].str().orEmpty(), url)
        }.distinctBy { it.url }
        return ImportedData(format = "FongMi 影视备份", records = records, collects = collects, subscriptions = subs)
    }

    fun splitFongMiKey(key: String?): Pair<String, String>? {
        if (key.isNullOrBlank()) return null
        val parts = key.split(FONGMI_SYMBOL)
        if (parts.size < 2 || parts[0].isBlank() || parts[1].isBlank()) return null
        return parts[0] to parts[1]
    }

    /**
     * TVBox OSC 的 vodRecord 行：`dataJson` 是 VodInfo（`id`、`name`、`pic`、`note`、`playFlag`、`playIndex`、
     * `playNote`、`sourceKey`）。列值优先，dataJson 缺字段时用列值兜底。
     */
    fun recordFromTvBox(sourceKey: String?, vodId: String?, updateTime: Long, dataJson: String?): VodRecord? {
        val info = dataJson?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
        val key = sourceKey?.takeIf(String::isNotBlank) ?: info?.get("sourceKey").str() ?: return null
        val id = vodId?.takeIf(String::isNotBlank) ?: info?.get("id").str() ?: return null
        return VodRecord(
            sourceKey = key,
            vodId = id,
            updateTime = updateTime,
            vodName = info?.get("name").str().orEmpty().ifEmpty { id },
            vodPic = info?.get("pic").str(),
            vodRemarks = info?.get("note").str(),
            flag = info?.get("playFlag").str().orEmpty(),
            episodeIndex = (info?.get("playIndex").long() ?: 0).toInt().coerceAtLeast(0),
            episodeName = info?.get("playNote").str().orEmpty(),
        )
    }

    /**
     * TVBox OSC 的 cache 表里，进度是 `ObjectOutputStream` 写出的 `java.lang.Long`（值在最后 8 字节）；
     * 也兼容 Integer 与 myBox 自己的 8 字节大端格式。认不出返回 null。
     */
    fun decodeStoredLong(data: ByteArray?): Long? {
        if (data == null || data.isEmpty()) return null
        if (data.size == 8) return ByteBuffer.wrap(data).long
        val isJava = data.size > 4 && data[0] == 0xAC.toByte() && data[1] == 0xED.toByte()
        if (!isJava) return null
        val latin = String(data, Charsets.ISO_8859_1)
        return when {
            "java.lang.Long" in latin && data.size >= 8 -> ByteBuffer.wrap(data, data.size - 8, 8).long
            "java.lang.Integer" in latin && data.size >= 4 -> ByteBuffer.wrap(data, data.size - 4, 4).int.toLong()
            else -> null
        }
    }

    /**
     * 旧库的进度键：TVBox 各分支拼 progressKey 的写法不完全一样（有的用 `|` 分隔，有的直接拼接），
     * 都试一遍，在旧 cache 表里找到的第一个就是这一集的进度。
     */
    fun legacyProgressKeys(sourceKey: String, vodId: String, flag: String, index: Int): List<String> = listOf(
        HistoryRepository.progressKey(sourceKey, vodId, flag, index),
        md5("$sourceKey$vodId$flag$index"),
        md5("$sourceKey|$vodId|$flag|$index"),
    ).distinct()

    fun positionBytes(positionMs: Long): ByteArray = ByteBuffer.allocate(8).putLong(positionMs).array()

    private fun md5(s: String): String =
        MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun VodRecord.toJson() = RecordJson(sourceKey, vodId, updateTime, siteName, vodName, vodPic, vodRemarks, flag, episodeIndex, episodeName, positionMs, durationMs)
    private fun RecordJson.toEntity() = VodRecord(0, sourceKey, vodId, updateTime, siteName, vodName, vodPic, vodRemarks, flag, episodeIndex, episodeName, positionMs, durationMs)
    private fun VodCollect.toJson() = CollectJson(sourceKey, vodId, updateTime, name, pic, siteName, remarks, follow, episodeCount, hasUpdate, lastCheck)
    private fun CollectJson.toEntity() = VodCollect(0, sourceKey, vodId, updateTime, name, pic, siteName, remarks, follow, episodeCount, hasUpdate, lastCheck)

    private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
    private fun JsonElement?.long(): Long? = (this as? JsonPrimitive)?.let { p -> p.longOrNull ?: p.contentOrNull?.toDoubleOrNull()?.toLong() ?: p.booleanOrNull?.let { if (it) 1L else 0L } }
}
