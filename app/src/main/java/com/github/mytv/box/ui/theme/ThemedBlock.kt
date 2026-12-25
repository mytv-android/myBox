package com.github.mytv.box.ui.theme

import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 界面里单独换色的一块。
 *
 * 首页的主题色跟着大图走，大图几秒换一张；M3 的配色是 static CompositionLocal，一换整棵界面树都在同一帧里重组，
 * 中端机上要一百多毫秒，这时正好滑动就会顿一下。放进 [ThemedBlock] 的内容先保留旧配色（外层换色时整块跳过重组），
 * 再排队换上新的：每帧只换一块，手指或按键一动就停下来等。
 *
 * 只包首页的内容行、导航栏这些又大又独立的块。深浅色互换时立即换，不留半页深半页浅。
 */
@Composable
fun ThemedBlock(content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val contentColor = LocalContentColor.current
    val held = remember { HeldColors(scheme, contentColor) }
    // 先写后读：配色没变时跟着外层的文字颜色走，深浅色互换时不排队
    if (held.scheme === scheme || held.scheme.isLight() != scheme.isLight()) held.take(scheme, contentColor)
    if (held.scheme !== scheme) {
        LaunchedEffect(scheme, contentColor) { RecolorQueue.next { held.take(scheme, contentColor) } }
    }
    MaterialTheme(colorScheme = held.scheme) {
        CompositionLocalProvider(LocalContentColor provides held.contentColor, content = content)
    }
}

/** 惰性列表里单独换色的一项，见 [ThemedBlock]。 */
fun LazyListScope.themedItem(key: Any? = null, contentType: Any? = null, content: @Composable LazyItemScope.() -> Unit) {
    item(key, contentType) { ThemedBlock { content() } }
}

/** 窗口底色（最新配色的 surface）。整屏的底先换、各块后换，要融进底色的渐变不能用自己那份旧的。只在绘制时读，换色不必重组。 */
val LocalWindowSurface = staticCompositionLocalOf<State<Color>> { mutableStateOf(Color.Unspecified) }

/** 铺一层融进窗口底色的渐变，[brush] 的参数是当前的窗口底色，见 [LocalWindowSurface]。 */
fun Modifier.windowSurfaceBrush(surface: State<Color>, brush: (Color) -> Brush): Modifier = drawWithCache {
    val fill = brush(surface.value)
    onDrawBehind { drawRect(fill) }
}

private class HeldColors(scheme: ColorScheme, contentColor: Color) {
    var scheme by mutableStateOf(scheme)
        private set
    var contentColor by mutableStateOf(contentColor)
        private set

    fun take(scheme: ColorScheme, contentColor: Color) {
        this.scheme = scheme
        this.contentColor = contentColor
    }
}

private fun ColorScheme.isLight() = surface.luminance() > .5f

/** 排队换色：先来先换（同一次换色里就是从上到下），一帧只放行一块。 */
internal object RecolorQueue {
    private val turn = Mutex()

    /** 这次换色要不要给用户的操作让路：跟着封面换的要让；用户自己在设置里改的不让，点了就该看到。 */
    var yielding = true

    suspend fun next(apply: () -> Unit) = turn.withLock {
        if (yielding) UserInput.awaitQuiet(QuietMs)
        withFrameNanos { apply() }
    }

    /** 换到一半时用户动了手：停够这么久再接着换。比开始换色的门槛短，免得半页新色半页旧色停太久。 */
    private const val QuietMs = 400L
}
