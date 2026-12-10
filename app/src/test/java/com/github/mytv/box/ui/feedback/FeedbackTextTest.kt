package com.github.mytv.box.ui.feedback

import com.github.mytv.box.diag.CrashReportText
import com.github.mytv.box.ui.library.EmbyItemRoute
import com.github.mytv.box.ui.navigation.DetailRoute
import com.github.mytv.box.ui.navigation.FeedbackRoute
import com.github.mytv.box.ui.navigation.HomeRoute
import com.github.mytv.box.ui.navigation.LivePlayerRoute
import com.github.mytv.box.ui.navigation.SettingsRoute
import com.github.mytv.box.ui.navigation.UrlPlayerRoute
import com.github.mytv.box.ui.navigation.VodPlayerRoute
import com.github.mytv.box.ui.vod.Crumb
import com.github.mytv.box.ui.vod.FolderRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale

class FeedbackTextTest {
    @Test
    fun activityLabels() {
        assertEquals("在播放「霓虹不眠」第 3 集", crashActivityLabel(VodPlayerRoute("s", "1", "霓虹不眠", flag = "线路一", episodeIndex = 2)))
        assertEquals("在看直播「体育频道」", crashActivityLabel(LivePlayerRoute(0, "体育", "体育频道")))
        assertEquals("在回看直播「体育频道」", crashActivityLabel(LivePlayerRoute(0, "体育", "体育频道", catchupStartMs = 1)))
        assertEquals("在首页", crashActivityLabel(HomeRoute))
        assertEquals("在看「山河故梦」的详情", crashActivityLabel(DetailRoute("s", "9", "山河故梦")))
        assertEquals("在播放「客厅.mkv」", crashActivityLabel(UrlPlayerRoute("客厅.mkv", listOf("http://h/a.mkv"))))
        assertEquals("在设置 › 播放", crashActivityLabel(SettingsRoute(group = "playback")))
        assertEquals("在设置", crashActivityLabel(SettingsRoute()))
        assertEquals("在问题反馈", crashActivityLabel(FeedbackRoute))
        assertEquals("在看运行日志", crashActivityLabel(AppLogRoute))
        assertEquals("在浏览文件夹「电影」", crashActivityLabel(FolderRoute("s", listOf(Crumb("1", "网盘"), Crumb("2", "电影")))))
        assertEquals("在看「沙丘」的详情", crashActivityLabel(EmbyItemRoute("a", "i", "沙丘")))
        // 片名里的换行收成空格，过长截断
        val long = crashActivityLabel(VodPlayerRoute("s", "1", "第一行\n第二行" + "长".repeat(80), flag = "f", episodeIndex = 0))
        assertTrue(long, long.startsWith("在播放「第一行 第二行"))
        assertTrue(long.length < 60)
    }

    @Test
    fun activityShortForms() {
        assertEquals("播放时", crashActivityShort("在播放「霓虹不眠」第 3 集"))
        assertEquals("看直播时", crashActivityShort("在看直播「体育频道」"))
        assertEquals("在首页时", crashActivityShort("在首页"))
        assertEquals("", crashActivityShort("未知"))
    }

    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int): Long =
        Calendar.getInstance(Locale.CHINA).apply { clear(); set(y, mo - 1, d, h, mi) }.timeInMillis

    @Test
    fun friendlyTimes() {
        val now = at(2026, 12, 8, 8, 12)
        assertEquals("今天 07:05", friendlyTime(at(2026, 12, 8, 7, 5), now))
        assertEquals("昨天 22:14", friendlyTime(at(2026, 12, 7, 22, 14), now))
        assertEquals("12月1日 09:30", friendlyTime(at(2026, 12, 1, 9, 30), now))
        assertEquals("2025年12月31日 23:59", friendlyTime(at(2025, 12, 31, 23, 59), now))
        // 跨年的「昨天」
        assertEquals("昨天 23:00", friendlyTime(at(2025, 12, 31, 23, 0), at(2026, 1, 1, 0, 30)))
        assertEquals("昨天 22:14，在播放「霓虹不眠」第 3 集时退出。", crashWhenSentence(at(2026, 12, 7, 22, 14), "在播放「霓虹不眠」第 3 集", now))
        assertEquals("昨天 22:14 退出。", crashWhenSentence(at(2026, 12, 7, 22, 14), "未知", now))
    }

    @Test
    fun clipboardKeepsHeaderAndLatestLogs() {
        val head = "myBox 崩溃报告\n异常：\njava.lang.RuntimeException: x\n\tat a.B.c(B.kt:1)\n\n${CrashReportText.LOGS}（400 条）："
        val logs = (0 until 400).map { "12-09 10:00:00.000 I/T: 第 $it 条 " + "x".repeat(300) }
        val text = head + "\n" + logs.joinToString("\n")
        assertEquals("短的原样返回", "abc", clipboardSafe("abc"))
        val cut = clipboardSafe(text, max = 20_000)
        assertTrue(cut.length <= 20_000)
        assertTrue(cut.startsWith(head))
        assertTrue(cut.endsWith(logs.last()))
        assertTrue(cut.contains("省略了前面"))
    }

    @Test
    fun debugFormatting() {
        assertEquals("H.265", codecLabel("video/hevc"))
        assertEquals("AAC", codecLabel("audio/mp4a-latm"))
        assertEquals("—", codecLabel(null))
        assertEquals("4.2 Mbps", formatBitrate(4_200_000))
        assertEquals("850 kbps", formatBitrate(850_000))
        assertEquals("—", formatBitrate(-1))
        assertEquals("软解", decoderKind("c2.android.hevc.decoder"))
        assertEquals("硬解", decoderKind("c2.qti.hevc.decoder"))
    }
}
