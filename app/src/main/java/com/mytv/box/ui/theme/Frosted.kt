package com.mytv.box.ui.theme

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.blur.materials.HazeMaterials

/**
 * 浮在内容上的层（顶栏、标签栏）用 Haze 磨砂，让下面的海报颜色透上来（设计稿 2.2）。
 * 实时模糊依赖 RenderEffect，只在 Android 12 起、非电视设备上打开；其余情况换成几乎不透明的着色层，版式不变。
 */
@Composable
fun Modifier.frosted(state: HazeState): Modifier {
    val color = MaterialTheme.colorScheme.surface
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !LocalIsTv.current) {
        this.hazeBlur(HazeInput.Sources(state), style = HazeMaterials.thin(color))
    } else {
        this.background(color.copy(alpha = 0.97f))
    }
}
