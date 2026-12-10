package com.github.mytv.box.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.github.mytv.box.tvbox.Parse
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * 解析器成绩单（设计稿 S11「每个解析器记最近 20 次的成功率与平均耗时」）：[results] 从旧到新，`1` 成功 `0` 失败。
 */
@Serializable
data class ParseStat(val results: String = "", val avgMs: Long = 0) {
    val count: Int get() = results.length
    val successRate: Float get() = if (results.isEmpty()) 0f else results.count { it == '1' }.toFloat() / results.length

    /** 最近连续失败的次数。 */
    val failureStreak: Int get() = results.length - (results.lastIndexOf('1') + 1)

    fun record(success: Boolean, elapsedMs: Long): ParseStat {
        val next = (results + if (success) '1' else '0').takeLast(MAX)
        val avg = if (count == 0) elapsedMs else (avgMs * count.coerceAtMost(MAX - 1) + elapsedMs) / (count.coerceAtMost(MAX - 1) + 1)
        return ParseStat(next, avg)
    }

    companion object {
        const val MAX = 20

        /** 连续失败这么多次的解析器排到最后、在列表里标红。 */
        const val FAILING_STREAK = 3
    }
}

private val Context.parseStatsStore by preferencesDataStore(name = "parse_stats")

class ParseStats(private val context: Context) {
    private val key = stringPreferencesKey("stats")
    private val serializer = MapSerializer(String.serializer(), ParseStat.serializer())
    private val json = Json { ignoreUnknownKeys = true }

    val stats: Flow<Map<String, ParseStat>> = context.parseStatsStore.data.map { decode(it[key]) }

    suspend fun current(): Map<String, ParseStat> = stats.first()

    suspend fun record(parseName: String, success: Boolean, elapsedMs: Long) {
        if (parseName.isBlank()) return
        context.parseStatsStore.edit { prefs ->
            val map = decode(prefs[key]).toMutableMap()
            map[parseName] = (map[parseName] ?: ParseStat()).record(success, elapsedMs)
            prefs[key] = json.encodeToString(serializer, map)
        }
    }

    suspend fun clear() = context.parseStatsStore.edit { it.remove(key) }

    private fun decode(raw: String?): Map<String, ParseStat> =
        raw?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()

    companion object {
        /**
         * 「自动」的顺序：最近连续失败 [ParseStat.FAILING_STREAK] 次以上的解析器挪到同类的最后（稳定排序，其余保持配置顺序）。
         * 只在同一类型（JSON / 扩展 / 网页）内部调整，类型之间的先后由规范决定。
         */
        fun reorder(plan: List<Parse>, stats: Map<String, ParseStat>): List<Parse> {
            if (stats.isEmpty()) return plan
            fun failing(p: Parse) = (stats[p.name]?.failureStreak ?: 0) >= ParseStat.FAILING_STREAK
            val out = ArrayList<Parse>(plan.size)
            var i = 0
            while (i < plan.size) {
                val group = if (plan[i].type == 0) 0 else if (plan[i].type == 1) 1 else 2
                var j = i
                while (j < plan.size && (if (plan[j].type == 0) 0 else if (plan[j].type == 1) 1 else 2) == group) j++
                val run = plan.subList(i, j)
                out += run.filterNot(::failing) + run.filter(::failing)
                i = j
            }
            return out
        }
    }
}
