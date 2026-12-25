package com.github.mytv.box.ui.vod

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSimple
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.invalidatePlacement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.github.mytv.box.ui.theme.LocalIsTv
import kotlinx.coroutines.launch

/**
 * 电视焦点三件套（设计稿 tv.html）：放大 1.08 倍、3 dp 白色描边、主色外发光；手机上获得焦点（键盘）时只加描边。
 * 放在可点击元素的外层：先 `tvFocus`，再 clickable / Card。
 *
 * 电视上外发光下面再垫一层同形状的底色：透明的列表行、文字按钮如果不垫，阴影的本影会从内容底下透出来，
 * 成了焦点框里一块发暗的矩形。海报卡片这类不透明的内容盖住底色，看不出差别。
 *
 * 应用里几乎每个可点的东西（每张海报）都挂着它，所以写成 Modifier.Node：不在组合里存状态，焦点变化不触发重组，
 * 没拿到过焦点的卡片不建图形层、也不建动画对象。
 */
fun Modifier.tvFocus(shape: Shape = RoundedCornerShape(12.dp), scale: Float = 1.08f): Modifier =
    this then FocusLiftElement(shape, scale) then FocusFrameElement(shape)

/** 焦点卡片在放大倍数为 [scale] 时的样子，不需要真的拿到焦点：给着色器预热画样品用，画法必须和 [tvFocus] 一致。 */
@Composable
internal fun Modifier.tvFocusLook(shape: Shape, scale: Float, glow: Boolean): Modifier {
    val colors = MaterialTheme.colorScheme
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
        if (glow) glow(shape, colors.primary)
    }.drawWithContent { drawFocused(shape, colors.surfaceContainerHighest, Color.White) }
}

private fun GraphicsLayerScope.glow(outline: Shape, color: Color) {
    shadowElevation = 18.dp.toPx()
    shape = outline
    clip = true
    ambientShadowColor = color
    spotShadowColor = color
}

/** 垫一层底色（[base] 为 null 时不垫），画内容，再沿内侧描边。 */
private fun ContentDrawScope.drawFocused(shape: Shape, base: Color?, frame: Color) {
    val outline = shape.createOutline(size, layoutDirection, this)
    if (base != null) drawOutline(outline, base)
    drawContent()
    drawFrame(outline, frame, 3.dp.toPx())
}

private data class FocusLiftElement(val shape: Shape, val scale: Float) : ModifierNodeElement<FocusLiftNode>() {
    override fun create() = FocusLiftNode(shape, scale)

    override fun update(node: FocusLiftNode) = node.update(shape, scale)

    override fun InspectorInfo.inspectableProperties() {
        name = "tvFocus"
        properties["shape"] = shape
        properties["scale"] = scale
    }
}

private data class FocusFrameElement(val shape: Shape) : ModifierNodeElement<FocusFrameNode>() {
    override fun create() = FocusFrameNode(shape)

    override fun update(node: FocusFrameNode) = node.update(shape)

    override fun InspectorInfo.inspectableProperties() {
        name = "tvFocusFrame"
        properties["shape"] = shape
    }
}

/** 放大与外发光（只在电视上）。 */
private class FocusLiftNode(private var shape: Shape, private var scale: Float) :
    Modifier.Node(), FocusEventModifierNode, LayoutModifierNode, CompositionLocalConsumerModifierNode {
    private var focused = false

    // 换主题色时所有读 CompositionLocal 的节点都会被自动标脏重新测量；只有拿着焦点的那张才用得上主题色（外发光）
    override val shouldAutoInvalidate get() = focused

    /** 放大倍数。只有正拿着焦点、或正在缩回去的那一两张卡片才不为 null。 */
    private var lift: Animatable<Float, AnimationVector1D>? = null

    fun update(shape: Shape, scale: Float) {
        this.shape = shape
        this.scale = scale
    }

    override fun onFocusEvent(focusState: FocusState) {
        val now = focusState.hasFocus
        if (now == focused) return
        focused = now
        if (!currentValueOf(LocalIsTv)) return
        val anim = lift ?: Animatable(1f).also { lift = it }
        invalidatePlacement()
        coroutineScope.launch {
            anim.animateTo(if (now) scale else 1f)
            if (!focused) {
                lift = null
                invalidatePlacement()
            }
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            val anim = lift
            if (anim == null) {
                placeable.place(0, 0)
            } else {
                val glow = if (focused) currentValueOf(MaterialTheme.LocalMaterialTheme).colorScheme.primary else null
                placeable.placeWithLayer(0, 0) {
                    scaleX = anim.value
                    scaleY = anim.value
                    if (glow != null) glow(this@FocusLiftNode.shape, glow)
                }
            }
        }
    }

    override fun onDetach() = clear()

    override fun onReset() = clear()

    private fun clear() {
        focused = false
        lift = null
    }
}

/** 底色与描边，画在放大层里面，跟着一起缩放。 */
private class FocusFrameNode(private var shape: Shape) :
    Modifier.Node(), FocusEventModifierNode, DrawModifierNode, CompositionLocalConsumerModifierNode {
    private var focused = false

    override val shouldAutoInvalidate get() = focused

    fun update(shape: Shape) {
        this.shape = shape
    }

    override fun onFocusEvent(focusState: FocusState) {
        if (focusState.hasFocus == focused) return
        focused = focusState.hasFocus
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        if (!focused) {
            drawContent()
            return
        }
        val tv = currentValueOf(LocalIsTv)
        val colors = currentValueOf(MaterialTheme.LocalMaterialTheme).colorScheme
        drawFocused(shape, if (tv) colors.surfaceContainerHighest else null, if (tv) Color.White else colors.primary)
    }

    override fun onDetach() {
        focused = false
    }

    override fun onReset() {
        focused = false
    }
}

/** 沿 [outline] 内侧描一圈 [width] 宽的边（和 `Modifier.border` 一样不超出边界）。 */
private fun DrawScope.drawFrame(outline: Outline, color: Color, width: Float) {
    val inset = Offset(width / 2, width / 2)
    val inner = Size(size.width - width, size.height - width)
    if (inner.minDimension <= 0f) return
    when (outline) {
        is Outline.Rectangle -> drawRect(color, inset, inner, style = Stroke(width))
        is Outline.Rounded -> {
            val rect = outline.roundRect
            if (rect.isSimple) {
                val radius = (rect.topLeftCornerRadius.x - width / 2).coerceAtLeast(0f)
                drawRoundRect(color, inset, inner, CornerRadius(radius), Stroke(width))
            } else {
                strokeInside(Path().apply { addRoundRect(rect) }, color, width)
            }
        }
        is Outline.Generic -> strokeInside(outline.path, color, width)
    }
}

private fun DrawScope.strokeInside(path: Path, color: Color, width: Float) =
    clipPath(path) { drawPath(path, color, style = Stroke(width * 2)) }
