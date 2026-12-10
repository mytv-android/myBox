package com.github.mytv.box.system

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.github.mytv.box.MainActivity
import com.github.mytv.box.data.db.VodRecord
import com.github.mytv.box.vod.RecordGroups
import com.github.mytv.box.vod.db.VodPref

/**
 * 系统入口（设计稿 S23）共用的「继续观看」规则：桌面小组件、长按图标的「继续看」、电视主屏的 Watch Next 行
 * 都从这里取条目、文字和打开方式，保证三处显示的是同一批片子。
 */
object ContinueWatching {
    /** 小组件只放两部。 */
    const val WIDGET_COUNT = 2

    /** 电视主屏的「继续观看」行最多放这么多部（系统自己还会再截）。 */
    const val WATCH_NEXT_COUNT = 10

    /** 与历史、「移出继续观看」同一个键：`sourceKey|vodId`。 */
    fun key(r: VodRecord): String = RecordGroups.key(r.sourceKey, r.vodId)

    /** `observeHidden()` 的结果 → 键 → 移出时间。 */
    fun hiddenMap(prefs: List<VodPref>): Map<String, Long> =
        prefs.associate { RecordGroups.key(it.sourceKey, it.vodId) to it.hiddenAt }

    /**
     * 可以接着看的：没看完，也没被「移出继续观看」（移出时间 ≥ 记录更新时间才算移出；移出之后又看过的重新出现），
     * 最近看的排前面，最多 [limit] 条。
     */
    fun select(records: List<VodRecord>, hidden: Map<String, Long>, limit: Int): List<VodRecord> =
        records.asSequence()
            .filter { !it.finished && (hidden[key(it)] ?: 0L) < it.updateTime }
            .sortedByDescending { it.updateTime }
            .distinctBy(::key)
            .take(limit)
            .toList()

    /** 「正片」「HD」这类线路里只有一集时站点常给的名字：不算集数。 */
    private val SINGLE_LABELS = setOf(
        "正片", "全集", "完整版", "电影", "播放", "立即播放", "在线播放", "高清", "超清", "蓝光", "原画",
        "hd", "bd", "tc", "ts", "sd", "fhd", "uhd", "1080p", "720p", "4k", "国语", "粤语", "中字", "英语", "抢先版",
    )
    private val DIGITS = Regex("""\d{1,4}""")
    private val NTH = Regex("""^第\s*0*(\d{1,4})\s*([集话話期回])""")
    private val EP = Regex("""^(?i)(?:ep?|episode)\s*\.?\s*0*(\d{1,4})$""")

    /**
     * 「第 3 集」：选集名是纯数字、「第03集」「EP03」时统一写法；是「正片」「HD」这类或者和片名相同时，
     * 只有不在第一集才按序号写「第 N 集」，否则不显示（电影）；其它名字（「上」「2024-12-01 期」）原样显示。
     */
    fun episodeLabel(r: VodRecord): String? {
        val name = r.episodeName.trim()
        val byIndex = if (r.episodeIndex > 0) "第 ${r.episodeIndex + 1} 集" else null
        if (name.isEmpty()) return byIndex
        if (DIGITS.matches(name)) return name.toInt().takeIf { it > 0 }?.let { "第 $it 集" } ?: byIndex
        NTH.find(name)?.let { m -> return "第 ${m.groupValues[1].toInt()} ${m.groupValues[2].replace('話', '话')}" }
        EP.find(name)?.let { m -> return "第 ${m.groupValues[1].toInt()} 集" }
        if (name.lowercase() in SINGLE_LABELS || name == r.vodName.trim()) return byIndex
        return if (name.length > 16) name.take(15) + "…" else name
    }

    /** 剩余时间：「剩 28 分」「剩 1 小时 3 分」「剩 2 小时」；不到半分钟写「剩不到 1 分」。 */
    fun formatRemaining(ms: Long): String {
        val minutes = (ms.coerceAtLeast(0) + 30_000) / 60_000
        if (minutes < 1) return "剩不到 1 分"
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0L -> "剩 $m 分"
            m == 0L -> "剩 $h 小时"
            else -> "剩 $h 小时 $m 分"
        }
    }

    /** 有时长时写剩余时间；只有位置（还不知道总长）时写「看到 12:34」；都没有时不写。 */
    fun remainingText(r: VodRecord): String? = when {
        r.durationMs > 0 -> formatRemaining(r.remainingMs)
        r.positionMs > 0 -> "看到 " + RecordGroups.clock(r.positionMs)
        else -> null
    }

    /** 小组件片名下面那一行：「第 3 集 · 剩 28 分」。 */
    fun subtitle(r: VodRecord): String =
        listOfNotNull(episodeLabel(r), remainingText(r)).joinToString(" · ").ifEmpty { "接着看" }

    /** 进度条（0–1000）；不知道总长时为 -1，不画进度条。 */
    fun progress(r: VodRecord): Int =
        if (r.durationMs > 0) (r.positionMs.coerceIn(0, r.durationMs) * 1000 / r.durationMs).toInt() else -1

    /**
     * 直接播放：`mybox://play?site=&id=&name=&pic=&flag=&ep=`，值都经 [Uri.Builder] 编码；没有封面时不带 pic。
     * 由 MainActivity 解析后直接打开播放器、从记录的位置接着播（返回键回到详情页）。
     */
    fun playUri(r: VodRecord): Uri = Uri.Builder()
        .scheme(SCHEME)
        .authority("play")
        .appendQueryParameter("site", r.sourceKey)
        .appendQueryParameter("id", r.vodId)
        .appendQueryParameter("name", r.vodName)
        .apply { r.vodPic?.takeIf(String::isNotBlank)?.let { appendQueryParameter("pic", it) } }
        .appendQueryParameter("flag", r.flag)
        .appendQueryParameter("ep", r.episodeIndex.toString())
        .build()

    /** 观看历史页。 */
    val historyUri: Uri get() = Uri.parse("$SCHEME://history")

    /** 指向本应用 MainActivity 的 ACTION_VIEW（同时装着正式版和 debug 版时也不会弹选择器）。 */
    fun viewIntent(context: Context, uri: Uri): Intent =
        Intent(Intent.ACTION_VIEW, uri, context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** 长按图标第一项的短名：「继续看「霓虹不眠」」，片名太长时截断（桌面一般只显示十来个字）。 */
    fun shortcutShortLabel(r: VodRecord): String = "继续看「${ellipsize(r.vodName.trim(), 8)}」"

    /** 长名：「继续看「霓虹不眠」第 3 集」，最长 25 个字。 */
    fun shortcutLongLabel(r: VodRecord): String {
        val ep = episodeLabel(r)?.let { " $it" }.orEmpty()
        return ellipsize("继续看「${ellipsize(r.vodName.trim(), 25 - 5 - ep.length)}」$ep", 25)
    }

    /** 快捷方式什么时候要换：片子、片名、线路、集、封面任何一个变了（只是进度变了不换）。 */
    fun shortcutSignature(r: VodRecord?): String? =
        r?.let { listOf(key(it), it.vodName, it.flag, it.episodeIndex.toString(), it.vodPic.orEmpty()).joinToString("\u0001") }

    /** 小组件、电视行里「显示的内容」：除了进度以外的部分。变了就立即刷新，只是进度变了按节流来。 */
    fun displaySignature(items: List<VodRecord>): List<String> =
        items.map { listOf(key(it), it.vodName, it.flag, it.episodeIndex.toString(), it.episodeName, it.vodPic.orEmpty()).joinToString("\u0001") }

    private fun ellipsize(s: String, max: Int): String =
        if (s.length <= max) s else s.take((max - 1).coerceAtLeast(1)) + "…"

    const val SCHEME = "mybox"
}
