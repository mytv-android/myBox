package com.github.mytv.box.harness

import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.AspectMode
import com.github.mytv.box.data.AutoChangeMode
import com.github.mytv.box.data.ColorSource
import com.github.mytv.box.data.DanmakuArea
import com.github.mytv.box.data.DecoderMode
import com.github.mytv.box.data.HomeRec
import com.github.mytv.box.data.LiveKernel
import com.github.mytv.box.data.PaletteChoice
import com.github.mytv.box.data.PlaybackKernel
import com.github.mytv.box.data.RenderMode
import com.github.mytv.box.data.ThemeMode
import com.github.mytv.box.data.UiScale
import com.github.mytv.box.data.UpdateChannel
import com.github.mytv.box.data.VideoTagSize
import com.github.mytv.box.data.VideoTagStyle
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** 设置值类型：用于搜索、校验、预览显示。 */
sealed interface SettingValueKind {
    data object Toggle : SettingValueKind
    data class Choice(val options: List<Pair<String, String>>) : SettingValueKind
    data class IntRange(val min: Int, val max: Int) : SettingValueKind
    data class NumberRange(val min: Double, val max: Double) : SettingValueKind
}

/** 一项可被 myHarness 读写的低风险设置；凭据、代理、账号和白名单之外的项不会进入目录。 */
data class SettingEntry(
    val key: String,
    val title: String,
    val description: String,
    val group: String,
    val routeGroup: String,
    val kind: SettingValueKind,
    val value: JsonPrimitive,
    val unit: String = "",
    val keywords: String = "",
    val effective: String = "立即生效",
    val apply: suspend (JsonPrimitive) -> Unit,
) {
    fun display(raw: JsonPrimitive): String = when (kind) {
        SettingValueKind.Toggle -> if (raw.booleanOrNull == true) "开" else "关"
        is SettingValueKind.Choice -> kind.options.firstOrNull { it.first == raw.contentOrNull }?.second ?: raw.contentOrNull.orEmpty()
        is SettingValueKind.IntRange -> "${raw.contentOrNull.orEmpty()}$unit"
        is SettingValueKind.NumberRange -> formatNumber(raw.doubleOrNull ?: 0.0) + unit
    }

    val displayValue: String get() = display(value)

    /** 校验并转成规范值；不接受字符串枚举之外的值、越界数字或未知参数。 */
    fun normalize(input: JsonElement): Result<JsonPrimitive> {
        if (input is JsonNull) return Result.failure(IllegalArgumentException("值不能为空"))
        val primitive = input as? JsonPrimitive ?: return Result.failure(IllegalArgumentException("值应为标量"))
        val text = primitive.contentOrNull?.trim() ?: return Result.failure(IllegalArgumentException("值应为标量"))
        return when (val k = kind) {
            SettingValueKind.Toggle -> {
                val b = when (text.lowercase()) {
                    "true", "1", "on", "开", "是" -> true
                    "false", "0", "off", "关", "否" -> false
                    else -> primitive.booleanOrNull
                } ?: return Result.failure(IllegalArgumentException("需要布尔值（true / false）"))
                Result.success(JsonPrimitive(b))
            }
            is SettingValueKind.Choice -> {
                if (k.options.none { it.first == text }) {
                    Result.failure(IllegalArgumentException("只能是 ${k.options.joinToString(" / ") { it.second }}"))
                } else Result.success(JsonPrimitive(text))
            }
            is SettingValueKind.IntRange -> {
                val n = primitive.intOrNull ?: text.toIntOrNull()
                    ?: primitive.doubleOrNull?.takeIf { it % 1.0 == 0.0 }?.toInt()
                    ?: return Result.failure(IllegalArgumentException("需要整数"))
                if (n !in k.min..k.max) Result.failure(IllegalArgumentException("需要在 ${k.min}–${k.max} 之间"))
                else Result.success(JsonPrimitive(n))
            }
            is SettingValueKind.NumberRange -> {
                val n = primitive.doubleOrNull ?: text.toDoubleOrNull()
                    ?: return Result.failure(IllegalArgumentException("需要数字"))
                if (n !in k.min..k.max) Result.failure(IllegalArgumentException("需要在 ${formatNumber(k.min)}–${formatNumber(k.max)} 之间"))
                else Result.success(JsonPrimitive(n))
            }
        }
    }
}

private fun formatNumber(value: Double): String =
    if (value % 1.0 == 0.0) value.toLong().toString() else "%.3f".format(java.util.Locale.ROOT, value).trimEnd('0').trimEnd('.')

data class SettingDiff(val key: String, val title: String, val before: String, val after: String, val unit: String = "", val effective: String = "立即生效")

private data class PendingChange(
    val id: String,
    val expectedRevision: Long,
    val normalized: Map<String, Pair<SettingEntry, JsonPrimitive>>,
    val diffs: List<SettingDiff>,
)

private data class UndoRecord(
    val id: String,
    val normalized: Map<String, Pair<SettingEntry, JsonPrimitive>>,
)

/** 设置命令网关：目录、读取、预览（不写）、按预览 + 版本号原子应用、一次撤销。 */
class HarnessSettingsGateway(private val container: AppContainer) {
    private val revision = AtomicLong(0)
    private val pending = ConcurrentHashMap<String, PendingChange>()
    private val undoRecords = ArrayDeque<UndoRecord>()
    private val lock = Any()

    suspend fun catalog(): List<SettingEntry> = settingsCatalog(container)

    suspend fun find(keys: Collection<String>): List<SettingEntry> {
        val set = keys.toSet()
        return catalog().filter { it.key in set }
    }

    suspend fun search(query: String, limit: Int): List<SettingEntry> {
        val all = catalog()
        val q = normalize(query)
        if (q.isEmpty()) return all.take(limit)
        val words = query.trim().split(Regex("\\s+")).map(::normalize).filter { it.isNotEmpty() }
        return all.mapNotNull { e ->
            val hay = normalize(listOf(e.key, e.title, e.description, e.group, e.displayValue, e.keywords).joinToString(" "))
            if (q !in hay && !words.all { it in hay }) return@mapNotNull null
            val rank = when {
                normalize(e.title) == q -> 0
                normalize(e.title).startsWith(q) -> 1
                normalize(e.title).contains(q) -> 2
                else -> 3
            }
            rank to e
        }.sortedWith(compareBy({ it.first }, { it.second.title })).map { it.second }.take(limit)
    }

    suspend fun preview(changes: JsonObject): Result<PreviewOutcome> {
        val all = catalog().associateBy { it.key }
        if (changes.isEmpty()) return Result.failure(IllegalArgumentException("没有要修改的设置"))
        if (changes.size > 20) return Result.failure(IllegalArgumentException("一次最多预览 20 项设置"))
        val normalized = LinkedHashMap<String, Pair<SettingEntry, JsonPrimitive>>()
        val diffs = ArrayList<SettingDiff>()
        for ((key, raw) in changes) {
            val entry = all[key] ?: return Result.failure(IllegalArgumentException("设置项「$key」不存在或不在可修改白名单里"))
            val value = entry.normalize(raw).getOrElse { return Result.failure(IllegalArgumentException("$key：${it.message}")) }
            if (value == entry.value) continue
            normalized[key] = entry to value
            diffs += SettingDiff(key, entry.title, entry.displayValue, entry.display(value), entry.unit, entry.effective)
        }
        if (normalized.isEmpty()) return Result.failure(IllegalArgumentException("这些设置已经是目标值，不需要修改"))
        val change = PendingChange("chg_" + UUID.randomUUID().toString().replace("-", "").take(12), revision.get(), normalized, diffs)
        pending[change.id] = change
        return Result.success(PreviewOutcome(change.id, change.expectedRevision, diffs))
    }

    fun pendingPreview(changeId: String): List<SettingDiff>? = pending[changeId]?.diffs

    suspend fun apply(changeId: String, expectedRevision: Long): Result<ApplyOutcome> {
        val change = pending[changeId] ?: return Result.failure(IllegalArgumentException("修改预览不存在或已使用，请重新生成预览"))
        synchronized(lock) {
            if (expectedRevision != revision.get()) {
                return Result.failure(IllegalStateException("设置已被其它操作修改（当前版本 ${revision.get()}），请重新预览"))
            }
        }
        pending.remove(changeId)
        return try {
            val before = LinkedHashMap<String, Pair<SettingEntry, JsonPrimitive>>()
            for ((key, pair) in change.normalized) {
                before[key] = pair.first to pair.first.value
                pair.first.apply(pair.second)
            }
            synchronized(lock) {
                revision.incrementAndGet()
                undoRecords.addLast(UndoRecord(changeId, before))
                while (undoRecords.size > 5) undoRecords.removeFirst()
            }
            Result.success(ApplyOutcome(revision.get(), change.diffs.size, change.id))
        } catch (e: Exception) {
            Result.failure(IllegalStateException("应用设置失败：${e.message ?: e.javaClass.simpleName}"))
        }
    }

    suspend fun undo(undoId: String): Result<Int> {
        val record = synchronized(lock) { undoRecords.firstOrNull { it.id == undoId } }
            ?: return Result.failure(IllegalArgumentException("没有可撤销的修改"))
        return try {
            record.normalized.values.forEach { (entry, old) -> entry.apply(old) }
            synchronized(lock) {
                undoRecords.removeAll { it.id == undoId }
                revision.incrementAndGet()
            }
            Result.success(record.normalized.size)
        } catch (e: Exception) {
            Result.failure(IllegalStateException("撤销失败：${e.message ?: e.javaClass.simpleName}"))
        }
    }

    private fun normalize(text: String) = text.lowercase().filterNot { it.isWhitespace() }

    data class PreviewOutcome(val changeId: String, val expectedRevision: Long, val diffs: List<SettingDiff>)
    data class ApplyOutcome(val revision: Long, val count: Int, val undoId: String)
}

/** 所有可被 Agent 读写、非凭据 / 非网络的设置目录。 */
private suspend fun settingsCatalog(c: AppContainer): List<SettingEntry> {
    val app = c.settings.current()
    val player = c.playerSettings.settings.first()

    fun choice(vararg pairs: Pair<String, String>): SettingValueKind.Choice = SettingValueKind.Choice(pairs.toList())
    fun toggle(key: String, title: String, desc: String, group: String, route: String, value: Boolean, keywords: String = "", effective: String = "立即生效", apply: suspend (Boolean) -> Unit): SettingEntry =
        SettingEntry(key, title, desc, group, route, SettingValueKind.Toggle, JsonPrimitive(value), keywords = keywords, effective = effective) { apply(it.booleanOrNull == true) }

    fun intRange(key: String, title: String, desc: String, group: String, route: String, value: Int, min: Int, max: Int, unit: String = "", keywords: String = "", effective: String = "立即生效", apply: suspend (Int) -> Unit): SettingEntry =
        SettingEntry(key, title, desc, group, route, SettingValueKind.IntRange(min, max), JsonPrimitive(value), unit, keywords, effective) {
            apply(it.intOrNull ?: it.contentOrNull?.toIntOrNull() ?: 0)
        }

    fun numberRange(key: String, title: String, desc: String, group: String, route: String, value: Float, min: Double, max: Double, unit: String = "", keywords: String = "", effective: String = "立即生效", apply: suspend (Double) -> Unit): SettingEntry =
        SettingEntry(key, title, desc, group, route, SettingValueKind.NumberRange(min, max), JsonPrimitive(value.toDouble()), unit, keywords, effective) {
            apply(it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() ?: 0.0)
        }

    fun pick(key: String, title: String, desc: String, group: String, route: String, options: List<Pair<String, String>>, value: String, keywords: String = "", effective: String = "立即生效", apply: suspend (String) -> Unit): SettingEntry =
        SettingEntry(key, title, desc, group, route, SettingValueKind.Choice(options), JsonPrimitive(value), keywords = keywords, effective = effective) {
            apply(it.contentOrNull.orEmpty())
        }

    fun themePairs() = ThemeMode.entries.map { it.name to it.label }
    fun aspectPairs() = AspectMode.entries.map { it.name to it.label }
    fun playbackKernelPairs() = PlaybackKernel.entries.filter { it.available }.map { it.name to it.label }
    fun changePairs() = AutoChangeMode.entries.map { it.name to it.label }
    fun danmakuAreaPairs() = DanmakuArea.entries.map { it.name to it.label }

    return listOf(
        // ---- 外观 / 首页 / 更新 / 数据 ----
        pick("appearance.themeMode", "深浅色", "跟随系统、浅色或深色（电视固定深色）", "外观", "appearance", themePairs(), app.themeMode.name, "主题 黑暗 白天 theme dark") { c.settings.setThemeMode(ThemeMode.valueOf(it)) },
        pick("appearance.colorSource", "主题色来源", "封面取色、品牌色或系统取色", "外观", "appearance", ColorSource.entries.map { e -> e.name to e.label }, app.colorSource.name, "配色 取色 主题 color") { c.settings.setColorSource(ColorSource.valueOf(it)) },
        pick("appearance.palette", "取色风格", "封面颜色的饱和与表现力", "外观", "appearance", PaletteChoice.entries.map { e -> e.name to e.label }, app.palette.name, "配色 饱和度 palette") { c.settings.setPalette(PaletteChoice.valueOf(it)) },
        toggle("appearance.pureBlack", "纯黑背景", "深色时使用纯黑，OLED 更省电", "外观", "appearance", app.pureBlack, "OLED 黑 amoled") { c.settings.setPureBlack(it) },
        toggle("appearance.blur", "模糊材质", "手机与平板启用实时磨砂，电视默认关闭", "外观", "appearance", app.blurEnabled(c.settings.current().layoutMode.name == "Tv"), "磨砂 毛玻璃 透明 blur") { c.settings.setBlur(it) },
        pick("appearance.uiScale", "界面大小", "文字和卡片一起缩放", "外观", "appearance", UiScale.entries.map { it.name to it.label }, app.uiScale.name, "字号 缩放 字体 大小") { c.settings.setUiScale(UiScale.valueOf(it)) },
        toggle("appearance.reduceMotion", "减少动态效果", "关闭形变与弹性动画，只保留淡入淡出", "外观", "appearance", app.reduceMotion, "动画 动效 motion") { c.settings.setReduceMotion(it) },
        toggle("appearance.homeWallpaper", "首页壁纸", "没有推荐海报时使用配置自带壁纸", "外观", "appearance", app.homeWallpaper, "背景 海报 首页") { c.settings.setHomeWallpaper(it) },
        pick("home.recommendation", "首页推荐来源", "豆瓣热播、数据源推荐或观看历史", "外观", "sources", HomeRec.entries.map { it.name to it.label }, app.homeRec.name, "首页 推荐 豆瓣 历史") { c.settings.setHomeRec(HomeRec.valueOf(it)) },
        toggle("home.startInLive", "开机直接进入直播", "冷启动后直接打开直播页", "外观", "sources", app.startInLive, "启动 直播 start live") { c.settings.setStartInLive(it) },
        pick("update.channel", "更新通道", "稳定版只看正式发布，测试版也接收预发布", "数据", "about", UpdateChannel.entries.map { it.name to it.label }, app.updateChannel.name, "升级 测试版 稳定版 更新") { c.settings.setUpdateChannel(UpdateChannel.valueOf(it)) },
        toggle("update.autoCheck", "自动检查更新", "启动时检查新版本", "数据", "about", app.autoCheckUpdate, "升级 更新") { c.settings.setAutoCheckUpdate(it) },
        intRange("data.historyLimit", "历史保留条数", "观看历史最多保留多少条", "数据", "data", app.historyLimit, 10, 1000, "条", "历史 条数 清理 history") { c.settings.setHistoryLimit(it) },
        toggle("diagnostics.internalLog", "运行日志", "内存里保留最近 500 条脱敏日志", "数据", "data", app.internalLog, "日志 log 诊断") { c.settings.setInternalLog(it) },
        toggle("playback.debugOpen", "播放器调试信息", "播放时显示内核、码率、丢帧与缓冲", "播放", "playback", app.debugOpen, "调试 码率 丢帧 debug") { c.settings.setDebugOpen(it) },
        toggle("discover.enabled", "发现页", "首页顶栏显示发现入口", "外观", "appearance", app.discover.enabled, "发现 目录") { c.settings.setDiscoverEnabled(it) },

        // ---- 播放 ----
        numberRange("playback.speed", "默认倍速", "起播时的播放速度（0.25–4）", "播放", "playback", player.speed, 0.25, 4.0, "x", "倍速 速度 speed 快进") { c.playerSettings.setSpeed(it.toFloat()) },
        numberRange("playback.longPressSpeed", "长按倍速", "长按加速时的速度（1.25–4）", "播放", "playback", player.longPressSpeed, 1.25, 4.0, "x", "长按 倍速 speed") { c.playerSettings.setLongPressSpeed(it.toFloat()) },
        intRange("playback.timeStepSec", "快进快退步长", "每次快进或快退多少秒", "播放", "playback", player.timeStepSec, 5, 120, "秒", "快进 步长 时间 step") { c.playerSettings.setTimeStep(it) },
        pick("playback.aspect", "画面比例", "点播画面比例", "播放", "playback", aspectPairs(), player.aspect.name, "比例 画面 拉伸 aspect") { c.playerSettings.setAspect(AspectMode.valueOf(it)) },
        pick("playback.render", "渲染方式", "Texture 或 Surface（Surface 可走硬件直通）", "播放", "playback", RenderMode.entries.map { it.name to it.label }, player.render.name, "渲染 surface texture 黑屏", "下次起播生效") { c.playerSettings.setRender(RenderMode.valueOf(it)) },
        pick("playback.kernel", "点播播放内核", "Media3、FSPlayer 或系统平台路径", "播放", "playback", playbackKernelPairs(), player.kernel.name, "内核 播放器 FSPlayer Exo 解码", "下次起播生效") { c.playerSettings.setKernel(PlaybackKernel.valueOf(it)) },
        pick("playback.decoder", "解码偏好", "优先硬件或软件解码", "播放", "playback", DecoderMode.entries.map { it.name to it.label }, player.decoder.name, "硬解 软解 解码 卡顿", "下次起播生效") { c.playerSettings.setDecoder(DecoderMode.valueOf(it)) },
        toggle("playback.audioPassthrough", "音频直通", "关闭时强制解码为 PCM", "播放", "playback", player.audioPassthrough, "音轨 直通 无声 音频", "下次起播生效") { c.playerSettings.setAudioPassthrough(it) },
        toggle("playback.autoNext", "自动连播下一集", "当前集播完自动进入下一集", "播放", "playback", player.autoNext, "连播 下一集 自动") { c.playerSettings.setAutoNext(it) },
        toggle("playback.autoSkip", "自动跳过片头片尾", "按站点或用户设置的区间跳过", "播放", "playback", player.autoSkip, "片头 片尾 跳过 op ed") { c.playerSettings.setAutoSkip(it) },
        toggle("playback.autoRotate", "手机自动转横屏", "横向视频自动横屏", "播放", "playback", player.autoRotate, "横屏 旋转 方向") { c.playerSettings.setAutoRotate(it) },
        toggle("playback.pip", "离开应用进入画中画", "切到其它应用时小窗继续播放", "播放", "playback", player.pip, "小窗 画中画 pip") { c.playerSettings.setPip(it) },
        toggle("playback.showBottomProgress", "底部细进度条", "控制层隐藏时显示进度", "播放", "playback", player.showBottomProgress, "进度条 底部") { c.playerSettings.setShowBottomProgress(it) },
        toggle("playback.backgroundListen", "后台听", "离开应用或熄屏时只输出音频", "播放", "playback", player.backgroundListen, "后台 音频 听 熄屏") { c.playerSettings.setBackgroundListen(it) },
        intRange("playback.subtitleSize", "字幕字号", "字幕文字大小百分比（50–200）", "字幕与弹幕", "subtitle", player.subtitleSize, 50, 200, "%", "字幕 字号 大小 字体 subtitle") { c.playerSettings.setSubtitleSize(it) },
        intRange("playback.subtitleDelayMs", "字幕时间偏移", "正数表示字幕推后，单位毫秒（-30000–30000；+0.5 秒 = 500）", "字幕与弹幕", "subtitle", player.subtitleDelayMs.toInt(), -30_000, 30_000, " ms", "字幕 延迟 偏移 同步 慢半拍 subtitle delay") { c.playerSettings.setSubtitleDelay(it.toLong()) },
        pick("playback.externalPlayer", "外部播放器", "用其它播放器打开时的默认选择", "播放", "playback", listOf("0" to "每次询问", "10" to "MX Player", "11" to "Reex", "12" to "Kodi", "14" to "VLC"), player.externalPlayer.toString(), "外部 播放器 VLC MX Kodi", "下次打开时生效") { c.playerSettings.setExternalPlayer(it.toInt()) },
        toggle("playback.danmaku.open", "弹幕开关", "播放时显示弹幕", "字幕与弹幕", "subtitle", player.danmaku.open, "弹幕 danmu") { c.playerSettings.setDanmaku { d -> d.copy(open = it) } },
        intRange("playback.danmaku.maxLine", "弹幕最大行数", "同屏最多显示几行弹幕（1–15）", "字幕与弹幕", "subtitle", player.danmaku.maxLine, 1, 15, " 行", "弹幕 行数 danmu") { c.playerSettings.setDanmaku { d -> d.copy(maxLine = it) } },
        numberRange("playback.danmaku.speed", "弹幕滚动速度", "倍率越大越慢（0.5–4）", "字幕与弹幕", "subtitle", player.danmaku.speed, 0.5, 4.0, "x", "弹幕 速度 danmu") { c.playerSettings.setDanmaku { d -> d.copy(speed = it.toFloat()) } },
        numberRange("playback.danmaku.alpha", "弹幕不透明度", "0.1–1.0", "字幕与弹幕", "subtitle", player.danmaku.alpha, 0.1, 1.0, "", "弹幕 透明 不透明度 danmu") { c.playerSettings.setDanmaku { d -> d.copy(alpha = it.toFloat()) } },
        numberRange("playback.danmaku.sizeScale", "弹幕字号缩放", "弹幕字号倍率（0.6–2.0）", "字幕与弹幕", "subtitle", player.danmaku.sizeScale, 0.6, 2.0, "x", "弹幕 字号 大小 danmu") { c.playerSettings.setDanmaku { d -> d.copy(sizeScale = it.toFloat()) } },
        pick("playback.danmaku.area", "弹幕显示区域", "3 行、半屏或满屏", "字幕与弹幕", "subtitle", danmakuAreaPairs(), player.danmaku.area.name, "弹幕 区域 半屏 满屏") { c.playerSettings.setDanmaku { d -> d.copy(area = DanmakuArea.valueOf(it)) } },
        toggle("playback.live.reverse", "直播上下键反向", "反转换台方向", "直播", "live", player.live.reverse, "直播 换台 反向 上下键") { c.playerSettings.setLive { l -> l.copy(reverse = it) } },
        toggle("playback.live.crossGroup", "直播跨组换台", "到组尾继续进入下一组", "直播", "live", player.live.crossGroup, "直播 换台 分组") { c.playerSettings.setLive { l -> l.copy(crossGroup = it) } },
        intRange("playback.live.connectTimeoutSec", "直播换线超时", "多少秒没画面换下一条线路（3–60）", "直播", "live", player.live.connectTimeoutSec, 3, 60, "秒", "直播 超时 换线") { c.playerSettings.setLive { l -> l.copy(connectTimeoutSec = it) } },
        toggle("playback.live.showNetSpeed", "直播显示网速", "播放时显示实时网速", "直播", "live", player.live.showNetSpeed, "直播 网速") { c.playerSettings.setLive { l -> l.copy(showNetSpeed = it) } },
        toggle("playback.live.showTime", "直播显示时间", "播放时显示当前时间", "直播", "live", player.live.showTime, "直播 时间") { c.playerSettings.setLive { l -> l.copy(showTime = it) } },
        pick("playback.live.aspect", "直播画面比例", "直播单独的画面比例", "直播", "live", aspectPairs(), player.live.aspect.name, "直播 比例 拉伸") { c.playerSettings.setLive { l -> l.copy(aspect = AspectMode.valueOf(it)) } },
        pick("playback.live.kernel", "直播内核", "跟随点播、Media3 或 FSPlayer", "直播", "live", LiveKernel.entries.map { it.name to it.label }, player.live.kernel.name, "直播 内核 播放器 FSPlayer", "下次起播生效") { c.playerSettings.setLive { l -> l.copy(kernel = LiveKernel.valueOf(it)) } },
        pick("playback.autoChangeMode", "出错时自动换源", "关、只提示或 3 秒后自动换源", "播放", "playback", changePairs(), player.autoChangeMode.name, "换源 自动 出错 失败") { c.playerSettings.setAutoChangeMode(AutoChangeMode.valueOf(it)) },
        toggle("playback.videoTags.enabled", "播放技术标签", "控制层显示分辨率、编码、HDR、声道", "播放", "videoTags", player.videoTags.enabled, "标签 技术 码率 分辨率 video tags") { c.playerSettings.setVideoTags { t -> t.copy(enabled = it) } },
        pick("playback.videoTags.style", "视频标签样式", "徽章或彩色文字", "播放", "videoTags", VideoTagStyle.entries.map { it.name to it.label }, player.videoTags.style.name, "标签 样式 徽章") { c.playerSettings.setVideoTags { t -> t.copy(style = VideoTagStyle.valueOf(it)) } },
        pick("playback.videoTags.size", "视频标签大小", "小、中、大", "播放", "videoTags", VideoTagSize.entries.map { it.name to it.label }, player.videoTags.size.name, "标签 大小") { c.playerSettings.setVideoTags { t -> t.copy(size = VideoTagSize.valueOf(it)) } },
    )
}

/** 构造工具返回用的 JSON diff 列表。 */
fun List<SettingDiff>.toJson() = buildJsonArray {
    forEach { d ->
        add(buildJsonObject {
            put("key", d.key)
            put("title", d.title)
            put("before", d.before)
            put("after", d.after)
            put("effective", d.effective)
        })
    }
}
