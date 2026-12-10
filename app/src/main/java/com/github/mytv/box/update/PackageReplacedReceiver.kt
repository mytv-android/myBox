package com.github.mytv.box.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.github.mytv.box.MyBoxApplication

/** 自更新替换进程后清掉已经安装过的更新包；其它进程内组件由 Application.onCreate 恢复。 */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        (context.applicationContext as? MyBoxApplication)?.container?.updates?.onPackageReplaced()
    }
}
