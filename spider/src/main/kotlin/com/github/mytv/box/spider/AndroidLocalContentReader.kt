package com.github.mytv.box.spider

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.FileNotFoundException
import java.net.URI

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
            throw e
        } catch (e: SecurityException) {
            readExternalFallback(file)?.let { return it }
            readGrantedTrees(file.path)?.let { return it }
            throw e
        }
    }

    private fun readContent(uri: Uri): ByteArray =
        resolver.openInputStream(uri)?.use { it.readBytes() } ?: throw FileNotFoundException("文件不存在或授权已失效：$uri")

    private fun localFile(address: String): File {
        if (!address.startsWith("file:", ignoreCase = true)) return File(address)
        return try {
            File(URI(address))
        } catch (_: Exception) {
            File(address.removePrefix("file://").removePrefix("file:"))
        }
    }

    private fun readExternalFallback(file: File): ByteArray? {
        val external = context.getExternalFilesDir(null) ?: return null
        val fallback = File(external, file.path.trimStart('/'))
        return runCatching { if (fallback.isFile) fallback.readBytes() else null }.getOrNull()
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
