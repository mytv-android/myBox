package com.github.mytv.box.system

import android.content.Context
import android.util.Log
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.github.mytv.box.R
import com.github.mytv.box.data.db.VodRecord

/**
 * 长按图标菜单的第一项「继续看「片名」」（设计稿 S23 第 21 号标注）。其余三项（搜索、直播、扫码推送）是
 * `res/xml/shortcuts.xml` 里的静态快捷方式。电视上没有这个菜单，由调用方跳过。
 *
 * 只在片子、片名、线路、集或封面变了时调用 [ShortcutManagerCompat.pushDynamicShortcut]（后台调用有频率限制）；
 * 上次推送的内容记在 SharedPreferences 里，进程重启后不会重复推送。
 */
internal class ContinueShortcut(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** [first] 为 null（没有可以接着看的）时移除。 */
    fun update(first: VodRecord?) {
        val signature = ContinueWatching.shortcutSignature(first)
        if (signature == prefs.getString(KEY_SIGNATURE, null) && prefs.getBoolean(KEY_SYNCED, false)) return
        val ok = runCatching {
            if (first == null) {
                ShortcutManagerCompat.removeDynamicShortcuts(context, listOf(ID))
            } else {
                val shortcut = ShortcutInfoCompat.Builder(context, ID)
                    .setShortLabel(ContinueWatching.shortcutShortLabel(first))
                    .setLongLabel(ContinueWatching.shortcutLongLabel(first))
                    .setIcon(IconCompat.createWithResource(context, R.drawable.ic_shortcut_continue))
                    .setIntent(ContinueWatching.viewIntent(context, ContinueWatching.playUri(first)))
                    .setRank(0)
                    .build()
                ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
            }
        }.onFailure { Log.w(TAG, "update shortcut failed", it) }.isSuccess
        prefs.edit().putString(KEY_SIGNATURE, signature).putBoolean(KEY_SYNCED, ok).apply()
    }

    companion object {
        private const val TAG = "ContinueShortcut"
        private const val PREFS = "system_shortcuts"
        private const val KEY_SIGNATURE = "continue_signature"
        private const val KEY_SYNCED = "continue_synced"

        /** 动态快捷方式的 id；固定到桌面的同 id 快捷方式也会跟着换片名。 */
        const val ID = "continue"
    }
}
