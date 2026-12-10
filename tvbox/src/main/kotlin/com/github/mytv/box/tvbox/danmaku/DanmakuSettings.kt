package com.github.mytv.box.tvbox.danmaku

/**
 * 弹幕显示设置的存储键与默认值（规范 §5.12.2.5）。
 *
 * 键名与 TVBoxOS-M3 `HawkConfig` 一致，方便导入旧配置；默认值与取值范围取自 M3 `DanmuHelper.java`（AGPL-3.0），
 * 规范只列了键名。这里只定义常量与钳制规则，读写由 app 的设置存储完成。
 * 实时弹幕（WebSocket 推送，§7.8 `danmaku(id, emit)`）是另一条路径，不受这些键影响（开关除外）。
 */
object DanmakuSettings {
    /** 开关（Boolean）。 */
    const val KEY_OPEN = "danmu_open"
    const val DEFAULT_OPEN = true

    /** 最大行数（Int），取值 [MIN_MAX_LINE]..[MAX_MAX_LINE]。 */
    const val KEY_MAX_LINE = "danmu_max_line"
    const val DEFAULT_MAX_LINE = 3
    const val MIN_MAX_LINE = 1
    const val MAX_MAX_LINE = 15

    /** 滚动速度倍率（Float，越大越慢，DanmakuFlameMaster `setScrollSpeedFactor` 语义）。M3 不做钳制。 */
    const val KEY_SPEED = "danmu_speed"
    const val DEFAULT_SPEED = 1.5f

    /** 不透明度（Float），取值 [MIN_ALPHA]..[MAX_ALPHA]。 */
    const val KEY_ALPHA = "danmu_alpha"
    const val DEFAULT_ALPHA = 0.9f
    const val MIN_ALPHA = 0.1f
    const val MAX_ALPHA = 1.0f

    /** 字号缩放（Float），取值 [MIN_SIZE_SCALE]..[MAX_SIZE_SCALE]。 */
    const val KEY_SIZE_SCALE = "danmu_size_scale"
    const val DEFAULT_SIZE_SCALE = 0.8f
    const val MIN_SIZE_SCALE = 0.6f
    const val MAX_SIZE_SCALE = 2.0f

    /** 随机颜色（Boolean）：开启后忽略弹幕自带颜色，从 [RANDOM_PALETTE] 里随机取。 */
    const val KEY_RANDOM_COLOR = "danmu_random_color"
    const val DEFAULT_RANDOM_COLOR = false

    /** 弹幕源地址（String）；空 = 用配置 `danmaku` 字段，再空则用 [DEFAULT_API]（M3 `getApiUrl` 的优先级）。 */
    const val KEY_API = "danmu_api"

    /** 内置默认弹幕源（规范 §5.12.2.4）。 */
    const val DEFAULT_API = "https://logvardanmu.konfan.cn/87654321"

    /** 随机颜色调色板（`0xRRGGBB`，与 M3 一致）。 */
    val RANDOM_PALETTE: List<Int> = listOf(
        0xFFFFFF, 0x70F3FF, 0x44CEF6, 0x3EEDE7, 0x00E079, 0x2EDFA3,
        0xBCE672, 0xFFF143, 0xFFA631, 0xFF7500, 0xFF4E20, 0xFF2D51,
        0xEF7A82, 0xFF0097, 0xB0A4E3, 0x4B5CC4,
    )

    fun clampMaxLine(value: Int): Int = value.coerceIn(MIN_MAX_LINE, MAX_MAX_LINE)

    fun clampAlpha(value: Float): Float = if (value.isNaN()) DEFAULT_ALPHA else value.coerceIn(MIN_ALPHA, MAX_ALPHA)

    fun clampSizeScale(value: Float): Float = if (value.isNaN()) DEFAULT_SIZE_SCALE else value.coerceIn(MIN_SIZE_SCALE, MAX_SIZE_SCALE)

    /**
     * 实际生效的弹幕源：用户设置 → 配置里的 `danmaku` → [DEFAULT_API]（各自 trim 后取第一个非空）。
     */
    fun effectiveApi(userApi: String?, configApi: String?): String =
        userApi?.trim()?.takeIf(String::isNotEmpty) ?: configApi?.trim()?.takeIf(String::isNotEmpty) ?: DEFAULT_API
}
