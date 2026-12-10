package com.github.mytv.box.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.github.mytv.box.appContainer

/**
 * 改动后 30 秒、打开应用时排的同步（[SyncRepository.requestSync]）。网络约束由排期时的「只用 Wi-Fi」决定；
 * 离线或云端暂时出错时按指数退避重试几次，账号、权限这类要人处理的问题不重试。
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val sync = applicationContext.appContainer.sync
        return when (sync.runSync(manual = false)) {
            SyncRun.Done, SyncRun.Skipped -> Result.success()
            SyncRun.Retry -> if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.success()
            SyncRun.Failed -> Result.success()
        }
    }

    private companion object {
        const val MAX_ATTEMPTS = 5
    }
}
