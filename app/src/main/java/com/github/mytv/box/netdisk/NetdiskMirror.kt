package com.github.mytv.box.netdisk

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.IOException

/**
 * 把登录凭据同步给各源：写到爬虫常用的 `TV/` 目录（应用私有目录，不需要存储权限）、
 * 本机 Node 源的工作目录，以及共享存储的 `TVBox/` 目录（TVBox 系爬虫 jar 的固定读取位置）。
 * 各家的爬虫按文件名/`pan_config.json` 取 Cookie，这样一条账号登录后，所有适配过的网盘线路都能读到
 * （移植自 MarcoMovie 的 NetdiskCookieSync）。
 *
 * 只写固定文件名；清除时只删除内容仍是这份凭据的文件，不碰用户自己放的别的东西。
 */
class NetdiskMirror internal constructor(
    private val context: Context,
    private val sharedTvBoxDir: () -> File?,
) {
    constructor(context: Context) : this(context, { sharedTvBoxDir(context) })

    private fun dirs(): List<File> = buildList {
        add(File(context.filesDir, "TV"))
        add(context.filesDir)
        context.getExternalFilesDir(null)?.let { add(File(it, "TV")) }
        sharedTvBoxDir()?.let { add(it) }
        // CatVodOpen Node 源：工作目录里放一份，源脚本直接读文件也能拿到
        File(context.filesDir, "node_sources").listFiles()
            ?.filter { it.isDirectory && File(it, "index.js").isFile }
            ?.sortedBy { it.name }
            ?.forEach { add(it) }
    }

    suspend fun write(drive: NetdiskDrive, credential: String) = withContext(Dispatchers.IO) {
        for (dir in dirs()) {
            if (!dir.isDirectory && !dir.mkdirs()) continue
            for (name in drive.cookieFiles) writeAtomic(File(dir, name), credential)
            mergeJson(File(dir, "pan_config.json"), drive.jsonKey, credential)
        }
    }

    suspend fun clear(drive: NetdiskDrive, credential: String) = withContext(Dispatchers.IO) {
        if (credential.isEmpty()) return@withContext
        for (dir in dirs()) {
            for (name in drive.cookieFiles) {
                val file = File(dir, name)
                runCatching { if (file.isFile && file.readText().trim() == credential.trim()) file.delete() }
            }
            removeJson(File(dir, "pan_config.json"), drive.jsonKey, credential)
        }
    }

    private fun writeAtomic(file: File, text: String) {
        val temp = File(file.parentFile, file.name + ".tmp")
        runCatching {
            temp.writeText(text)
            if (file.exists()) file.delete()
            if (!temp.renameTo(file)) throw IOException("无法写入 ${file.name}")
        }.onFailure { temp.delete() }
    }

    /** 已有 JSON 合法时合并一个键；解析不了就不动用户的文件。 */
    private fun mergeJson(file: File, key: String, credential: String) {
        val existing = readJson(file) ?: if (file.isFile) return else JsonObject(emptyMap())
        val merged = buildJsonObject {
            existing.forEach { (k, v) -> put(k, v) }
            put(key, JsonPrimitive(credential))
        }
        writeAtomic(file, json.encodeToString(JsonObject.serializer(), merged))
    }

    private fun removeJson(file: File, key: String, credential: String) {
        val existing = readJson(file) ?: return
        val current = (existing[key] as? JsonPrimitive)?.content ?: return
        if (current.trim() != credential.trim()) return
        val trimmed = buildJsonObject { existing.forEach { (k, v) -> if (k != key) put(k, v) } }
        writeAtomic(file, json.encodeToString(JsonObject.serializer(), trimmed))
    }

    private fun readJson(file: File): JsonObject? = runCatching {
        json.parseToJsonElement(file.readText()) as? JsonObject
    }.getOrNull()

    private companion object {
        val json = Json { prettyPrint = true }

        /** TVBox 系 jar 用 `Environment.getExternalStorageDirectory()/TVBox` 读 Cookie；没写权限时不碰它。 */
        fun sharedTvBoxDir(context: Context): File? {
            val writable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Environment.isExternalStorageManager()
            } else {
                context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
            }
            if (!writable) return null
            return File(Environment.getExternalStorageDirectory(), "TVBox")
        }
    }
}
