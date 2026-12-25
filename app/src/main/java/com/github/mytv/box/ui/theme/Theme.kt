package com.github.mytv.box.ui.theme

import android.app.UiModeManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** 品牌种子色「丝绒红」：设计稿 BRAND_SEED，也是启动器图标的底色。 */
val BrandSeed = Color(0xFF9C2C2C)

/** 是否在电视上：界面密度、焦点样式、模糊策略都据此调整。「布局模式」手动选了电视时也为 true。 */
val LocalIsTv = staticCompositionLocalOf { false }

/** 模糊材质开关（设计稿 S18 外观）：关闭后所有 Haze 表面换成不透明的着色层。 */
val LocalBlurEnabled = staticCompositionLocalOf { true }

/** 减少动效：关掉形变和弹性动画，只保留淡入淡出（设计稿 2.7 / S18）。 */
val LocalReduceMotion = staticCompositionLocalOf { false }

/** 当前封面取出的种子色（还没看过片子时为 null）：外观设置里的色板预览用。它经常变，不能用 static（会重组整棵树）。 */
val LocalCoverSeed = compositionLocalOf<Color?> { null }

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

/** 决定整套配色的全部输入；[seed] 只在「封面取色」时有意义，其它来源固定成品牌色，不为用不上的种子色重算。 */
private data class SchemeKey(val source: ColorSource, val palette: PaletteChoice, val pureBlack: Boolean, val dark: Boolean, val seed: Color)

/** 正在用的配色。[applied] 是它对应的输入；过渡到一半被打断时是 null，下次一定重新走完。 */
private class SchemeHolder(key: SchemeKey, scheme: ColorScheme) {
    var applied: SchemeKey? = key
    var scheme by mutableStateOf(scheme)
}

/**
 * 当前配色。M3 的配色是 static CompositionLocal，每换一次实例整棵界面树都要重组一遍（中端机上几十毫秒），
 * 所以过渡不逐帧插值：
 * - 封面种子色变了：等手停下来（[UserInput.awaitQuiet]）再换，后台线程算好，中间只垫一档过渡色；
 * - 用户在设置里改外观、系统切深浅色：不等，立即换（深浅色互换不垫过渡色）；
 * - 电视与减少动效（[direct]）：一次换到位。
 */
@Composable
private fun rememberColorScheme(context: Context, settings: AppSettings, dark: Boolean, seed: Color, direct: Boolean): ColorScheme {
    val key = SchemeKey(
        settings.colorSource, settings.palette, settings.pureBlack, dark,
        if (settings.colorSource == ColorSource.Cover) seed else BrandSeed,
    )
    val holder = remember(context) { SchemeHolder(key, appColorScheme(context, settings, dark, seed)) }
    LaunchedEffect(holder, key) {
        val applied = holder.applied
        if (applied == key) return@LaunchedEffect
        if (applied?.copy(seed = key.seed) == key) UserInput.awaitQuiet(SeedQuietMs)
        val target = withContext(Dispatchers.Default) { appColorScheme(context, settings, dark, seed) }
        holder.applied = null
        // 深浅色互换时中间色是一片灰底灰字，不垫过渡
        if (!direct && applied?.dark == dark) {
            holder.scheme = lerpColorScheme(holder.scheme, target, .5f)
            delay(SeedStepMs)
        }
        holder.scheme = target
        holder.applied = key
    }
    return holder.scheme
}

/** 换封面种子色之前要求的安静时间：一次甩动滚动、连续按方向键都不会被打断。 */
private const val SeedQuietMs = 800L

/** 过渡色停留的时间：给它那次重组留够空闲，下一次换色不会叠在同一帧。 */
private const val SeedStepMs = 120L

/** 两套配色之间按 [t] 插值。 */
internal fun lerpColorScheme(from: ColorScheme, to: ColorScheme, t: Float): ColorScheme =
    to.copy(
        primary = lerp(from.primary, to.primary, t),
        onPrimary = lerp(from.onPrimary, to.onPrimary, t),
        primaryContainer = lerp(from.primaryContainer, to.primaryContainer, t),
        onPrimaryContainer = lerp(from.onPrimaryContainer, to.onPrimaryContainer, t),
        inversePrimary = lerp(from.inversePrimary, to.inversePrimary, t),
        secondary = lerp(from.secondary, to.secondary, t),
        onSecondary = lerp(from.onSecondary, to.onSecondary, t),
        secondaryContainer = lerp(from.secondaryContainer, to.secondaryContainer, t),
        onSecondaryContainer = lerp(from.onSecondaryContainer, to.onSecondaryContainer, t),
        tertiary = lerp(from.tertiary, to.tertiary, t),
        onTertiary = lerp(from.onTertiary, to.onTertiary, t),
        tertiaryContainer = lerp(from.tertiaryContainer, to.tertiaryContainer, t),
        onTertiaryContainer = lerp(from.onTertiaryContainer, to.onTertiaryContainer, t),
        background = lerp(from.background, to.background, t),
        onBackground = lerp(from.onBackground, to.onBackground, t),
        surface = lerp(from.surface, to.surface, t),
        onSurface = lerp(from.onSurface, to.onSurface, t),
        surfaceVariant = lerp(from.surfaceVariant, to.surfaceVariant, t),
        onSurfaceVariant = lerp(from.onSurfaceVariant, to.onSurfaceVariant, t),
        surfaceTint = lerp(from.surfaceTint, to.surfaceTint, t),
        inverseSurface = lerp(from.inverseSurface, to.inverseSurface, t),
        inverseOnSurface = lerp(from.inverseOnSurface, to.inverseOnSurface, t),
        error = lerp(from.error, to.error, t),
        onError = lerp(from.onError, to.onError, t),
        errorContainer = lerp(from.errorContainer, to.errorContainer, t),
        onErrorContainer = lerp(from.onErrorContainer, to.onErrorContainer, t),
        outline = lerp(from.outline, to.outline, t),
        outlineVariant = lerp(from.outlineVariant, to.outlineVariant, t),
        scrim = lerp(from.scrim, to.scrim, t),
        surfaceBright = lerp(from.surfaceBright, to.surfaceBright, t),
        surfaceDim = lerp(from.surfaceDim, to.surfaceDim, t),
        surfaceContainer = lerp(from.surfaceContainer, to.surfaceContainer, t),
        surfaceContainerHigh = lerp(from.surfaceContainerHigh, to.surfaceContainerHigh, t),
        surfaceContainerHighest = lerp(from.surfaceContainerHighest, to.surfaceContainerHighest, t),
        surfaceContainerLow = lerp(from.surfaceContainerLow, to.surfaceContainerLow, t),
        surfaceContainerLowest = lerp(from.surfaceContainerLowest, to.surfaceContainerLowest, t),
        primaryFixed = lerp(from.primaryFixed, to.primaryFixed, t),
        primaryFixedDim = lerp(from.primaryFixedDim, to.primaryFixedDim, t),
        onPrimaryFixed = lerp(from.onPrimaryFixed, to.onPrimaryFixed, t),
        onPrimaryFixedVariant = lerp(from.onPrimaryFixedVariant, to.onPrimaryFixedVariant, t),
        secondaryFixed = lerp(from.secondaryFixed, to.secondaryFixed, t),
        secondaryFixedDim = lerp(from.secondaryFixedDim, to.secondaryFixedDim, t),
        onSecondaryFixed = lerp(from.onSecondaryFixed, to.onSecondaryFixed, t),
        onSecondaryFixedVariant = lerp(from.onSecondaryFixedVariant, to.onSecondaryFixedVariant, t),
        tertiaryFixed = lerp(from.tertiaryFixed, to.tertiaryFixed, t),
        tertiaryFixedDim = lerp(from.tertiaryFixedDim, to.tertiaryFixedDim, t),
        onTertiaryFixed = lerp(from.onTertiaryFixed, to.onTertiaryFixed, t),
        onTertiaryFixedVariant = lerp(from.onTertiaryFixedVariant, to.onTertiaryFixedVariant, t),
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
 * 界面大小通过放大 / 缩小 density 实现：dp 和 sp 一起缩放；电视上再把字号整体放大 1.25 倍。
 */
@Composable
fun MyBoxTheme(settings: AppSettings, coverSeed: Color? = null, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val tv = isTvLayout(context, settings.layoutMode)
    val dark = useDarkTheme(settings, tv, isSystemInDarkTheme())
    val seed = coverSeed ?: settings.coverSeed?.let { Color(it) } ?: BrandSeed
    val scheme = rememberColorScheme(context, settings, dark, seed, direct = tv || settings.reduceMotion)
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
