package com.github.mytv.box.library.emby

import android.util.Log
import com.github.mytv.box.data.HistoryRepository
import com.github.mytv.box.data.db.VodRecord
import com.github.mytv.box.media.emby.EmbyMediaSource
import com.github.mytv.box.media.emby.EmbyStream
import com.github.mytv.box.media.emby.PlayMethod
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 历史表里的一行，只取回写要用的字段（便于单元测试）。 */
data class PlaybackRow(
    val sourceKey: String,
    val itemId: String,
    val updateTime: Long,
    val positionMs: Long,
    val durationMs: Long,
    val finished: Boolean,
)

sealed interface ReportEvent {
    val sourceKey: String
    val itemId: String
    val positionMs: Long

    data class Start(override val sourceKey: String, override val itemId: String, override val positionMs: Long) : ReportEvent
    data class Progress(override val sourceKey: String, override val itemId: String, override val positionMs: Long, val paused: Boolean) : ReportEvent
    data class Stop(override val sourceKey: String, override val itemId: String, override val positionMs: Long) : ReportEvent
}

/**
 * 把「播放页每 5 秒写一次历史」翻译成 Emby 的开始 / 进度 / 停止（S15「进度回写」）：
 * - 一行第一次变化 → 开始；之后每次变化 → 进度（位置没动算暂停）；
 * - 带「看完」标记的变化，或者 [idleStopMs] 内没有再变化 → 停止。
 * 第一次看到的历史只当基线，不上报（应用刚启动时表里已有的旧记录）。纯状态机，不碰网络。
 */
class EmbyReportTracker(
    private val prefix: String = EmbyAccount.SOURCE_PREFIX,
    private val idleStopMs: Long = 15_000,
) {
    private class Active(var positionMs: Long, var lastChangeAt: Long)

    private val seen = HashMap<Pair<String, String>, Long>()
    private val active = HashMap<Pair<String, String>, Active>()
    private var initialized = false

    fun onRows(rows: List<PlaybackRow>, now: Long): List<ReportEvent> {
        val relevant = rows.filter { it.sourceKey.startsWith(prefix) }
        if (!initialized) {
            initialized = true
            relevant.forEach { seen[it.sourceKey to it.itemId] = it.updateTime }
            return emptyList()
        }
        val events = mutableListOf<ReportEvent>()
        for (row in relevant) {
            val key = row.sourceKey to row.itemId
            val previous = seen[key]
            if (previous != null && previous >= row.updateTime) continue
            seen[key] = row.updateTime
            val state = active[key]
            if (state == null) {
                events += ReportEvent.Start(row.sourceKey, row.itemId, row.positionMs)
                if (row.finished) {
                    events += ReportEvent.Stop(row.sourceKey, row.itemId, row.positionMs)
                } else {
                    active[key] = Active(row.positionMs, now)
                }
            } else if (row.finished) {
                active.remove(key)
                events += ReportEvent.Stop(row.sourceKey, row.itemId, row.positionMs)
            } else {
                val paused = row.positionMs == state.positionMs
                state.positionMs = row.positionMs
                state.lastChangeAt = now
                events += ReportEvent.Progress(row.sourceKey, row.itemId, row.positionMs, paused)
            }
        }
        return events
    }

    /** 定时调用：太久没有更新的会话按停止处理。 */
    fun onTick(now: Long): List<ReportEvent> {
        val stale = active.filterValues { now - it.lastChangeAt >= idleStopMs }
        stale.keys.forEach(active::remove)
        return stale.map { (key, s) -> ReportEvent.Stop(key.first, key.second, s.positionMs) }
    }

    val activeCount: Int get() = active.size
}

/**
 * 观察历史表，把媒体服务器条目的进度回写到服务器。播放页不用知道 Emby。
 * 上报失败不重试（下一次进度会带上最新位置），也不打扰用户。
 */
class EmbyProgressReporter(
    private val history: HistoryRepository,
    private val repo: EmbyRepository,
    private val player: EmbyPlayer,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val tracker = EmbyReportTracker()
    private val lock = Mutex()
    private val _changed = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** 某个账号的播放状态变了（停止播放）：界面据此刷新「继续观看」。 */
    val changed: SharedFlow<String> = _changed.asSharedFlow()

    fun start(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            history.observe()
                .map { list -> list.map(::toRow) }
                .collect { rows ->
                    val events = lock.withLock { tracker.onRows(rows, now()) }
                    events.forEach { dispatch(it) }
                }
        }
        scope.launch(Dispatchers.IO) {
            while (isActive) {
                delay(5_000)
                val events = lock.withLock { tracker.onTick(now()) }
                events.forEach { dispatch(it) }
            }
        }
    }

    private suspend fun dispatch(event: ReportEvent) {
        val accountId = event.sourceKey.removePrefix(EmbyAccount.SOURCE_PREFIX)
        val result = runCatching {
            val client = repo.client(accountId)
            val stream = player.session(event.sourceKey, event.itemId) ?: fallbackStream(event.itemId)
            when (event) {
                is ReportEvent.Start -> client.reportPlaybackStart(stream, event.positionMs)
                is ReportEvent.Progress -> client.reportPlaybackProgress(stream, event.positionMs, isPaused = event.paused)
                is ReportEvent.Stop -> {
                    client.reportPlaybackStopped(stream, event.positionMs)
                    player.forget(event.sourceKey, event.itemId)
                }
            }
        }
        result.exceptionOrNull()?.let { Log.w(TAG, "report ${event::class.simpleName} failed: ${it.message}") }
        if (event is ReportEvent.Stop) _changed.tryEmit(accountId)
    }

    companion object {
        private const val TAG = "EmbyReporter"

        fun toRow(r: VodRecord) = PlaybackRow(r.sourceKey, r.vodId, r.updateTime, r.positionMs, r.durationMs, r.finished)

        /** 从历史里直接续播（没经过 [EmbyPlayer]）时，按直接串流上报，服务器照样记进度。 */
        fun fallbackStream(itemId: String) = EmbyStream(
            itemId = itemId,
            url = "",
            headers = emptyMap(),
            playMethod = PlayMethod.DirectStream,
            playSessionId = UUID.randomUUID().toString().replace("-", ""),
            mediaSourceId = itemId,
            liveStreamId = null,
            isHls = false,
            mimeType = null,
            source = EmbyMediaSource(id = itemId),
            audioTracks = emptyList(),
            subtitles = emptyList(),
            defaultAudioIndex = null,
            defaultSubtitleIndex = null,
            startPositionMillis = 0,
            runtimeMillis = null,
        )
    }
}
