package com.mytv.box.vod.follow

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.mytv.box.MainActivity
import com.mytv.box.appContainer
import com.mytv.box.data.ConfigState
import com.mytv.box.data.FavoriteRepository
import com.mytv.box.data.SourceRepository
import com.mytv.box.data.VodRepository
import com.mytv.box.data.db.VodCollect
import com.mytv.box.tvbox.VodDetail
import com.mytv.box.vod.TitleMatcher
import com.mytv.box.vod.db.VodPref
import com.mytv.box.vod.db.VodPrefDao
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/** 追更检查的结果（纯函数，便于测试）。 */
object FollowCheck {
    /** 一部片子当前的集数：各线路里最长的那条；线路都为空时用角标里的「更新至 N 集」。 */
    fun episodeCount(detail: VodDetail): Int =
        detail.lines.maxOfOrNull { it.episodes.size }?.takeIf { it > 0 } ?: (TitleMatcher.episodeNumber(detail.vodRemarks) ?: 0)

    /**
     * 新的收藏状态：集数比上次检查多了就置 [VodCollect.hasUpdate]。第一次检查（上次为 0）只记录集数，不算更新。
     */
    fun apply(collect: VodCollect, detail: VodDetail, now: Long): VodCollect {
        val count = episodeCount(detail)
        val updated = collect.episodeCount in 1 until count
        return collect.copy(
            episodeCount = if (count > 0) count else collect.episodeCount,
            remarks = detail.vodRemarks?.takeIf(String::isNotBlank) ?: collect.remarks,
            hasUpdate = collect.hasUpdate || updated,
            lastCheck = now,
            pic = collect.pic ?: detail.vodPic,
        )
    }

    /** 「新 N 集」：当前集数减去用户上次看过详情时的集数。 */
    fun newEpisodes(collect: VodCollect, seen: Int): Int = when {
        !collect.hasUpdate -> 0
        seen in 0 until collect.episodeCount -> collect.episodeCount - seen
        else -> 1
    }
}

/**
 * 追更（设计稿 S14）：每天后台检查一次追更的剧（WorkManager 周期任务），集数变多时置「有更新」，
 * 打开应用时在角标提示，同时发一条系统通知（用户可以在系统设置里关掉这个通知渠道）。
 */
class FollowRepository(
    private val context: Context,
    private val favorites: FavoriteRepository,
    private val vod: VodRepository,
    private val sources: SourceRepository,
    private val vodPrefs: VodPrefDao,
) {
    val updates: Flow<List<VodCollect>> = favorites.observe().map { list -> list.filter { it.follow && it.hasUpdate } }

    /** 每天一次；只在联网时跑。 */
    fun schedule() {
        val request = PeriodicWorkRequestBuilder<FollowWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(2, TimeUnit.HOURS)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** 「立即检查」。 */
    fun checkNow() {
        val request = OneTimeWorkRequestBuilder<FollowWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(ONCE, ExistingWorkPolicy.REPLACE, request)
    }

    val checking: Flow<Boolean> = WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(ONCE)
        .map { infos -> infos.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED } }

    suspend fun setFollow(collect: VodCollect, follow: Boolean) {
        favorites.update(collect.copy(follow = follow, hasUpdate = if (follow) collect.hasUpdate else false))
    }

    /** 进入详情页时调用：标为已读，记下看到的集数。 */
    suspend fun markSeen(sourceKey: String, vodId: String, episodeCount: Int) {
        val c = favorites.get(sourceKey, vodId) ?: return
        val count = if (episodeCount > 0) episodeCount else c.episodeCount
        if (c.hasUpdate || c.episodeCount != count) favorites.update(c.copy(hasUpdate = false, episodeCount = count))
        val pref = vodPrefs.get(sourceKey, vodId) ?: VodPref(sourceKey, vodId)
        vodPrefs.upsert(pref.copy(seenEpisodes = count))
    }

    suspend fun markAllSeen() {
        val list = favorites.followed().filter { it.hasUpdate }
        favorites.markSeen(list.map { it.id })
        list.forEach { c ->
            val pref = vodPrefs.get(c.sourceKey, c.vodId) ?: VodPref(c.sourceKey, c.vodId)
            vodPrefs.upsert(pref.copy(seenEpisodes = c.episodeCount))
        }
    }

    /** 检查全部追更；返回有更新的条目（这一轮新发现的）。 */
    suspend fun checkAll(): List<VodCollect> {
        withTimeoutOrNull(60_000) { sources.state.first { it is ConfigState.Ready } } ?: return emptyList()
        val ready = sources.state.value as? ConfigState.Ready ?: return emptyList()
        val keys = ready.config.sites.map { it.key }.toSet()
        val fresh = ArrayList<VodCollect>()
        for (c in favorites.followed()) {
            if (c.sourceKey !in keys) continue
            try {
                val detail = withTimeoutOrNull(30_000) { vod.detail(c.sourceKey, c.vodId, refresh = true) } ?: continue
                val next = FollowCheck.apply(c, detail, System.currentTimeMillis())
                val pref = vodPrefs.get(c.sourceKey, c.vodId) ?: VodPref(c.sourceKey, c.vodId)
                if (pref.seenEpisodes < 0 && c.episodeCount > 0) vodPrefs.upsert(pref.copy(seenEpisodes = c.episodeCount))
                favorites.update(next)
                if (next.hasUpdate && !c.hasUpdate) fresh += next
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 单部片子失败不影响其它
            }
        }
        return fresh
    }

    fun notifyUpdates(list: List<VodCollect>) {
        if (list.isEmpty()) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm?.getNotificationChannel(CHANNEL) == null) {
                nm?.createNotificationChannel(NotificationChannel(CHANNEL, "追更提醒", NotificationManager.IMPORTANCE_DEFAULT))
            }
        }
        val open = PendingIntent.getActivity(
            context, 1, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val title = if (list.size == 1) "《${list[0].name}》有更新" else "${list.size} 部追更有更新"
        val text = list.take(4).joinToString("、") { c -> c.name + (c.remarks?.let { "（$it）" } ?: "") }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification) }
    }

    companion object {
        const val CHANNEL = "follow"
        private const val NOTIFICATION_ID = 4201
        private const val PERIODIC = "follow-check"
        private const val ONCE = "follow-check-now"
    }
}

class FollowWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val follow = applicationContext.appContainer.follow
        val fresh = runCatching { follow.checkAll() }.getOrElse { return Result.retry() }
        follow.notifyUpdates(fresh)
        return Result.success()
    }
}
