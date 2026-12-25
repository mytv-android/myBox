@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.github.mytv.box.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.graphics.shapes.Morph
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 与 M3 LoadingIndicator 同样的图形、转速和节奏，只是每秒画 20 帧而不是跟着屏幕刷新率画。
 *
 * 转圈时每一帧整个窗口都要重画一遍：搜几十个站点要等几十秒，M3 的版本在中端机上一直占着一个核，
 * 和正在跑的爬虫、列表滚动抢时间。图形很小，20 帧看不出差别，开销降到三分之一。
 */
@Composable
fun LoadingIndicator(modifier: Modifier = Modifier, color: Color = LoadingIndicatorDefaults.indicatorColor) {
    Spacer(
        modifier.progressSemantics()
            .size(LoadingIndicatorDefaults.ContainerWidth, LoadingIndicatorDefaults.ContainerHeight)
            .then(IndicatorElement(color)),
    )
}

private data class IndicatorElement(val color: Color) : ModifierNodeElement<IndicatorNode>() {
    override fun create() = IndicatorNode(color)

    override fun update(node: IndicatorNode) {
        if (node.color == color) return
        node.color = color
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "loadingIndicator"
    }
}

private class IndicatorNode(var color: Color) : Modifier.Node(), DrawModifierNode {
    private val path = Path()
    private var startedAt = -1L
    private var elapsed = 0L

    override val shouldAutoInvalidate get() = false

    override fun onAttach() {
        startedAt = -1L
        elapsed = 0L
        coroutineScope.launch {
            while (true) {
                // 跟着帧时钟走：应用退到后台时时钟停，这里也跟着停
                withFrameMillis { now ->
                    if (startedAt < 0) startedAt = now
                    elapsed = now - startedAt
                    invalidateDraw()
                }
                delay(FRAME_GAP_MS)
            }
        }
    }

    override fun ContentDrawScope.draw() {
        val step = elapsed / MORPH_MS
        val progress = spring((elapsed % MORPH_MS) / 1000f)
        val morph = IndicatorShapes.morphs[(step % IndicatorShapes.morphs.size).toInt()]
        path.rewind()
        var first = true
        morph.forEachCubic(progress) {
            if (first) path.moveTo(it.anchor0X, it.anchor0Y)
            first = false
            path.cubicTo(it.control0X, it.control0Y, it.control1X, it.control1Y, it.anchor1X, it.anchor1Y)
        }
        path.close()
        val middle = path.getBounds().center
        val side = size.minDimension * IndicatorShapes.scale
        // 每变一次形转 90°，叠加匀速自转
        val degrees = (step + 1 + progress) * 90f + (elapsed % ROTATION_MS) * 360f / ROTATION_MS
        translate(center.x, center.y) {
            rotate(degrees % 360f, pivot = Offset.Zero) {
                scale(side, side, pivot = Offset.Zero) {
                    translate(-middle.x, -middle.y) { drawPath(path, color) }
                }
            }
        }
    }

    /** 阻尼比 0.6、刚度 200 的弹簧从 0 到 1 的位置（M3 变形动画的参数）。 */
    private fun spring(seconds: Float): Float =
        1f - exp(-DECAY * seconds) * (cos(DAMPED * seconds) + DECAY / DAMPED * sin(DAMPED * seconds))

    private companion object {
        const val FRAME_GAP_MS = 40L
        const val MORPH_MS = 650L
        const val ROTATION_MS = 4666L
        const val DECAY = 8.4853f
        const val DAMPED = 11.3137f
    }
}

/** 七个形状依次变形，所有指示器共用一份：计算形变的对应关系要好几毫秒，只做一次。 */
private object IndicatorShapes {
    private val polygons = LoadingIndicatorDefaults.IndeterminateIndicatorPolygons

    val morphs = polygons.indices.map { Morph(polygons[it].normalized(), polygons[(it + 1) % polygons.size].normalized()) }

    /** 旋转时不超出容器的缩放比例，再乘上图形占容器的比例。 */
    val scale: Float = run {
        val bounds = FloatArray(4)
        val swept = FloatArray(4)
        polygons.fold(1f) { least, p ->
            p.calculateBounds(bounds)
            p.calculateMaxBounds(swept)
            min(least, max((bounds[2] - bounds[0]) / (swept[2] - swept[0]), (bounds[3] - bounds[1]) / (swept[3] - swept[1])))
        } * (LoadingIndicatorDefaults.IndicatorSize / minOf(LoadingIndicatorDefaults.ContainerWidth, LoadingIndicatorDefaults.ContainerHeight))
    }
}
