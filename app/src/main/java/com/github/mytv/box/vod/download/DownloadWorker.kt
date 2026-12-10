package com.github.mytv.box.vod.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.github.mytv.box.MainActivity
import com.github.mytv.box.appContainer
import com.github.mytv.box.vod.db.DownloadTask

/**
 * 下载队列的前台任务：逐个取排队的任务执行，直到队列空。暂停 / 删除由 [DownloadRepository] 直接取消正在跑的那个任务，
 * 这里的循环会接着取下一个。通知显示当前任务与进度，点开回到应用。
 */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val repo = applicationContext.appContainer.downloads
        ensureChannel(applicationContext)
        runCatching { setForeground(foregroundInfo(null)) }
        while (true) {
            val task = repo.claimNext() ?: break
            runCatching { setForeground(foregroundInfo(task)) }
            repo.run(task) { t -> runCatching { setForeground(foregroundInfo(t)) } }
        }
        return Result.success()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(null)

    private fun foregroundInfo(task: DownloadTask?): ForegroundInfo {
        val ctx = applicationContext
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(task?.let { "正在缓存 ${it.vodName} ${it.episodeName}" } ?: "正在准备缓存")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (task != null) {
            val percent = (task.progress * 100).toInt()
            builder.setProgress(100, percent, task.segmentsTotal == 0 && task.totalBytes <= 0)
            builder.setContentText(
                if (task.segmentsTotal > 0) "${task.segmentsDone} / ${task.segmentsTotal} 个分片" else "$percent%",
            )
        } else {
            builder.setProgress(0, 0, true)
        }
        val notification = builder.build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val CHANNEL = "downloads"
        private const val NOTIFICATION_ID = 4101

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "缓存下载", NotificationManager.IMPORTANCE_LOW))
            }
        }
    }
}

