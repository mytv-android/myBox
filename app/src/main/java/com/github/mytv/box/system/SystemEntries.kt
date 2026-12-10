package com.github.mytv.box.system

import android.content.Context
import android.util.Log
import com.github.mytv.box.data.HistoryRepository
import com.github.mytv.box.data.db.VodRecord
import com.github.mytv.box.ui.theme.isTelevision
import com.github.mytv.box.vod.db.VodPref
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 系统入口（设计稿 S23）：桌面「继续观看」小组件、长按图标的「继续看「片名」」、电视主屏的 Watch Next 行。
 *
 * 在 [AppContainer][com.github.mytv.box.AppContainer] 里构造并 [start]：观察观看历史和「移出继续观看」，
 * - 快捷方式：第一部可以接着看的片子（片名、集、线路）变了就换，没有了就移除；电视上没有这个菜单，不做。
 * - 小组件、电视的 Watch Next：显示的片子变了立即刷新；只是进度变了（播放时每 5 秒写一次历史）最快 15 分钟一次，
 *   被拦下的在窗口结束时补一次。
 * - [refreshNow]：暂停、退出播放时调用，三处都不等节流，按数据库里最新的记录立即刷新。
 */
class SystemEntries(
    context: Context,
    private val history: HistoryRepository,
    private val hidden: Flow<List<VodPref>>,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val app = context.applicationContext
    private val tv by lazy { runCatching { app.isTelevision() }.getOrDefault(false) }
    private val widget by lazy { ContinueWidget(app) }
    private val shortcut by lazy { ContinueShortcut(app) }
    private val watchNext by lazy { WatchNextPublisher(app) }

    private val lock = Mutex()
    private val widgetThrottle = RefreshThrottle(RefreshThrottle.FIFTEEN_MINUTES)
    private val watchNextThrottle = RefreshThrottle(RefreshThrottle.FIFTEEN_MINUTES)
    private var widgetPending: Job? = null
    private var watchNextPending: Job? = null
    private var started = false

    /** 最近一次算出的「可以接着看」（最近的在前，最多 [ContinueWatching.WATCH_NEXT_COUNT] 条）。 */
    @Volatile
    private var latest: List<VodRecord> = emptyList()

    /** 开始观察历史。进程刚起来时等两秒再做第一次同步，不和冷启动抢资源。 */
    fun start() {
        if (started) return
        started = true
        scope.launch(Dispatchers.IO) {
            delay(START_DELAY_MS)
            combine(history.observe(), hidden) { records, prefs ->
                ContinueWatching.select(records, ContinueWatching.hiddenMap(prefs), ContinueWatching.WATCH_NEXT_COUNT)
            }
                .distinctUntilChanged()
                .conflate()
                .catch { Log.w(TAG, "observe history failed", it) }
                .collect { update(it, force = false) }
        }
    }

    /** 暂停、退出播放时调用：不等 15 分钟，按数据库里最新的记录立即刷新小组件、快捷方式和电视的「继续观看」行。 */
    fun refreshNow() {
        scope.launch(Dispatchers.IO) { refresh() }
    }

    /** 与 [refreshNow] 相同，但等刷新做完才返回。 */
    suspend fun refresh() {
        val items = current() ?: return
        update(items, force = true)
    }

    /** 小组件刚放到桌面、开机、改尺寸、点了刷新按钮：只重画小组件，立即。 */
    internal suspend fun refreshWidget() {
        val items = current() ?: return
        lock.withLock {
            latest = items
            renderWidget(items)
        }
    }

    /** 最后一个小组件被移走。 */
    internal fun onWidgetsRemoved() {
        scope.launch(Dispatchers.IO) { lock.withLock { runCatching { widget.clear() } } }
    }

    private suspend fun current(): List<VodRecord>? = runCatching {
        ContinueWatching.select(history.observe().first(), ContinueWatching.hiddenMap(hidden.first()), ContinueWatching.WATCH_NEXT_COUNT)
    }.onFailure { Log.w(TAG, "read history failed", it) }.getOrNull()

    private suspend fun update(items: List<VodRecord>, force: Boolean) = lock.withLock {
        latest = items
        if (!tv) runCatching { shortcut.update(items.firstOrNull()) }.onFailure { Log.w(TAG, "shortcut failed", it) }

        val now = clock()
        val widgetWait = widgetThrottle.delayFor(now, ContinueWatching.displaySignature(items.take(ContinueWatching.WIDGET_COUNT)), force)
        if (widgetWait <= 0) renderWidget(items) else if (widgetPending?.isActive != true) {
            widgetPending = scope.launch(Dispatchers.IO) {
                delay(widgetWait)
                lock.withLock {
                    widgetPending = null
                    renderWidget(latest)
                }
            }
        }

        if (tv) {
            val wait = watchNextThrottle.delayFor(now, ContinueWatching.displaySignature(items), force)
            if (wait <= 0) publishWatchNext(items) else if (watchNextPending?.isActive != true) {
                watchNextPending = scope.launch(Dispatchers.IO) {
                    delay(wait)
                    lock.withLock {
                        watchNextPending = null
                        publishWatchNext(latest)
                    }
                }
            }
        }
    }

    /** 在锁里调用。立即刷新了就不用再补。 */
    private suspend fun renderWidget(items: List<VodRecord>) {
        widgetPending?.cancel()
        widgetPending = null
        widgetThrottle.markRan(clock(), ContinueWatching.displaySignature(items.take(ContinueWatching.WIDGET_COUNT)))
        runCatching { widget.update(items) }.onFailure { Log.w(TAG, "widget failed", it) }
    }

    /** 在锁里调用。 */
    private fun publishWatchNext(items: List<VodRecord>) {
        watchNextPending?.cancel()
        watchNextPending = null
        watchNextThrottle.markRan(clock(), ContinueWatching.displaySignature(items))
        runCatching { watchNext.sync(items) }.onFailure { Log.w(TAG, "watch next failed", it) }
    }

    private companion object {
        const val TAG = "SystemEntries"
        const val START_DELAY_MS = 2_000L
    }
}
