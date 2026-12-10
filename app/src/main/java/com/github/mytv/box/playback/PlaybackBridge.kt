package com.github.mytv.box.playback

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

// ---------------------------------------------------------------------------------------------
// 应用级的「当前播放器」：播放页把自己登记进来，远程遥控（手机推来的 key / control）、DLNA 渲染端
// （其它应用投屏到本机）、投屏面板（把正在看的交给电视）都从这里拿状态、发命令，不用直接摸播放页。
// ---------------------------------------------------------------------------------------------

/** 正在播放的内容。[url] / [headers] 是交给本机播放器的地址（`127.0.0.1` 等本机地址，投到别的设备前要转换）。 */
data class PlaybackInfo(
    val title: String,
    val episodeName: String? = null,
    val siteName: String? = null,
    val pic: String? = null,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val ended: Boolean = false,
    /** 地址已经交给播放器（解析中、出错时为 false）。 */
    val ready: Boolean = false,
    /** 点播：站点 key、影片 id、线路、第几集、共几集。直链播放时为空。 */
    val siteKey: String? = null,
    val vodId: String? = null,
    val flag: String? = null,
    val episodeIndex: Int = 0,
    val episodeCount: Int = 0,
    val url: String? = null,
    val headers: Map<String, String> = emptyMap(),
    /** 直链播放时路由里的原始地址（磁力链接这类，推给电视时让电视自己去拉）。 */
    val sourceUrl: String? = null,
    /** 外挂字幕地址（本机地址）。 */
    val subtitles: List<String> = emptyList(),
    val live: Boolean = false,
) {
    /** 「长夜将尽 第 7 集」。 */
    val fullTitle: String get() = listOfNotNull(title, episodeName?.takeIf { it.isNotBlank() && episodeCount > 1 }).joinToString(" ")
}

/** 远程能让播放页弹出的面板（设计稿 S17「快捷操作」：选集、换源、字幕）。 */
enum class PlaybackPanel { Episodes, Sources, Subtitles }

/** 播放页对外的控制面。由 [PlaybackBridge] 保证在主线程调用。 */
interface PlaybackControl {
    fun play()
    fun pause()

    /** 停止并关掉播放页。 */
    fun stop()
    fun seekTo(positionMs: Long)
    fun seekBy(deltaMs: Long)

    /** 下一集 / 上一集；没有时返回 false。 */
    fun next(): Boolean
    fun previous(): Boolean
    fun showPanel(panel: PlaybackPanel): Boolean
}

/**
 * 当前播放器的登记处。同一时间只有一个播放页（后登记的覆盖先登记的，离开时只注销自己）。
 *
 * [mainExecutor] 把命令切到主线程（Android 上是主线程 Handler，单元测试里直接执行）。
 */
class PlaybackBridge(private val mainExecutor: (Runnable) -> Unit) {
    /** 一次登记。[id] 每次递增，DLNA 渲染端用它判断「是不是我投过来的那一次播放」。 */
    class Session internal constructor(val id: Long, val control: PlaybackControl, val info: StateFlow<PlaybackInfo>)

    private val ids = AtomicLong(0)
    private val _session = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = _session.asStateFlow()

    /** 最后一次播放的内容（播放页关掉后，手机上的「推送正在看的这一集」还能用）。 */
    private val _last = MutableStateFlow<PlaybackInfo?>(null)
    val last: StateFlow<PlaybackInfo?> = _last.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val info: Flow<PlaybackInfo?> = _session.flatMapLatest { it?.info ?: flowOf(null) }

    fun attach(control: PlaybackControl, info: StateFlow<PlaybackInfo>): Session {
        val s = Session(ids.incrementAndGet(), control, info)
        _session.value = s
        return s
    }

    fun detach(session: Session) {
        _last.value = session.info.value.takeIf { it.title.isNotBlank() } ?: _last.value
        _session.compareAndSet(session, null)
    }

    fun current(): PlaybackInfo? = _session.value?.info?.value

    /**
     * 在主线程上对当前播放器执行 [block]，最多等 [timeoutMs] 拿结果；没有播放器返回 null。
     * 从主线程调用时直接执行（不能在主线程上等主线程）。
     */
    fun <T : Any> call(timeoutMs: Long = 1_500, block: (PlaybackControl) -> T): T? {
        val s = _session.value ?: return null
        val result = AtomicReference<T?>(null)
        val done = CountDownLatch(1)
        mainExecutor {
            try {
                // 等的这段时间里播放页可能已经换了：只对仍然登记着的那个执行
                if (_session.value === s) result.set(block(s.control))
            } finally {
                done.countDown()
            }
        }
        if (!done.await(timeoutMs, TimeUnit.MILLISECONDS)) return null
        return result.get()
    }
}
