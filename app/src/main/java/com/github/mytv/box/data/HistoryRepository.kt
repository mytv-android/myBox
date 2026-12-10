package com.github.mytv.box.data

import com.github.mytv.box.data.db.AppDatabase
import com.github.mytv.box.data.db.CacheEntry
import com.github.mytv.box.data.db.SearchKeyword
import com.github.mytv.box.data.db.VodCollect
import com.github.mytv.box.data.db.VodRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * 观看历史 + 逐集播放进度（规范 §8.9）。
 * - 历史按 (sourceKey, vodId) upsert，只留最后看的那一集；条数上限来自设置（默认 100）。
 * - 进度写 cache 表，键 = md5("sourceKey|vodId|flag|index")：同一部片子不同线路、不同集各有进度。
 */
class HistoryRepository(private val db: AppDatabase, private val settings: SettingsRepository) {

    fun observe(): Flow<List<VodRecord>> = db.history().observe()

    fun observe(sourceKey: String, vodId: String): Flow<VodRecord?> = db.history().observeOne(sourceKey, vodId)

    suspend fun get(sourceKey: String, vodId: String): VodRecord? = db.history().get(sourceKey, vodId)

    suspend fun record(record: VodRecord) {
        db.history().upsert(record.copy(updateTime = System.currentTimeMillis()))
        db.history().trim(settings.settings.first().historyLimit)
    }

    suspend fun delete(ids: List<Long>) = db.history().delete(ids)

    suspend fun clear() = db.history().clear()

    suspend fun savePosition(sourceKey: String, vodId: String, flag: String, index: Int, positionMs: Long) {
        val bytes = ByteBuffer.allocate(8).putLong(positionMs).array()
        db.cache().put(CacheEntry(progressKey(sourceKey, vodId, flag, index), bytes))
    }

    suspend fun position(sourceKey: String, vodId: String, flag: String, index: Int): Long? =
        db.cache().get(progressKey(sourceKey, vodId, flag, index))?.takeIf { it.size == 8 }?.let { ByteBuffer.wrap(it).long }

    /** 某一线路多集的进度（设计稿 S14 历史展开各集）：只返回保存过且大于 0 的集。 */
    suspend fun positions(sourceKey: String, vodId: String, flag: String, count: Int): Map<Int, Long> =
        (0 until count.coerceAtLeast(0)).mapNotNull { i ->
            position(sourceKey, vodId, flag, i)?.takeIf { it > 0 }?.let { i to it }
        }.toMap()

    suspend fun clearPosition(sourceKey: String, vodId: String, flag: String, index: Int) =
        db.cache().delete(progressKey(sourceKey, vodId, flag, index))

    companion object {
        fun progressKey(sourceKey: String, vodId: String, flag: String, index: Int): String =
            md5("$sourceKey|$vodId|$flag|$index")

        private fun md5(s: String): String =
            MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}

/** 收藏与追更（设计稿 S14）。 */
class FavoriteRepository(private val db: AppDatabase) {
    fun observe(): Flow<List<VodCollect>> = db.collect().observe()

    fun observe(sourceKey: String, vodId: String): Flow<VodCollect?> = db.collect().observeOne(sourceKey, vodId)

    suspend fun get(sourceKey: String, vodId: String): VodCollect? = db.collect().get(sourceKey, vodId)

    suspend fun add(item: VodCollect) {
        val old = db.collect().get(item.sourceKey, item.vodId)
        val now = System.currentTimeMillis()
        if (old == null) db.collect().insert(item.copy(id = 0, updateTime = now)) else db.collect().update(item.copy(id = old.id, updateTime = now))
    }

    suspend fun remove(sourceKey: String, vodId: String) = db.collect().delete(sourceKey, vodId)

    suspend fun remove(ids: List<Long>) = db.collect().delete(ids)

    suspend fun update(item: VodCollect) = db.collect().update(item)

    suspend fun followed(): List<VodCollect> = db.collect().followed()

    suspend fun markSeen(ids: List<Long>) = db.collect().markSeen(ids)
}

/** 搜索记录（设计稿 S07）。 */
class SearchHistoryRepository(private val db: AppDatabase) {
    fun observe(): Flow<List<SearchKeyword>> = db.search().observe()
    suspend fun add(keyword: String) {
        val k = keyword.trim()
        if (k.isNotEmpty()) db.search().put(SearchKeyword(k, System.currentTimeMillis()))
    }
    suspend fun remove(keyword: String) = db.search().delete(keyword)
    suspend fun clear() = db.search().clear()
}
