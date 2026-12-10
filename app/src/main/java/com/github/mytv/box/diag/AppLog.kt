package com.github.mytv.box.diag

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 运行日志（设计稿 S23「运行日志」，规范 §5.8.0 `internal_log_enabled`）：内存里的环形缓冲区，只留最近 [MAX_ENTRIES] 条，
 * 不落盘；崩溃时一起写进报告，诊断包里也带上。写入时就脱敏（[Redactor.forLog]：凭据换成 `<redacted>`，
 * 网址参数换成 `…`）。[enabled] 关掉后不再记录，已有的条目也清空。
 *
 * 纯 Kotlin（不碰 android.util.Log），单元测试可以直接用。
 */
object AppLog {
    const val MAX_ENTRIES = 500
    private const val MAX_MESSAGE = 1_500

    data class Entry(val at: Long, val level: Char, val tag: String, val message: String) {
        fun format(): String = "${timeFormat.get()!!.format(Date(at))} $level/$tag: $message"
    }

    private val timeFormat = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue() = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT)
    }
    private val lock = Any()
    private val entries = ArrayDeque<Entry>(MAX_ENTRIES)

    @Volatile
    var enabled: Boolean = true
        set(value) {
            field = value
            if (!value) clear()
        }

    /** 同时转给 logcat（Android 上由 [com.github.mytv.box.MyBoxApplication] 接上）。 */
    @Volatile
    var sink: ((level: Char, tag: String, message: String) -> Unit)? = null

    fun d(tag: String, message: String) = add('D', tag, message)
    fun i(tag: String, message: String) = add('I', tag, message)
    fun w(tag: String, message: String, error: Throwable? = null) = add('W', tag, withError(message, error))
    fun e(tag: String, message: String, error: Throwable? = null) = add('E', tag, withError(message, error))

    private fun withError(message: String, error: Throwable?) =
        if (error == null) message else "$message — ${error.javaClass.simpleName}: ${error.message}"

    fun add(level: Char, tag: String, raw: String, at: Long = System.currentTimeMillis()) {
        if (!enabled) return
        val message = Redactor.forLog(raw.take(MAX_MESSAGE))
        runCatching { sink?.invoke(level, tag, message) }
        synchronized(lock) {
            while (entries.size >= MAX_ENTRIES) entries.removeFirst()
            entries.addLast(Entry(at, level, tag, message))
        }
    }

    fun snapshot(): List<Entry> = synchronized(lock) { entries.toList() }

    val size: Int get() = synchronized(lock) { entries.size }

    fun clear() = synchronized(lock) { entries.clear() }

    /** 纯文本，一行一条。 */
    fun exportText(): String = snapshot().joinToString("\n") { it.format() }
}
