package com.github.mytv.box.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

// ---------------------------------------------------------------------------------------------
// 本地数据库（规范 §8.9，设计稿 S14）。
// 表名与 TVBox DV 版的 Room 库一致：vodRecord（观看历史）、vodCollect（收藏 / 追更）、cache（通用 KV，
// 播放进度存在这里，键 = md5(sourceKey|vodId|flag|index)）。另外加了 searchHistory（搜索记录）。
// 媒体库（Emby / Jellyfin / SMB / WebDAV / 刮削）条目也进历史和收藏：sourceKey 用 `emby:<服务器 id>`、
// `smb:<共享 id>`、`lib:<库 id>` 这类带前缀的键，与配置里的站点 key 不会冲突。
// ---------------------------------------------------------------------------------------------

/** 观看历史：按 (sourceKey, vodId) 唯一，每部片子只留最后看的那一集。 */
@Entity(tableName = "vodRecord", indices = [Index(value = ["sourceKey", "vodId"], unique = true), Index("updateTime")])
data class VodRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceKey: String,
    val vodId: String,
    val updateTime: Long,
    /** 记录时站点的名字：站点被删掉以后历史里仍能显示「来自哪里」。 */
    val siteName: String = "",
    val vodName: String,
    val vodPic: String? = null,
    val vodRemarks: String? = null,
    /** 线路名（play_from）。 */
    val flag: String = "",
    val episodeIndex: Int = 0,
    val episodeName: String = "",
    val positionMs: Long = 0,
    val durationMs: Long = 0,
) {
    /** 已看完：剩余不到 3% 或 2 分钟。 */
    val finished: Boolean get() = durationMs > 0 && (durationMs - positionMs < maxOf(durationMs * 3 / 100, 120_000))
    val remainingMs: Long get() = (durationMs - positionMs).coerceAtLeast(0)
}

/** 收藏；[follow] = 追更：后台对比集数，有新集时 [hasUpdate] 置真，打开 App 时在角标提示。 */
@Entity(tableName = "vodCollect", indices = [Index(value = ["sourceKey", "vodId"], unique = true), Index("updateTime")])
data class VodCollect(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceKey: String,
    val vodId: String,
    val updateTime: Long,
    val name: String,
    val pic: String? = null,
    val siteName: String = "",
    val remarks: String? = null,
    val follow: Boolean = false,
    /** 上次检查时的总集数（各线路里最长的那条）。 */
    val episodeCount: Int = 0,
    val hasUpdate: Boolean = false,
    val lastCheck: Long = 0,
)

/** 通用 KV（规范 §8.9 的 `cache` 表）。 */
@Entity(tableName = "cache")
data class CacheEntry(@PrimaryKey val key: String, val data: ByteArray) {
    override fun equals(other: Any?) = other is CacheEntry && other.key == key && other.data.contentEquals(data)
    override fun hashCode() = key.hashCode() * 31 + data.contentHashCode()
}

@Entity(tableName = "searchHistory", indices = [Index("updateTime")])
data class SearchKeyword(@PrimaryKey val keyword: String, val updateTime: Long)

@Dao
interface HistoryDao {
    @Query("SELECT * FROM vodRecord ORDER BY updateTime DESC LIMIT :limit")
    fun observe(limit: Int = 500): Flow<List<VodRecord>>

    @Query("SELECT * FROM vodRecord WHERE sourceKey = :sourceKey AND vodId = :vodId LIMIT 1")
    suspend fun get(sourceKey: String, vodId: String): VodRecord?

    @Query("SELECT * FROM vodRecord WHERE sourceKey = :sourceKey AND vodId = :vodId LIMIT 1")
    fun observeOne(sourceKey: String, vodId: String): Flow<VodRecord?>

    @Query("SELECT * FROM vodRecord ORDER BY updateTime DESC")
    suspend fun all(): List<VodRecord>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: VodRecord): Long

    @Update
    suspend fun update(record: VodRecord)

    @Transaction
    suspend fun upsert(record: VodRecord) {
        val old = get(record.sourceKey, record.vodId)
        if (old == null) insert(record.copy(id = 0)) else update(record.copy(id = old.id))
    }

    @Query("DELETE FROM vodRecord WHERE id IN (:ids)")
    suspend fun delete(ids: List<Long>)

    @Query("DELETE FROM vodRecord")
    suspend fun clear()

    /** 只保留最近 [keep] 条（设置里的「历史条数」）。 */
    @Query("DELETE FROM vodRecord WHERE id NOT IN (SELECT id FROM vodRecord ORDER BY updateTime DESC LIMIT :keep)")
    suspend fun trim(keep: Int)
}

@Dao
interface CollectDao {
    @Query("SELECT * FROM vodCollect ORDER BY hasUpdate DESC, updateTime DESC")
    fun observe(): Flow<List<VodCollect>>

    @Query("SELECT * FROM vodCollect ORDER BY updateTime DESC")
    suspend fun all(): List<VodCollect>

    @Query("SELECT * FROM vodCollect WHERE follow = 1")
    suspend fun followed(): List<VodCollect>

    @Query("SELECT * FROM vodCollect WHERE sourceKey = :sourceKey AND vodId = :vodId LIMIT 1")
    suspend fun get(sourceKey: String, vodId: String): VodCollect?

    @Query("SELECT * FROM vodCollect WHERE sourceKey = :sourceKey AND vodId = :vodId LIMIT 1")
    fun observeOne(sourceKey: String, vodId: String): Flow<VodCollect?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: VodCollect): Long

    @Update
    suspend fun update(item: VodCollect)

    @Query("DELETE FROM vodCollect WHERE sourceKey = :sourceKey AND vodId = :vodId")
    suspend fun delete(sourceKey: String, vodId: String)

    @Query("DELETE FROM vodCollect WHERE id IN (:ids)")
    suspend fun delete(ids: List<Long>)

    @Query("UPDATE vodCollect SET hasUpdate = 0 WHERE id IN (:ids)")
    suspend fun markSeen(ids: List<Long>)
}

@Dao
interface CacheDao {
    @Query("SELECT data FROM cache WHERE `key` = :key")
    suspend fun get(key: String): ByteArray?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entry: CacheEntry)

    @Query("DELETE FROM cache WHERE `key` = :key")
    suspend fun delete(key: String)

    @Query("SELECT * FROM cache")
    suspend fun all(): List<CacheEntry>
}

@Dao
interface SearchDao {
    @Query("SELECT * FROM searchHistory ORDER BY updateTime DESC LIMIT :limit")
    fun observe(limit: Int = 30): Flow<List<SearchKeyword>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(keyword: SearchKeyword)

    @Query("DELETE FROM searchHistory WHERE keyword = :keyword")
    suspend fun delete(keyword: String)

    @Query("DELETE FROM searchHistory")
    suspend fun clear()
}

@Database(entities = [VodRecord::class, VodCollect::class, CacheEntry::class, SearchKeyword::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun history(): HistoryDao
    abstract fun collect(): CollectDao
    abstract fun cache(): CacheDao
    abstract fun search(): SearchDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "mybox.db")
                // 首版之前的结构变化不做迁移；正式发布后每次改表都要写 Migration
                .fallbackToDestructiveMigrationOnDowngrade(true)
                .build()
    }
}
