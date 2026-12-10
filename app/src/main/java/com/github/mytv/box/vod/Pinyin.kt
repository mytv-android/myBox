package com.github.mytv.box.vod

import android.os.Build

/**
 * 拼音首字母（设计稿 S07 电视键盘：输入「CYJJ」联想出「长夜将尽」）。
 * Android 10 起用系统 ICU 的 Han-Latin 转写；更早的系统只做原文包含匹配。
 */
object Pinyin {
    private val transliterator: Any? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { android.icu.text.Transliterator.getInstance("Han-Latin; Latin-ASCII; Lower") }.getOrNull()
        } else {
            null
        }
    }

    private val cache = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 512
    }

    /** 「长夜将尽 2」→「cyjj2」；英文单词取首字母，数字原样保留。 */
    fun initials(text: String): String {
        synchronized(cache) { cache[text] }?.let { return it }
        val t = transliterator
        val latin = if (t != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            text.map { ch ->
                if (Character.UnicodeScript.of(ch.code) == Character.UnicodeScript.HAN) {
                    " " + (t as android.icu.text.Transliterator).transliterate(ch.toString()) + " "
                } else {
                    ch.toString()
                }
            }.joinToString("")
        } else {
            text
        }
        val out = initialsOfLatin(latin)
        synchronized(cache) { cache[text] = out }
        return out
    }

    /** 已转写成拉丁字母的文本取首字母：按空白与标点切词，数字逐位保留。 */
    fun initialsOfLatin(latin: String): String {
        val sb = StringBuilder()
        var inWord = false
        for (ch in latin.lowercase()) {
            when {
                ch.isDigit() -> { sb.append(ch); inWord = false }
                ch in 'a'..'z' -> { if (!inWord) sb.append(ch); inWord = true }
                else -> inWord = false
            }
        }
        return sb.toString()
    }

    /** [query] 全是字母数字时按首字母前缀 / 包含匹配，否则按原文包含匹配。 */
    fun matches(name: String, query: String): Boolean {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return false
        if (name.contains(q, ignoreCase = true)) return true
        if (!q.all { it in 'a'..'z' || it.isDigit() }) return false
        return initials(name).contains(q)
    }
}
