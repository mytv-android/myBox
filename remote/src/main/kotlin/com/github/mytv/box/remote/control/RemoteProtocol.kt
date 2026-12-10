package com.github.mytv.box.remote.control

import com.github.mytv.box.tvbox.LocalEndpoint
import com.github.mytv.box.tvbox.LocalRequest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URLDecoder
import java.net.URLEncoder

// ---------------------------------------------------------------------------------------------
// TVBox 的远程管理协议（规范 §5.13.5、§8.2.1、§8.8）与 myBox 之间的扩展。
//
// 兼容部分：POST /action，表单 do=search|api|liveApi|danmuApi|push，任何情况都回纯文本 "ok"
// （"ok" 只证明对方是台 TVBox，不证明动作执行了）。
// myBox 扩展：do=vod（整部片：站点、vod_id、线路、集、进度）、do=key（遥控方向键）、do=control（播放控制）、
// do=status（正在播放）；带 receipt=1 时回 JSON 回执。设备名走 GET /device。
// ---------------------------------------------------------------------------------------------

internal val RemoteJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

/** 谁发来的：对端地址，以及 myBox 之间带的设备名 / 设备 id。 */
data class RemoteSender(val address: String?, val name: String? = null, val deviceId: String? = null) {
    /** 界面上显示的来源：有名字用名字，否则用 IP。 */
    val label: String get() = name?.takeIf { it.isNotBlank() } ?: address ?: "未知设备"

    val isLocal: Boolean get() = isLoopback(address)

    companion object {
        const val HEADER_NAME = "X-MyBox-Device"
        const val HEADER_ID = "X-MyBox-Id"

        fun of(request: LocalRequest): RemoteSender {
            fun h(name: String) = request.headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
            return RemoteSender(
                address = request.remoteAddress,
                name = h(HEADER_NAME)?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) },
                deviceId = h(HEADER_ID),
            )
        }

        fun isLoopback(address: String?): Boolean {
            val a = address?.removePrefix("/") ?: return false
            return a.startsWith("127.") || a == "::1" || a == "0:0:0:0:0:0:0:1" || a.equals("localhost", true)
        }
    }
}

/** 本机信息（`GET /device`）。原版 TVBox 没有这个路由，扫到它们时只显示 IP（S19）。 */
@Serializable
data class DeviceInfo(
    val app: String = "myBox",
    val name: String,
    val id: String,
    val version: String,
    val versionCode: Long = 0,
    /** `tv` / `phone` / `tablet`。 */
    val platform: String = "tv",
    val port: Int = LocalEndpoint.port,
    /** 支持的扩展：`vod`、`key`、`control`、`status`、`dlna`、`files`。 */
    val features: List<String> = listOf("vod", "key", "control", "status", "files"),
)

/** myBox 之间推送整部片（设计稿 S17「推给 myBox」）：电视用自己的站点与解析去播，能换集、能续播。 */
@Serializable
data class VodPush(
    val siteKey: String,
    val vodId: String,
    val vodName: String,
    val vodPic: String? = null,
    val flag: String? = null,
    val episodeIndex: Int = 0,
    val episodeName: String? = null,
    val positionMs: Long = 0,
    /** 推送方当前的点播配置地址：对方没有这个站点时用来提示「先换配置」。 */
    val configUrl: String? = null,
    /** 兜底：对方找不到站点时直接播这个地址。 */
    val url: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val siteName: String? = null,
)

/** 电视上正在播放的内容（`do=status`，遥控页顶部的卡片）。 */
@Serializable
data class NowPlaying(
    val title: String,
    val subtitle: String? = null,
    val pic: String? = null,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val playing: Boolean = false,
    val siteKey: String? = null,
    val vodId: String? = null,
    val episodeIndex: Int? = null,
    val episodeCount: Int? = null,
)

/** 遥控键（`do=key&key=`）。 */
enum class RemoteKey { UP, DOWN, LEFT, RIGHT, OK, BACK, HOME, MENU, VOLUME_UP, VOLUME_DOWN, MUTE, PLAY_PAUSE, NEXT, PREVIOUS, REWIND, FAST_FORWARD;
    companion object {
        fun parse(text: String?): RemoteKey? = text?.trim()?.uppercase()?.replace('-', '_')?.let { v -> entries.firstOrNull { it.name == v } }
    }
}

/**
 * 播放控制（`do=control&cmd=`）。`seek` 带 `value`（毫秒），`seekBy` 带正负毫秒；
 * `episodes` / `sources` / `subtitles` 让电视弹出对应面板（设计稿 S17「快捷操作」）。
 */
object RemoteCommands {
    const val PLAY = "play"
    const val PAUSE = "pause"
    const val TOGGLE = "toggle"
    const val STOP = "stop"
    const val SEEK = "seek"
    const val SEEK_BY = "seekBy"
    const val NEXT = "next"
    const val PREVIOUS = "previous"
    const val EPISODES = "episodes"
    const val SOURCES = "sources"
    const val SUBTITLES = "subtitles"
}

/** 动作执行结果（只有 myBox 之间的回执会带出去）。 */
data class RemoteResult(val handled: Boolean, val message: String? = null) {
    companion object {
        val OK = RemoteResult(true)
        fun unsupported(message: String = "对方不支持这个操作") = RemoteResult(false, message)
    }
}

@Serializable
internal data class Receipt(val ok: Boolean = true, val handled: Boolean, val message: String? = null)

/**
 * 电视端收到的推送（规范 §8.8 `DataReceiver` 的超集）。回调在本地服务的线程上执行，
 * app 负责切到主线程、弹确认框（S19「换配置前在电视上确认」）、记录「最近收到」。
 */
interface RemoteReceiver {
    /** `do=search`：远程搜索。 */
    fun onSearch(word: String, from: RemoteSender): RemoteResult

    /** `do=api`：换点播配置。地址里的 `file://` 已转成本地服务地址。 */
    fun onApi(url: String, from: RemoteSender): RemoteResult

    /** `do=liveApi`：换直播源。 */
    fun onLiveApi(url: String, from: RemoteSender): RemoteResult

    /** `do=danmuApi`：设置弹幕源。 */
    fun onDanmuApi(url: String, from: RemoteSender): RemoteResult

    /** `do=push`：播放一个链接；`url|k=v&…` 里的请求头已拆好。 */
    fun onPush(url: String, headers: Map<String, String>, from: RemoteSender): RemoteResult

    /** myBox 扩展：整部片。 */
    fun onVod(push: VodPush, from: RemoteSender): RemoteResult = RemoteResult.unsupported()

    /** myBox 扩展：遥控键。 */
    fun onKey(key: RemoteKey, from: RemoteSender): RemoteResult = RemoteResult.unsupported()

    /** myBox 扩展：播放控制，见 [RemoteCommands]。 */
    fun onControl(command: String, value: Long?, from: RemoteSender): RemoteResult = RemoteResult.unsupported()

    /** myBox 扩展：正在播放。 */
    fun nowPlaying(): NowPlaying? = null
}

/** `url|k=v&k2=v2` 的拆分与拼接（播放行、直播源、push 共用的写法，规范 §8.2.1）。 */
object PushUrl {
    fun parse(text: String): Pair<String, Map<String, String>> {
        val trimmed = text.trim()
        val pipe = trimmed.indexOf('|')
        if (pipe < 0) return trimmed to emptyMap()
        val url = trimmed.substring(0, pipe).trim()
        val headers = LinkedHashMap<String, String>()
        for (segment in trimmed.substring(pipe + 1).split('|')) {
            for (pair in segment.split('&')) {
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                val k = pair.substring(0, eq).trim().trim('"')
                val v = pair.substring(eq + 1).trim().trim('"')
                if (k.isNotEmpty()) headers[k] = v
            }
        }
        return url to headers
    }

    fun format(url: String, headers: Map<String, String>): String =
        if (headers.isEmpty()) url else url + "|" + headers.entries.joinToString("&") { "${it.key}=${it.value}" }
}

/** 规范 §8.2 的 scheme 转换：`file://`、`assets://`、`proxy://` → 本地服务地址。 */
object LocalUrls {
    fun normalize(url: String): String {
        val u = url.trim()
        return when {
            u.startsWith("file://", ignoreCase = true) -> {
                val path = u.substring(7).let { if (it.startsWith("/")) it else "/$it" }
                LocalEndpoint.baseUrl() + "/file" + path.split('/').joinToString("/") { encodeSegment(it) }
            }
            u.startsWith("assets://", ignoreCase = true) -> LocalEndpoint.baseUrl() + "/" + u.substring(9).trimStart('/')
            u.startsWith("proxy://", ignoreCase = true) -> LocalEndpoint.baseUrl() + "/proxy" + u.substring(8).let { if (it.startsWith("?")) it else "?" + it.trimStart('/') }
            else -> u
        }
    }

    private fun encodeSegment(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
