package com.github.mytv.box.library.db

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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

// ---------------------------------------------------------------------------------------------
// 媒体库自己的数据库（media.db），与 mybox.db（历史 / 收藏）分开：媒体库的表结构还会变，
// 不牵连点播的数据。存三类东西：
// 1. 位置与账号：Emby / Jellyfin 账号、SMB / WebDAV / AList / 本机位置、影视库根目录；
//    凡是密码、令牌都存密文（SecretCipher，Android Keystore 的 AES-GCM 密钥）。
// 2. 影视库（LibraryStore 的 Room 实现）：电影、剧集、待确认、文件索引、增量扫描指纹。
//    电影 / 剧集的完整数据存 JSON（data 列），列表要用的字段单独成列，海报墙不用解 JSON。
// ---------------------------------------------------------------------------------------------

/** 一个 Emby / Jellyfin 账号（同一台服务器可以有多个账号，各占一行）。 */
@Entity(tableName = "emby_account", indices = [Index(value = ["serverId", "userId"], unique = true)])
data class EmbyAccountEntity(
    @PrimaryKey val id: String,
    val serverId: String,
    val serverName: String,
    val baseUrl: String,
    /** `Emby` / `Jellyfin`。 */
    val kind: String,
    val version: String,
    val localAddress: String? = null,
    val userId: String,
    val userName: String,
    val userImageTag: String? = null,
    /** 登录时用的设备 id：Jellyfin 的令牌绑定设备，之后的请求必须用同一个。 */
    val deviceId: String,
    /** 访问令牌（密文）。 */
    val tokenEnc: String,
    val addedAt: Long,
    /** 最近一次成功访问服务器的时间（「昨天 18:20 同步」）。 */
    val lastSyncAt: Long = 0,
    val lastError: String? = null,
    val sortOrder: Int = 0,
)

/** 自己添加的位置：SMB 共享、WebDAV、AList、本机文件夹。配置里带来的 csp_AList / csp_Samba 不存这里。 */
@Entity(tableName = "drive")
data class DriveEntity(
    @PrimaryKey val id: String,
    /** smb / webdav / alist / saf / mediastore。 */
    val type: String,
    val name: String,
    /** 不含密码的说明（「192.168.1.10，用户 lin」）。 */
    val summary: String,
    /** 完整配置 JSON 的密文（含密码）。 */
    val configEnc: String,
    val addedAt: Long,
    val lastOkAt: Long = 0,
    val lastError: String? = null,
    /** 连接信息（「SMB 3.1.1，已加密」）。 */
    val info: String? = null,
    val sortOrder: Int = 0,
)

/** 影视库根目录：某个位置里的一个文件夹，电影 / 剧集 / 自动。 */
@Entity(tableName = "library_root", indices = [Index(value = ["driveId", "path"], unique = true)])
data class LibraryRootEntity(
    @PrimaryKey val id: String,
    val driveId: String,
    val path: String,
    val name: String,
    /** Mixed / Movies / Shows（LibraryContentType）。 */
    val contentType: String,
    /** 刮削结果同时写到 NAS 上（NFO + 海报）。 */
    val writeNfo: Boolean = false,
    /** 打开这个位置时、以及每天夜里检查新文件。 */
    val autoScan: Boolean = true,
    val useNfo: Boolean = true,
    val useTmdb: Boolean = true,
    val addedAt: Long,
    val lastScanAt: Long = 0,
    val lastScanSummary: String? = null,
)

// ---------------------------------------------------------------------------------------------- 影视库

@Entity(tableName = "lib_movie", indices = [Index("addedAt"), Index("sortTitle")])
data class MovieRow(
    @PrimaryKey val id: String,
    val title: String,
    val sortTitle: String,
    val year: Int? = null,
    val rating: Double? = null,
    /** MetadataSource 名字。 */
    val source: String,
    val posterUrl: String? = null,
    val posterSource: String? = null,
    val posterPath: String? = null,
    /** 角标：最高画质（「4K HDR10」）。 */
    val quality: String? = null,
    val genres: String = "",
    val fileCount: Int = 0,
    val addedAt: Long,
    val updatedAt: Long,
    /** 锁定的字段（LockableField 名字，逗号分隔）：手动改过的，重新刮削不覆盖。 */
    val locked: String = "",
    /** LibraryMovie 的 JSON。 */
    val data: String,
)

@Entity(tableName = "lib_show", indices = [Index("addedAt"), Index("sortTitle"), Index(value = ["folderSource", "folderPath"])])
data class ShowRow(
    @PrimaryKey val id: String,
    val title: String,
    val sortTitle: String,
    val year: Int? = null,
    val rating: Double? = null,
    val source: String,
    val posterUrl: String? = null,
    val posterSource: String? = null,
    val posterPath: String? = null,
    val quality: String? = null,
    val genres: String = "",
    val folderSource: String? = null,
    val folderPath: String? = null,
    val seasonCount: Int = 0,
    val episodeCount: Int = 0,
    val addedAt: Long,
    val updatedAt: Long,
    val locked: String = "",
    /** LibraryShow 的 JSON（含季与集）。 */
    val data: String,
)

@Entity(tableName = "lib_unmatched", indices = [Index("sourceId")])
data class UnmatchedRow(
    @PrimaryKey val id: String,
    val sourceId: String,
    /** Movie / Episode（MediaGuess）。 */
    val kind: String,
    val title: String,
    val reason: String,
    val candidateCount: Int = 0,
    /** 用户点了「不是影片，忽略」：不再出现在待确认里，重新扫描也保持忽略。 */
    val ignored: Boolean = false,
    val updatedAt: Long,
    /** UnmatchedItem 的 JSON。 */
    val data: String,
)

/** 文件 → 所属条目的索引：按文件删除、按根目录筛海报墙都靠它。 */
@Entity(
    tableName = "lib_file",
    primaryKeys = ["sourceId", "path", "ownerKind", "ownerId"],
    indices = [Index(value = ["ownerKind", "ownerId"])],
)
data class FileRow(
    val sourceId: String,
    val path: String,
    /** movie / show / unmatched。 */
    val ownerKind: String,
    val ownerId: String,
)

@Entity(tableName = "lib_fingerprint", primaryKeys = ["sourceId", "path"])
data class FingerprintRow(
    val sourceId: String,
    val path: String,
    val size: Long,
    val modified: Long? = null,
    /** 开头 64 KB 的 SHA-256（S21 改名恢复）；旧数据为 null。 */
    val headHash: String? = null,
    /** 结尾 64 KB 的 SHA-256。 */
    val tailHash: String? = null,
)

/**
 * 记住的规则（S21「以后文件名里有『长夜将尽』，都认成这一部」）：片名里含 [keyword] 的待确认条目，
 * 扫描结束后直接按 TMDB 条目认。
 */
@Entity(tableName = "lib_rule")
data class RuleRow(
    @PrimaryKey val keyword: String,
    /** movie / tv（TmdbType.path）。 */
    val type: String,
    val tmdbId: Int,
    val title: String,
    val year: Int? = null,
    val createdAt: Long,
)

/** 海报墙一张卡片要的字段（不解 JSON）。 */
data class LibraryCard(
    val id: String,
    val kind: String,
    val title: String,
    val year: Int?,
    val rating: Double?,
    val source: String,
    val posterUrl: String?,
    val posterSource: String?,
    val posterPath: String?,
    val quality: String?,
    val genres: String,
    val addedAt: Long,
    val sortTitle: String,
    val count: Int,
)

// ---------------------------------------------------------------------------------------------- DAO

@Dao
interface EmbyAccountDao {
    @Query("SELECT * FROM emby_account ORDER BY sortOrder, addedAt")
    fun observe(): Flow<List<EmbyAccountEntity>>

    @Query("SELECT * FROM emby_account ORDER BY sortOrder, addedAt")
    suspend fun all(): List<EmbyAccountEntity>

    @Query("SELECT * FROM emby_account WHERE id = :id")
    suspend fun get(id: String): EmbyAccountEntity?

    @Query("SELECT * FROM emby_account WHERE serverId = :serverId AND userId = :userId LIMIT 1")
    suspend fun find(serverId: String, userId: String): EmbyAccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entity: EmbyAccountEntity)

    @Query("DELETE FROM emby_account WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE emby_account SET lastSyncAt = :at, lastError = NULL WHERE id = :id")
    suspend fun markOk(id: String, at: Long)

    @Query("UPDATE emby_account SET lastError = :error WHERE id = :id")
    suspend fun markError(id: String, error: String)
}

@Dao
interface DriveDao {
    @Query("SELECT * FROM drive ORDER BY sortOrder, addedAt")
    fun observe(): Flow<List<DriveEntity>>

    @Query("SELECT * FROM drive WHERE id = :id")
    suspend fun get(id: String): DriveEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entity: DriveEntity)

    @Query("DELETE FROM drive WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE drive SET lastOkAt = :at, lastError = NULL, info = COALESCE(:info, info) WHERE id = :id")
    suspend fun markOk(id: String, at: Long, info: String?)

    @Query("UPDATE drive SET lastError = :error WHERE id = :id")
    suspend fun markError(id: String, error: String)
}

@Dao
interface LibraryRootDao {
    @Query("SELECT * FROM library_root ORDER BY addedAt")
    fun observe(): Flow<List<LibraryRootEntity>>

    @Query("SELECT * FROM library_root ORDER BY addedAt")
    suspend fun all(): List<LibraryRootEntity>

    @Query("SELECT * FROM library_root WHERE id = :id")
    suspend fun get(id: String): LibraryRootEntity?

    @Query("SELECT * FROM library_root WHERE driveId = :driveId")
    suspend fun forDrive(driveId: String): List<LibraryRootEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entity: LibraryRootEntity)

    @Query("DELETE FROM library_root WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE library_root SET lastScanAt = :at, lastScanSummary = :summary WHERE id = :id")
    suspend fun markScanned(id: String, at: Long, summary: String)
}

@Dao
interface LibraryDao {
    // ---------------------------------------------------------------- 电影

    @Query("SELECT * FROM lib_movie WHERE id = :id")
    suspend fun movie(id: String): MovieRow?

    @Query("SELECT * FROM lib_movie WHERE id = :id")
    fun observeMovie(id: String): Flow<MovieRow?>

    @Query("SELECT * FROM lib_movie")
    suspend fun allMovies(): List<MovieRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putMovie(row: MovieRow)

    @Query("DELETE FROM lib_movie WHERE id = :id")
    suspend fun deleteMovie(id: String)

    // ---------------------------------------------------------------- 剧集

    @Query("SELECT * FROM lib_show WHERE id = :id")
    suspend fun show(id: String): ShowRow?

    @Query("SELECT * FROM lib_show WHERE id = :id")
    fun observeShow(id: String): Flow<ShowRow?>

    @Query("SELECT * FROM lib_show")
    suspend fun allShows(): List<ShowRow>

    @Query("SELECT * FROM lib_show WHERE folderSource = :sourceId AND folderPath = :folder LIMIT 1")
    suspend fun showForFolder(sourceId: String, folder: String): ShowRow?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putShow(row: ShowRow)

    @Query("DELETE FROM lib_show WHERE id = :id")
    suspend fun deleteShow(id: String)

    // ---------------------------------------------------------------- 待确认

    @Query("SELECT * FROM lib_unmatched WHERE id = :id")
    suspend fun unmatched(id: String): UnmatchedRow?

    @Query("SELECT * FROM lib_unmatched WHERE ignored = 0 ORDER BY updatedAt DESC")
    fun observeUnmatched(): Flow<List<UnmatchedRow>>

    @Query("SELECT * FROM lib_unmatched ORDER BY updatedAt DESC")
    suspend fun allUnmatched(): List<UnmatchedRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putUnmatched(row: UnmatchedRow)

    @Query("DELETE FROM lib_unmatched WHERE id = :id")
    suspend fun deleteUnmatched(id: String)

    @Query("UPDATE lib_unmatched SET ignored = :ignored WHERE id = :id")
    suspend fun setIgnored(id: String, ignored: Boolean)

    // ---------------------------------------------------------------- 文件索引

    @Query("SELECT * FROM lib_file WHERE sourceId = :sourceId AND path IN (:paths)")
    suspend fun filesAt(sourceId: String, paths: List<String>): List<FileRow>

    @Query("SELECT * FROM lib_file WHERE ownerKind = :kind AND ownerId = :id")
    suspend fun filesOf(kind: String, id: String): List<FileRow>

    @Query("DELETE FROM lib_file WHERE ownerKind = :kind AND ownerId = :id")
    suspend fun deleteFilesOf(kind: String, id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putFiles(rows: List<FileRow>)

    // ---------------------------------------------------------------- 指纹

    @Query("SELECT * FROM lib_fingerprint WHERE sourceId = :sourceId")
    suspend fun fingerprints(sourceId: String): List<FingerprintRow>

    @Query("DELETE FROM lib_fingerprint WHERE sourceId = :sourceId")
    suspend fun clearFingerprints(sourceId: String)

    @Query("DELETE FROM lib_fingerprint WHERE sourceId = :sourceId AND (path = :root OR path LIKE :prefix ESCAPE '\\')")
    suspend fun clearFingerprintsUnder(sourceId: String, root: String, prefix: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putFingerprints(rows: List<FingerprintRow>)

    // ---------------------------------------------------------------- 海报墙

    @Query(
        """
        SELECT id, 'movie' AS kind, title, year, rating, source, posterUrl, posterSource, posterPath, quality, genres, addedAt, sortTitle, fileCount AS count FROM lib_movie
        UNION ALL
        SELECT id, 'show' AS kind, title, year, rating, source, posterUrl, posterSource, posterPath, quality, genres, addedAt, sortTitle, episodeCount AS count FROM lib_show
        """,
    )
    fun observeCards(): Flow<List<LibraryCard>>

    /** 每个条目属于哪些位置（海报墙按根目录筛选时在内存里比对路径）。 */
    @Query("SELECT * FROM lib_file WHERE ownerKind != 'unmatched'")
    fun observeFileIndex(): Flow<List<FileRow>>

    @Query("SELECT COUNT(*) FROM lib_unmatched WHERE ignored = 0")
    fun observeUnmatchedCount(): Flow<Int>

    // ---------------------------------------------------------------- 规则

    @Query("SELECT * FROM lib_rule ORDER BY createdAt DESC")
    fun observeRules(): Flow<List<RuleRow>>

    @Query("SELECT * FROM lib_rule")
    suspend fun rules(): List<RuleRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putRule(row: RuleRow)

    @Query("DELETE FROM lib_rule WHERE keyword = :keyword")
    suspend fun deleteRule(keyword: String)
}

@Database(
    entities = [
        EmbyAccountEntity::class, DriveEntity::class, LibraryRootEntity::class,
        MovieRow::class, ShowRow::class, UnmatchedRow::class, FileRow::class, FingerprintRow::class, RuleRow::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class MediaDatabase : RoomDatabase() {
    abstract fun emby(): EmbyAccountDao
    abstract fun drives(): DriveDao
    abstract fun roots(): LibraryRootDao
    abstract fun library(): LibraryDao

    companion object {
        const val FILE_NAME = "media.db"

        /** v2：文件指纹增加头尾 64 KB 哈希（S21 改名 / 挪目录恢复）。 */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE lib_fingerprint ADD COLUMN headHash TEXT")
                db.execSQL("ALTER TABLE lib_fingerprint ADD COLUMN tailHash TEXT")
            }
        }

        fun create(context: Context): MediaDatabase =
            Room.databaseBuilder(context.applicationContext, MediaDatabase::class.java, FILE_NAME)
                .addMigrations(MIGRATION_1_2)
                // 首版之前的结构变化不做迁移；正式发布后每次改表都要写 Migration
                .fallbackToDestructiveMigrationOnDowngrade(true)
                .build()
    }
}
