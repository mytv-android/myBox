package com.github.mytv.box.spider

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import com.github.mytv.box.tvbox.LocalFiles
import java.io.File
import java.io.FileNotFoundException
import java.net.URI

/** 按路径读共享存储里的文件（.m3u、.txt、.json、.jar）现在还缺什么授权。 */
enum class SharedStorageAccess {
    /** 已经可以按路径读。 */
    GRANTED,

    /** Android 11 起：要到系统设置里打开「所有文件访问」（特殊权限，不能弹窗申请）。 */
    ALL_FILES,

    /** Android 10 及以下：弹系统的存储权限框就能读。 */
    STORAGE_PERMISSION,

    /** Android 10 上系统没给旧版存储（清单里已声明 requestLegacyExternalStorage）：非媒体文件只能经系统文件选择器读。 */
    PICKER_ONLY,
}

/**
 * 手填的路径（`/storage/emulated/0/TV/live.m3u`）读不读得了，取决于系统给不给按路径读共享存储：
 * Android 11 起是「所有文件访问」，Android 10 及以下是存储权限（Android 10 靠清单里的 requestLegacyExternalStorage）。
 */
fun sharedStorageAccess(context: Context): SharedStorageAccess {
    val storagePermission = context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    return when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
            if (Environment.isExternalStorageManager()) SharedStorageAccess.GRANTED else SharedStorageAccess.ALL_FILES
        Build.VERSION.SDK_INT == Build.VERSION_CODES.Q -> when {
            // isExternalStorageManager 是 API 30 才有的方法，Android 10 上不能调用
            !Environment.isExternalStorageLegacy() -> SharedStorageAccess.PICKER_ONLY
            storagePermission -> SharedStorageAccess.GRANTED
            else -> SharedStorageAccess.STORAGE_PERMISSION
        }
        else -> if (storagePermission) SharedStorageAccess.GRANTED else SharedStorageAccess.STORAGE_PERMISSION
    }
}

/** 应用自己的目录（内置、缓存、应用专属外部目录）不需要任何授权。 */
fun isAppOwnedFile(context: Context, file: File): Boolean {
    val own = listOfNotNull(context.filesDir, context.cacheDir, context.getExternalFilesDir(null), context.externalCacheDir)
    val prefix = File.separator
    return own.any { file.absolutePath.startsWith(it.absolutePath + prefix) }
}

/**
 * 配置与爬虫共用的本机内容入口。系统文档直接经 ContentResolver 读取；手写的 file:// / 绝对路径
 * 在分区存储拒绝直接访问时，改从用户已经授权的 SAF 文档树里找同一个文件。
 */
class AndroidLocalContentReader(context: Context) {
    private val context = context.applicationContext ?: context
    private val resolver = this.context.contentResolver

    fun read(address: String): ByteArray {
        if (address.startsWith("content:", ignoreCase = true)) return readContent(Uri.parse(address))
        val file = localFile(address)
        return try {
            file.readBytes()
        } catch (e: FileNotFoundException) {
            readExternalFallback(file)?.let { return it }
            readGrantedTrees(file.path)?.let { return it }
            throw withoutAccess(e, file)
        } catch (e: SecurityException) {
            readExternalFallback(file)?.let { return it }
            readGrantedTrees(file.path)?.let { return it }
            throw e
        }
    }

    /**
     * 没有读取授权时系统不告诉应用文件在不在，报的常常是「不存在」而不是「没有权限」：共享存储里的文件、
     * 又正缺着授权时统一报成 `Permission denied`，各处界面才能分清「去授权」和「路径写错了」。
     * 已经有授权时原样抛出，文件确实不在就是不在。
     */
    private fun withoutAccess(e: FileNotFoundException, file: File): FileNotFoundException {
        if (LocalFiles.isPermissionDenied(e) || isAppOwnedFile(context, file) || sharedStorageAccess(context) == SharedStorageAccess.GRANTED) return e
        return FileNotFoundException("Permission denied: ${file.path}").also { it.initCause(e) }
    }

    private fun readContent(uri: Uri): ByteArray =
        resolver.openInputStream(uri)?.use { it.readBytes() } ?: throw FileNotFoundException("文件不存在或授权已失效：$uri")

    private fun localFile(address: String): File = LocalFiles.fileOf(address)

    private fun readExternalFallback(file: File): ByteArray? {
        val external = context.getExternalFilesDir(null) ?: return null
        // `file://TV/a.json` 会先换成共享存储根目录下的路径；应用专属目录里按原来的相对写法也找一遍
        val names = listOfNotNull(file.path, LocalFiles.sharedRoot?.let { root -> file.path.removePrefix(root).takeIf { it != file.path } })
        return names.map { File(external, it.trimStart('/')) }
            .firstNotNullOfOrNull { fallback -> runCatching { if (fallback.isFile) fallback.readBytes() else null }.getOrNull() }
    }

    private fun readGrantedTrees(path: String): ByteArray? {
        val trees = resolver.persistedUriPermissions
            .asSequence()
            .filter { it.isReadPermission }
            .map { it.uri }
            .mapNotNull { uri -> runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()?.let { uri to it } }
            .sortedByDescending { it.second.length }
        for ((tree, _) in trees) {
            val document = safDocumentForPath(tree, path) ?: continue
            try {
                return readContent(document)
            } catch (_: FileNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
        return null
    }
}

/** 把外部存储绝对路径映射到已授权的 ExternalStorageProvider 文档；其它提供方返回 null。 */
internal fun safDocumentForPath(tree: Uri, filePath: String): Uri? = runCatching {
    val rootId = DocumentsContract.getTreeDocumentId(tree)
    val volume = rootId.substringBefore(':')
    val rootPath = rootId.substringAfter(':', "")
    val path = normalizeStoragePath(filePath)
    val bases = if (volume == "primary") {
        listOf("/storage/emulated/0", "/sdcard", "/mnt/sdcard", "/storage/self/primary")
    } else {
        listOf("/storage/$volume")
    }
    for (base in bases) {
        val prefix = if (rootPath.isEmpty()) base else "$base/$rootPath"
        val relative = when {
            path == prefix -> ""
            path.startsWith("$prefix/") -> path.substring(prefix.length + 1)
            else -> continue
        }
        val documentId = if (relative.isEmpty()) rootId else "$rootId/$relative"
        return@runCatching DocumentsContract.buildDocumentUriUsingTree(tree, documentId)
    }
    null
}.getOrNull()

private fun normalizeStoragePath(path: String): String {
    val absolute = path.replace('\\', '/').startsWith('/')
    val parts = ArrayList<String>()
    path.replace('\\', '/').split('/').forEach { part ->
        when (part) {
            "", "." -> Unit
            ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
            else -> parts += part
        }
    }
    return (if (absolute) "/" else "") + parts.joinToString("/")
}
