package com.github.mytv.box.ui.components

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.ParagraphIntrinsics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.resolveDefaults
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * 文字要画之前，先在后台线程量一遍。
 *
 * 系统按「字 + 字号 + 字重」缓存排版结果，每个没见过的汉字都要找字体、做整形；海报墙的片名几乎都是第一次出现，
 * 全在主线程上量，一张卡片三段字要 4 ms。这里提前量过，主线程再量时直接命中缓存，省掉两成左右。
 *
 * 样式必须和真正画的一致，否则对不上缓存。Compose 自带的 LocalBackgroundTextMeasurementExecutor 不处理
 * 8 个字以内的文字，中文片名大多用不上，所以自己做。
 */
@Stable
internal class TextWarmer(private val density: Density, private val fonts: FontFamily.Resolver, private val direction: LayoutDirection) {
    suspend fun <T> warm(items: List<T>, collect: (T, add: (String?, TextStyle) -> Unit) -> Unit) {
        // Android 9 以前系统排版有一把全局锁，后台量字反而会挡住主线程
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        withContext(TextDispatcher) {
            for (item in items) {
                ensureActive()
                collect(item) { text, style ->
                    if (!text.isNullOrEmpty()) runCatching {
                        ParagraphIntrinsics(text, resolveDefaults(style, direction), emptyList(), density, fonts, emptyList()).maxIntrinsicWidth
                    }
                }
            }
        }
    }
}

@Composable
internal fun rememberTextWarmer(): TextWarmer {
    val density = LocalDensity.current
    val fonts = LocalFontFamilyResolver.current
    val direction = LocalLayoutDirection.current
    return remember(density, fonts, direction) { TextWarmer(density, fonts, direction) }
}

/** 一组卡片的数据到了、卡片还没组合出来时用：[collect] 交出一个条目上的每段文字和它的样式。 */
@Composable
internal fun <T> WarmTexts(items: List<T>, collect: (T, add: (String?, TextStyle) -> Unit) -> Unit) {
    val warmer = rememberTextWarmer()
    LaunchedEffect(items, warmer) { warmer.warm(items, collect) }
}

/** 一次只占一个核，图片解码和主线程优先。 */
private val TextDispatcher = Dispatchers.Default.limitedParallelism(1)
