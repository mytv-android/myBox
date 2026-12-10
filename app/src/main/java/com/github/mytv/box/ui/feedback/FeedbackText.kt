package com.github.mytv.box.ui.feedback

import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.diag.CrashReportText
import com.github.mytv.box.ui.library.DriveAddSmbRoute
import com.github.mytv.box.ui.library.DriveBrowseRoute
import com.github.mytv.box.ui.library.DriveFormRoute
import com.github.mytv.box.ui.library.DriveSmbLoginRoute
import com.github.mytv.box.ui.library.EmbyAddServerRoute
import com.github.mytv.box.ui.library.EmbyItemRoute
import com.github.mytv.box.ui.library.EmbyLibraryRoute
import com.github.mytv.box.ui.library.EmbyLiveRoute
import com.github.mytv.box.ui.library.EmbyLoginRoute
import com.github.mytv.box.ui.library.EmbySearchRoute
import com.github.mytv.box.ui.library.LibraryInfoRoute
import com.github.mytv.box.ui.library.LibraryItemRoute
import com.github.mytv.box.ui.library.LibraryMatchRoute
import com.github.mytv.box.ui.library.LibraryNfoRoute
import com.github.mytv.box.ui.library.LibraryScanRoute
import com.github.mytv.box.ui.library.LibrarySettingsRoute
import com.github.mytv.box.ui.library.LibrarySetupRoute
import com.github.mytv.box.ui.library.LibraryUnmatchedRoute
import com.github.mytv.box.ui.library.LibraryWallRoute
import com.github.mytv.box.ui.live.EpgGuideRoute
import com.github.mytv.box.ui.navigation.AboutRoute
import com.github.mytv.box.ui.navigation.AddSourceRoute
import com.github.mytv.box.ui.navigation.AppearanceRoute
import com.github.mytv.box.ui.navigation.CatalogDetailRoute
import com.github.mytv.box.ui.navigation.CrashReportRoute
import com.github.mytv.box.ui.navigation.DetailRoute
import com.github.mytv.box.ui.navigation.DownloadsRoute
import com.github.mytv.box.ui.navigation.FavoritesRoute
import com.github.mytv.box.ui.navigation.FeedbackRoute
import com.github.mytv.box.ui.navigation.HistoryRoute
import com.github.mytv.box.ui.navigation.DiscoverRoute
import com.github.mytv.box.ui.navigation.HomeRoute
import com.github.mytv.box.ui.navigation.LibraryRoute
import com.github.mytv.box.ui.navigation.LicenseTextRoute
import com.github.mytv.box.ui.navigation.LicensesRoute
import com.github.mytv.box.ui.navigation.LivePlayerRoute
import com.github.mytv.box.ui.navigation.LiveRoute
import com.github.mytv.box.ui.navigation.LocalDataRoute
import com.github.mytv.box.ui.navigation.MineRoute
import com.github.mytv.box.ui.navigation.SearchQueryRoute
import com.github.mytv.box.ui.navigation.SearchRoute
import com.github.mytv.box.ui.navigation.SettingsRoute
import com.github.mytv.box.ui.navigation.SourcesRoute
import com.github.mytv.box.ui.navigation.SyncRoute
import com.github.mytv.box.ui.navigation.UrlPlayerRoute
import com.github.mytv.box.ui.navigation.VodPlayerRoute
import com.github.mytv.box.ui.remote.CastControlRoute
import com.github.mytv.box.ui.remote.NearbyTvsRoute
import com.github.mytv.box.ui.remote.ReceivedLogRoute
import com.github.mytv.box.ui.remote.RemoteControlRoute
import com.github.mytv.box.ui.remote.RemoteManageRoute
import com.github.mytv.box.ui.scan.QrScanRoute
import com.github.mytv.box.ui.vod.ConfigDetailRoute
import com.github.mytv.box.ui.vod.FolderRoute
import com.github.mytv.box.ui.vod.RawConfigRoute
import java.util.Calendar
import java.util.Locale

// ---------------------------------------------------------------------------------------------
// 问题反馈里不依赖 Android 运行时的文字处理：崩溃时在做什么、「昨天 22:14」、剪贴板长度、播放器调试信息的格式。
// JVM 单元测试直接覆盖。
// ---------------------------------------------------------------------------------------------

/** 名字里的换行、过长的片名都收一收（报告的「当时」只占一行）。 */
private fun q(name: String): String = "「" + name.replace(Regex("[\\r\\n\\t]+"), " ").trim().take(40) + "」"

/** 设置分组 id（见 [SettingsRoute.group]）→ 中文名。 */
private val SETTINGS_GROUPS = mapOf(
    "sources" to "源",
    "playback" to "播放",
    "parse" to "解析",
    "live" to "直播",
    "subtitle" to "字幕",
    "network" to "网络",
    "appearance" to "外观",
    "search" to "搜索",
    "data" to "数据",
    "about" to "关于与更新",
)

/**
 * 崩溃时用户在做什么：把返回栈最上面的路由翻成「在播放「霓虹不眠」第 3 集」「在看直播「体育频道」」「在首页」。
 * MyBoxApp 在返回栈变化时写进 [com.github.mytv.box.diag.CrashContext.current]，报告的「当时」一行就是它。
 */
fun crashActivityLabel(key: NavKey): String = when (key) {
    HomeRoute -> "在首页"
    is DiscoverRoute -> "在发现页"
    is CatalogDetailRoute -> "在看目录${q(key.item.title)}的详情"
    LiveRoute -> "在直播页"
    SearchRoute -> "在搜索页"
    is SearchQueryRoute -> "在搜索页"
    LibraryRoute -> "在媒体库"
    MineRoute -> "在「我的」页"
    is DetailRoute -> "在看${q(key.name)}的详情"
    is VodPlayerRoute -> "在播放${q(key.vodName)}第 ${key.episodeIndex + 1} 集"
    is UrlPlayerRoute -> "在播放${q(key.title)}"
    is LivePlayerRoute -> if (key.catchupStartMs > 0) "在回看直播${q(key.channel)}" else "在看直播${q(key.channel)}"
    is EpgGuideRoute -> "在看节目单"
    SourcesRoute -> "在源中心"
    is AddSourceRoute -> "在添加配置"
    is ConfigDetailRoute -> "在看配置${q(key.name)}"
    is RawConfigRoute -> "在看原始配置"
    is FolderRoute -> key.crumbs.lastOrNull()?.let { "在浏览文件夹${q(it.name)}" } ?: "在浏览文件夹"
    AppearanceRoute -> "在外观设置"
    AboutRoute -> "在「关于」页"
    LicensesRoute, is LicenseTextRoute -> "在看开源许可"
    HistoryRoute -> "在观看历史"
    is FavoritesRoute -> if (key.followOnly) "在追更列表" else "在收藏"
    DownloadsRoute -> "在下载管理"
    LocalDataRoute -> "在本机数据"
    is SettingsRoute -> key.group?.let { g -> "在设置 › " + (SETTINGS_GROUPS[g] ?: g) } ?: "在设置"
    FeedbackRoute -> "在问题反馈"
    CrashReportRoute -> "在看崩溃报告"
    AppLogRoute -> "在看运行日志"
    SyncRoute -> "在同步设置"
    RemoteManageRoute -> "在远程管理"
    ReceivedLogRoute -> "在看最近收到的推送"
    is NearbyTvsRoute -> "在找附近的电视"
    is RemoteControlRoute -> "在遥控电视" + (key.name?.let { q(it) } ?: "")
    CastControlRoute -> "在控制投屏"
    QrScanRoute -> "在扫码"
    EmbyAddServerRoute, is EmbyLoginRoute -> "在添加 Emby / Jellyfin 服务器"
    is EmbyLibraryRoute -> "在浏览 Emby / Jellyfin${q(key.title)}"
    is EmbyItemRoute -> "在看${q(key.title)}的详情"
    is EmbySearchRoute -> "在搜索 Emby / Jellyfin"
    is EmbyLiveRoute -> "在看 Emby / Jellyfin 直播"
    is DriveBrowseRoute -> "在浏览网盘 / NAS"
    DriveAddSmbRoute, is DriveSmbLoginRoute, is DriveFormRoute -> "在添加网盘 / NAS"
    is LibrarySetupRoute, is LibraryScanRoute, is LibraryNfoRoute, LibrarySettingsRoute -> "在影视库设置"
    is LibraryItemRoute -> "在看${q(key.title)}的详情"
    is LibraryInfoRoute, is LibraryMatchRoute, LibraryUnmatchedRoute -> "在整理影视库"
    is LibraryWallRoute -> "在影视库"
    else -> "在「" + (key::class.simpleName?.removeSuffix("Route") ?: "其它") + "」页"
}

/** 反馈页「上次崩溃报告」那一行的短说法：「播放时」「看直播时」「在首页时」。 */
fun crashActivityShort(activity: String): String {
    val a = activity.trim()
    return when {
        a.isBlank() || a == "未知" -> ""
        a.startsWith("在播放") -> "播放时"
        a.startsWith("在回看直播") -> "回看直播时"
        a.startsWith("在看直播") -> "看直播时"
        else -> a.substringBefore("「").ifBlank { a }.take(12) + "时"
    }
}

/**
 * 「今天 08:12」「昨天 22:14」「12月7日 23:05」「2025年12月7日 23:05」。
 * [now] 与 [at] 都是毫秒；按设备时区算日期。
 */
fun friendlyTime(at: Long, now: Long = System.currentTimeMillis(), locale: Locale = Locale.CHINA): String {
    if (at <= 0) return "某个时间"
    val c = Calendar.getInstance(locale).apply { timeInMillis = at }
    val n = Calendar.getInstance(locale).apply { timeInMillis = now }
    val hm = String.format(Locale.ROOT, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
    fun dayIndex(cal: Calendar) = cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
    val yesterday = (n.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    return when {
        dayIndex(c) == dayIndex(n) -> "今天 $hm"
        dayIndex(c) == dayIndex(yesterday) -> "昨天 $hm"
        c.get(Calendar.YEAR) == n.get(Calendar.YEAR) -> "${c.get(Calendar.MONTH) + 1}月${c.get(Calendar.DAY_OF_MONTH)}日 $hm"
        else -> "${c.get(Calendar.YEAR)}年${c.get(Calendar.MONTH) + 1}月${c.get(Calendar.DAY_OF_MONTH)}日 $hm"
    }
}

/** 手机提示里的一句：「昨天 22:14，在播放「霓虹不眠」第 3 集时退出。」 */
fun crashWhenSentence(at: Long, activity: String, now: Long = System.currentTimeMillis()): String {
    val time = friendlyTime(at, now)
    val a = activity.trim()
    return if (a.isBlank() || a == "未知") "$time 退出。" else "$time，${a}时退出。"
}

/** 剪贴板一次放不下太多（跨进程传输有 1 MB 上限）：超长时保留报告头和最近的日志，中间说明删了多少行。 */
const val CLIPBOARD_MAX_CHARS = 120_000

fun clipboardSafe(text: String, max: Int = CLIPBOARD_MAX_CHARS): String {
    if (text.length <= max) return text
    val lines = text.lines()
    val logStart = lines.indexOfFirst { it.startsWith(CrashReportText.LOGS) }
    if (logStart < 0) return text.take(max - 20) + "\n（后面太长，已截断）"
    val head = lines.subList(0, logStart + 1).joinToString("\n")
    if (head.length >= max) return head.take(max - 20) + "\n（后面太长，已截断）"
    val tail = ArrayDeque<String>()
    var budget = max - head.length - 64
    for (i in lines.lastIndex downTo logStart + 1) {
        val l = lines[i]
        if (l.length + 1 > budget) break
        tail.addFirst(l)
        budget -= l.length + 1
    }
    val dropped = (lines.size - logStart - 1) - tail.size
    return head + "\n（太长，省略了前面 $dropped 行日志；完整报告请用「分享」）\n" + tail.joinToString("\n")
}

// ---------------------------------------------------------------------------------------------
// 播放器调试信息（设计稿 S23「播放器调试信息」：在画面上显示内核、码率、丢帧和缓冲）
// ---------------------------------------------------------------------------------------------

/** MIME → 人看得懂的编码名。 */
fun codecLabel(mime: String?): String = when (mime?.lowercase()) {
    null, "" -> "—"
    "video/avc" -> "H.264"
    "video/hevc" -> "H.265"
    "video/av01" -> "AV1"
    "video/x-vnd.on2.vp9" -> "VP9"
    "video/x-vnd.on2.vp8" -> "VP8"
    "video/dolby-vision" -> "杜比视界"
    "video/mp4v-es" -> "MPEG-4"
    "video/mpeg2" -> "MPEG-2"
    "audio/mp4a-latm" -> "AAC"
    "audio/ac3" -> "AC-3"
    "audio/eac3" -> "E-AC-3"
    "audio/eac3-joc" -> "E-AC-3 JOC"
    "audio/ac4" -> "AC-4"
    "audio/true-hd" -> "TrueHD"
    "audio/vnd.dts" -> "DTS"
    "audio/vnd.dts.hd" -> "DTS-HD"
    "audio/mpeg" -> "MP3"
    "audio/opus" -> "Opus"
    "audio/vorbis" -> "Vorbis"
    "audio/flac" -> "FLAC"
    "audio/raw" -> "PCM"
    else -> mime.substringAfter('/').uppercase(Locale.ROOT)
}

/** 4_200_000 → 「4.2 Mbps」；未知（≤ 0）→「—」。 */
fun formatBitrate(bps: Long): String = when {
    bps <= 0 -> "—"
    bps >= 1_000_000 -> String.format(Locale.ROOT, "%.1f Mbps", bps / 1_000_000.0)
    else -> String.format(Locale.ROOT, "%d kbps", bps / 1000)
}

/** 解码器名猜软硬解：Google / Android 自带的软件解码器、FFmpeg 扩展算软解，其余算硬解。 */
fun decoderKind(name: String?): String {
    val n = name?.lowercase() ?: return ""
    return if (n.startsWith("omx.google.") || n.startsWith("c2.android.") || n.contains(".sw.") || n.contains("ffmpeg") || n.contains("libgav1") || n.contains("dav1d")) "软解" else "硬解"
}
