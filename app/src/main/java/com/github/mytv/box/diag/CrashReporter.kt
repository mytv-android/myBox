package com.github.mytv.box.diag

import android.content.Context
import android.os.Build
import android.util.Log
import com.github.mytv.box.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Java / Kotlin 未捕获异常的本机报告（设计稿 S23「崩溃捕获」）。
 * - [install] 在 Application.onCreate 第一行调用：写 `crash-reports/last-crash.txt`（先写临时文件再改名），
 *   然后必须交还给原来的处理器，让系统照常结束进程；
 * - 只装线程默认处理器，不装 native 信号处理，所以不宣称能抓到播放内核在 native 层的崩溃；
 * - 报告只存在本机，不自动上传；写入前脱敏（[Redactor.redact]），报告里的日志在写日志时已经脱敏过一次。
 * - 下次启动只提示一次（[consumePending] 写 `last-crash.notified` 标记）；报告保留到用户删除或下一次崩溃覆盖。
 */
object CrashReporter {
    private const val TAG = "CrashReporter"
    private const val DIRECTORY = "crash-reports"
    private const val REPORT_FILE = "last-crash.txt"
    private const val TEMP_FILE = "last-crash.tmp"
    private const val NOTIFIED_FILE = "last-crash.notified"

    private val lock = Any()

    @Volatile private var installed = false

    fun install(context: Context) {
        if (installed) return
        synchronized(lock) {
            if (installed) return
            val app = context.applicationContext
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                try {
                    val stack = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
                    val text = CrashReportText.build(
                        environment = CrashEnvironment.current(),
                        crashedAt = System.currentTimeMillis(),
                        activity = CrashContext.current,
                        threadName = thread.name,
                        stackTrace = stack,
                        recentLogs = runCatching { AppLog.snapshot().map { it.format() } }.getOrDefault(emptyList()),
                    )
                    write(app, text)
                } catch (t: Throwable) {
                    runCatching { Log.e(TAG, "写崩溃报告失败", t) }
                } finally {
                    // 不管写没写成，都交还给原处理器：系统记录崩溃并结束进程
                    previous?.uncaughtException(thread, error)
                }
            }
            installed = true
        }
    }

    /** 有报告且还没提示过：返回报告并写标记（只提示一次）。 */
    fun consumePending(context: Context): CrashReport? = synchronized(lock) {
        val dir = directory(context)
        val marker = File(dir, NOTIFIED_FILE)
        if (marker.exists()) return@synchronized null
        val report = readLocked(context) ?: return@synchronized null
        runCatching { marker.writeText("notified") }
        report
    }

    fun read(context: Context): CrashReport? = synchronized(lock) { readLocked(context) }

    fun delete(context: Context): Boolean = synchronized(lock) {
        val dir = directory(context)
        File(dir, REPORT_FILE).delete()
        File(dir, TEMP_FILE).delete()
        File(dir, NOTIFIED_FILE).delete()
        !File(dir, REPORT_FILE).exists()
    }

    private fun readLocked(context: Context): CrashReport? {
        val file = File(directory(context), REPORT_FILE)
        if (!file.isFile) return null
        val text = runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
        return CrashReportText.parse(text)
    }

    /** 测试与「模拟崩溃」也走这里。 */
    internal fun write(context: Context, text: String) = synchronized(lock) {
        val dir = directory(context).apply { mkdirs() }
        val target = File(dir, REPORT_FILE)
        val temp = File(dir, TEMP_FILE)
        temp.writeText(text)
        if (target.exists()) target.delete()
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
        // 新报告重新提示一次
        File(dir, NOTIFIED_FILE).delete()
    }

    private fun directory(context: Context) = File(context.filesDir, DIRECTORY)
}

/** 崩溃时用户在做什么（「在播放「霓虹不眠」第 3 集时」）；由导航和播放页更新，进报告的「当时」一行。 */
object CrashContext {
    @Volatile var current: String = ""
}

/** 报告里的设备与版本；不含序列号、Android ID 这类标识。 */
data class CrashEnvironment(
    val versionName: String,
    val versionCode: Int,
    val androidRelease: String,
    val api: Int,
    val manufacturer: String,
    val model: String,
    val abi: String,
) {
    /** 「myBox 1.0 (128) · Android 15 (API 35) · Google Pixel 7 · arm64-v8a」。 */
    fun line(): String = "myBox $versionName ($versionCode) · Android $androidRelease (API $api) · $manufacturer $model · $abi"

    /** 卡片上那一行：「myBox 1.0 (128) · Android 15 · arm64-v8a」。 */
    fun shortLine(): String = "myBox $versionName ($versionCode) · Android $androidRelease · $abi"

    companion object {
        fun current() = CrashEnvironment(
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            androidRelease = Build.VERSION.RELEASE.orEmpty(),
            api = Build.VERSION.SDK_INT,
            manufacturer = Build.MANUFACTURER.orEmpty(),
            model = Build.MODEL.orEmpty(),
            abi = Build.SUPPORTED_ABIS?.firstOrNull().orEmpty(),
        )
    }
}

/** 读回来的一份报告。 */
data class CrashReport(
    val text: String,
    val crashedAt: Long,
    val environment: String,
    val activity: String,
    /** 「IllegalStateException: Surface 已释放」。 */
    val exception: String,
    /** 异常类的短名（GitHub 标题用）。 */
    val exceptionClass: String,
) {
    /** 卡片上的预览：环境、异常、前两行调用栈、最后两条日志。 */
    fun preview(maxStackLines: Int = 2, maxLogLines: Int = 2): List<String> {
        val lines = text.lines()
        val stackStart = lines.indexOfFirst { it.startsWith(CrashReportText.EXCEPTION) }
        val stack = if (stackStart < 0) emptyList() else lines.drop(stackStart + 2).takeWhile { it.startsWith("\tat ") || it.startsWith("    at ") }
            .take(maxStackLines).map { "  " + it.trim() }
        val logStart = lines.indexOfFirst { it.startsWith(CrashReportText.LOGS) }
        val logs = if (logStart < 0) emptyList() else lines.drop(logStart + 1).takeWhile { it.isNotBlank() && !it.startsWith(CrashReportText.SCOPE) }
            .filter { it != CrashReportText.NO_LOGS }.takeLast(maxLogLines).map { it.substringAfter(": ", it) }
        return listOf(environment.ifBlank { "myBox" }, exception) + stack + logs
    }

    /** GitHub 新建 issue 的标题：环境摘要 + 出错的类名，不超过 120 字。 */
    fun issueTitle(): String = CrashReportText.issueTitle(environment, exceptionClass)
}

/** 不依赖 Android 运行时的格式化与解析，JVM 单元测试直接覆盖。 */
object CrashReportText {
    const val HEADER = "myBox 崩溃报告"
    const val TIME = "时间："
    const val ENVIRONMENT = "环境："
    const val ACTIVITY = "当时："
    const val THREAD = "线程："
    const val EXCEPTION = "异常："
    const val LOGS = "最近日志"
    const val NO_LOGS = "（没有记录，运行日志可能已关闭）"
    const val SCOPE = "说明："
    const val ISSUE_URL = "https://github.com/mytv-android/myBox/issues/new"
    const val MAX_TITLE = 120

    private fun timeText(ms: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date(ms))

    fun build(
        environment: CrashEnvironment,
        crashedAt: Long,
        activity: String,
        threadName: String,
        stackTrace: String,
        recentLogs: List<String>,
    ): String = buildString {
        appendLine(HEADER)
        appendLine("$TIME${timeText(crashedAt)}（$crashedAt）")
        appendLine(ENVIRONMENT + environment.line())
        appendLine(ACTIVITY + Redactor.redact(activity.ifBlank { "未知" }).replace('\n', ' '))
        appendLine(THREAD + threadName)
        appendLine(EXCEPTION)
        val stack = Redactor.redact(stackTrace).trimEnd()
        appendLine(stack)
        appendLine()
        appendLine("$LOGS（${recentLogs.size} 条）：")
        if (recentLogs.isEmpty()) appendLine(NO_LOGS) else recentLogs.forEach { appendLine(Redactor.redact(it)) }
        appendLine()
        append(SCOPE).append("只捕获 Java / Kotlin 异常；播放内核在 native 层的崩溃不经过这里。报告只存在本机。")
    }

    fun parse(text: String): CrashReport {
        val lines = text.lines()
        fun field(prefix: String) = lines.firstOrNull { it.startsWith(prefix) }?.removePrefix(prefix)?.trim().orEmpty()
        val time = field(TIME)
        val at = Regex("（(\\d+)）").find(time)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val exIndex = lines.indexOfFirst { it.startsWith(EXCEPTION) }
        val first = lines.getOrNull(exIndex + 1)?.trim().orEmpty()
        val (cls, msg) = splitException(first)
        val short = cls.substringAfterLast('.')
        return CrashReport(
            text = text,
            crashedAt = at,
            environment = field(ENVIRONMENT),
            activity = field(ACTIVITY),
            exception = if (msg.isNullOrBlank()) short.ifBlank { first } else "$short: $msg",
            exceptionClass = short,
        )
    }

    /** `java.lang.IllegalStateException: Surface 已释放` → 类名与消息。 */
    fun splitException(line: String): Pair<String, String?> {
        val idx = line.indexOf(": ")
        return if (idx < 0) line to null else line.substring(0, idx) to line.substring(idx + 2)
    }

    fun issueTitle(environment: String, exceptionClass: String = ""): String {
        val env = environment.ifBlank { CrashEnvironment.current().line() }
        val raw = if (exceptionClass.isBlank()) env else "$env · $exceptionClass"
        return Redactor.redact(raw).replace(Regex("[\\s\\p{Cc}]+"), " ").trim().take(MAX_TITLE)
    }

    /** 新建 issue 的地址：标题是环境摘要；正文只是填写提示，报告本身不进网址（太长，也避免泄漏）。 */
    fun issueUrl(title: String, hasReport: Boolean): String {
        val body = buildString {
            appendLine("**发生了什么**")
            appendLine()
            appendLine("（操作步骤、实际结果、能否复现）")
            appendLine()
            if (hasReport) {
                appendLine("**崩溃报告**")
                appendLine()
                append("（在 myBox 里点「复制」后粘贴到这里，粘贴前看一眼有没有个人信息）")
            } else {
                append("**诊断包**（可选，在「设置 › 关于与更新 › 问题反馈」导出后拖进来）")
            }
        }
        return ISSUE_URL + "?title=" + enc(title.take(MAX_TITLE)) + "&body=" + enc(body)
    }

    /** 导出到 U 盘时的文件名：myBox-crash-20261207-2305.txt。 */
    fun fileName(crashedAt: Long): String =
        "myBox-crash-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.ROOT).format(Date(if (crashedAt > 0) crashedAt else System.currentTimeMillis())) + ".txt"

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
