package com.github.mytv.box.ui.remote

import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.playback.PlaybackBridge
import com.github.mytv.box.playback.PlaybackPanel
import com.github.mytv.box.remote.control.NowPlaying
import com.github.mytv.box.remote.control.PushUrl
import com.github.mytv.box.remote.control.RemoteCommands
import com.github.mytv.box.remote.control.RemoteKey
import com.github.mytv.box.remote.control.RemoteReceiver
import com.github.mytv.box.remote.control.RemoteResult
import com.github.mytv.box.remote.control.RemoteSender
import com.github.mytv.box.remote.control.VodPush
import com.github.mytv.box.ui.navigation.SearchQueryRoute
import kotlinx.serialization.json.Json

/** 推过来的配置改动：点播配置、直播源、弹幕源（设计稿 S19「换配置前在电视上确认」）。 */
enum class ConfigKind(val label: String, val logKind: ReceivedKind) {
    Vod("点播配置", ReceivedKind.Api),
    Live("直播源", ReceivedKind.LiveApi),
    Danmaku("弹幕源", ReceivedKind.DanmuApi),
}

data class ConfigChange(val kind: ConfigKind, val url: String)

/** 等用户处理的一条推送：电视右上角的卡片、换配置的确认框、收到的文件。 */
sealed interface Incoming {
    val id: Long
    val from: String

    /** 「林的手机推送了 长夜将尽 第 7 集」：[autoPlay] 为 true 时（电视）8 秒后自动播放。 */
    data class Play(
        override val id: Long,
        override val from: String,
        val request: PlayRequest,
        val kind: ReceivedKind,
        val autoPlay: Boolean,
    ) : Incoming

    /** 换配置前确认。 */
    data class Confirm(override val id: Long, override val from: String, val change: ConfigChange) : Incoming

    /** 管理网页上传的文件；配置 / 直播列表可以一键用上（[use]）。 */
    data class FileReceived(override val id: Long, override val from: String, val name: String, val use: ConfigChange?) : Incoming
}

/** [MyBoxReceiver] 需要 app 提供的能力（单元测试里用假的）。 */
interface ReceiverHost {
    /** 当前的远程管理设置。 */
    val config: RemoteConfig
    val isTv: Boolean

    /** 当前配置里有没有这个站点。 */
    fun siteExists(siteKey: String): Boolean

    /** 有没有在用的点播配置（还没有配置的新电视收到配置不用确认，设计稿 S02「等待推送」）。 */
    fun hasConfig(): Boolean
    fun now(): Long
    fun log(entry: ReceivedEntry)
    fun show(incoming: Incoming)
    fun navigate(target: NavKey)

    /** 遥控器上的主页键。 */
    fun home()
    fun apply(change: ConfigChange)

    /** 方向键、确认、返回、音量……注入到本机界面；返回是否送达。 */
    fun key(key: RemoteKey): Boolean
}

/**
 * 电视端的推送接收（规范 §8.8 `DataReceiver`，设计稿 S17「收到推送」/ S19「最近收到」）。
 *
 * - search：直接打开搜索（不打扰，不用确认）；
 * - push / vod：「收到推送时先询问」开着时浮出卡片（电视 8 秒后自动播放），关掉直接播放；
 * - api / liveApi / danmuApi：会改掉配置，「换配置前在电视上确认」开着时弹确认框；
 * - key / control：转给当前界面 / 播放器；status：回正在播放的内容。
 *
 * 每一条都记进「最近收到」，写清来源设备、内容和结果。回调在本地服务的线程上执行，[host] 负责切线程。
 */
class MyBoxReceiver(
    private val host: ReceiverHost,
    private val bridge: PlaybackBridge,
) : RemoteReceiver {
    private var lastId = 0L

    /** 「最近收到」里一条记录的 id：按时间、严格递增（同一毫秒收到两条也不重复）。 */
    @Synchronized
    fun nextId(): Long {
        val t = host.now()
        lastId = if (t > lastId) t else lastId + 1
        return lastId
    }

    override fun onSearch(word: String, from: RemoteSender): RemoteResult {
        host.log(ReceivedEntry(nextId(), ReceivedKind.Search, from.label, word, time = host.now()))
        host.navigate(SearchQueryRoute(word))
        return RemoteResult.OK
    }

    override fun onPush(url: String, headers: Map<String, String>, from: RemoteSender): RemoteResult {
        val request = RemoteTargets.forPush(url, headers)
        play(request, ReceivedKind.Push, from.label, request.title, PushUrl.format(url, headers))
        return RemoteResult(true, "电视已收到")
    }

    override fun onVod(push: VodPush, from: RemoteSender): RemoteResult {
        val request = RemoteTargets.forVod(push, push.siteKey.isNotBlank() && host.siteExists(push.siteKey))
        play(request, ReceivedKind.Vod, from.label, request.title, JSON.encodeToString(VodPush.serializer(), push))
        return RemoteResult(true, "电视已收到")
    }

    override fun onApi(url: String, from: RemoteSender): RemoteResult = config(ConfigChange(ConfigKind.Vod, url), from)
    override fun onLiveApi(url: String, from: RemoteSender): RemoteResult = config(ConfigChange(ConfigKind.Live, url), from)
    override fun onDanmuApi(url: String, from: RemoteSender): RemoteResult = config(ConfigChange(ConfigKind.Danmaku, url), from)

    override fun onKey(key: RemoteKey, from: RemoteSender): RemoteResult {
        if (key == RemoteKey.HOME) {
            host.home()
            return RemoteResult.OK
        }
        // 媒体键优先交给播放器（界面上没有焦点也能用）
        val media = when (key) {
            RemoteKey.PLAY_PAUSE -> control(RemoteCommands.TOGGLE, null)
            RemoteKey.NEXT -> control(RemoteCommands.NEXT, null)
            RemoteKey.PREVIOUS -> control(RemoteCommands.PREVIOUS, null)
            RemoteKey.REWIND -> control(RemoteCommands.SEEK_BY, -10_000)
            RemoteKey.FAST_FORWARD -> control(RemoteCommands.SEEK_BY, 10_000)
            else -> null
        }
        if (media?.handled == true) return media
        return if (host.key(key)) RemoteResult.OK else RemoteResult.unsupported("电视上的 myBox 不在前台")
    }

    override fun onControl(command: String, value: Long?, from: RemoteSender): RemoteResult =
        control(command, value) ?: RemoteResult.unsupported("不支持的操作：$command")

    override fun nowPlaying(): NowPlaying? = bridge.current()?.takeIf { it.title.isNotBlank() }?.let(RemoteTargets::nowPlaying)

    /** 播放控制；没有在播放时回「电视上没有在播放」。不认识的命令返回 null。 */
    fun control(command: String, value: Long?): RemoteResult? {
        if (bridge.current() == null) {
            return if (command in KNOWN) RemoteResult.unsupported("电视上没有在播放") else null
        }
        val ok: Boolean? = when (command) {
            RemoteCommands.PLAY -> bridge.call { it.play(); true }
            RemoteCommands.PAUSE -> bridge.call { it.pause(); true }
            RemoteCommands.TOGGLE -> {
                val playing = bridge.current()?.playing == true
                bridge.call { if (playing) it.pause() else it.play(); true }
            }
            RemoteCommands.STOP -> bridge.call { it.stop(); true }
            RemoteCommands.SEEK -> value?.let { v -> bridge.call { it.seekTo(v.coerceAtLeast(0)); true } }
            RemoteCommands.SEEK_BY -> value?.let { v -> bridge.call { it.seekBy(v); true } }
            RemoteCommands.NEXT -> bridge.call { it.next() }
            RemoteCommands.PREVIOUS -> bridge.call { it.previous() }
            RemoteCommands.EPISODES -> bridge.call { it.showPanel(PlaybackPanel.Episodes) }
            RemoteCommands.SOURCES -> bridge.call { it.showPanel(PlaybackPanel.Sources) }
            RemoteCommands.SUBTITLES -> bridge.call { it.showPanel(PlaybackPanel.Subtitles) }
            else -> return null
        }
        return when (ok) {
            true -> RemoteResult.OK
            false -> RemoteResult.unsupported(
                when (command) {
                    RemoteCommands.NEXT -> "已经是最后一集"
                    RemoteCommands.PREVIOUS -> "已经是第一集"
                    else -> "当前播放不支持这个操作"
                },
            )
            null -> RemoteResult.unsupported("播放器没有响应")
        }
    }

    private fun play(request: PlayRequest, kind: ReceivedKind, from: String, content: String, payload: String) {
        val id = nextId()
        if (host.config.askBeforePlay) {
            host.log(ReceivedEntry(id, kind, from, content, "等待确认", host.now(), payload))
            host.show(Incoming.Play(id, from, request, kind, autoPlay = host.isTv))
        } else {
            host.log(ReceivedEntry(id, kind, from, content, "已开始播放", host.now(), payload))
            host.navigate(request.target)
        }
    }

    private fun config(change: ConfigChange, from: RemoteSender): RemoteResult {
        val id = nextId()
        val content = displayName(change)
        // 还没有点播配置的新电视：推来的配置直接用（S02「等待推送」）
        val confirm = host.config.confirmConfig && !(change.kind == ConfigKind.Vod && !host.hasConfig())
        if (confirm) {
            host.log(ReceivedEntry(id, change.kind.logKind, from.label, content, "等待确认", host.now(), change.url))
            host.show(Incoming.Confirm(id, from.label, change))
        } else {
            host.apply(change)
            host.log(ReceivedEntry(id, change.kind.logKind, from.label, content, "已生效", host.now(), change.url))
        }
        return RemoteResult(true, if (confirm) "已发到电视，等电视上确认" else "电视已收到")
    }

    /** 文件名或域名，「最近收到」里显示用。 */
    fun displayName(change: ConfigChange): String = RemoteTargets.configName(change.url)

    companion object {
        private val JSON = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

        private val KNOWN = setOf(
            RemoteCommands.PLAY, RemoteCommands.PAUSE, RemoteCommands.TOGGLE, RemoteCommands.STOP, RemoteCommands.SEEK,
            RemoteCommands.SEEK_BY, RemoteCommands.NEXT, RemoteCommands.PREVIOUS, RemoteCommands.EPISODES,
            RemoteCommands.SOURCES, RemoteCommands.SUBTITLES,
        )

        /** 「最近收到」里的一条再来一次：重新算出要打开的页面（不再询问）。 */
        fun replay(entry: ReceivedEntry, siteExists: (String) -> Boolean): NavKey? {
            if (entry.kind == ReceivedKind.Search) return SearchQueryRoute(entry.content)
            val payload = entry.payload ?: return null
            return when (entry.kind) {
                ReceivedKind.Push, ReceivedKind.Dlna -> PushUrl.parse(payload).let { (u, h) -> RemoteTargets.forPush(u, h).target }
                ReceivedKind.Vod -> runCatching { JSON.decodeFromString(VodPush.serializer(), payload) }.getOrNull()
                    ?.let { RemoteTargets.forVod(it, it.siteKey.isNotBlank() && siteExists(it.siteKey)).target }
                ReceivedKind.Search -> SearchQueryRoute(entry.content)
                else -> null
            }
        }

        /**
         * 「最近收到」里的配置类条目再用一次；收到的配置 / 直播列表文件（[ReceivedEntry.payload] 是本机路径）
         * 经 [fileUrl] 换成本地服务地址后用上。
         */
        fun replayConfig(entry: ReceivedEntry, fileUrl: (path: String) -> String = { "file://$it" }): ConfigChange? {
            val payload = entry.payload ?: return null
            if (entry.kind == ReceivedKind.File) return RemoteTargets.fileUse(entry.content, fileUrl(payload))
            val kind = ConfigKind.entries.firstOrNull { it.logKind == entry.kind } ?: return null
            return ConfigChange(kind, payload)
        }

        /** 这一条能不能点（再播一次、再搜一次、再用一次）。 */
        fun canReplay(entry: ReceivedEntry): Boolean = when (entry.kind) {
            ReceivedKind.Search -> entry.content.isNotBlank()
            ReceivedKind.File -> entry.payload != null && RemoteTargets.fileUse(entry.content, "") != null
            else -> entry.payload != null
        }
    }
}
