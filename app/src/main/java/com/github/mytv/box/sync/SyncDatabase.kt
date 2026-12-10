package com.github.mytv.box.sync

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

// ---------------------------------------------------------------------------------------------
// 同步自己的小数据库 sync.db（设计稿 S23「冲突」：存进 Room，带两边的快照）。
// 和 mybox.db、media.db 分开，不动它们的表结构。每次合并后整体替换成这一轮算出来的冲突。
// ---------------------------------------------------------------------------------------------

/** 一处冲突。[local] / [remote] 是两边记录的 JSON（[SyncRecord]），缺失为 null。 */
@Entity(tableName = "sync_conflict")
data class SyncConflictEntity(
    /** 分区 key + "/" + 记录 key。 */
    @PrimaryKey val id: String,
    val section: String,
    val key: String,
    /** 给人看的名字：「星河仓 线路二」「主题」。 */
    val title: String,
    val local: String?,
    val remote: String?,
    /** 改了云端那一边的设备名（「客厅电视」）。 */
    val remoteDevice: String,
    val createdAt: Long,
)

@Dao
interface SyncConflictDao {
    @Query("SELECT * FROM sync_conflict ORDER BY createdAt, id")
    fun observe(): Flow<List<SyncConflictEntity>>

    @Query("SELECT * FROM sync_conflict ORDER BY createdAt, id")
    suspend fun all(): List<SyncConflictEntity>

    @Query("SELECT * FROM sync_conflict WHERE id = :id")
    suspend fun get(id: String): SyncConflictEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(items: List<SyncConflictEntity>)

    @Query("DELETE FROM sync_conflict WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM sync_conflict")
    suspend fun clear()

    /** 换成这一轮的冲突；同一处冲突保留第一次发现的时间。 */
    @Transaction
    suspend fun replaceAll(items: List<SyncConflictEntity>) {
        val old = all().associateBy { it.id }
        clear()
        if (items.isNotEmpty()) insert(items.map { n -> old[n.id]?.let { n.copy(createdAt = it.createdAt) } ?: n })
    }
}

@Database(entities = [SyncConflictEntity::class], version = 1, exportSchema = false)
abstract class SyncDatabase : RoomDatabase() {
    abstract fun conflicts(): SyncConflictDao

    companion object {
        const val FILE_NAME = "sync.db"

        fun create(context: Context): SyncDatabase =
            Room.databaseBuilder(context.applicationContext, SyncDatabase::class.java, FILE_NAME)
                .fallbackToDestructiveMigrationOnDowngrade(true)
                .build()
    }
}
