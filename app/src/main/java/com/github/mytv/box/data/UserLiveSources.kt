package com.github.mytv.box.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.github.mytv.box.tvbox.LocalFiles
import com.github.mytv.box.tvbox.Live
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** 用户自己添加的直播源（设置「源与配置 › 直播地址」、别的应用分享进来的频道列表，规范 `live_api_url`）。 */
@Serializable
data class UserLive(val name: String, val url: String, val addedAt: Long = 0)

private val Context.userLiveStore by preferencesDataStore(name = "user_lives")

/**
 * 用户直播源：排在配置 `lives[]` 后面，下标从 [INDEX_BASE] 起（[com.github.mytv.box.ui.navigation.LivePlayerRoute.liveIndex]
 * 用同一套下标），没有点播配置时也能看。
 */
class UserLiveSources(private val context: Context) {
    private val key = stringPreferencesKey("lives")
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(UserLive.serializer())

    val lives: Flow<List<UserLive>> = context.userLiveStore.data
        .map { p -> p[key]?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty() }
        .distinctUntilChanged()

    suspend fun all(): List<UserLive> = lives.first()

    /** 添加（同地址的替换名字）；返回它在用户源里的位置。 */
    suspend fun add(name: String, url: String): Int {
        // 电视上手填的 `/storage/emulated/0/TV/live.m3u` 统一存成 `file://` 写法，和带协议输入的同一个地址算一条
        val clean = LocalFiles.normalize(url.trim())
        require(clean.isNotEmpty()) { "地址是空的" }
        var position = 0
        context.userLiveStore.edit { p ->
            val list = decode(p[key]).toMutableList()
            val i = list.indexOfFirst { it.url == clean }
            val item = UserLive(name.trim().ifEmpty { defaultName(clean) }, clean, System.currentTimeMillis())
            if (i >= 0) { list[i] = item; position = i } else { list += item; position = list.lastIndex }
            p[key] = json.encodeToString(serializer, list)
        }
        return position
    }

    suspend fun remove(url: String) = context.userLiveStore.edit { p ->
        p[key] = json.encodeToString(serializer, decode(p[key]).filterNot { it.url == url })
    }

    suspend fun replaceAll(list: List<UserLive>) = context.userLiveStore.edit { p ->
        p[key] = json.encodeToString(serializer, list.distinctBy { it.url })
    }

    private fun decode(raw: String?): List<UserLive> = raw?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()

    companion object {
        const val INDEX_BASE = 10_000

        fun toLive(u: UserLive): Live = Live(name = u.name, url = u.url)

        /** 地址最后一段当名字：`…/iptv.m3u` → 「iptv」。 */
        fun defaultName(url: String): String =
            url.substringBefore('?').trimEnd('/').substringAfterLast('/').substringBeforeLast('.').ifBlank { "自定义直播" }.take(24)
    }
}
