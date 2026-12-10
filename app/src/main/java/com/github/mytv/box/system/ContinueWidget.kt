package com.github.mytv.box.system

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.util.Log
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import com.github.mytv.box.MainActivity
import com.github.mytv.box.R
import com.github.mytv.box.data.db.VodRecord
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * 「继续观看」桌面小组件的绘制（设计稿 S23 第 19、20 号标注）：标题行（点开观看历史）+ 刷新按钮，
 * 下面并排两部没看完的片子，点一下直接从上次的位置播放。用普通 RemoteViews，不引入 Glance。
 *
 * 两种排法：高度够时缩略图在上（横版 16:9），矮的时候缩略图在左。Android 12 起把两种都交给桌面按实际尺寸挑；
 * 之前的版本按小组件选项里的高度选一种。
 */
internal class ContinueWidget(private val context: Context) {
    private val thumbs = WidgetThumbnails(context)
    private val component = ComponentName(context, ContinueWidgetProvider::class.java)

    private fun manager(): AppWidgetManager? = runCatching { AppWidgetManager.getInstance(context) }.getOrNull()

    private fun ids(manager: AppWidgetManager): IntArray =
        runCatching { manager.getAppWidgetIds(component) }.getOrNull() ?: IntArray(0)

    /**
     * 用 [items] 的前两条重画所有「继续观看」小组件；桌面上没放时什么都不做，也不下载缩略图。
     * 先用已缓存的缩略图画一次，缺的下载到了再画一次。
     */
    suspend fun update(items: List<VodRecord>) {
        val manager = manager() ?: return
        val ids = ids(manager)
        if (ids.isEmpty()) return
        val shown = items.take(ContinueWatching.WIDGET_COUNT)
        val bitmaps: MutableList<Bitmap?> = shown.map { r -> r.vodPic?.takeIf(String::isNotBlank)?.let(thumbs::cached) }.toMutableList()
        push(manager, ids, shown, bitmaps)

        val missing = shown.indices.filter { bitmaps[it] == null && !shown[it].vodPic.isNullOrBlank() }
        if (missing.isNotEmpty()) {
            val loaded = coroutineScope { missing.map { i -> async { i to thumbs.load(shown[i].vodPic!!) } }.awaitAll() }
            loaded.forEach { (i, b) -> if (b != null) bitmaps[i] = b }
            if (loaded.any { it.second != null }) push(manager, ids, shown, bitmaps)
        }
        thumbs.retain(shown.mapNotNull { it.vodPic?.takeIf(String::isNotBlank) })
    }

    /** 最后一个小组件被移走：缩略图也不用留了。 */
    fun clear() = thumbs.clear()

    private fun push(manager: AppWidgetManager, ids: IntArray, items: List<VodRecord>, bitmaps: List<Bitmap?>) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val views = RemoteViews(
                    mapOf(
                        SizeF(MIN_WIDTH_DP, COMPACT_HEIGHT_DP) to build(items, bitmaps, compact = true),
                        SizeF(MIN_WIDTH_DP, TALL_HEIGHT_DP) to build(items, bitmaps, compact = false),
                    ),
                )
                manager.updateAppWidget(ids, views)
            } else {
                ids.forEach { id ->
                    // 竖屏时的高度是 MAX_HEIGHT（横屏是 MIN_HEIGHT），按竖屏挑
                    val height = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
                    manager.updateAppWidget(id, build(items, bitmaps, compact = height in 1 until TALL_HEIGHT_DP.toInt()))
                }
            }
        }.onFailure { Log.w(TAG, "update widget failed", it) }
    }

    /** 一种排法的整个小组件。 */
    private fun build(items: List<VodRecord>, bitmaps: List<Bitmap?>, compact: Boolean): RemoteViews {
        val pkg = context.packageName
        val views = RemoteViews(pkg, R.layout.widget_continue)
        views.setOnClickPendingIntent(R.id.widget_header, activity(REQUEST_HEADER, ContinueWatching.historyUri))
        views.setOnClickPendingIntent(R.id.widget_refresh, refresh())
        views.removeAllViews(R.id.widget_items)
        if (items.isEmpty()) {
            views.setViewVisibility(R.id.widget_items, View.GONE)
            views.setViewVisibility(R.id.widget_empty, View.VISIBLE)
            views.setTextViewText(R.id.widget_empty, context.getString(R.string.widget_continue_empty))
            views.setOnClickPendingIntent(R.id.widget_empty, launch())
            return views
        }
        views.setViewVisibility(R.id.widget_empty, View.GONE)
        views.setViewVisibility(R.id.widget_items, View.VISIBLE)
        items.forEachIndexed { i, r -> views.addView(R.id.widget_items, item(r, bitmaps.getOrNull(i), compact, REQUEST_ITEM + i)) }
        // 只有一部时右边留空，不让它撑满整行
        if (items.size == 1) views.addView(R.id.widget_items, RemoteViews(pkg, R.layout.widget_continue_item_blank))
        return views
    }

    private fun item(r: VodRecord, bitmap: Bitmap?, compact: Boolean, requestCode: Int): RemoteViews {
        val v = RemoteViews(context.packageName, if (compact) R.layout.widget_continue_item_small else R.layout.widget_continue_item)
        val subtitle = ContinueWatching.subtitle(r)
        v.setTextViewText(R.id.widget_item_title, r.vodName)
        v.setTextViewText(R.id.widget_item_subtitle, subtitle)
        if (bitmap != null) v.setImageViewBitmap(R.id.widget_item_thumb, bitmap)
        val progress = ContinueWatching.progress(r)
        if (progress >= 0) {
            v.setProgressBar(R.id.widget_item_progress, 1000, progress, false)
            v.setViewVisibility(R.id.widget_item_progress, View.VISIBLE)
        } else {
            v.setViewVisibility(R.id.widget_item_progress, View.GONE)
        }
        v.setContentDescription(R.id.widget_item, context.getString(R.string.widget_continue_item_description, r.vodName, subtitle))
        v.setOnClickPendingIntent(R.id.widget_item, activity(requestCode, ContinueWatching.playUri(r)))
        return v
    }

    private fun activity(requestCode: Int, uri: Uri): PendingIntent = PendingIntent.getActivity(
        context, requestCode, ContinueWatching.viewIntent(context, uri), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun launch(): PendingIntent = PendingIntent.getActivity(
        context, REQUEST_LAUNCH,
        Intent.makeMainActivity(ComponentName(context, MainActivity::class.java)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun refresh(): PendingIntent = PendingIntent.getBroadcast(
        context, REQUEST_REFRESH,
        Intent(context, ContinueWidgetProvider::class.java).setAction(ContinueWidgetProvider.ACTION_REFRESH),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        private const val TAG = "ContinueWidget"
        private const val MIN_WIDTH_DP = 180f
        private const val COMPACT_HEIGHT_DP = 100f

        /** 至少这么高才用「缩略图在上」的排法。 */
        private const val TALL_HEIGHT_DP = 160f

        // PendingIntent 的 requestCode：各入口互不相同
        private const val REQUEST_HEADER = 0x5701
        private const val REQUEST_LAUNCH = 0x5702
        private const val REQUEST_REFRESH = 0x5703
        private const val REQUEST_ITEM = 0x5710
    }
}
