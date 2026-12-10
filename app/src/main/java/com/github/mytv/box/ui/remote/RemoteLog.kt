package com.github.mytv.box.ui.remote

import com.github.mytv.box.remote.control.DeviceInfo
import com.github.mytv.box.remote.control.RemoteClient
import com.github.mytv.box.remote.control.RemoteDevice
import kotlinx.serialization.Serializable

/** 以前连过的电视（设计稿 S19「以前连过」；规范 §5.8.0 `remote_tvbox_host` 记最后一台）。 */
@Serializable
data class KnownDevice(
    val host: String,
    val port: Int = RemoteClient.DEFAULT_PORT,
    val name: String? = null,
    val app: String? = null,
    val version: String? = null,
    val versionCode: Long = 0,
    val platform: String? = null,
    val lastSeen: Long = 0,
) {
    val address: String get() = "$host:$port"
    val isMyBox: Boolean get() = app.equals("myBox", ignoreCase = true)
    val displayName: String get() = name?.takeIf { it.isNotBlank() } ?: host

    fun toDevice(): RemoteDevice = RemoteDevice(
        host, port,
        if (isMyBox) DeviceInfo(app = app ?: "myBox", name = name.orEmpty(), id = "", version = version.orEmpty(), versionCode = versionCode, platform = platform ?: "tv", port = port) else null,
    )

    companion object {
        fun of(device: RemoteDevice, now: Long = System.currentTimeMillis()) = KnownDevice(
            host = device.host, port = device.port, name = device.info?.name, app = device.info?.app,
            version = device.info?.version, versionCode = device.info?.versionCode ?: 0, platform = device.info?.platform, lastSeen = now,
        )
    }
}

object KnownDevices {
    /** 合并一台：同地址的替换（没报名字时保留以前记的名字），最近的排最前，最多 12 台。 */
    fun merge(list: List<KnownDevice>, device: KnownDevice, max: Int = 12): List<KnownDevice> {
        val old = list.firstOrNull { it.address == device.address }
        val merged = if (old != null && device.name.isNullOrBlank()) device.copy(name = old.name, app = device.app ?: old.app) else device
        return (listOf(merged) + list.filterNot { it.address == device.address }).take(max)
    }

    /** 「myBox 1.0（128），192.168.1.8:9978」/「TVBox 类应用，端口 9978」。 */
    fun describe(device: RemoteDevice): String = device.info?.let { info ->
        val ver = listOfNotNull(info.version.takeIf { it.isNotBlank() }, info.versionCode.takeIf { it > 0 }?.let { "（$it）" }).joinToString("")
        "${info.app} $ver，${device.address}".replace("  ", " ")
    } ?: "TVBox 类应用，端口 ${device.port}"
}

/** 电视收到的一条推送（设计稿 S19「最近收到」：每条写清来源设备、内容和时间）。 */
@Serializable
data class ReceivedEntry(
    val id: Long,
    val kind: ReceivedKind,
    /** 来源：设备名或 IP。 */
    val from: String,
    /** 内容：搜索词、片名、地址、文件名。 */
    val content: String,
    /** 结果：「已开始播放」「等待确认」「已取消」…… */
    val status: String? = null,
    val time: Long = System.currentTimeMillis(),
    /** 「再来一次」用的数据（推送的地址 + 请求头、整部片的 JSON）。 */
    val payload: String? = null,
) {
    /** 「林的手机 推送了播放链接，已开始播放」。 */
    val text: String
        get() = when (kind) {
            ReceivedKind.Search -> "$from 发来搜索词「$content」"
            ReceivedKind.Push -> "$from 推送了播放链接" + status.suffix()
            ReceivedKind.Vod -> "$from 推送了 $content" + status.suffix()
            ReceivedKind.Dlna -> "$from 投屏了 $content" + status.suffix()
            ReceivedKind.Api -> "点播配置换成「$content」" + status.suffix()
            ReceivedKind.LiveApi -> "直播源换成「$content」" + status.suffix()
            ReceivedKind.DanmuApi -> "弹幕源" + (status ?: "已设置")
            ReceivedKind.File -> "收到文件 $content"
        }

    private fun String?.suffix() = this?.let { "，$it" }.orEmpty()
}

enum class ReceivedKind { Search, Push, Vod, Dlna, Api, LiveApi, DanmuApi, File }

/** 手机推出去的一条（设计稿 S17 / S19「最近推送」，可以再推一次）。[kind] 是 `/action` 的 `do`。 */
@Serializable
data class SentPush(
    val kind: String,
    val value: String,
    /** 显示用：搜索词、片名、配置名。 */
    val label: String,
    val time: Long = System.currentTimeMillis(),
) {
    val kindLabel: String
        get() = when (kind) {
            "search" -> "搜索"
            "push" -> "播放链接"
            "vod" -> "整部片"
            "api" -> "点播配置"
            "liveApi" -> "直播源"
            "danmuApi" -> "弹幕源"
            else -> kind
        }
}

object RemoteLog {
    /** 按 id 更新或插到最前，最多 [max] 条。 */
    fun put(list: List<ReceivedEntry>, entry: ReceivedEntry, max: Int): List<ReceivedEntry> {
        val i = list.indexOfFirst { it.id == entry.id }
        return if (i >= 0) list.toMutableList().also { it[i] = entry } else (listOf(entry) + list).take(max)
    }

    /** 同一个内容再推一次时挪到最前，不重复。 */
    fun putSent(list: List<SentPush>, entry: SentPush, max: Int): List<SentPush> =
        (listOf(entry) + list.filterNot { it.kind == entry.kind && it.value == entry.value }).take(max)
}
