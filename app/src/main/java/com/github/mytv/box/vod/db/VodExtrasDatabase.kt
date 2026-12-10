package com.github.mytv.box.vod.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

// ---------------------------------------------------------------------------------------------
// 点播侧的附加数据（`vod_extras.db`）。与 [com.github.mytv.box.data.db.AppDatabase] 分开：那张库的表结构与
// TVBox DV 版对齐、由播放器一起演进；这里放 myBox 自己的东西——站点排序与开关、测速结果、下载任务、
// 「移出继续观看」、选集倒序、追更已读集数、配置的加载记录。
// ---------------------------------------------------------------------------------------------

/** 用户对某份配置里某个站点的设置（设计稿 S05）：[position] 自定义顺序，[hidden] 不出现在切源面板，[searchOff] 不参与搜索。 */
@Entity(tableName = "site_pref", primaryKeys = ["configKey", "siteKey"])
data class SitePref(
    val configKey: String,
    val siteKey: String,
    val position: Int = -1,
    val hidden: Boolean = false,
    val searchOff: Boolean = false,
    val pinned: Boolean = false,
)

/** 站点或线路最近一次测速（设计稿 S04 / S05 的延迟与健康点）。[target] 是站点 key 或线路地址。 */
@Entity(tableName = "health", primaryKeys = ["configKey", "target"])
data class Health(
    val configKey: String,
    val target: String,
    val latencyMs: Long,
    val ok: Boolean,
    val error: String? = null,
    val checkedAt: Long,
)

/** 一部片子的本地偏好：[reverse] 选集倒序（VodInfo.reverseSort），[seenEpisodes] 追更已读到的集数。 */
@Entity(tableName = "vod_pref", primaryKeys = ["sourceKey", "vodId"])
data class VodPref(
    val sourceKey: String,
    val vodId: String,
    val reverse: Boolean = false,
    val seenEpisodes: Int = -1,
    /** 「移出继续观看」的时间：历史记录在这之后又更新了，卡片重新出现。 */
    val hiddenAt: Long = 0,
)

/** 配置的加载记录（设计稿 S05 仓库卡片）。 */
@Entity(tableName = "config_meta")
data class ConfigMeta(
    @androidx.room.PrimaryKey val url: String,
    val lastSuccess: Long = 0,
    val siteCount: Int = 0,
    val liveCount: Int = 0,
    val parseCount: Int = 0,
    val hasSpider: Boolean = false,
    val sizeBytes: Long = 0,
    val elapsedMs: Long = 0,
    val lastError: String? = null,
    val lastErrorAt: Long = 0,
    /** 多仓订阅的线路（JSON `[{"name","url"}]`）；单仓为空数组。 */
    val linesJson: String = "[]",
    /** 当前用的线路地址（多仓订阅）。 */
    val activeLine: String? = null,
)

enum class DownloadState { QUEUED, RUNNING, PAUSED, DONE, FAILED }

@Entity(tableName = "download", indices = [Index("createdAt")])
data class DownloadTask(
    @androidx.room.PrimaryKey val id: String,
    val siteKey: String,
    val siteName: String = "",
    val vodId: String,
    val vodName: String,
    val vodPic: String? = null,
    val flag: String,
    val episodeIndex: Int,
    val episodeName: String,
    /** 站点给的选集地址（还没经过 play / 解析）。 */
    val episodeUrl: String,
    /** 解析后的媒体地址；为空表示还没解析。 */
    val mediaUrl: String = "",
    val headersJson: String = "{}",
    /** `hls` / `file`；解析前为空。 */
    val kind: String = "",
    /** 本地入口文件名：`index.m3u8` 或 `video.mp4` 之类。 */
    val fileName: String = "",
    val state: DownloadState = DownloadState.QUEUED,
    val totalBytes: Long = -1,
    val downloadedBytes: Long = 0,
    val segmentsTotal: Int = 0,
    val segmentsDone: Int = 0,
    val error: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
) {
    val progress: Float
        get() = when {
            state == DownloadState.DONE -> 1f
            segmentsTotal > 0 -> segmentsDone.toFloat() / segmentsTotal
            totalBytes > 0 -> (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
            else -> 0f
        }
}

@Dao
interface SitePrefDao {
    @Query("SELECT * FROM site_pref WHERE configKey = :configKey")
    fun observe(configKey: String): Flow<List<SitePref>>

    @Query("SELECT * FROM site_pref WHERE configKey = :configKey")
    suspend fun all(configKey: String): List<SitePref>

    @Upsert
    suspend fun upsert(pref: SitePref)

    @Upsert
    suspend fun upsertAll(prefs: List<SitePref>)

    @Query("DELETE FROM site_pref WHERE configKey = :configKey")
    suspend fun clear(configKey: String)
}

@Dao
interface HealthDao {
    @Query("SELECT * FROM health WHERE configKey = :configKey")
    fun observe(configKey: String): Flow<List<Health>>

    @Upsert
    suspend fun upsert(health: Health)

    @Query("DELETE FROM health WHERE configKey = :configKey")
    suspend fun clear(configKey: String)
}

@Dao
interface VodPrefDao {
    @Query("SELECT * FROM vod_pref WHERE sourceKey = :sourceKey AND vodId = :vodId")
    fun observe(sourceKey: String, vodId: String): Flow<VodPref?>

    @Query("SELECT * FROM vod_pref WHERE sourceKey = :sourceKey AND vodId = :vodId")
    suspend fun get(sourceKey: String, vodId: String): VodPref?

    @Query("SELECT * FROM vod_pref WHERE hiddenAt > 0")
    fun observeHidden(): Flow<List<VodPref>>

    @Query("SELECT * FROM vod_pref")
    fun observeAll(): Flow<List<VodPref>>

    @Upsert
    suspend fun upsert(pref: VodPref)
}

@Dao
interface ConfigMetaDao {
    @Query("SELECT * FROM config_meta")
    fun observe(): Flow<List<ConfigMeta>>

    @Query("SELECT * FROM config_meta WHERE url = :url")
    suspend fun get(url: String): ConfigMeta?

    @Upsert
    suspend fun upsert(meta: ConfigMeta)

    @Query("DELETE FROM config_meta WHERE url = :url")
    suspend fun delete(url: String)
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM download ORDER BY createdAt DESC")
    fun observe(): Flow<List<DownloadTask>>

    @Query("SELECT * FROM download WHERE id = :id")
    suspend fun get(id: String): DownloadTask?

    @Query("SELECT * FROM download WHERE id = :id")
    fun observe(id: String): Flow<DownloadTask?>

    @Query("SELECT * FROM download WHERE state = 'QUEUED' ORDER BY createdAt ASC LIMIT 1")
    suspend fun nextQueued(): DownloadTask?

    @Query("SELECT * FROM download WHERE state IN ('QUEUED', 'RUNNING')")
    suspend fun pending(): List<DownloadTask>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(task: DownloadTask): Long

    @Upsert
    suspend fun upsert(task: DownloadTask)

    @Query("UPDATE download SET state = :state, error = :error, updatedAt = :now WHERE id = :id")
    suspend fun setState(id: String, state: DownloadState, error: String?, now: Long)

    @Query("UPDATE download SET downloadedBytes = :bytes, totalBytes = :total, segmentsDone = :done, segmentsTotal = :segTotal, updatedAt = :now WHERE id = :id")
    suspend fun progress(id: String, bytes: Long, total: Long, done: Int, segTotal: Int, now: Long)

    @Query("UPDATE download SET state = 'QUEUED' WHERE state = 'RUNNING'")
    suspend fun requeueRunning()

    @Query("DELETE FROM download WHERE id = :id")
    suspend fun delete(id: String)
}

@Database(
    entities = [SitePref::class, Health::class, VodPref::class, ConfigMeta::class, DownloadTask::class],
    version = 1,
    exportSchema = false,
)
abstract class VodExtrasDatabase : RoomDatabase() {
    abstract fun sitePrefs(): SitePrefDao
    abstract fun health(): HealthDao
    abstract fun vodPrefs(): VodPrefDao
    abstract fun configMeta(): ConfigMetaDao
    abstract fun downloads(): DownloadDao

    companion object {
        @Volatile private var instance: VodExtrasDatabase? = null

        /** 进程内单例：源管理、下载服务、后台任务都可能先于界面用到它。 */
        fun get(context: Context): VodExtrasDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(context.applicationContext, VodExtrasDatabase::class.java, "vod_extras.db")
                    .fallbackToDestructiveMigrationOnDowngrade(true)
                    .build()
                    .also { instance = it }
            }
    }
}
