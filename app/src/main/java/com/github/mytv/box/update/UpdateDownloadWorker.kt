package com.github.mytv.box.update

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
import androidx.work.workDataOf
import com.github.mytv.box.MainActivity
import com.github.mytv.box.appContainer
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json

/**
 * 应用内更新的前台下载（设计稿 S22）：跑在 WorkManager 的前台任务里（清单已声明 dataSync 类型），
 * 应用退到后台也不中断；通知栏显示同样的进度。真正的下载、Range 续传与 SHA-256 校验在
 * [UpdateRepository.download] 里，这里只负责前台通知和把结果写回 WorkManager。
 */
class UpdateDownloadWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val assetJson = inputData.getString(KEY_ASSET) ?: return Result.failure(error("缺少安装包信息"))
        val versionCode = inputData.getInt(KEY_VERSION, 0)
        val asset = runCatching { json.decodeFromString(ApkAsset.serializer(), assetJson) }.getOrNull()
            ?: return Result.failure(error("安装包信息损坏"))
        val updates = runCatching { applicationContext.appContainer.updates }.getOrNull()
            ?: return Result.failure(error("应用还没有启动完成"))
        // 前台通知起不来（系统限制、没授权通知）也继续下载，只是没有通知
        runCatching { setForeground(foreground(0, 0)) }
        return try {
            var donePath: String? = null
            updates.downloadForWorker(asset, versionCode).collect { p ->
                when (p) {
                    is DownloadProgress.Running -> {
                        setProgress(workDataOf(KEY_READ to p.read, KEY_TOTAL to p.total))
                        runCatching { setForeground(foreground(p.read, p.total)) }
                    }
                    DownloadProgress.Verifying -> {
                        setProgress(workDataOf(KEY_VERIFYING to true))
                        runCatching { setForeground(foreground(asset.size, asset.size, verifying = true)) }
                    }
                    is DownloadProgress.Done -> donePath = p.file.absolutePath
                }
            }
            if (donePath != null) {
                Result.success(workDataOf(KEY_PATH to donePath))
            } else {
                Result.failure(error("下载没有完成"))
            }
        } catch (cancelled: CancellationException) {
            // 用户取消：半截文件由 UpdateController 删除，这里不报失败
            throw cancelled
        } catch (e: Exception) {
            Result.failure(error(e.message ?: "下载失败"))
        }
    }

    private fun error(message: String) = workDataOf(KEY_ERROR to message)

    private fun foreground(read: Long, total: Long, verifying: Boolean = false): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager != null) {
            runCatching {
                if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                    manager.createNotificationChannel(
                        NotificationChannel(CHANNEL_ID, "应用更新下载", NotificationManager.IMPORTANCE_LOW).apply {
                            description = "下载新版本安装包的进度"
                            setShowBadge(false)
                        },
                    )
                }
            }
        }
        val open = PendingIntent.getActivity(
            applicationContext,
            0,
            Intent(applicationContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val percent = if (total > 0) ((read * 100) / total).toInt().coerceIn(0, 100) else 0
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(if (verifying) "正在校验安装包" else "正在下载 myBox 更新")
            .setContentText(if (verifying) "SHA-256、文件大小、最低系统版本" else "$percent%，${total / 1024 / 1024} MB")
            .setProgress(100, percent, total <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val KEY_ASSET = "asset"
        const val KEY_VERSION = "version"
        const val KEY_READ = "read"
        const val KEY_TOTAL = "total"
        const val KEY_VERIFYING = "verifying"
        const val KEY_PATH = "path"
        const val KEY_ERROR = "error"
        const val WORK_NAME = "mybox-update-download"
        private const val CHANNEL_ID = "update_download"
        private const val NOTIFICATION_ID = 0x6d63
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}
