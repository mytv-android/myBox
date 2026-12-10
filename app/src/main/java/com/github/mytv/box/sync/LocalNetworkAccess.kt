package com.github.mytv.box.sync

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.github.mytv.box.library.net.LanProxySelector

/**
 * Android 17（API 37）起的本地网络保护（来自 myMusic 的 LocalNetworkAccess）：targetSdk ≥ 37 的应用
 * 「接受局域网入站连接」也要持有 ACCESS_LOCAL_NETWORK，否则手机扫了码也打不开电视上的设置页——127.0.0.1
 * 是回环，不算本地网络，本机永远能访问，只有局域网 IP 被内核丢包，电视这边看不到任何报错。
 * 作为客户端连家里的 NAS（WebDAV 填了局域网地址）同样要这个权限。
 *
 * targetSdk ≤ 36 时系统靠 INTERNET 隐式放行，也不认识这个权限，申请只会被直接拒绝，所以系统和 targetSdk
 * 两个条件都满足才需要它（[isRequired]）。权限按 UID 生效，授予后已经在监听的 socket 立刻恢复可达。
 */
object LocalNetworkAccess {

    // 用字面量而不是 Manifest.permission 字段：低版本 SDK 里没有这个常量
    const val PERMISSION: String = "android.permission.ACCESS_LOCAL_NETWORK"

    private const val REQUIRED_SDK = 37

    fun isRequired(context: Context): Boolean = isRequired(Build.VERSION.SDK_INT, context.applicationInfo.targetSdkVersion)

    /** 系统是 37+ 且本应用 targetSdk ≥ 37 才被拦；targetSdk 低时 INTERNET 隐式放行。 */
    fun isRequired(sdkInt: Int, targetSdk: Int): Boolean = sdkInt >= REQUIRED_SDK && targetSdk >= REQUIRED_SDK

    fun isGranted(context: Context): Boolean =
        !isRequired(context) || ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** WebDAV 地址是不是家里的局域网（只按字面判断，不做 DNS 解析，可以在主线程调用）。 */
    fun isLocalNetworkUrl(url: String): Boolean = normalizeWebDavUrl(url)?.host?.let { host ->
        val h = host.lowercase()
        h != "localhost" && h != "127.0.0.1" && h != "::1" && LanProxySelector.isLanHost(h)
    } == true

    /** 权限属于「附近的设备」组，被拒后系统不再弹框，只能引导用户去应用详情页开。 */
    fun openSettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
