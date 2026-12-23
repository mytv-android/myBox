package com.github.mytv.box.system

import androidx.core.view.WindowInsetsCompat

/** 异常状态栏顶部 inset 的判定阈值：窗口高度的 8%，且高度至少超过 64 dp。 */
private const val MAX_STATUS_BAR_HEIGHT_RATIO = 0.08f
private const val MAX_STATUS_BAR_HEIGHT_DP = 64f

/**
 * 顶部 inset 是否按异常值处理。
 *
 * 部分设备（手机用 `wm size` 强制 4K 输出等）状态栏已经隐藏，系统仍按放大的挖孔高度分发 statusBars
 * 顶部 inset（例如 2160 高的屏幕上 top=334）：既超过窗口高度的 8%，也远超任何正常状态栏的 64 dp。
 * 正常横竖屏状态栏高度都远小于这两个阈值，不会误伤。
 */
internal fun isAnomalousStatusBarTop(topPx: Int, windowHeightPx: Int, density: Float): Boolean =
    windowHeightPx > 0 && density > 0f &&
        topPx > windowHeightPx * MAX_STATUS_BAR_HEIGHT_RATIO &&
        topPx > MAX_STATUS_BAR_HEIGHT_DP * density

/**
 * 把异常大的状态栏 / 挖孔顶部 inset 整体扣掉，其余方向保持不变。
 * 在窗口边界统一处理，页面里的 `statusBarsPadding()` 与 Material3 `Scaffold` / `TopAppBar` 的默认 insets 都随之归零。
 */
internal fun WindowInsetsCompat.sanitizeStatusBarTop(windowHeightPx: Int, density: Float): WindowInsetsCompat {
    val top = maxOf(
        getInsets(WindowInsetsCompat.Type.statusBars()).top,
        getInsets(WindowInsetsCompat.Type.displayCutout()).top,
    )
    if (!isAnomalousStatusBarTop(top, windowHeightPx, density)) return this
    return inset(0, top, 0, 0)
}
