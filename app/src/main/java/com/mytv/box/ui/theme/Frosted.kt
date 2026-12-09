package com.mytv.box.ui.theme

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
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.blur.materials.HazeMaterials

/**
 * 浮在内容上的层（顶栏、标签栏）用 Haze 磨砂，让下面的海报颜色透上来（设计稿 2.2）。
 * 实时模糊依赖 RenderEffect，只在 Android 12 起、且「模糊材质」打开时生效（电视默认关闭，设计稿 S18）；
 * 其余情况换成几乎不透明的着色层，版式不变。
 */
@Composable
fun Modifier.frosted(state: HazeState): Modifier {
    val color = MaterialTheme.colorScheme.surface
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && LocalBlurEnabled.current) {
        this.hazeBlur(HazeInput.Sources(state), style = HazeMaterials.thin(color))
    } else {
        this.background(color.copy(alpha = 0.97f))
    }
}

/**
 * 首页 Hero 上的顶栏：渐进模糊（设计稿 S03 haze-prog，顶部最强、向下渐弱到透明），
 * Hero 图不会被一条硬边切开；不能模糊时退成 70% 表面色渐变遮罩。
 */
@Composable
fun Modifier.frostedTopProgressive(state: HazeState): Modifier {
    val color = MaterialTheme.colorScheme.surface
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && LocalBlurEnabled.current) {
        this.hazeBlur(
            HazeInput.Sources(state),
            style = HazeMaterials.thin(color).then { progressive(HazeProgressive.verticalGradient()) },
        )
    } else {
        this.background(Brush.verticalGradient(listOf(color.copy(alpha = 0.7f), Color.Transparent)))
    }
}
