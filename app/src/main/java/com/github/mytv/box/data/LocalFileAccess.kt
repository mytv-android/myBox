package com.github.mytv.box.data

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.Settings
import com.github.mytv.box.spider.SharedStorageAccess
import com.github.mytv.box.spider.isAppOwnedFile
import com.github.mytv.box.spider.sharedStorageAccess
import com.github.mytv.box.tvbox.LocalFiles
import java.io.File

/**
 * 按路径直读本机文件还缺什么授权（地址识别见 [LocalFiles]）。
 *
 * Android 11 起，应用默认只读得到自己的目录和媒体文件；要按路径读用户放进共享存储的 .m3u / .txt / .json，
 * 只能由用户在系统设置里打开「所有文件访问」——这是特殊权限，不能弹窗申请。Android 9 及以下是普通的存储权限，
 * 可以弹窗申请。手机还能用系统文件选择器逐个授权，而 Android TV 的系统没有文件选择器
 * （`OPEN_DOCUMENT` 被解析到系统占位页，只弹一句「You don't have an app that can do this」），
 * 所以按路径读不了时要把授权入口直接摆出来，不能让用户去用文件选择器。
 * 现在缺不缺授权由 [sharedStorageAccess] 判断，配置、直播、爬虫读取本机文件时用的是同一个结论。
 */
object LocalFileAccess {

    /** 按路径直读共享存储还缺什么授权。 */
    sealed interface StorageGrant {
        /** 界面上能不能给出「去授权」的入口：有设置页可跳，或者能弹权限框。 */
        val canRequest: Boolean
            get() = this is StoragePermission || (this as? AllFiles)?.intent != null

        /** 已经可以按路径读共享存储里的文件。 */
        data object Granted : StorageGrant

        /** Android 11 起：要到系统设置里打开「所有文件访问」。[intent] 为 null 表示这台设备没有这个设置页。 */
        class AllFiles(val intent: Intent?) : StorageGrant

        /** Android 9 及以下：弹系统的存储权限框就能读。 */
        class StoragePermission(val permission: String) : StorageGrant

        /** 这台设备上按路径读不了共享存储里的非媒体文件（Android 10 没开旧版存储），只能经系统文件选择器。 */
        data object PickerOnly : StorageGrant
    }

    /** 手填的路径现在读不读得了：给界面即时提示。 */
    enum class Probe {
        /** 文件在这个位置，也有权限读。 */
        READABLE,

        /** 文件不在那个位置（或者路径是个目录）。 */
        MISSING_FILE,

        /** 位置对不对还看不出来：系统没授权时连文件在不在都不告诉应用。 */
        NEED_ACCESS,
    }

    fun storageGrant(context: Context): StorageGrant = when (sharedStorageAccess(context)) {
        SharedStorageAccess.GRANTED -> StorageGrant.Granted
        SharedStorageAccess.ALL_FILES -> StorageGrant.AllFiles(allFilesSettingsIntent(context))
        // Android 9 及以下申请写权限会同时授予读权限，也让网盘凭据能写入共享存储的 TVBox/ 目录
        SharedStorageAccess.STORAGE_PERMISSION -> StorageGrant.StoragePermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        SharedStorageAccess.PICKER_ONLY -> StorageGrant.PickerOnly
    }

    /** 「所有文件访问」的系统设置页：优先打开直接对着本应用的那一页，都没有时退到应用详情页；都找不到返回 null。 */
    fun allFilesSettingsIntent(context: Context): Intent? {
        val manager = context.packageManager
        val appPage = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
        if (appPage.resolveActivity(manager) != null) return appPage
        val listPage = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
        if (listPage.resolveActivity(manager) != null) return listPage
        // 个别系统（一些电视盒子的定制设置）没有这一页：应用详情页的「权限」里通常还有这个开关
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        return details.takeIf { it.resolveActivity(manager) != null }
    }

    /**
     * 这台设备有没有系统文件选择器。Android TV 的系统镜像里没有：`OPEN_DOCUMENT` 会解析到一个系统占位页，
     * 点了只会弹一句「You don't have an app that can do this」。
     */
    fun hasDocumentPicker(context: Context): Boolean {
        // 和真正去选文件时一样的请求（任意类型）；系统文档的清单声明的是 mimeType="*/*"
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        val resolved = intent.resolveActivity(context.packageManager) ?: return false
        return !resolved.packageName.endsWith("frameworkpackagestubs")
    }

    fun probe(context: Context, address: String): Probe? {
        val file = LocalFiles.fileOf(address)
        if (!file.isAbsolute) return null
        if (file.isFile) return if (file.canRead()) Probe.READABLE else Probe.NEED_ACCESS
        // 没有授权时系统连文件在不在都不告诉应用：先按「需要授权」报，免得把权限问题说成路径写错
        return if (isAppOwnedFile(context, file) || storageGrant(context) is StorageGrant.Granted) Probe.MISSING_FILE else Probe.NEED_ACCESS
    }

    /**
     * 文件管理器、「用 myBox 打开」给出的地址能对回共享存储里的真实路径时返回它，对不上返回 null。
     * 例：`content://com.android.externalstorage.documents/document/primary%3ATV%2Fconfig.json` →
     * `/storage/emulated/0/TV/config.json`。第三方文件管理器用自己的 FileProvider 给的地址对不回路径。
     */
    fun sharedStoragePath(uri: Uri): String? {
        val raw = when (uri.scheme?.lowercase()) {
            // `file://主机/路径` 是网络共享上的文件，不是这台设备上的路径
            "file" -> {
                if (!uri.authority.isNullOrEmpty() && uri.authority != "localhost") return null
                uri.path ?: return null
            }
            "content" -> {
                if (uri.authority != "com.android.externalstorage.documents") return null
                val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return null
                val volume = id.substringBefore(':')
                val relative = id.substringAfter(':', "")
                val root = if (volume == "primary") "/storage/emulated/0" else "/storage/$volume"
                if (relative.isEmpty()) root else "$root/$relative"
            }
            else -> return null
        }
        return canonicalSharedPath(raw)
    }

    /** `/sdcard`、`/mnt/sdcard`、`/storage/self/primary` 都是 `/storage/emulated/0` 的别名，统一成同一个写法。 */
    fun canonicalSharedPath(path: String): String {
        var p = path
        for (alias in listOf("/storage/self/primary", "/mnt/sdcard", "/sdcard")) {
            if (p == alias || p.startsWith("$alias/")) p = "/storage/emulated/0" + p.substring(alias.length)
        }
        return p
    }
}
