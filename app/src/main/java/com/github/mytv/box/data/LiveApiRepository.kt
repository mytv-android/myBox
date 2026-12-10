package com.github.mytv.box.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.github.mytv.box.tvbox.ConfigDocument
import com.github.mytv.box.tvbox.Live
import com.github.mytv.box.tvbox.TvBoxConfigParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private val Context.liveApiStore by preferencesDataStore(name = "live_api")

/**
 * 单独设置的直播地址（规范 §5.8.0 `live_api_url`，§8.8 `onLiveApiReceived`）：手机推来的直播源、
 * 管理网页里「设为直播源」的文件，设置页里手填的直播地址都写到这里。
 *
 * 设了以后**替换**配置里的 `lives[]`（设计稿 S17「电视上的直播源会被替换」）；清掉就回到配置自带的直播源。
 * 地址既可以是直播列表（m3u / txt），也可以是带 `lives` 的 TVBox 配置。
 */
class LiveApiRepository(private val context: Context, client: OkHttpClient) {
    private val http = client.newBuilder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    private val key = stringPreferencesKey("live_api_url")
    private val resolved = ConcurrentHashMap<String, List<Live>>()

    /** 当前设置的地址；null = 用配置里的直播源。 */
    val url: Flow<String?> = context.liveApiStore.data.map { it[key]?.takeIf(String::isNotBlank) }.distinctUntilChanged()

    /** 替换后的直播源列表；null = 没有设置，用配置里的。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    val lives: Flow<List<Live>?> = url.mapLatest { u -> u?.let { resolve(it) } }

    suspend fun set(url: String) {
        resolved.remove(url.trim())
        context.liveApiStore.edit { it[key] = url.trim() }
    }

    suspend fun clear() {
        context.liveApiStore.edit { it.remove(key) }
    }

    suspend fun current(): String? = url.first()

    /**
     * 地址 → 直播源：内容是 JSON 配置时取它的 `lives`；否则当成一个直播列表（交给直播页自己去拉和解析，
     * 拉不下来时直播页照常显示错误）。
     */
    suspend fun resolve(url: String): List<Live> {
        resolved[url]?.let { return it }
        val text = runCatching { withContext(Dispatchers.IO) { read(url) } }.getOrNull()
        val fromConfig = text?.trimStart()?.takeIf { it.startsWith("{") }?.let { json ->
            runCatching { TvBoxConfigParser.parse(json, url) }.getOrNull()
                ?.let { (it as? ConfigDocument.Single)?.config?.lives }
                ?.filter { it.url.isNotBlank() || it.groups != null || it.api != null }
                ?.takeIf { it.isNotEmpty() }
        }
        val list = fromConfig ?: listOf(Live(name = nameOf(url), url = url))
        if (text != null) resolved[url] = list
        return list
    }

    private fun read(url: String): String {
        val bytes = if (url.startsWith("file://", ignoreCase = true)) {
            runCatching { File(URI(url)) }.getOrElse { File(url.substring(7)) }.readBytes()
        } else {
            http.newCall(Request.Builder().url(url).header("User-Agent", "okhttp/3.12.13").build()).execute().use {
                if (!it.isSuccessful) error("HTTP ${it.code}")
                it.body.bytes()
            }
        }
        return TvBoxConfigParser.decodeText(bytes.copyOf(minOf(bytes.size, 8 * 1024 * 1024)))
    }

    companion object {
        /** `…/bililive.m3u` → 「bililive」；没有文件名时用域名。 */
        fun nameOf(url: String): String {
            val path = url.substringBefore('?').substringBefore('#').trimEnd('/')
            val last = path.substringAfterLast('/').substringBeforeLast('.')
                .let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
            if (last.isNotBlank() && !path.endsWith("://") && path.count { it == '/' } > 2) return last
            return runCatching { URI(url).host }.getOrNull()?.removePrefix("www.") ?: "推送的直播源"
        }
    }
}
