package com.github.mytv.box.diag

import java.util.concurrent.TimeUnit

/**
 * 读取本应用进程的 logcat 线程时间格式日志。
 * 只保留 [pid] 对应进程的条目；返回前交由 [sanitizeLine] 统一脱敏。
 */
object LogcatReader {
    data class Entry(
        val time: String,
        val pid: Int,
        val level: Char,
        val tag: String,
        val message: String,
    ) {
        fun format(): String = "$time $level/$tag: $message"
    }

    data class Result(
        val entries: List<Entry> = emptyList(),
        val error: String? = null,
        val pidFiltered: Boolean = false,
    )

    private val HEADER_RE = Regex(
        """^(\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2}\.\d{3})\s+(\d+)\s+(\d+)\s+([VDIWEFS])\s+(.*?)\s*:\s?(.*)$""",
    )
    private val FILE_URI = Regex("""(?i)\b(?:file|content)://[^\s"'<>]+""")
    private val LOCAL_PATH = Regex(
        """(?<![A-Za-z0-9_])/(?:storage|sdcard|mnt|data|system|vendor|proc|dev|product|apex|odm|root)(?:/[^\s"'<>]*+)?""",
    )
    private val MULTI_SPACE = Regex("""\s+""")

    fun levelValue(level: Char): Int = when (level.uppercaseChar()) {
        'V' -> 0
        'D' -> 1
        'I' -> 2
        'W' -> 3
        'E' -> 4
        'F' -> 5
        else -> -1
    }

    fun parseLevel(name: String?): Char? = when (name?.trim()?.lowercase()) {
        "verbose" -> 'V'
        "debug" -> 'D'
        "info" -> 'I'
        "warn" -> 'W'
        "error" -> 'E'
        else -> null
    }

    /** 日志行统一过一遍脱敏：凭据、网址查询串、本地文件路径和 content/file URI 都不返回给模型。 */
    fun sanitizeLine(raw: String, maxChars: Int = 400): String {
        val cleaned = Redactor.forLog(raw)
            .replace(FILE_URI, "<path>")
            .replace(LOCAL_PATH, "<path>")
            .replace(MULTI_SPACE, " ")
            .trim()
        return if (cleaned.length > maxChars) cleaned.take(maxChars) + "…" else cleaned
    }

    fun parseLine(rawLine: String): Entry? {
        val match = HEADER_RE.matchEntire(rawLine.trimEnd()) ?: return null
        val pid = match.groupValues[2].toIntOrNull() ?: return null
        return Entry(
            time = match.groupValues[1],
            pid = pid,
            level = match.groupValues[4].first(),
            tag = match.groupValues[5].trim(),
            message = match.groupValues[6],
        )
    }

    /** 解析 logcat 输出，只保留指定进程、级别和关键词匹配的最近 [limit] 条。 */
    fun parseOutput(
        output: String,
        pid: Int,
        minLevel: Char = 'I',
        keyword: String? = null,
        limit: Int = 60,
    ): List<Entry> {
        val min = levelValue(minLevel).coerceAtLeast(0)
        val needle = keyword?.trim()?.takeIf { it.isNotEmpty() }
        val entries = ArrayList<Entry>()
        for (line in output.lineSequence()) {
            val entry = parseLine(line) ?: continue
            if (entry.pid != pid) continue
            if (levelValue(entry.level) < min) continue
            if (
                needle != null &&
                !entry.tag.contains(needle, ignoreCase = true) &&
                !entry.message.contains(needle, ignoreCase = true)
            ) continue
            entries += entry
        }
        return entries.takeLast(limit.coerceAtLeast(1))
    }

    fun read(
        pid: Int,
        minLevel: Char = 'I',
        keyword: String? = null,
        limit: Int = 60,
        timeoutMs: Long = 1_500L,
    ): Result {
        val wanted = (limit * 4).coerceIn(200, 800).toString()
        val first = runLogcat(
            listOf("-d", "-v", "threadtime", "-t", wanted, "--pid=$pid"),
            timeoutMs,
        )
        val firstEntries = parseOutput(first.output, pid, minLevel, keyword, limit)
        if (first.error == null || firstEntries.isNotEmpty()) {
            return Result(firstEntries, first.error, pidFiltered = true)
        }
        // 个别 ROM 的 logcat 不认识 --pid，退回全量小窗口后在本地按 PID 过滤
        val fallback = runLogcat(
            listOf("-d", "-v", "threadtime", "-t", (wanted.toInt() * 3).toString()),
            timeoutMs,
        )
        val entries = parseOutput(fallback.output, pid, minLevel, keyword, limit)
        return Result(entries, if (entries.isEmpty()) fallback.error else null, pidFiltered = false)
    }

    private data class RunResult(val output: String, val error: String?)

    private fun runLogcat(args: List<String>, timeoutMs: Long): RunResult {
        val process = try {
            ProcessBuilder(listOf("logcat") + args).redirectErrorStream(true).start()
        } catch (e: Exception) {
            return RunResult("", "无法启动 logcat：${e.javaClass.simpleName}")
        }
        val buffer = StringBuilder()
        val reader = Thread {
            try {
                process.inputStream.bufferedReader().use { input ->
                    var line = input.readLine()
                    while (line != null) {
                        synchronized(buffer) { buffer.append(line).append('\n') }
                        line = input.readLine()
                    }
                }
            } catch (_: Exception) {
                // 进程被超时清理时读流可能中断；已收到的内容仍然有效
            }
        }.apply {
            isDaemon = true
            start()
        }
        val finished = try {
            process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        val exitCode: Int? = if (finished) runCatching { process.exitValue() }.getOrNull() else null
        if (!finished) {
            try {
                process.destroyForcibly()
            } catch (_: Exception) {
            }
        }
        try {
            reader.join(400)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        val output = synchronized(buffer) { buffer.toString() }
        val error = when {
            exitCode != null && exitCode != 0 ->
                output.lineSequence().firstOrNull { it.isNotBlank() }?.take(200) ?: "logcat 退出码 $exitCode"
            output.isBlank() && !finished -> "读取 logcat 超时"
            else -> null
        }
        return RunResult(output, error)
    }
}
