package com.github.mytv.box.system

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import com.github.mytv.box.data.db.VodRecord

/**
 * 电视主屏的「继续观看」（设计稿 S23「电视主屏的『继续观看』」一行）：Android TV / Google TV 上把没看完的片子写进
 * 系统的 Watch Next 行（`androidx.tvprovider` 的 [WatchNextProgram]，TYPE_CONTINUE）；看完、在 myBox 里删除
 * 或移出继续观看的，从行里拿掉。
 *
 * 记录键（`sourceKey|vodId`）→ 节目 id 的对应关系放在一个小 SharedPreferences 里，值是「节目 id,发布时记录的更新时间」。
 * 用户在主屏上手动移除的节目（系统把 browsable 置 0），在这部片子再被看之前不再加回去。
 *
 * 所有对 TvProvider 的调用都包在 try/catch 里：没有 TV provider 的设备、被厂商阉割的系统都只是什么也不做。
 */
internal class WatchNextPublisher(
    private val context: Context,
    /** 系统里有没有 TV provider（Android 8.0 起才有 Watch Next 表）；单元测试里换成假的 provider。 */
    private val available: () -> Boolean = { providerInstalled(context) },
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private var sweptOrphans = false

    private data class Entry(val programId: Long, val updateTime: Long) {
        fun encode() = "$programId,$updateTime"

        companion object {
            fun decode(s: Any?): Entry? {
                val parts = (s as? String)?.split(',') ?: return null
                return Entry(parts.getOrNull(0)?.toLongOrNull() ?: return null, parts.getOrNull(1)?.toLongOrNull() ?: 0L)
            }
        }
    }

    /** 让 Watch Next 行与 [items]（可以接着看的，最近的在前）一致。 */
    fun sync(items: List<VodRecord>) {
        if (!available()) return
        val stored = prefs.all.mapNotNull { (k, v) -> Entry.decode(v)?.let { k to it } }.toMap()
        val wanted = items.take(ContinueWatching.WATCH_NEXT_COUNT).associateBy(ContinueWatching::key)
        val edit = prefs.edit()

        // 看完、删除、移出继续观看的：从系统的行里拿掉
        stored.forEach { (key, e) ->
            if (key !in wanted) {
                delete(e.programId)
                edit.remove(key)
            }
        }
        val known = HashSet<Long>()
        wanted.forEach { (key, r) ->
            val program = program(r, key)
            val old = stored[key]
            val current = old?.let { query(it.programId) }
            val id: Long? = when {
                old == null || current == null -> insert(program)
                // 用户在主屏上移除了：这部片子再被看过（记录更新时间变了）才重新加
                !current.isBrowsable -> if (r.updateTime > old.updateTime) {
                    delete(old.programId)
                    insert(program)
                } else {
                    known += old.programId
                    return@forEach
                }
                else -> {
                    if (current.hasAnyUpdatedValues(program)) update(old.programId, program)
                    old.programId
                }
            }
            if (id != null) {
                known += id
                edit.putString(key, Entry(id, r.updateTime).encode())
            } else {
                edit.remove(key)
            }
        }
        edit.apply()
        if (!sweptOrphans) {
            sweptOrphans = true
            sweepOrphans(known)
        }
    }

    private fun program(r: VodRecord, key: String): WatchNextProgram {
        val episode = ContinueWatching.episodeLabel(r)
        val b = WatchNextProgram.Builder()
            .setWatchNextType(TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
            .setLastEngagementTimeUtcMillis(r.updateTime)
            .setType(if (episode != null) TvContractCompat.PreviewPrograms.TYPE_TV_EPISODE else TvContractCompat.PreviewPrograms.TYPE_MOVIE)
            .setTitle(r.vodName)
            .setInternalProviderId(key)
            .setContentId(key)
            .setIntent(ContinueWatching.viewIntent(context, ContinueWatching.playUri(r)))
        if (episode != null) b.setEpisodeTitle(episode)
        ContinueWatching.remainingText(r)?.let { b.setDescription(it) }
        r.vodPic?.takeIf { it.startsWith("http://") || it.startsWith("https://") }?.let {
            b.setPosterArtUri(Uri.parse(it)).setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_2_3)
        }
        if (r.durationMs > 0) {
            b.setDurationMillis(r.durationMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            b.setLastPlaybackPositionMillis(r.positionMs.coerceIn(0, r.durationMs).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        }
        return b.build()
    }

    private fun insert(program: WatchNextProgram): Long? = guard("insert") {
        context.contentResolver.insert(TvContractCompat.WatchNextPrograms.CONTENT_URI, program.toContentValues())
            ?.let(ContentUris::parseId)?.takeIf { it > 0 }
    }

    private fun update(id: Long, program: WatchNextProgram) = guard("update") {
        context.contentResolver.update(TvContractCompat.buildWatchNextProgramUri(id), program.toContentValues(), null, null)
    }

    private fun delete(id: Long) = guard("delete") {
        context.contentResolver.delete(TvContractCompat.buildWatchNextProgramUri(id), null, null)
    }

    private fun query(id: Long): WatchNextProgram? = guard("query") {
        context.contentResolver.query(TvContractCompat.buildWatchNextProgramUri(id), WatchNextProgram.PROJECTION, null, null, null)
            ?.use { c -> if (c.moveToFirst()) WatchNextProgram.fromCursor(c) else null }
    }

    /** 清掉对应关系丢了的旧节目（比如清过应用数据）：只动本应用写的。每个进程做一次。 */
    private fun sweepOrphans(known: Set<Long>) = guard("sweep") {
        val orphans = ArrayList<Long>()
        context.contentResolver.query(TvContractCompat.WatchNextPrograms.CONTENT_URI, WatchNextProgram.PROJECTION, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val p = WatchNextProgram.fromCursor(c)
                if (p.packageName == context.packageName && p.id !in known) orphans += p.id
            }
        }
        orphans.forEach(::delete)
    }

    private inline fun <T> guard(what: String, block: () -> T): T? = try {
        block()
    } catch (e: Exception) {
        Log.w(TAG, "watch next $what failed", e)
        null
    }

    companion object {
        private const val TAG = "WatchNext"
        private const val PREFS = "system_watch_next"

        private fun providerInstalled(context: Context): Boolean =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && runCatching {
                context.packageManager.resolveContentProvider(TvContractCompat.AUTHORITY, 0) != null
            }.getOrDefault(false)
    }
}
