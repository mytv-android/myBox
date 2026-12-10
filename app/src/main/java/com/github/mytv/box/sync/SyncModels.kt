package com.github.mytv.box.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

// ---------------------------------------------------------------------------------------------
// 同步文件 mybox-sync.json（设计稿 S23「同步内容」）：带格式版本号；每条记录有 updatedAt，
// 删除写成带 deletedAt 的墓碑，墓碑保留 90 天。收藏和历史按「站点 key + vod_id」（或刮削的影片编号）对齐。
// 记录的内容（data）对合并逻辑是不透明的 JSON，各分区由 [SyncLocalData] 负责和本地数据库互转。
// ---------------------------------------------------------------------------------------------

/** 同步分类（「同步哪些」的开关）。 */
enum class SyncCategory(val label: String) {
    Favorites("收藏"),
    History("观看历史和进度"),
    Configs("配置和直播源"),
    Scrape("刮削的选择和规则"),
    Settings("设置"),
}

/** 合并方式：按条目取更新的一边，或者两边都改了就交给人决定。 */
enum class MergePolicy { LatestWins, AskOnConflict }

/** 同步文件里的分区。 */
enum class SyncSection(val key: String, val category: SyncCategory, val policy: MergePolicy, val label: String) {
    Favorites("favorites", SyncCategory.Favorites, MergePolicy.LatestWins, "收藏"),
    History("history", SyncCategory.History, MergePolicy.LatestWins, "观看历史"),
    Configs("configs", SyncCategory.Configs, MergePolicy.AskOnConflict, "点播配置"),
    Lives("lives", SyncCategory.Configs, MergePolicy.AskOnConflict, "直播源"),
    Drives("drives", SyncCategory.Configs, MergePolicy.AskOnConflict, "NAS 位置"),
    Emby("emby", SyncCategory.Configs, MergePolicy.AskOnConflict, "Emby / Jellyfin 服务器"),
    Roots("roots", SyncCategory.Configs, MergePolicy.AskOnConflict, "影视库文件夹"),
    ScrapeChoices("scrape", SyncCategory.Scrape, MergePolicy.LatestWins, "刮削选择"),
    ScrapeRules("rules", SyncCategory.Scrape, MergePolicy.LatestWins, "刮削规则"),
    Settings("settings", SyncCategory.Settings, MergePolicy.AskOnConflict, "设置"),
    ;

    companion object {
        fun of(key: String): SyncSection? = entries.firstOrNull { it.key == key }

        fun of(categories: Set<SyncCategory>): Set<SyncSection> = entries.filter { it.category in categories }.toSet()
    }
}

/** 分区 key → 记录 key → 记录。 */
typealias SyncSections = Map<String, Map<String, SyncRecord>>

/** 一条记录。[deletedAt] 不为空就是墓碑，[data] 可以为空。 */
@Serializable
data class SyncRecord(
    val updatedAt: Long = 0,
    val deletedAt: Long? = null,
    val data: JsonElement? = null,
    /** 最后改它的设备（冲突提示「客厅电视，20:31 改了地址」）。 */
    val by: String? = null,
) {
    val deleted: Boolean get() = deletedAt != null

    /** 比较新旧用的时间：墓碑取删除时间。 */
    val effectiveAt: Long get() = deletedAt ?: updatedAt

    /** 内容是否相同（不看时间和设备）。 */
    fun sameContent(other: SyncRecord?): Boolean =
        other != null && deleted == other.deleted && (deleted || data == other.data)
}

/** 记录在不在（墓碑、缺失都算不在）。 */
val SyncRecord?.present: Boolean get() = this != null && !deleted

/** 上传过的设备（「这台手机、客厅电视（21:30）、书房平板（3 天前）」）。 */
@Serializable
data class SyncDevice(val id: String, val name: String, val kind: String = "", val lastSyncAt: Long = 0)

@Serializable
data class SyncDocument(
    val app: String = APP,
    val format: Int = FORMAT,
    val updatedAt: Long = 0,
    val updatedBy: String = "",
    val devices: List<SyncDevice> = emptyList(),
    /** 分区 key → 记录 key → 记录。 */
    val sections: Map<String, Map<String, SyncRecord>> = emptyMap(),
) {
    fun section(s: SyncSection): Map<String, SyncRecord> = sections[s.key].orEmpty()

    /** 某分区里没删除的条数。 */
    fun liveCount(s: SyncSection): Int = section(s).values.count { !it.deleted }

    val isEmpty: Boolean get() = sections.values.all { m -> m.values.all { it.deleted } }

    fun withSection(s: SyncSection, records: Map<String, SyncRecord>): SyncDocument = copy(sections = sections + (s.key to records))

    /** 最后上传的那台设备。 */
    val uploader: SyncDevice? get() = devices.firstOrNull { it.id == updatedBy }

    companion object {
        const val APP = "myBox"
        const val FORMAT = 1
        const val FILE_NAME = "mybox-sync.json"

        /** 墓碑保留 90 天。 */
        const val TOMBSTONE_TTL_MS = 90L * 24 * 60 * 60 * 1000

        /** 观看历史在同步文件里最多留最近这么多条（单台设备的历史上限也是 1000）。 */
        const val HISTORY_CAP = 1000

        // 版本号、应用名必须写进文件（读的时候靠它们拒绝别的文件和更新的格式），所以 encodeDefaults 打开
        val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

        fun decode(text: String): SyncDocument {
            val doc = try {
                json.decodeFromString(serializer(), text)
            } catch (e: Exception) {
                throw SyncException(SyncFailure.Corrupt, "云端的同步文件读不懂：${e.message?.take(80)}")
            }
            if (doc.app != APP) throw SyncException(SyncFailure.Corrupt, "云端文件不是 myBox 的同步文件")
            if (doc.format > FORMAT) throw SyncException(SyncFailure.Corrupt, "云端文件来自更新的 myBox 版本，请先更新这台设备")
            return doc
        }

        fun encode(doc: SyncDocument): String = json.encodeToString(serializer(), doc)
    }
}

/** 两边改了同一个东西、合不起来（「一边删了、一边改了」）。 */
data class SyncConflict(
    val section: SyncSection,
    val key: String,
    val local: SyncRecord?,
    val remote: SyncRecord?,
) {
    val id: String get() = section.key + "/" + key
}

/** 失败的种类。[Precondition] = 读完到写入之间云端被别的设备改了（WebDAV 412），要重读重合并。 */
enum class SyncFailure { Auth, Permission, NotFound, Network, Corrupt, Precondition, Unknown }

class SyncException(val kind: SyncFailure, override val message: String) : Exception(message)
