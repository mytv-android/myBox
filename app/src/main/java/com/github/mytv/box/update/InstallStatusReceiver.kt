package com.github.mytv.box.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.github.mytv.box.ForegroundActivity
import com.github.mytv.box.MainActivity
import com.github.mytv.box.MyBoxApplication

/** 接收 PackageInstaller 的提交结果；进程被杀后由系统显式拉起。 */
class InstallStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_INSTALL_STATUS) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
        val app = context.applicationContext as? MyBoxApplication
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = confirmIntent(intent)
                app?.container?.updates?.onInstallStatus(status, message)
                if (confirm == null) {
                    val failure = "系统未返回安装确认界面${message.takeIf { it.isNotBlank() }?.let { "：$it" }.orEmpty()}"
                    app?.container?.updates?.onInstallStatus(PackageInstaller.STATUS_FAILURE, failure)
                    if (ForegroundActivity.get() == null) showFailureNotification(context, failure)
                    return
                }
                val launched = ForegroundActivity.get() != null && runCatching {
                    context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.isSuccess
                if (!launched) showConfirmationNotification(context, confirm)
            }
            PackageInstaller.STATUS_SUCCESS -> app?.container?.updates?.onInstallStatus(status, message)
            else -> {
                val failure = UpdateInstallPolicy.describeStatus(status, message)
                val updates = app?.container?.updates
                updates?.onInstallStatus(status, message)
                // 控制器会在回前台时自动改用系统安装器：这次失败不用再发「更新未完成」通知
                if (ForegroundActivity.get() == null && updates?.willFallBackOnForeground != true) {
                    showFailureNotification(context, failure)
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun confirmIntent(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }

    private fun showConfirmationNotification(context: Context, confirm: Intent) {
        val manager = ensureChannel(context) ?: run {
            showConfirmationToast(context)
            return
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            0,
            confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("确认安装 myBox 更新")
            .setContentText("系统需要你的确认，点此继续安装。")
            .setStyle(NotificationCompat.BigTextStyle().bigText("系统需要你的确认，点此继续安装。"))
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        val enabled = Build.VERSION.SDK_INT < Build.VERSION_CODES.N ||
            runCatching { manager.areNotificationsEnabled() }.getOrDefault(false)
        if (enabled) {
            runCatching { manager.notify(NOTIFICATION_ID, notification) }
                .onFailure { showConfirmationToast(context) }
        } else {
            showConfirmationToast(context)
        }
    }

    private fun showFailureNotification(context: Context, text: String) {
        val manager = ensureChannel(context) ?: run {
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
            return
        }
        val openApp = PendingIntent.getActivity(
            context,
            1,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("myBox 更新未完成")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .build()
        val enabled = Build.VERSION.SDK_INT < Build.VERSION_CODES.N ||
            runCatching { manager.areNotificationsEnabled() }.getOrDefault(false)
        if (enabled) {
            runCatching { manager.notify(NOTIFICATION_ID, notification) }
                .onFailure { Toast.makeText(context, text, Toast.LENGTH_LONG).show() }
        } else {
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        }
    }

    private fun showConfirmationToast(context: Context) {
        Toast.makeText(context, "系统需要确认安装，请打开 myBox 继续", Toast.LENGTH_LONG).show()
    }

    private fun ensureChannel(context: Context): NotificationManager? {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                    manager.createNotificationChannel(
                        NotificationChannel(
                            CHANNEL_ID,
                            "应用更新",
                            NotificationManager.IMPORTANCE_DEFAULT,
                        ).apply {
                            description = "应用内更新的安装确认与失败原因"
                        },
                    )
                }
            }
        }
        return manager
    }

    companion object {
        const val ACTION_INSTALL_STATUS = "com.github.mytv.box.action.INSTALL_STATUS"
        private const val CHANNEL_ID = "update_install"
        private const val NOTIFICATION_ID = 0x6d62

        /** 显式组件 + 可变标志：Android 14 禁止隐式 mutable PendingIntent。 */
        fun resultPendingIntent(context: Context, sessionId: Int): PendingIntent {
            val intent = Intent(context, InstallStatusReceiver::class.java)
                .setAction(ACTION_INSTALL_STATUS)
            var flags = PendingIntent.FLAG_UPDATE_CURRENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                flags = flags or PendingIntent.FLAG_MUTABLE
            }
            return PendingIntent.getBroadcast(context, sessionId, intent, flags)
        }
    }
}
