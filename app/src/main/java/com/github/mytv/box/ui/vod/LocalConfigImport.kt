package com.github.mytv.box.ui.vod

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.github.mytv.box.tvbox.ConfigDocument
import com.github.mytv.box.tvbox.TvBoxConfigParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive

/** 一次本机配置选择。[needsDirectory] 为 true 时还要授权所在文件夹，才能读取相对引用的 jar 等文件。 */
data class LocalConfigImport(
    val url: String,
    val name: String,
    val displayName: String,
    val needsDirectory: Boolean,
)

/** 保留系统文档地址与长期授权，不再把配置单独复制到应用私有目录。 */
suspend fun importLocalConfig(context: Context, uri: Uri): LocalConfigImport? = withContext(Dispatchers.IO) {
    runCatching {
        val display = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "config.json"
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        LocalConfigImport(
            url = uri.toString(),
            name = display.substringBeforeLast('.'),
            displayName = display,
            needsDirectory = !isTreeDocument(uri) && hasRelativeReferences(bytes),
        )
    }.getOrNull()
}

/** 单文件授权补成文档树授权，并把配置地址换成可解析同目录相对引用的 tree/document URI。 */
suspend fun completeLocalConfigImport(context: Context, selected: LocalConfigImport, tree: Uri): LocalConfigImport? = withContext(Dispatchers.IO) {
    runCatching {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { context.contentResolver.takePersistableUriPermission(tree, flags) }
            .recoverCatching { context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val original = Uri.parse(selected.url)
        val documentId = DocumentsContract.getDocumentId(original)
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        require(documentId == rootId || documentId.startsWith("$rootId/")) { "配置不在所选文件夹里" }
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, documentId)
        selected.copy(url = uri.toString(), needsDirectory = false)
    }.getOrNull()
}

private fun isTreeDocument(uri: Uri): Boolean = uri.pathSegments.any { it == "tree" }

private fun hasRelativeReferences(bytes: ByteArray): Boolean {
    val doc = runCatching { TvBoxConfigParser.parse(TvBoxConfigParser.decodeText(bytes), "") }.getOrNull()
    val config = (doc as? ConfigDocument.Single)?.config ?: return false
    val references = buildList {
        add(config.spider)
        add(config.epg)
        addAll(config.wallpapers)
        addAll(config.includes.map { it.url })
        config.sites.forEach { site ->
            add(site.api)
            add(site.jar)
            add((site.ext as? JsonPrimitive)?.takeIf { it.isString }?.content)
        }
        config.lives.forEach { live ->
            add(live.url)
            add(live.api)
            add(live.jar)
            add(live.epg)
            add((live.ext as? JsonPrimitive)?.takeIf { it.isString }?.content)
        }
        config.parses.forEach { parse ->
            add(parse.url)
            add((parse.ext as? JsonPrimitive)?.takeIf { it.isString }?.content)
        }
    }
    return references.filterNotNull().any { ref ->
        ref.substringBefore(";md5;").trim().let { it.startsWith("./") || it.startsWith("../") }
    }
}
