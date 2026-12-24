package com.github.mytv.box.data

import com.github.mytv.box.tvbox.Parse
import com.github.mytv.box.tvbox.ParseOutcome
import com.github.mytv.box.tvbox.ParseResolver
import com.github.mytv.box.tvbox.PlayTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient

/**
 * 播放页的逐步解析（设计稿 S11）：和 [VodRepository.resolve] 同一套计划（[ParseResolver.plan]），
 * 但每一步单独执行，界面可以显示「问了谁、等了多久、为什么失败」，用户也能跳过某一步或指定解析器。
 * 解析器的成败记进 [ParseStats]，「自动」按它把最近连续失败的解析器排到最后。
 */
class PlayResolver(
    private val vod: VodRepository,
    private val http: MediaHttp,
    private val stats: ParseStats,
) {
    @Volatile private var cached: Pair<OkHttpClient, ParseResolver>? = null

    private val resolver: ParseResolver
        get() {
            val client = http.client()
            cached?.let { (c, r) -> if (c === client) return r }
            return ParseResolver(client).also { cached = client to it }
        }

    private val parses: List<Parse> get() = http.config?.parses.orEmpty()
    private val vipFlags: List<String> get() = http.config?.flags.orEmpty()

    /** 站点的 playerContent（超时取站点 timeout，钳制到 5–60 秒）。 */
    suspend fun play(siteKey: String, flag: String, episodeUrl: String): PlayTarget {
        val src = vod.source(siteKey) ?: error("站点已不在当前配置里")
        val timeout = (src.site.timeout ?: 15).coerceIn(5, 60) * 1000L
        src.prepare()
        return withTimeout(timeout) { withContext(Dispatchers.IO) { src.play(flag, episodeUrl, vipFlags) } }
    }

    /** 线路与解析面板的解析器列表：非空时最前面是「自动」（规范 §5.6）。 */
    fun parseChoices(): List<Parse> = ParseResolver.withGod(parses.filter { it.name.isNotBlank() })

    /** 是否要走解析，以及为什么（界面在线路下说明原因）。null = 不需要。 */
    fun parseReason(target: PlayTarget): String? = when {
        target.jx -> "站点要求走 VIP 解析（jx = 1）"
        target.playUrl.startsWith("json:") -> "站点指定了 JSON 解析接口"
        target.playUrl.startsWith("parse:") -> "站点指定了解析「${target.playUrl.removePrefix("parse:")}」"
        target.playUrl.isNotBlank() && target.needsParse -> "站点给了解析前缀，需要网页嗅探"
        target.needsParse && vipFlags.any { it.equals(target.flag, ignoreCase = true) } -> "线路「${target.flag}」在解析白名单里"
        target.needsParse -> "站点返回的是播放页，需要解析"
        else -> null
    }

    /** 自动解析的步骤（按成绩单调整过顺序）。 */
    suspend fun plan(target: PlayTarget): List<Parse> =
        ParseStats.reorder(resolver.plan(target.copy(needsParse = true), parses, vipFlags), stats.current())

    /** 执行一步；网络错误不抛（[ParseOutcome.Failed]），取消照常传播。 */
    suspend fun execute(parse: Parse, target: PlayTarget): ParseOutcome =
        resolver.execute(parse, target.copy(needsParse = true), parses)

    /** 诊断信息里这一步实际请求的地址（调用方按 [ParseStepUi] 隐去 token，设计稿 S11）。 */
    fun requestUrl(parse: Parse, target: PlayTarget): String = when (parse.type) {
        2, 3 -> ParseResolver.localUrl(parse.url.trim())
        4 -> parses.filter { it.type == 1 && it.url.isNotBlank() }
            .joinToString(" · ") { ParseResolver.extUrl(it) + target.url }
        else -> if (parse.url.isBlank()) target.url else ParseResolver.extUrl(parse) + target.url
    }

    suspend fun record(parse: Parse, success: Boolean, elapsedMs: Long) {
        // 「原始页面」「站点解析」这类合成步骤不记
        if (parse.url.isBlank() && parse.type != 4) return
        stats.record(parse.name, success, elapsedMs)
    }

    companion object {
        /** 解析拿到的地址 + 站点给的附加信息（字幕、弹幕、跳过区间、起播位置、提示）。 */
        fun merge(site: PlayTarget, resolved: PlayTarget): PlayTarget = resolved.copy(
            flag = site.flag,
            needsParse = false,
            subtitles = resolved.subtitles.ifEmpty { site.subtitles },
            danmaku = resolved.danmaku ?: site.danmaku,
            skips = resolved.skips.ifEmpty { site.skips },
            positionMs = resolved.positionMs ?: site.positionMs,
            drm = resolved.drm ?: site.drm,
            message = site.message,
        )
    }
}
