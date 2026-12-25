package com.github.mytv.box.ui.theme

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.blur.materials.HazeMaterials

/**
 * Haze 五档材质（设计稿 2.2）：模糊半径相同（[HazeMaterials] 默认 24 dp），
 * 区别在着色层的不透明度，越厚越接近实心面板。取 `surfaceContainer` 而不是 `surface`，
 * 玻璃本身也带上封面取色的色调。
 */
enum class FrostLevel(val fallbackAlpha: Float) {
    /** 45%：播放器控件、Hero 上的按钮。 */
    UltraThin(0.45f),

    /** 65%：顶栏、底部导航、源胶囊。 */
    Thin(0.65f),

    /** 78%：播放器侧面板、电视详情浮层。 */
    Regular(0.78f),

    /** 88%：底部面板、切源面板。 */
    Thick(0.88f),

    /** 95%：对话框、菜单。 */
    UltraThick(0.95f),
}

@Composable
private fun frostStyle(level: FrostLevel, color: Color) = when (level) {
    FrostLevel.UltraThin -> HazeMaterials.ultraThin(color)
    FrostLevel.Thin -> HazeMaterials.thin(color)
    FrostLevel.Regular -> HazeMaterials.regular(color)
    FrostLevel.Thick -> HazeMaterials.thick(color)
    FrostLevel.UltraThick -> HazeMaterials.ultraThick(color)
}

/** 实时模糊依赖 RenderEffect，只在 Android 12 起、且「模糊材质」打开时生效（电视默认关闭，设计稿 S18）。 */
internal val blurAvailable: Boolean
    @Composable get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && LocalBlurEnabled.current

/**
 * 把这块内容登记成 [state] 的模糊源。只在真的会做实时模糊时才登记：`hazeSource` 会把整块内容多录一层，
 * 还要跟踪它的位置，Android 11 及以下、或关掉「模糊材质」时没有人用这一层，白白占用每一帧的时间和显存。
 */
@Composable
fun Modifier.blurSource(state: HazeState): Modifier = if (blurAvailable) this.hazeSource(state) else this

/**
 * 浮在内容上的层（顶栏、标签栏）用 Haze 磨砂，让下面的海报颜色透上来（设计稿 2.2）。
 * 保留原来的 [frosted] 签名（默认 thin），其它页面不用改调用点。
 */
@Composable
fun Modifier.frosted(state: HazeState): Modifier = frosted(state, FrostLevel.Thin)

/** 指定档位的磨砂材质；不能实时模糊时退成同档不透明度的着色层，版式不变。 */
@Composable
fun Modifier.frosted(state: HazeState, level: FrostLevel): Modifier {
    val color = MaterialTheme.colorScheme.surfaceContainer
    return if (blurAvailable) {
        this.hazeBlur(HazeInput.Sources(state), style = frostStyle(level, color))
    } else {
        this.background(color.copy(alpha = level.fallbackAlpha))
    }
}

/**
 * 首页 Hero 上的顶栏：渐进模糊（设计稿 S03 haze-prog，顶部最强、向下渐弱到透明），
 * Hero 图不会被一条硬边切开；不能模糊时退成同档着色层的渐变遮罩。
 */
@Composable
fun Modifier.frostedTopProgressive(state: HazeState): Modifier = frostedTopProgressive(state, FrostLevel.Thin)

/** 指定档位的渐进磨砂（顶部最厚、向下淡出）。 */
@Composable
fun Modifier.frostedTopProgressive(state: HazeState, level: FrostLevel): Modifier {
    val color = MaterialTheme.colorScheme.surfaceContainer
    return if (blurAvailable) {
        this.hazeBlur(
            HazeInput.Sources(state),
            style = frostStyle(level, color).then { progressive(HazeProgressive.verticalGradient()) },
        )
    } else {
        this.background(Brush.verticalGradient(listOf(color.copy(alpha = level.fallbackAlpha), Color.Transparent)))
    }
}
