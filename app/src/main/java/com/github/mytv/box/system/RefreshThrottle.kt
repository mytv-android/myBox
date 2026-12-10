package com.github.mytv.box.system

/**
 * 「最快 15 分钟一次」的节流（设计稿 S23「小组件」一行）：播放时每 5 秒写一次历史，小组件和电视的
 * 「继续观看」行不必跟着每 5 秒重画一次。
 *
 * - 显示的内容变了（换了片子、换了集、改了片名或封面、看完 / 删除 / 移出了一部）：立即放行；
 * - 只有进度变了：距上次刷新不足 [intervalMs] 时推迟到窗口结束，调用方到时补一次；
 * - 强制（刷新按钮、暂停与退出播放时的 `refreshNow()`）：总是立即放行。
 *
 * 不是线程安全的：由 [SystemEntries] 在同一把锁里调用。
 */
class RefreshThrottle(private val intervalMs: Long) {
    private var lastRunAt: Long? = null
    private var lastSignature: Any? = null

    /** 返回 0 表示现在就刷新；正数表示还要等多少毫秒。 */
    fun delayFor(now: Long, signature: Any?, force: Boolean = false): Long {
        val last = lastRunAt ?: return 0
        return when {
            force || signature != lastSignature -> 0
            // 系统时间被往回调了：不按旧时间卡住
            now < last -> 0
            now - last >= intervalMs -> 0
            else -> last + intervalMs - now
        }
    }

    /** 刷新完成后记下时间和这次显示的内容。 */
    fun markRan(now: Long, signature: Any?) {
        lastRunAt = now
        lastSignature = signature
    }

    companion object {
        const val FIFTEEN_MINUTES = 15 * 60_000L
    }
}
