package com.github.mytv.box

import android.app.Activity
import java.lang.ref.WeakReference

/** 当前可见的 Activity。安装结果广播回来时用它判断能不能直接拉起系统确认界面。 */
object ForegroundActivity {
    @Volatile
    private var current: WeakReference<Activity>? = null

    fun set(activity: Activity) {
        current = WeakReference(activity)
    }

    fun clear(activity: Activity) {
        if (current?.get() === activity) current = null
    }

    fun get(): Activity? = current?.get()
}
