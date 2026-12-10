package com.github.mytv.box.ui.theme

import android.app.UiModeManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.material3.dynamicColorScheme
import com.github.mytv.box.R
import com.github.mytv.box.data.AppSettings
import com.github.mytv.box.data.ColorSource
import com.github.mytv.box.data.LayoutMode
import com.github.mytv.box.data.PaletteChoice
import com.github.mytv.box.data.ThemeMode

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

/**
 * 片名 / Hero 标题的宋体（设计稿 2.4：思源宋体 Heavy）。思源宋体未随包分发，
 * 这里用系统 Serif（思源宋体的字形气质最接近），只出现在片名、Hero 标题与人物首字上。
 */
val FilmTitleFont: FontFamily = FontFamily.Serif

/**
 * 正文无衬线字体：Roboto Flex（可变字重，OFL-1.1，下载自 google/fonts 的 ofl/robotoflex）。
 * 中文不在字体覆盖范围内，Android 会自动回退到系统中文黑体（PingFang / HarmonyOS Sans / MiSans 等）。
 */
val AppSansFont: FontFamily = FontFamily(
    Font(R.font.roboto_flex, FontWeight.Thin),
    Font(R.font.roboto_flex, FontWeight.ExtraLight),
    Font(R.font.roboto_flex, FontWeight.Light),
    Font(R.font.roboto_flex, FontWeight.Normal),
    Font(R.font.roboto_flex, FontWeight.Medium),
    Font(R.font.roboto_flex, FontWeight.SemiBold),
    Font(R.font.roboto_flex, FontWeight.Bold),
    Font(R.font.roboto_flex, FontWeight.ExtraBold),
    Font(R.font.roboto_flex, FontWeight.Black),
)

/**
 * 应用排版：display 三档是片名（宋体），title / headline / body / label 全部走 [AppSansFont]。
 * 电视上的 1.25 倍放大在 [MyBoxTheme] 里通过 fontScale 完成，不在这里写死字号。
 */
val AppTypography: Typography = Typography().let { base ->
    base.copy(
        displayLarge = base.displayLarge.copy(fontFamily = FilmTitleFont, fontWeight = FontWeight.Black),
        displayMedium = base.displayMedium.copy(fontFamily = FilmTitleFont, fontWeight = FontWeight.Black),
        displaySmall = base.displaySmall.copy(fontFamily = FilmTitleFont, fontWeight = FontWeight.Black),
        headlineLarge = base.headlineLarge.copy(fontFamily = AppSansFont),
        headlineMedium = base.headlineMedium.copy(fontFamily = AppSansFont),
        headlineSmall = base.headlineSmall.copy(fontFamily = AppSansFont),
        titleLarge = base.titleLarge.copy(fontFamily = AppSansFont),
        titleMedium = base.titleMedium.copy(fontFamily = AppSansFont),
        titleSmall = base.titleSmall.copy(fontFamily = AppSansFont),
        bodyLarge = base.bodyLarge.copy(fontFamily = AppSansFont),
        bodyMedium = base.bodyMedium.copy(fontFamily = AppSansFont),
        bodySmall = base.bodySmall.copy(fontFamily = AppSansFont),
        labelLarge = base.labelLarge.copy(fontFamily = AppSansFont),
        labelMedium = base.labelMedium.copy(fontFamily = AppSansFont),
        labelSmall = base.labelSmall.copy(fontFamily = AppSansFont),
    )
}

/** 数字与时间码：等宽数字（tabular-nums），播放进度与时长跳动时不左右晃（设计稿 2.4）。 */
val NumberTextStyle: TextStyle = TextStyle(fontFamily = AppSansFont, fontFeatureSettings = "tnum")

/** 给任意文字样式补上等宽数字，例如 `MaterialTheme.typography.titleSmall.tabularNumbers()`。 */
fun TextStyle.tabularNumbers(): TextStyle = copy(fontFeatureSettings = "tnum")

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

/** 单个颜色角色按同一套动画过渡；所有角色共用一个 spec，整个方案才会同步收敛。 */
@Composable
private fun animateRole(target: Color, spec: AnimationSpec<Color>, label: String): Color =
    animateColorAsState(targetValue = target, animationSpec = spec, label = label).value

/**
 * 种子色变化时插值整套 ColorScheme（设计稿 2.1：低刚度弹簧约 500 ms，不出现硬切）。
 * 减少动效时改为 150 ms 淡变；其它情况（首帧）[animateColorAsState] 直接取目标色，不做动画。
 */
@Composable
fun animateColorScheme(target: ColorScheme, reduceMotion: Boolean = LocalReduceMotion.current): ColorScheme {
    // StiffnessLow（200）配无回弹阻尼，视觉上约 500 ms 收敛；颜色类效果不过冲（设计稿 2.5）。
    val spec: AnimationSpec<Color> =
        if (reduceMotion) {
            tween(durationMillis = 150)
        } else {
            spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessLow,
            )
        }
    return target.copy(
        primary = animateRole(target.primary, spec, "primary"),
        onPrimary = animateRole(target.onPrimary, spec, "onPrimary"),
        primaryContainer = animateRole(target.primaryContainer, spec, "primaryContainer"),
        onPrimaryContainer = animateRole(target.onPrimaryContainer, spec, "onPrimaryContainer"),
        inversePrimary = animateRole(target.inversePrimary, spec, "inversePrimary"),
        secondary = animateRole(target.secondary, spec, "secondary"),
        onSecondary = animateRole(target.onSecondary, spec, "onSecondary"),
        secondaryContainer = animateRole(target.secondaryContainer, spec, "secondaryContainer"),
        onSecondaryContainer = animateRole(target.onSecondaryContainer, spec, "onSecondaryContainer"),
        tertiary = animateRole(target.tertiary, spec, "tertiary"),
        onTertiary = animateRole(target.onTertiary, spec, "onTertiary"),
        tertiaryContainer = animateRole(target.tertiaryContainer, spec, "tertiaryContainer"),
        onTertiaryContainer = animateRole(target.onTertiaryContainer, spec, "onTertiaryContainer"),
        background = animateRole(target.background, spec, "background"),
        onBackground = animateRole(target.onBackground, spec, "onBackground"),
        surface = animateRole(target.surface, spec, "surface"),
        onSurface = animateRole(target.onSurface, spec, "onSurface"),
        surfaceVariant = animateRole(target.surfaceVariant, spec, "surfaceVariant"),
        onSurfaceVariant = animateRole(target.onSurfaceVariant, spec, "onSurfaceVariant"),
        surfaceTint = animateRole(target.surfaceTint, spec, "surfaceTint"),
        inverseSurface = animateRole(target.inverseSurface, spec, "inverseSurface"),
        inverseOnSurface = animateRole(target.inverseOnSurface, spec, "inverseOnSurface"),
        error = animateRole(target.error, spec, "error"),
        onError = animateRole(target.onError, spec, "onError"),
        errorContainer = animateRole(target.errorContainer, spec, "errorContainer"),
        onErrorContainer = animateRole(target.onErrorContainer, spec, "onErrorContainer"),
        outline = animateRole(target.outline, spec, "outline"),
        outlineVariant = animateRole(target.outlineVariant, spec, "outlineVariant"),
        scrim = animateRole(target.scrim, spec, "scrim"),
        surfaceBright = animateRole(target.surfaceBright, spec, "surfaceBright"),
        surfaceDim = animateRole(target.surfaceDim, spec, "surfaceDim"),
        surfaceContainer = animateRole(target.surfaceContainer, spec, "surfaceContainer"),
        surfaceContainerHigh = animateRole(target.surfaceContainerHigh, spec, "surfaceContainerHigh"),
        surfaceContainerHighest = animateRole(target.surfaceContainerHighest, spec, "surfaceContainerHighest"),
        surfaceContainerLow = animateRole(target.surfaceContainerLow, spec, "surfaceContainerLow"),
        surfaceContainerLowest = animateRole(target.surfaceContainerLowest, spec, "surfaceContainerLowest"),
        primaryFixed = animateRole(target.primaryFixed, spec, "primaryFixed"),
        primaryFixedDim = animateRole(target.primaryFixedDim, spec, "primaryFixedDim"),
        onPrimaryFixed = animateRole(target.onPrimaryFixed, spec, "onPrimaryFixed"),
        onPrimaryFixedVariant = animateRole(target.onPrimaryFixedVariant, spec, "onPrimaryFixedVariant"),
        secondaryFixed = animateRole(target.secondaryFixed, spec, "secondaryFixed"),
        secondaryFixedDim = animateRole(target.secondaryFixedDim, spec, "secondaryFixedDim"),
        onSecondaryFixed = animateRole(target.onSecondaryFixed, spec, "onSecondaryFixed"),
        onSecondaryFixedVariant = animateRole(target.onSecondaryFixedVariant, spec, "onSecondaryFixedVariant"),
        tertiaryFixed = animateRole(target.tertiaryFixed, spec, "tertiaryFixed"),
        tertiaryFixedDim = animateRole(target.tertiaryFixedDim, spec, "tertiaryFixedDim"),
        onTertiaryFixed = animateRole(target.onTertiaryFixed, spec, "onTertiaryFixed"),
        onTertiaryFixedVariant = animateRole(target.onTertiaryFixedVariant, spec, "onTertiaryFixedVariant"),
    )
}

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
 * 界面大小通过放大 / 缩小 density 实现：dp 和 sp 一起缩放；电视上再把字号整体放大 1.25 倍。
 */
@Composable
fun MyBoxTheme(settings: AppSettings, coverSeed: Color? = null, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val tv = isTvLayout(context, settings.layoutMode)
    val dark = useDarkTheme(settings, tv, isSystemInDarkTheme())
    val seed = coverSeed ?: settings.coverSeed?.let { Color(it) } ?: BrandSeed
    val target = remember(context, settings.colorSource, settings.palette, settings.pureBlack, dark, seed) {
        appColorScheme(context, settings, dark, seed)
    }
    // 种子色（或深浅色、色板）变化时整套配色弹簧过渡；减少动效只剩 150 ms 淡变。
    val scheme = animateColorScheme(target, settings.reduceMotion)
    val base = LocalDensity.current
    val density = remember(base, settings.uiScale, tv) {
        // 电视以 960 × 540 dp 为画布，正文不小于 16 dp：sp 额外 ×1.25，用户 uiScale 仍然叠加。
        Density(base.density * settings.uiScale.factor, base.fontScale * if (tv) 1.25f else 1f)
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
            typography = AppTypography,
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
