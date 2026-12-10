package com.github.mytv.box.vod

import kotlin.math.abs

/**
 * 片名比较（规范 §4.8.1 / §4.8.2，设计稿 S07 合并规则、S09 同名判定）。
 *
 * - 归一化：全角 → 半角、去掉所有空白与常见分隔标点、去掉片名末尾括号里的年份、忽略大小写；
 * - 年份是宽松条件：任一方缺年份都算匹配；
 * - 「拿不准时宁可不合并」：只有归一化后完全相等才算同一部，包含关系只算「名字相近」。
 */
object TitleMatcher {
    private val YEAR_IN_BRACKETS = Regex("[(\\[（【]\\s*(19|20)\\d{2}\\s*[)\\]）】]")
    private val YEAR = Regex("(?<!\\d)(19\\d{2}|20\\d{2})(?!\\d)")
    private val NOISE = Regex("[\\s·•・:：,，.。!！?？'\"“”‘’、/\\\\_\\-—–~～|]+")

    fun normalize(title: String?): String {
        if (title.isNullOrBlank()) return ""
        val half = buildString(title.length) {
            for (ch in title) {
                append(
                    when (ch) {
                        '　' -> ' '
                        in '！'..'～' -> (ch.code - 0xFEE0).toChar()
                        else -> ch
                    },
                )
            }
        }
        return half.replace(YEAR_IN_BRACKETS, "").replace(NOISE, "").lowercase()
    }

    fun sameTitle(a: String?, b: String?): Boolean {
        val x = normalize(a)
        return x.isNotEmpty() && x == normalize(b)
    }

    /** 文本里的 4 位年份（1900–2099）；没有时为 null。 */
    fun yearOf(text: String?): Int? = text?.let { YEAR.find(it)?.value?.toIntOrNull() }

    fun yearsCompatible(a: Int?, b: Int?, tolerance: Int = 1): Boolean = a == null || b == null || abs(a - b) <= tolerance

    enum class Match { SAME, SIMILAR, NONE }

    /**
     * 换源候选分组：同名且年份相容 → [Match.SAME]；同名但年份差得多、或片名互相包含 → [Match.SIMILAR]。
     * [strictYear] 为 true（「只看同年」）时年份必须相等或缺失。
     */
    fun classify(target: String, targetYear: Int?, candidate: String, candidateYear: Int?, strictYear: Boolean = false): Match {
        val t = normalize(target)
        val c = normalize(candidate)
        if (t.isEmpty() || c.isEmpty()) return Match.NONE
        if (t == c) {
            return if (yearsCompatible(targetYear, candidateYear, if (strictYear) 0 else 1)) Match.SAME else Match.SIMILAR
        }
        // 太短的片名（一两个字）包含关系没有意义：「夜」包含在一切带「夜」的片名里
        if (minOf(t.length, c.length) >= 2 && (t.contains(c) || c.contains(t))) return Match.SIMILAR
        return Match.NONE
    }

    private val EPISODE_NUMBER = Regex("(?:第\\s*)?(\\d{1,4})\\s*(?:集|期|话|話|回|章)")
    private val EP_PREFIX = Regex("(?i)(?:ep|e)\\s*(\\d{1,4})")
    private val PLAIN_NUMBER = Regex("^\\s*(\\d{1,4})\\s*$")

    /** 集名里的集号：「第12集」「12」「EP12」「更新至12集」；认不出为 null。 */
    fun episodeNumber(name: String?): Int? {
        if (name.isNullOrBlank()) return null
        PLAIN_NUMBER.find(name)?.let { return it.groupValues[1].toIntOrNull() }
        EPISODE_NUMBER.find(name)?.let { return it.groupValues[1].toIntOrNull() }
        EP_PREFIX.find(name)?.let { return it.groupValues[1].toIntOrNull() }
        return null
    }

    /** 线路名里的画质估计（设计稿 S09「画质最高」）：4K 4、1080 3、720 2、其它 0。 */
    fun qualityScore(text: String?): Int {
        val s = text?.lowercase() ?: return 0
        return when {
            "4k" in s || "2160" in s || "uhd" in s || "蓝光" in s -> 4
            "1080" in s || "fhd" in s || "超清" in s -> 3
            "720" in s || "高清" in s || "hd" in s -> 2
            "480" in s || "标清" in s -> 1
            else -> 0
        }
    }
}
