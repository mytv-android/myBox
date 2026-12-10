package com.github.mytv.box.ui.remote

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.github.mytv.box.remote.dlna.DlnaRenderer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * 远程管理与投屏的设置（设计稿 S17「手机遥控与推送」、S19「远程管理」）。
 *
 * - [lanAccess]：允许局域网设备管理 / 允许附近设备推送（同一个开关：关掉后 /action、管理页、文件管理对局域网回 403）；
 * - [confirmConfig]：换配置前在电视上确认（点播配置、直播源、弹幕源）；
 * - [askBeforePlay]：收到推送时先询问（电视上浮出卡片，8 秒后自动播放）；关掉后直接播放；
 * - [dlnaRenderer]：作为 DLNA 渲染器，让其它应用投屏到这里。
 */
data class RemoteConfig(
    val loaded: Boolean = false,
    val deviceName: String = "",
    val deviceId: String = "",
    val dlnaUdn: String = "",
    val lanAccess: Boolean = true,
    val confirmConfig: Boolean = true,
    val askBeforePlay: Boolean = true,
    val dlnaRenderer: Boolean = false,
)

private val Context.remoteStore by preferencesDataStore(name = "remote")

class RemoteSettings(private val context: Context, private val defaultName: () -> String, private val defaultRenderer: Boolean) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

    private object Keys {
        val deviceName = stringPreferencesKey("device_name")
        val deviceId = stringPreferencesKey("device_id")
        val dlnaUdn = stringPreferencesKey("dlna_udn")
        val lanAccess = booleanPreferencesKey("remote_lan_access")
        val confirmConfig = booleanPreferencesKey("remote_confirm_config")
        val askBeforePlay = booleanPreferencesKey("remote_ask_before_play")
        val dlnaRenderer = booleanPreferencesKey("remote_dlna_renderer")
        /** 规范 §5.8.0：遥控 / 推送主机（上次连的那台）。 */
        val lastHost = stringPreferencesKey("remote_tvbox_host")
        val known = stringPreferencesKey("remote_known_devices")
        val received = stringPreferencesKey("remote_received_log")
        val sent = stringPreferencesKey("remote_sent_log")
        val clipStamp = longPreferencesKey("clipboard_seen_at")
        val clipText = stringPreferencesKey("clipboard_seen_text")
    }

    val config: Flow<RemoteConfig> = context.remoteStore.data.map { p ->
        RemoteConfig(
            loaded = true,
            deviceName = p[Keys.deviceName]?.takeIf { it.isNotBlank() } ?: defaultName(),
            deviceId = p[Keys.deviceId].orEmpty(),
            dlnaUdn = p[Keys.dlnaUdn].orEmpty(),
            lanAccess = p[Keys.lanAccess] ?: true,
            confirmConfig = p[Keys.confirmConfig] ?: true,
            askBeforePlay = p[Keys.askBeforePlay] ?: true,
            dlnaRenderer = p[Keys.dlnaRenderer] ?: defaultRenderer,
        )
    }

    /** 首次启动生成设备 id 与 DLNA 的 UDN 并保存（换名字、重启都不变，别的设备据此认出这台）。 */
    suspend fun ensureIds() {
        context.remoteStore.edit { p ->
            if (p[Keys.deviceId].isNullOrBlank()) p[Keys.deviceId] = UUID.randomUUID().toString()
            if (p[Keys.dlnaUdn].isNullOrBlank()) p[Keys.dlnaUdn] = DlnaRenderer.newUdn()
        }
    }

    suspend fun setDeviceName(name: String) = edit { if (name.isBlank()) it.remove(Keys.deviceName) else it[Keys.deviceName] = name.trim().take(40) }
    suspend fun setLanAccess(enabled: Boolean) = edit { it[Keys.lanAccess] = enabled }
    suspend fun setConfirmConfig(enabled: Boolean) = edit { it[Keys.confirmConfig] = enabled }
    suspend fun setAskBeforePlay(enabled: Boolean) = edit { it[Keys.askBeforePlay] = enabled }
    suspend fun setDlnaRenderer(enabled: Boolean) = edit { it[Keys.dlnaRenderer] = enabled }

    // ---- 记住的设备（以前连过） ----

    val knownDevices: Flow<List<KnownDevice>> = context.remoteStore.data.map { decode(it[Keys.known], KnownDevice.serializer()) }
    val lastHost: Flow<String?> = context.remoteStore.data.map { it[Keys.lastHost] }

    suspend fun remember(device: KnownDevice) = edit { p ->
        val list = decode(p[Keys.known], KnownDevice.serializer())
        p[Keys.known] = encode(KnownDevices.merge(list, device), KnownDevice.serializer())
        p[Keys.lastHost] = device.address
    }

    suspend fun forget(device: KnownDevice) = edit { p ->
        val list = decode(p[Keys.known], KnownDevice.serializer()).filterNot { it.address == device.address }
        p[Keys.known] = encode(list, KnownDevice.serializer())
        if (p[Keys.lastHost] == device.address) p.remove(Keys.lastHost)
    }

    // ---- 最近收到（电视）/ 最近推送（手机） ----

    val received: Flow<List<ReceivedEntry>> = context.remoteStore.data.map { decode(it[Keys.received], ReceivedEntry.serializer()) }
    val sent: Flow<List<SentPush>> = context.remoteStore.data.map { decode(it[Keys.sent], SentPush.serializer()) }

    /** 新增或按 id 更新一条「最近收到」（状态从「等待确认」变成「已开始播放」时更新同一条）。 */
    suspend fun putReceived(entry: ReceivedEntry) = edit { p ->
        val list = decode(p[Keys.received], ReceivedEntry.serializer())
        p[Keys.received] = encode(RemoteLog.put(list, entry, MAX_RECEIVED), ReceivedEntry.serializer())
    }

    suspend fun clearReceived() = edit { it.remove(Keys.received) }

    suspend fun putSent(entry: SentPush) = edit { p ->
        val list = decode(p[Keys.sent], SentPush.serializer())
        p[Keys.sent] = encode(RemoteLog.putSent(list, entry, MAX_SENT), SentPush.serializer())
    }

    // ---- 剪贴板：同一条只提示一次 ----

    suspend fun clipboardSeen(): Pair<Long, String?> = context.remoteStore.data.first().let { (it[Keys.clipStamp] ?: 0L) to it[Keys.clipText] }

    suspend fun markClipboardSeen(stamp: Long, textHash: String?) = edit {
        it[Keys.clipStamp] = stamp
        if (textHash == null) it.remove(Keys.clipText) else it[Keys.clipText] = textHash
    }

    private suspend fun edit(block: (MutablePreferences) -> Unit) {
        context.remoteStore.edit(block)
    }

    private fun <T> decode(text: String?, serializer: kotlinx.serialization.KSerializer<T>): List<T> =
        text?.let { runCatching { json.decodeFromString(ListSerializer(serializer), it) }.getOrNull() }.orEmpty()

    private fun <T> encode(list: List<T>, serializer: kotlinx.serialization.KSerializer<T>): String =
        json.encodeToString(ListSerializer(serializer), list)

    companion object {
        const val MAX_RECEIVED = 50
        const val MAX_SENT = 20
    }
}
