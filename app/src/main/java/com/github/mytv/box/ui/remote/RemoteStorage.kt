package com.github.mytv.box.ui.remote

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import java.io.File

/** 远程网页文件管理的共享存储授权与根目录。 */
internal object RemoteStorage {
    fun hasAllFilesAccess(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()

    fun accessIntent(context: Context): Intent {
        val appSpecific = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        )
        return if (appSpecific.resolveActivity(context.packageManager) != null) {
            appSpecific
        } else {
            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
        }
    }

    fun fileRoot(context: Context): File =
        fileRoot(context, Environment.getExternalStorageDirectory(), hasAllFilesAccess())

    internal fun fileRoot(context: Context, shared: File?, fullAccess: Boolean): File {
        if (fullAccess && shared?.isDirectory == true) {
            File(shared, Environment.DIRECTORY_DOWNLOADS).takeIf { !it.isDirectory }?.mkdirs()
            return shared
        }
        // 分区存储下共享目录不能任意写；未授权时上传、新建、删除只在应用目录里可用。
        val base = context.getExternalFilesDir(null)?.also { it.mkdirs() } ?: context.filesDir
        return File(base, Environment.DIRECTORY_DOWNLOADS).also { it.mkdirs() }
    }
}
