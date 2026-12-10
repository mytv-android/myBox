package com.github.mytv.box.system

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.github.mytv.box.appContainer
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 「继续观看」桌面小组件（设计稿 S23）。数据变化时由 [SystemEntries] 主动刷新；这里只处理系统发来的
 * 更新（刚放到桌面、开机、应用升级）、尺寸变化，以及小组件上的刷新按钮。
 */
class ContinueWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) refresh(context)
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) = refresh(context)

    // Android 11 及以下按尺寸换排法；12 起桌面自己挑，但重画一次也无妨
    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) =
        refresh(context)

    override fun onDisabled(context: Context) {
        context.appContainer.systemEntries.onWidgetsRemoved()
    }

    /** 广播接收器返回后进程随时可能被回收：用 goAsync 撑到画完（最多 9 秒，系统给的上限是 10 秒）。 */
    private fun refresh(context: Context) {
        val pending = goAsync()
        val container = context.appContainer
        container.appScope.launch {
            try {
                withTimeoutOrNull(9_000) { container.systemEntries.refreshWidget() }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.github.mytv.box.action.REFRESH_CONTINUE_WIDGET"
    }
}
