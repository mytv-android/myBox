package com.mytv.box.ui.theme

import android.app.UiModeManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.material3.dynamicColorScheme
import com.mytv.box.data.AppSettings
import com.mytv.box.data.ColorSource
import com.mytv.box.data.LayoutMode
import com.mytv.box.data.PaletteChoice
import com.mytv.box.data.ThemeMode

/** 品牌种子色「丝绒红」：设计稿 BRAND_SEED，也是启动器图标的底色。 */
val BrandSeed = Color(0xFF9C2C2C)

/** 是否在电视上：界面密度、焦点样式、模糊策略都据此调整。「布局模式」手动选了电视时也为 true。 */
val LocalIsTv = staticCompositionLocalOf { false }

/** 模糊材质开关（设计稿 S18 外观）：关闭后所有 Haze 表面换成不透明的着色层。 */
val LocalBlurEnabled = staticCompositionLocalOf { true }

/** 减少动效：关掉形变和弹性动画，只保留淡入淡出（设计稿 2.7 / S18）。 */
val LocalReduceMotion = staticCompositionLocalOf { false }

/** 当前封面取出的种子色（还没看过片子时为 null）：外观设置里的色板预览用。 */
val LocalCoverSeed = staticCompositionLocalOf<Color?> { null }

private fun PaletteChoice.style() = when (this) {
    PaletteChoice.Content -> PaletteStyle.Content
    PaletteChoice.TonalSpot -> PaletteStyle.TonalSpot
    PaletteChoice.Vibrant -> PaletteStyle.Vibrant
    PaletteChoice.Expressive -> PaletteStyle.Expressive
}

/** 外观设置 → 深浅色。电视一律深色：客厅里大面积浅色太刺眼（设计稿 S15）。 */
fun useDarkTheme(settings: AppSettings, tv: Boolean, systemDark: Boolean): Boolean = tv || when (settings.themeMode) {
    ThemeMode.System -> systemDark
    ThemeMode.Light -> false
    ThemeMode.Dark -> true
}

/** 种子色 → 配色。不是 Composable：启动屏（[appColorScheme]）与 Compose 主题共用这一份逻辑。 */
fun seedColorScheme(seed: Color, dark: Boolean, palette: PaletteChoice, pureBlack: Boolean = false): ColorScheme = dynamicColorScheme(
    seedColor = seed,
    isDark = dark,
    isAmoled = pureBlack && dark,
    style = palette.style(),
    specVersion = ColorSpec.SpecVersion.SPEC_2025,
)

/** 系统取色是否可用（Android 12 起）。 */
val systemColorAvailable: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/** 外观设置 → 配色：系统取色（Android 12+）、封面取色（[seed]，默认是记住的最近封面色）或品牌色。 */
fun appColorScheme(
    context: Context,
    settings: AppSettings,
    dark: Boolean,
    seed: Color = settings.coverSeed?.let { Color(it) } ?: BrandSeed,
): ColorScheme =
    if (settings.colorSource == ColorSource.System && systemColorAvailable) {
        val scheme = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        if (settings.pureBlack && dark) scheme.pureBlack() else scheme
    } else {
        val s = if (settings.colorSource == ColorSource.Cover) seed else BrandSeed
        seedColorScheme(s, dark, settings.palette, settings.pureBlack)
    }

private fun ColorScheme.pureBlack(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0B0B0B),
    surfaceDim = Color.Black,
)

/** 布局模式 → 是否按电视排版。 */
fun isTvLayout(context: Context, mode: LayoutMode): Boolean = when (mode) {
    LayoutMode.Auto -> context.isTelevision()
    LayoutMode.Tv -> true
    LayoutMode.Phone, LayoutMode.Tablet -> false
}

/** 布局模式 → 窗口方向。手动选择时锁定方向；播放页临时改方向后恢复到这里（[LayoutOrientation]）。 */
fun orientationFor(mode: LayoutMode): Int = when (mode) {
    LayoutMode.Auto -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    LayoutMode.Phone -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
    LayoutMode.Tablet, LayoutMode.Tv -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
}

/** 当前布局模式要求的基础方向：播放页离开时恢复到它，而不是一律恢复成「不限」。 */
object LayoutOrientation {
    @Volatile var base: Int = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
}

/** 不在 Compose 里时（启动屏接管窗口背景）按当前配置算深浅色，与 [MyBoxTheme] 的结果一致。 */
fun Context.useDarkTheme(settings: AppSettings): Boolean = useDarkTheme(
    settings,
    tv = isTvLayout(this, settings.layoutMode),
    systemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES,
)

/**
 * 应用主题。[coverSeed] 是正在看的影片封面取出的颜色（主题色来源选「封面取色」时用；还没看过片子时用品牌色）。
 * 界面大小通过放大 / 缩小 density 实现：dp 和 sp 一起缩放。
 */
@Composable
fun MyBoxTheme(settings: AppSettings, coverSeed: Color? = null, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val tv = isTvLayout(context, settings.layoutMode)
    val dark = useDarkTheme(settings, tv, isSystemInDarkTheme())
    val seed = coverSeed ?: settings.coverSeed?.let { Color(it) } ?: BrandSeed
    val scheme = remember(context, settings.colorSource, settings.palette, settings.pureBlack, dark, seed) {
        appColorScheme(context, settings, dark, seed)
    }
    val base = LocalDensity.current
    val density = remember(base, settings.uiScale) {
        Density(base.density * settings.uiScale.factor, base.fontScale)
    }
    CompositionLocalProvider(
        LocalIsTv provides tv,
        LocalBlurEnabled provides settings.blurEnabled(tv),
        LocalReduceMotion provides settings.reduceMotion,
        LocalCoverSeed provides (coverSeed ?: settings.coverSeed?.let { Color(it) }),
        LocalDensity provides density,
    ) {
        MaterialExpressiveTheme(
            colorScheme = scheme,
            motionScheme = if (settings.reduceMotion) MotionScheme.standard() else MotionScheme.expressive(),
            content = content,
        )
    }
}

fun Context.isTelevision(): Boolean {
    val ui = getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    return ui?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
        packageManager.hasSystemFeature("android.software.leanback")
}
