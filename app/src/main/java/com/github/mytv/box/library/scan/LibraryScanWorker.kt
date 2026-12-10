package com.github.mytv.box.library.scan

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.github.mytv.box.appContainer
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * 定期检查新文件（S21「以后自动刮削新文件」）：每天一次，只刮削新增和改过的文件。
 * 手机默认要求 Wi-Fi + 充电；电视没有限制。
 */
class LibraryScanWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val media = applicationContext.appContainer.media
        return runCatching { media.library.scanAll(onlyAuto = true) }.fold({ Result.success() }, { Result.retry() })
    }

    companion object {
        private const val NAME = "media-library-scan"

        /** 按设置排期或取消；设置变了重新调用即可（UPDATE 策略）。 */
        fun schedule(context: Context, enabled: Boolean, requiresCharging: Boolean, isTv: Boolean) {
            val wm = runCatching { WorkManager.getInstance(context) }.getOrNull() ?: return
            if (!enabled) {
                wm.cancelUniqueWork(NAME)
                return
            }
            val constraints = Constraints.Builder().apply {
                if (!isTv && requiresCharging) {
                    setRequiredNetworkType(NetworkType.UNMETERED)
                    setRequiresCharging(true)
                } else {
                    setRequiredNetworkType(NetworkType.CONNECTED)
                }
            }.build()
            val builder = PeriodicWorkRequestBuilder<LibraryScanWorker>(1, TimeUnit.DAYS)
                .setConstraints(constraints)
            // S21「电视每天夜里再查一次」：电视上把第一次检查排到凌晨 3 点，之后每 24 小时一次
            if (isTv) builder.setInitialDelay(delayUntilNight(System.currentTimeMillis()), TimeUnit.MILLISECONDS)
            wm.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, builder.build())
        }

        /** 距离下一个凌晨 [hour] 点的毫秒数（电视后台刮削的时间约束）。 */
        internal fun delayUntilNight(nowMillis: Long, hour: Int = 3): Long {
            val now = Calendar.getInstance().apply { timeInMillis = nowMillis }
            val target = Calendar.getInstance().apply {
                timeInMillis = nowMillis
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= now.timeInMillis) add(Calendar.DAY_OF_YEAR, 1)
            }
            return (target.timeInMillis - nowMillis).coerceAtLeast(0)
        }
    }
}
