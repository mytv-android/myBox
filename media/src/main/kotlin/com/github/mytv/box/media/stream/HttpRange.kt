package com.github.mytv.box.media.stream

/** 闭区间字节范围 `[start, endInclusive]`。 */
data class ByteRange(val start: Long, val endInclusive: Long) {
    val length: Long get() = endInclusive - start + 1

    /** `bytes 0-99/1000` */
    fun contentRange(total: Long): String = "bytes $start-$endInclusive/$total"
}

sealed interface RangeRequest {
    /** 没有 Range 头，或头无效（RFC 9110：无效的 Range 忽略，返回 200 全量）。 */
    data object Full : RangeRequest

    data class Partial(val range: ByteRange) : RangeRequest

    /** 范围越界 → 416，`Content-Range: bytes * /总长`。 */
    data object Unsatisfiable : RangeRequest
}

/**
 * `Range` 请求头解析（RFC 9110 §14.1.2）。
 * - 只认 `bytes` 单位；多段范围只取第一段（允许，RFC 允许服务端忽略多段）；
 * - `a-b`：b 超出文件尾时截到尾；a ≥ 总长 → 416；a > b → 视为无效，返回全量；
 * - `a-`：从 a 到尾；`-n`：最后 n 字节（n 大于总长时取全部，n = 0 → 416）。
 */
object HttpRange {
    fun parse(header: String?, totalLength: Long): RangeRequest {
        val value = header?.trim().orEmpty()
        if (value.isEmpty()) return RangeRequest.Full
        val eq = value.indexOf('=')
        if (eq < 0 || !value.substring(0, eq).trim().equals("bytes", ignoreCase = true)) return RangeRequest.Full
        val first = value.substring(eq + 1).split(',').map(String::trim).firstOrNull { it.isNotEmpty() } ?: return RangeRequest.Full
        val dash = first.indexOf('-')
        if (dash < 0) return RangeRequest.Full
        val startText = first.substring(0, dash).trim()
        val endText = first.substring(dash + 1).trim()
        if (totalLength <= 0) return RangeRequest.Unsatisfiable
        if (startText.isEmpty()) {
            val suffix = endText.toLongOrNull() ?: return RangeRequest.Full
            if (suffix <= 0) return RangeRequest.Unsatisfiable
            val start = (totalLength - suffix).coerceAtLeast(0)
            return RangeRequest.Partial(ByteRange(start, totalLength - 1))
        }
        val start = startText.toLongOrNull()?.takeIf { it >= 0 } ?: return RangeRequest.Full
        // 先判语法（`50-10` 无效 → 忽略），再判越界（`20000-` 超出文件 → 416）；
        // 开区间的终点要在越界判断之后才能截到文件尾，否则 `20000-` 会被误当成倒序范围
        val explicitEnd = if (endText.isEmpty()) null else endText.toLongOrNull() ?: return RangeRequest.Full
        if (explicitEnd != null && explicitEnd < start) return RangeRequest.Full
        if (start >= totalLength) return RangeRequest.Unsatisfiable
        val end = (explicitEnd ?: (totalLength - 1)).coerceAtMost(totalLength - 1)
        return RangeRequest.Partial(ByteRange(start, end))
    }
}
