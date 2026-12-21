package com.github.mytv.box.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.StrictMode
import android.provider.Settings

/** 应用内更新安装的系统策略与状态文案。 */
object UpdateInstallPolicy {
    const val APK_MIME = "application/vnd.android.package-archive"

    /**
     * Android 12 以下 PackageInstaller 会话必然要求用户确认，而部分电视 ROM 的安装包管理器
     * 不处理系统给出的确认 Intent（如 CONFIRM_INSTALL）；先交给 ROM 自带安装器更稳妥。
     */
    fun preferSystemInstallerBeforeSession(sdkInt: Int): Boolean =
        sdkInt < Build.VERSION_CODES.S

    /** 先 VIEW 再 INSTALL_PACKAGE；老 ROM 常常只注册后一个 Action。 */
    fun apkInstallIntents(uri: Uri): List<Intent> {
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK or
            if (uri.scheme == "content") Intent.FLAG_GRANT_READ_URI_PERMISSION else 0
        return listOf(Intent.ACTION_VIEW, Intent.ACTION_INSTALL_PACKAGE).map { action ->
            Intent(action)
                .setDataAndType(uri, APK_MIME)
                .addFlags(flags)
                .putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
                .apply {
                    if (action == Intent.ACTION_INSTALL_PACKAGE) putExtra(Intent.EXTRA_RETURN_RESULT, false)
                }
                .apply { clipData = android.content.ClipData.newRawUri("myBox update", uri) }
        }
    }

    /** 少数老 ROM 只接受 file://；Android N+ 默认拦截，最后兜底时临时放行。 */
    fun allowFileUriExposure() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder().build())
        }
    }

    fun canInstallPackages(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()

    /**
     * 只有 Android 12+ 且本应用已经是目标包的 installer of record 时，才有机会不弹确认。
     * 这仍然只是“有机会”：OEM ROM 可以继续要求用户确认。
     */
    fun silentInstallExpected(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val installer = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getInstallerPackageName(context.packageName)
            }
        }.getOrNull()
        return installer == context.packageName
    }

    /**
     * 「安装未知应用」授权页候选，按从具体到通用排列：带包名的专用页 → 不带包名的同名页
     * → 应用详情页 → 系统安全设置页。不少电视 ROM 只注册了最后这一页上全局的「未知来源」开关。
     */
    fun permissionSettingsIntents(packageName: String): List<Intent> {
        val packageUri = Uri.parse("package:$packageName")
        fun setting(action: String, data: Uri?) = Intent(action, data).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val intents = mutableListOf<Intent>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            intents += setting(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, packageUri)
            intents += setting(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, null)
        }
        intents += setting(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
        intents += setting(Settings.ACTION_SECURITY_SETTINGS, null)
        return intents
    }

    /**
     * 会话结果里哪些值得换 ROM 自带的系统安装器再试一次：取消（常见于旧会话被新会话
     * abandon 或用户退出确认页）、被系统拦下、以及没有具体原因的笼统失败。
     * 包本身有问题（无效 / 冲突 / 存储 / 不兼容）换安装器也没用，不兜底。
     */
    fun canFallBackToSystemInstaller(status: Int): Boolean = when (status) {
        PackageInstaller.STATUS_FAILURE_ABORTED,
        PackageInstaller.STATUS_FAILURE_BLOCKED,
        PackageInstaller.STATUS_FAILURE,
        -> true
        else -> false
    }

    fun describeStatus(status: Int, message: String): String = when (status) {
        PackageInstaller.STATUS_PENDING_USER_ACTION -> "系统需要你确认本次安装"
        PackageInstaller.STATUS_SUCCESS -> "更新包已安装"
        PackageInstaller.STATUS_FAILURE_BLOCKED ->
            "安装被阻止（可能未开启「安装未知应用」）${message.takeIf { it.isNotBlank() }?.let { "：$it" }.orEmpty()}"
        PackageInstaller.STATUS_FAILURE_ABORTED -> "安装已取消"
        PackageInstaller.STATUS_FAILURE_INVALID -> "安装包无效"
        PackageInstaller.STATUS_FAILURE_CONFLICT -> "与已安装版本冲突（包名或签名不一致）"
        PackageInstaller.STATUS_FAILURE_STORAGE -> "存储空间不足"
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "与当前系统不兼容"
        else -> "安装失败${message.takeIf { it.isNotBlank() }?.let { "：$it" }.orEmpty()}"
    }
}
