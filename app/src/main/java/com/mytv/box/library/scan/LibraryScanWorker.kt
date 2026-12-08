package com.mytv.box.library.scan

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.mytv.box.appContainer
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
            val request = PeriodicWorkRequestBuilder<LibraryScanWorker>(1, TimeUnit.DAYS)
                .setConstraints(constraints)
                .build()
            wm.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
