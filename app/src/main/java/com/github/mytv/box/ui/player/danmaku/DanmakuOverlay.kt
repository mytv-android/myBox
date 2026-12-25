package com.github.mytv.box.ui.player.danmaku

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import com.github.mytv.box.data.DanmakuPrefs
import com.github.mytv.box.tvbox.danmaku.DanmakuItem
import com.github.mytv.box.tvbox.danmaku.DanmakuSettings
import kotlinx.coroutines.delay

/**
 * 弹幕层（设计稿 S10）：一块 Canvas，每帧按播放位置问 [DanmakuEngine] 要可见弹幕，用原生 Paint 画「黑描边 + 彩色字」。
 * 只在绘制阶段读帧时间，不触发重组；暂停时降到每 200 ms 刷一次（拖动进度后要重排），
 * 播放中屏幕上没有弹幕时每 100 ms 看一次有没有新的，不跟着屏幕刷新率空画。
 *
 * @param position 当前播放位置（毫秒），每帧调用一次（在主线程上）
 */
@Composable
fun DanmakuOverlay(
    items: List<DanmakuItem>,
    position: () -> Long,
    playing: Boolean,
    prefs: DanmakuPrefs,
    modifier: Modifier = Modifier,
    topPaddingPx: Float = 0f,
) {
    if (items.isEmpty() || !prefs.open) return
    val engine = remember(items) { DanmakuEngine(items) }
    val density = LocalDensity.current.density
    val currentPosition by rememberUpdatedState(position)
    var tick by remember { mutableLongStateOf(0L) }
    val screen = remember(items) { Screen() }
    LaunchedEffect(playing, screen) {
        while (true) {
            if (playing && !screen.empty) withFrameNanos { tick = it } else {
                delay(if (playing) 100 else 200)
                tick++
            }
        }
    }
    val fill = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD } }
    val stroke = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            color = android.graphics.Color.BLACK
        }
    }
    // 字号：bilibili 字号 × 缩放 × 屏幕密度（25 号 × 0.8 在 2.0 密度的电视上约 34 px）
    val unit = density * 0.85f * prefs.sizeScale
    val lineHeight = DanmakuItem.DEFAULT_SIZE * unit * 1.35f
    val alpha = (DanmakuSettings.clampAlpha(prefs.alpha) * 255).toInt()
    val duration = DanmakuEngine.scrollDurationMs(prefs.speed)
    val measure: (DanmakuItem) -> Float = { item ->
        fill.textSize = item.size.coerceIn(12, 64) * unit
        fill.measureText(item.text)
    }

    Canvas(modifier.fillMaxSize()) {
        tick // 读帧时间，让每帧重绘
        val config = DanmakuEngine.Config(
            width = size.width,
            height = size.height,
            lineHeight = lineHeight,
            area = prefs.area,
            maxLines = prefs.maxLine,
            scrollDurationMs = duration,
            gapPx = 16 * density,
            topPadding = topPaddingPx,
        )
        val placed = engine.layout(currentPosition(), config, measure)
        screen.empty = placed.isEmpty()
        if (screen.empty) return@Canvas
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            for (p in placed) {
                val textSize = p.item.size.coerceIn(12, 64) * unit
                fill.textSize = textSize
                stroke.textSize = textSize
                stroke.strokeWidth = (textSize / 10f).coerceAtLeast(2f)
                val rgb = if (prefs.randomColor) {
                    DanmakuSettings.RANDOM_PALETTE[p.index % DanmakuSettings.RANDOM_PALETTE.size]
                } else {
                    p.item.color and 0xFFFFFF
                }
                fill.color = (alpha shl 24) or rgb
                stroke.alpha = (alpha * 0.8f).toInt()
                val baseline = p.y + (lineHeight + textSize) / 2f - textSize * 0.12f
                native.drawText(p.item.text, p.x, baseline, stroke)
                native.drawText(p.item.text, p.x, baseline, fill)
            }
        }
    }
}

/** 上一次绘制时屏幕上有没有弹幕。绘制阶段写、协程里读，不是界面状态。 */
private class Screen {
    var empty = false
}
