package com.github.mytv.box.vod.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.github.mytv.box.data.HistoryRepository
import com.github.mytv.box.data.SourceRepository
import com.github.mytv.box.data.db.AppDatabase
import com.github.mytv.box.data.db.CacheEntry
import com.github.mytv.box.data.db.VodCollect
import com.github.mytv.box.data.db.VodRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

/** 导入完成后给用户看的统计。 */
data class ImportSummary(val format: String, val records: Int, val collects: Int, val progress: Int, val keywords: Int, val subscriptions: Int) {
    val text: String
        get() = listOfNotNull(
            "历史 $records 条",
            "收藏 $collects 条",
            progress.takeIf { it > 0 }?.let { "播放进度 $it 条" },
            keywords.takeIf { it > 0 }?.let { "搜索记录 $it 条" },
            subscriptions.takeIf { it > 0 }?.let { "配置 $it 个" },
        ).joinToString("，")
}

/**
 * 备份与恢复（设计稿 S14「本机数据」）：导出 / 导入都走系统文件选择器（SAF），不需要存储权限。
 * 导入合并到现有数据：同一部片子保留更新时间较新的那条，收藏的追更状态不被旧备份覆盖。
 */
class BackupManager(
    private val context: Context,
    private val db: AppDatabase,
    private val sources: SourceRepository,
) {
    /** 导出到 [uri]；返回写出的历史与收藏条数。 */
    suspend fun export(uri: Uri): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val records = db.history().all()
        val collects = db.collect().all()
        val text = BackupCodec.encode(
            records = records,
            collects = collects,
            cache = db.cache().all(),
            keywords = db.search().observe(500).first(),
            subscriptions = sources.subscriptions.first(),
        )
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            ?: throw IllegalStateException("无法写入所选文件")
        records.size to collects.size
    }

    /** 从 [uri] 读备份（myBox JSON、FongMi tv.backup、TVBox OSC 数据库）并合并进本地。 */
    suspend fun import(uri: Uri): ImportSummary = apply(preview(uri))

    /** 只解析不写入：恢复前先告诉用户这份备份里有多少东西（设计稿 S18）。 */
    suspend fun preview(uri: Uri): ImportedData = withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw BackupFormatException("无法读取所选文件")
        val data = if (BackupCodec.isSqlite(bytes)) readTvBoxDatabase(bytes) else BackupCodec.decode(bytes)
        if (data.isEmpty) throw BackupFormatException("备份里没有可导入的内容")
        data
    }

    /** [ImportedData] 的条数摘要（恢复确认对话框用）。 */
    fun summaryOf(data: ImportedData): ImportSummary =
        ImportSummary(data.format, data.records.size, data.collects.size, data.cache.size, data.keywords.size, data.subscriptions.size)

    suspend fun apply(data: ImportedData): ImportSummary {
        var records = 0
        for (r in data.records) {
            val old = db.history().get(r.sourceKey, r.vodId)
            if (old == null || old.updateTime < r.updateTime) {
                db.history().upsert(r.copy(id = 0))
                records++
            }
        }
        var collects = 0
        for (c in data.collects) {
            val old = db.collect().get(c.sourceKey, c.vodId)
            if (old == null) {
                db.collect().insert(c.copy(id = 0))
                collects++
            } else if (old.updateTime < c.updateTime) {
                db.collect().update(c.copy(id = old.id, follow = old.follow || c.follow, hasUpdate = old.hasUpdate))
                collects++
            }
        }
        data.cache.forEach { db.cache().put(it) }
        data.keywords.forEach { db.search().put(it) }
        val subs = sources.importSubscriptions(data.subscriptions)
        return ImportSummary(data.format, records, collects, data.cache.size, data.keywords.size, subs)
    }

    /** TVBox OSC / M3 / DV 版的 Room 库：vodRecord、vodCollect、cache 三张表（规范 §8.9）。 */
    private fun readTvBoxDatabase(bytes: ByteArray): ImportedData {
        val tmp = File(context.cacheDir, "import-${System.nanoTime()}.db")
        tmp.writeBytes(bytes)
        try {
            val sql = SQLiteDatabase.openDatabase(tmp.path, null, SQLiteDatabase.OPEN_READONLY)
            sql.use { d ->
                val tables = d.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { c ->
                    buildSet { while (c.moveToNext()) add(c.getString(0)) }
                }
                if ("vodRecord" !in tables && "vodCollect" !in tables) throw BackupFormatException("这个数据库里没有 TVBox 的观看历史或收藏表")

                val legacyCache = HashMap<String, ByteArray>()
                if ("cache" in tables) {
                    runCatching {
                        d.rawQuery("SELECT `key`, data FROM cache", null).use { c ->
                            while (c.moveToNext()) {
                                val k = c.getString(0) ?: continue
                                val v = c.getBlob(1) ?: continue
                                if (v.size <= 256) legacyCache[k] = v
                            }
                        }
                    }
                }

                val progress = ArrayList<CacheEntry>()
                val records = ArrayList<VodRecord>()
                if ("vodRecord" in tables) {
                    val cols = columns(d, "vodRecord")
                    val json = if ("dataJson" in cols) "dataJson" else "NULL"
                    d.rawQuery("SELECT sourceKey, vodId, updateTime, $json FROM vodRecord", null).use { c ->
                        while (c.moveToNext()) {
                            val r = BackupCodec.recordFromTvBox(c.getString(0), c.getString(1), c.getLong(2), if (c.isNull(3)) null else c.getString(3)) ?: continue
                            val position = BackupCodec.legacyProgressKeys(r.sourceKey, r.vodId, r.flag, r.episodeIndex)
                                .firstNotNullOfOrNull { k -> BackupCodec.decodeStoredLong(legacyCache[k]) }
                            if (position != null && position > 0) {
                                progress += CacheEntry(HistoryRepository.progressKey(r.sourceKey, r.vodId, r.flag, r.episodeIndex), BackupCodec.positionBytes(position))
                                records += r.copy(positionMs = position)
                            } else {
                                records += r
                            }
                        }
                    }
                }
                val collects = ArrayList<VodCollect>()
                if ("vodCollect" in tables) {
                    d.rawQuery("SELECT sourceKey, vodId, updateTime, name, pic FROM vodCollect", null).use { c ->
                        while (c.moveToNext()) {
                            val key = c.getString(0) ?: continue
                            val id = c.getString(1) ?: continue
                            collects += VodCollect(sourceKey = key, vodId = id, updateTime = c.getLong(2), name = c.getString(3).orEmpty().ifEmpty { id }, pic = c.getString(4))
                        }
                    }
                }
                return ImportedData("TVBox 数据库", records = records.distinctBy { it.sourceKey to it.vodId }, collects = collects.distinctBy { it.sourceKey to it.vodId }, cache = progress)
            }
        } catch (e: BackupFormatException) {
            throw e
        } catch (e: Exception) {
            throw BackupFormatException("无法读取这个数据库：${e.message}")
        } finally {
            tmp.delete()
            File(tmp.path + "-journal").delete()
        }
    }

    private fun columns(d: SQLiteDatabase, table: String): Set<String> =
        d.rawQuery("PRAGMA table_info($table)", null).use { c -> buildSet { while (c.moveToNext()) add(c.getString(1)) } }

    /** 清空观看历史；[withProgress] 时连同播放进度一起清掉。 */
    suspend fun clearHistory(withProgress: Boolean) {
        if (withProgress) {
            db.history().all().forEach { r -> db.cache().delete(HistoryRepository.progressKey(r.sourceKey, r.vodId, r.flag, r.episodeIndex)) }
        }
        db.history().clear()
    }
}
