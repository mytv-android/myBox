package com.github.mytv.box.ui.player

import android.net.Uri
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.diag.Redactor
import com.github.mytv.box.ui.navigation.LivePlayerRoute
import com.github.mytv.box.ui.navigation.UrlPlayerRoute
import com.github.mytv.box.ui.navigation.VodPlayerRoute

/**
 * 最近一次播放页的解析轨迹与阶段快照：只保留脱敏后的步骤与主机名，供 myHarness 的
 * playback.get_parse_trace / playback.get_snapshot 读取。PlayerViewModel 每次状态变化时更新它。
 */
object PlaybackTrace {
    data class Step(
        val name: String,
        val detail: String,
        val status: String,
        val reason: String?,
        val elapsedMs: Long,
        val urlHost: String,
    )

    data class Snapshot(
        val at: Long,
        val route: String,
        val title: String,
        val episodeName: String,
        val siteName: String,
        val lineFlag: String,
        val episodeIndex: Int,
        val phase: String,
        val phaseMessage: String?,
        val siteMessage: String?,
        val parseReason: String?,
        val chosenParse: String?,
        val diagnostics: String?,
        val steps: List<Step>,
        val pageCount: Int = 0,
    )

    @Volatile
    var last: Snapshot? = null
        private set

    fun record(route: NavKey, state: PlayerUiState) {
        val phase = state.phase
        val steps = when (phase) {
            is PlayerPhase.Resolving -> phase.steps
            is PlayerPhase.NeedsSniff -> phase.steps
            is PlayerPhase.Failed -> phase.steps
            else -> emptyList()
        }.map { step ->
            Step(
                name = step.name,
                detail = redact(step.detail),
                status = step.status.name,
                reason = step.reason?.let(::redact),
                elapsedMs = step.elapsedMs,
                urlHost = hostOf(step.url),
            )
        }
        val routeLabel = when (route) {
            is VodPlayerRoute -> "点播"
            is UrlPlayerRoute -> "直链 / 媒体库"
            is LivePlayerRoute -> "直播"
            else -> "播放"
        }
        val phaseName = when (phase) {
            is PlayerPhase.Loading -> "loading"
            is PlayerPhase.Resolving -> "resolving"
            is PlayerPhase.NeedsSniff -> "needs_sniff"
            is PlayerPhase.Torrent -> "torrent"
            is PlayerPhase.Ready -> "ready"
            is PlayerPhase.Failed -> "failed"
        }
        val message = when (phase) {
            is PlayerPhase.Loading -> phase.label
            is PlayerPhase.Resolving -> "正在解析第 ${phase.current + 1} 步"
            is PlayerPhase.NeedsSniff -> "需要网页嗅探，第 ${phase.pageIndex + 1} / ${phase.pages.size} 页"
            is PlayerPhase.Torrent -> "正在准备磁力 / 种子"
            is PlayerPhase.Ready -> "已就绪"
            is PlayerPhase.Failed -> phase.message
        }
        last = Snapshot(
            at = System.currentTimeMillis(),
            route = routeLabel,
            title = state.title,
            episodeName = state.episodeName,
            siteName = state.siteName,
            lineFlag = state.lineFlag,
            episodeIndex = state.episodeIndex,
            phase = phaseName,
            phaseMessage = redact(message),
            siteMessage = (phase as? PlayerPhase.Failed)?.siteMessage?.let(::redact) ?: state.siteMessage?.let(::redact),
            parseReason = state.parseReason?.let(::redact),
            chosenParse = state.chosenParse,
            diagnostics = (phase as? PlayerPhase.Failed)?.diagnostics?.takeIf { it.isNotBlank() }?.let { Redactor.redact(it).take(3000) },
            steps = steps,
            pageCount = (phase as? PlayerPhase.NeedsSniff)?.pages?.size ?: 0,
        )
    }

    private fun redact(text: String): String = Redactor.redact(text).take(500)

    private fun hostOf(url: String): String {
        if (url.isBlank()) return ""
        return runCatching { Uri.parse(url).host }.getOrNull().orEmpty()
    }
}
