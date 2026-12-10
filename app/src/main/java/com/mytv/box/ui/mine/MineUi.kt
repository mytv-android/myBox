package com.mytv.box.ui.mine

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import com.mytv.box.ui.theme.GlassLevel
import com.mytv.box.ui.theme.LocalIsTv
import com.mytv.box.ui.theme.LocalReduceMotion
import com.mytv.box.ui.theme.Space
import com.mytv.box.ui.theme.glassColor
import com.mytv.box.ui.vod.tvFocus

/*
 * 「我的」与记录页共用的 v0.7 小部件（设计稿 S14 / S04）：玻璃 Chip、玻璃搜索框、按日期分组的标题、
 * 列表里拼成一张玻璃面板的连续行、会形变的身份头像。切源面板（ui/vod）也用这里的玻璃 Chip。
 */

/**
 * 玻璃 Chip（设计稿 `.chip.v7.gl`）：胶囊形，未选中是 42% 的玻璃色，选中换成 secondaryContainer。
 * 电视上保持原来的 FilterChip（不透明、焦点框一致）。
 */
@Composable
fun GlassChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    leading: ImageVector? = null,
) {
    if (LocalIsTv.current) {
        FilterChip(
            selected = selected, onClick = onClick,
            label = { Text(label, maxLines = 1) },
            leadingIcon = leading?.let { { Icon(it, null, Modifier.size(18.dp)) } },
            modifier = modifier.tvFocus(RoundedCornerShape(8.dp)),
        )
        return
    }
    val c = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) c.secondaryContainer else c.surfaceContainerHighest.copy(alpha = .42f),
        contentColor = if (selected) c.onSecondaryContainer else c.onSurface,
        modifier = modifier.height(36.dp).tvFocus(CircleShape),
    ) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (leading != null) {
                Icon(leading, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(
                label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            )
        }
    }
}

/** 玻璃搜索框（设计稿 `.searchbar.gl`）：全圆角、46% 玻璃色、没有下划线。 */
@Composable
fun GlassSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onClear: (() -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    val tv = LocalIsTv.current
    val container = if (tv) c.surfaceContainerHigh else c.surfaceContainerHighest.copy(alpha = .46f)
    TextField(
        value = value, onValueChange = onValueChange, singleLine = true,
        placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = if (value.isNotEmpty() || onClear != null) {
            {
                IconButton(onClick = { onValueChange(""); onClear?.invoke() }) { Icon(Icons.Rounded.Close, "清除") }
            }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = container, unfocusedContainerColor = container, disabledContainerColor = container,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent,
        ),
        modifier = modifier.fillMaxWidth().height(56.dp),
    )
}

/**
 * 列表里一组连续的行拼成一张玻璃面板（设计稿 S14「按日期分组，每组一张玻璃面板」）：
 * 每行是一个 Lazy 项，首行带上圆角、末行带下圆角，中间直角，着色层连成一片。
 * 面板很长时也只组合看得见的行。
 */
@Composable
fun Modifier.glassSegment(index: Int, count: Int, level: GlassLevel = GlassLevel.Regular): Modifier {
    val r = Space.Panel
    val top = if (index == 0) r else 0.dp
    val bottom = if (index == count - 1) r else 0.dp
    val shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
    return this.clip(shape).background(glassColor(level), shape)
}

/** 日期分组标题（设计稿 `.b7-date`）：17 sp 粗体，右边一条细线延伸到页边。 */
@Composable
fun DateHeader(label: String, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 20.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, lineHeight = 24.sp), fontWeight = FontWeight.Bold)
        Box(Modifier.weight(1f).height(1.dp).background(c.onSurface.copy(alpha = .14f)))
    }
}

/** 玻璃分组上方的小标题（设计稿 `.a7-h`）：14 sp 半粗、主色。 */
@Composable
fun GroupLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = .3.sp),
        fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 8.dp, top = 24.dp, bottom = 10.dp),
    )
}

/**
 * 两个 Material 形状之间的形变（设计稿 2.3「形状与形变」）。[progress] 0 是 [from]、1 是 [to]；
 * 每一帧按当前轮廓的外接框缩放到控件大小，形变途中不会忽大忽小。
 */
class MorphShape(private val morph: Morph, private val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val cubics = morph.asCubics(progress)
        if (cubics.isEmpty()) return Outline.Rectangle(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height))
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        cubics.forEach { c ->
            minX = minOf(minX, c.anchor0X, c.control0X, c.control1X, c.anchor1X)
            maxX = maxOf(maxX, c.anchor0X, c.control0X, c.control1X, c.anchor1X)
            minY = minOf(minY, c.anchor0Y, c.control0Y, c.control1Y, c.anchor1Y)
            maxY = maxOf(maxY, c.anchor0Y, c.control0Y, c.control1Y, c.anchor1Y)
        }
        val sx = size.width / (maxX - minX).coerceAtLeast(1e-4f)
        val sy = size.height / (maxY - minY).coerceAtLeast(1e-4f)
        fun x(v: Float) = (v - minX) * sx
        fun y(v: Float) = (v - minY) * sy
        val path = Path()
        path.moveTo(x(cubics.first().anchor0X), y(cubics.first().anchor0Y))
        cubics.forEach { c -> path.cubicTo(x(c.control0X), y(c.control0Y), x(c.control1X), y(c.control1Y), x(c.anchor1X), y(c.anchor1Y)) }
        path.close()
        return Outline.Generic(path)
    }
}

/**
 * 本机身份头像（设计稿 S14 `.avatar[data-shape=cookie9]`）：曲奇 9 形，按住时弹性形变成晴日形，松手弹回。
 * 减少动态效果时改成 150 ms 淡变。电视上不形变（没有触摸）。
 */
@Composable
fun MorphAvatar(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 76.dp,
    from: RoundedPolygon = MaterialShapes.Cookie9Sided,
    to: RoundedPolygon = MaterialShapes.Sunny,
) {
    val c = MaterialTheme.colorScheme
    val morph = remember(from, to) { Morph(from, to) }
    var pressed by remember { mutableStateOf(false) }
    val reduce = LocalReduceMotion.current
    val progress by animateFloatAsState(
        if (pressed) 1f else 0f,
        if (reduce) tween(150) else spring(dampingRatio = .5f, stiffness = Spring.StiffnessMediumLow),
        label = "avatarMorph",
    )
    Box(
        modifier.size(size)
            .pointerInput(Unit) { detectTapGestures(onPress = { pressed = true; tryAwaitRelease(); pressed = false }) }
            .clip(MorphShape(morph, progress))
            .background(c.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.trim().firstOrNull()?.toString() ?: "本",
            color = c.onPrimaryContainer, fontWeight = FontWeight.Bold, fontSize = (size.value * .4f).sp,
        )
    }
}
