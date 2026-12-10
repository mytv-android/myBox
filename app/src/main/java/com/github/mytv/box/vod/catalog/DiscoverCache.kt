package com.github.mytv.box.vod.catalog

import kotlinx.serialization.json.Json
import java.io.File

/**
 * 发现页快照缓存：整个页面一份 JSON，每行带自己的抓取时间，刷新时只重取过期的行。
 * 放在 cacheDir，系统清缓存后重新取；目录没有用户数据，不需要 Room。
 */
internal class DiscoverCache(private val file: File) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    fun read(): DiscoverSnapshot? = runCatching {
        if (!file.exists()) return null
        json.decodeFromString(DiscoverSnapshot.serializer(), file.readText())
    }.getOrNull()

    fun write(snapshot: DiscoverSnapshot) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(json.encodeToString(DiscoverSnapshot.serializer(), snapshot))
            if (!tmp.renameTo(file)) {
                file.writeText(tmp.readText())
                tmp.delete()
            }
        }
    }
}
