package com.mytv.box.data

import com.mytv.box.tvbox.Live
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.ByteString.Companion.decodeBase64

data class LiveChannel(val name: String, val urls: List<String>, val logo: String? = null)
data class LiveGroup(val name: String, val channels: List<LiveChannel>)

/** 配置里 lives 指向的直播列表：TXT（`分组,#genre#` + `频道,地址#地址`）或 M3U。 */
class LiveRepository(private val okHttp: OkHttpClient) {
    /** 最近加载的列表（按直播源）：频道表和播放页共用，10 分钟内不重复下载。 */
    private val cache = java.util.concurrent.ConcurrentHashMap<Live, Pair<Long, List<LiveGroup>>>()

    suspend fun load(live: Live, refresh: Boolean = false): List<LiveGroup> {
        val hit = cache[live]
        if (!refresh && hit != null && System.currentTimeMillis() - hit.first < 10 * 60_000) return hit.second
        return fetch(live).also { cache[live] = System.currentTimeMillis() to it }
    }

    private suspend fun fetch(live: Live): List<LiveGroup> = withContext(Dispatchers.IO) {
        val url = LiveParser.unwrapProxy(live.url)
        require(url.isNotBlank()) { "这个直播源没有地址" }
        val request = Request.Builder().url(url)
            .header("User-Agent", live.ua?.takeIf { it.isNotBlank() } ?: "okhttp/3.12.13")
            .build()
        val body = okHttp.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) error("直播列表下载失败（HTTP ${resp.code}）")
            resp.body.string()
        }
        LiveParser.parse(body).ifEmpty { error("直播列表里没有频道") }
    }
}

object LiveParser {
    /** 旧式配置把列表地址包在 `proxy://do=live&type=txt&ext=<base64>` 里。 */
    fun unwrapProxy(url: String): String {
        if (!url.startsWith("proxy://")) return url
        val ext = url.substringAfter("ext=", "").substringBefore('&')
        if (ext.isEmpty()) return url
        // okio 同时认标准和 URL 安全两种字母表；java.util.Base64 要 API 26，不能用
        return ext.decodeBase64()?.utf8()?.trim() ?: url
    }

    fun parse(text: String): List<LiveGroup> {
        val body = text.removePrefix("﻿")
        return if (body.trimStart().startsWith("#EXTM3U", ignoreCase = true)) parseM3u(body) else parseTxt(body)
    }

    private fun parseTxt(text: String): List<LiveGroup> {
        val groups = LinkedHashMap<String, LinkedHashMap<String, MutableList<String>>>()
        var group = "未分组"
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("//")) continue
            val comma = line.indexOf(',')
            if (comma <= 0) continue
            val name = line.substring(0, comma).trim()
            val rest = line.substring(comma + 1).trim()
            if (rest.equals("#genre#", ignoreCase = true)) { group = name; continue }
            val urls = rest.split('#').map { it.trim() }.filter { it.contains("://") }
            if (urls.isEmpty()) continue
            groups.getOrPut(group) { LinkedHashMap() }.getOrPut(name) { mutableListOf() }.addAll(urls)
        }
        return groups.map { (g, channels) -> LiveGroup(g, channels.map { (n, u) -> LiveChannel(n, u.distinct()) }) }
            .filter { it.channels.isNotEmpty() }
    }

    private val attr = Regex("""([\w-]+)="([^"]*)"""")

    private fun parseM3u(text: String): List<LiveGroup> {
        val groups = LinkedHashMap<String, LinkedHashMap<String, Pair<String?, MutableList<String>>>>()
        var pendingName: String? = null
        var pendingGroup = "未分组"
        var pendingLogo: String? = null
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    val attrs = attr.findAll(line).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                    pendingName = line.substringAfterLast(',').trim().ifEmpty { attrs["tvg-name"] ?: "频道" }
                    pendingGroup = attrs["group-title"]?.takeIf { it.isNotBlank() } ?: "未分组"
                    pendingLogo = attrs["tvg-logo"]?.takeIf { it.isNotBlank() }
                }
                line.isEmpty() || line.startsWith("#") -> Unit
                pendingName != null -> {
                    val entry = groups.getOrPut(pendingGroup) { LinkedHashMap() }
                        .getOrPut(pendingName) { pendingLogo to mutableListOf() }
                    entry.second.add(line)
                    pendingName = null
                }
            }
        }
        return groups.map { (g, channels) ->
            LiveGroup(g, channels.map { (n, v) -> LiveChannel(n, v.second.distinct(), v.first) })
        }.filter { it.channels.isNotEmpty() }
    }
}
