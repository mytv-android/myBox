package com.github.mytv.box.spider

import android.content.Context
import com.github.mytv.box.tvbox.LocalFiles
import com.github.mytv.box.tvbox.TvBoxException
import java.io.File
import java.io.IOException

/**
 * 本机的 `.py` 爬虫交给 Python 引擎之前先确认读得到。
 *
 * 引擎只认 `http(s)://` 和能直接打开的 `file://<绝对路径>`，找不到时一律报「找不到本地 Python 爬虫」；
 * 而实际多半是没给存储权限，或者文件只能经用户授权过的文件夹（SAF）读到。这里把这几种情况分清楚：
 * 能直接打开的给出真实路径；只能经授权读到的拷一份到缓存目录；缺权限的说明要开哪个权限。
 */
internal class LocalPyScripts(private val context: Context) {
    private val content = AndroidLocalContentReader(context)

    /** [api] 不是本机文件时原样返回。查询串（`?extend=…`）保留给引擎。 */
    fun locate(api: String): String {
        val address = api.substringBefore('?')
        if (!LocalFiles.isLocal(address)) return api
        val query = api.substring(address.length)
        val path = LocalFiles.pathOf(address)
        val bytes = try {
            content.read(address)
        } catch (e: IOException) {
            throw TvBoxException(reason(path ?: address, LocalFiles.isPermissionDenied(e)), e)
        } catch (e: SecurityException) {
            throw TvBoxException(reason(path ?: address, denied = true), e)
        }
        if (path != null && File(path).canRead()) return "file://$path$query"
        val name = (path ?: java.net.URLDecoder.decode(address, "UTF-8")).substringAfterLast('/').ifEmpty { "spider.py" }
        val copy = File(File(context.cacheDir, "py-local/${SpiderSpecs.md5Hex(address)}").apply { mkdirs() }, name)
        copy.writeBytes(bytes)
        // 原始地址留给 Python 运行时解析同目录模块（import / getDependence / loadModule）
        val source = java.net.URLEncoder.encode(address, "UTF-8")
        val sep = if (query.isEmpty()) "?" else "$query&"
        return "file://${copy.path}${sep}__mybox_src=$source"
    }

    private fun reason(path: String, denied: Boolean): String = when {
        !denied -> "没有找到本机的 Python 爬虫：$path"
        sharedStorageAccess(context) == SharedStorageAccess.STORAGE_PERMISSION ->
            "没有读取权限，请在「设置 › 源与配置 › 存储权限」里给 myBox 打开存储权限：$path"
        else -> "没有读取权限，请在「设置 › 源与配置 › 存储权限」里打开「所有文件访问」：$path"
    }
}
