package com.github.mytv.box.ui.live

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.github.mytv.box.R

/**
 * 节目预约提醒（设计稿 S13「提醒我」）：还没开播的节目可以预约，到点发一条系统通知。
 *
 * 用 WorkManager 做一次性延迟任务（不额外申请精确闹钟权限），已预约的键存在 SharedPreferences 里，
 * 节目单里据此显示实心铃铛；提醒发出后自动清掉。
 */
object LiveReminders {
    private const val PREFS = "live_reminders"
    private const val CHANNEL_ID = "live_reminder"
    private const val UNIQUE_PREFIX = "live-reminder:"

    fun key(channel: String, startMs: Long): String = "$channel|$startMs"

    private fun uniqueName(key: String) = UNIQUE_PREFIX + key

    fun isSet(context: Context, channel: String, startMs: Long): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet("keys", emptySet())
            ?.contains(key(channel, startMs)) == true

    /** 预约 [startMs] 开播的节目；重复预约会覆盖。 */
    fun schedule(context: Context, channel: String, title: String, startMs: Long) {
        val key = key(channel, startMs)
        remember(context, key)
        val delay = (startMs - System.currentTimeMillis()).coerceAtLeast(0)
        val data = Data.Builder()
            .putString(KEY_CHANNEL, channel)
            .putString(KEY_TITLE, title)
            .putString(KEY_KEY, key)
            .putLong(KEY_START, startMs)
            .build()
        val request = OneTimeWorkRequestBuilder<LiveReminderWorker>()
            .setInitialDelay(delay, java.util.concurrent.TimeUnit.MILLISECONDS)
            .setInputData(data)
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(uniqueName(key), ExistingWorkPolicy.REPLACE, request)
    }

    fun cancel(context: Context, channel: String, startMs: Long) {
        val key = key(channel, startMs)
        forget(context, key)
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(uniqueName(key))
    }

    private fun remember(context: Context, key: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val keys = prefs.getStringSet("keys", emptySet()).orEmpty().toMutableSet()
        keys += key
        prefs.edit().putStringSet("keys", keys).apply()
    }

    internal fun forget(context: Context, key: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val keys = prefs.getStringSet("keys", emptySet()).orEmpty().toMutableSet()
        keys -= key
        prefs.edit().putStringSet("keys", keys).apply()
    }

    internal const val KEY_CHANNEL = "channel"
    internal const val KEY_TITLE = "title"
    internal const val KEY_KEY = "key"
    internal const val KEY_START = "start"
    internal const val CHANNEL = CHANNEL_ID
}

/** 到点发通知：频道 + 节目名，点通知回到应用。 */
class LiveReminderWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val context = applicationContext
        val channel = inputData.getString(LiveReminders.KEY_CHANNEL).orEmpty()
        val title = inputData.getString(LiveReminders.KEY_TITLE).orEmpty()
        inputData.getString(LiveReminders.KEY_KEY)?.let { LiveReminders.forget(context, it) }
        if (channel.isBlank() && title.isBlank()) return Result.success()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return Result.success()
        if (Build.VERSION.SDK_INT >= 26 && manager.getNotificationChannel(LiveReminders.CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(LiveReminders.CHANNEL, "直播节目提醒", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "预约的电视节目开播时提醒"
                },
            )
        }
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val pending = launch?.let {
            PendingIntent.getActivity(
                context, 0, it,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
        val text = if (channel.isNotBlank()) "$channel · 现在开播" else "现在开播"
        val notification = NotificationCompat.Builder(context, LiveReminders.CHANNEL)
            .setSmallIcon(R.drawable.ic_shortcut_live)
            .setContentTitle(title.ifBlank { "预约的节目" })
            .setContentText(text)
            .setAutoCancel(true)
            .apply { pending?.let(::setContentIntent) }
            .build()
        runCatching { manager.notify(LiveReminders.key(channel, System.currentTimeMillis()).hashCode(), notification) }
        return Result.success()
    }
}
