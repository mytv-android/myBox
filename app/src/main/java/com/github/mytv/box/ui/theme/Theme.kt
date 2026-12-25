package com.github.mytv.box.ui.theme

import android.app.UiModeManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import androidx.collection.LruCache
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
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
import kotlinx.coroutines.Dispatchers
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
fun seedColorScheme(seed: Color, dark: Boolean, palette: PaletteChoice, pureBlack: Boolean = false): ColorScheme {
    val key = SeedKey(seed, dark, palette, pureBlack && dark)
    return seedSchemes[key] ?: dynamicColorScheme(
        seedColor = seed,
        isDark = dark,
        isAmoled = key.amoled,
        style = palette.style(),
        specVersion = ColorSpec.SpecVersion.SPEC_2025,
    ).also { seedSchemes.put(key, it) }
}

private data class SeedKey(val seed: Color, val dark: Boolean, val palette: PaletteChoice, val amoled: Boolean)

/** 算过的配色。算一套要几十毫秒 CPU，而首页大图就那几张，每 6 秒轮一张、来回地换；启动时窗口底色和界面也各要一次。 */
private val seedSchemes = LruCache<SeedKey, ColorScheme>(24)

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

/** 正在用的配色，[applied] 是它对应的输入。 */
private class SchemeHolder(key: SchemeKey, scheme: ColorScheme) {
    var applied: SchemeKey = key
    var scheme by mutableStateOf(scheme)
}

/**
 * 当前配色。M3 的配色是 static CompositionLocal，每换一次实例整棵界面树都要重组一遍（中端机上几十毫秒），
 * 所以一次换到位，不逐帧插值，也不垫过渡色；首页的内容行再各自错开几帧（[ThemedBlock]），看上去是从上到下换过去的。
 * - 封面种子色变了：等手停下来（[UserInput.awaitQuiet]）再换，后台线程算好；
 * - 用户在设置里改外观、系统切深浅色：不等，立即换。
 */
@Composable
private fun rememberColorScheme(context: Context, settings: AppSettings, dark: Boolean, seed: Color): ColorScheme {
    val key = SchemeKey(
        settings.colorSource, settings.palette, settings.pureBlack, dark,
        if (settings.colorSource == ColorSource.Cover) seed else BrandSeed,
    )
    val holder = remember(context) { SchemeHolder(key, appColorScheme(context, settings, dark, seed)) }
    LaunchedEffect(holder, key) {
        if (holder.applied == key) return@LaunchedEffect
        val seedOnly = holder.applied.copy(seed = key.seed) == key
        if (seedOnly) UserInput.awaitQuiet(SeedQuietMs)
        val target = withContext(Dispatchers.Default) { appColorScheme(context, settings, dark, seed) }
        RecolorQueue.yielding = seedOnly
        holder.scheme = target
        holder.applied = key
    }
    return holder.scheme
}

/** 换封面种子色之前要求的安静时间：一次甩动滚动、连续按方向键都不会被打断。 */
private const val SeedQuietMs = 800L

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
    val scheme = rememberColorScheme(context, settings, dark, seed)
    val base = LocalDensity.current
    val density = remember(base, settings.uiScale, tv) {
        // 电视以 960 × 540 dp 为画布，正文不小于 16 dp：sp 额外 ×1.25，用户 uiScale 仍然叠加。
        Density(base.density * settings.uiScale.factor, base.fontScale * if (tv) 1.25f else 1f)
    }
    // 默认值每读一次都要跨进程问系统是不是电视（Android 11 之前没有缓存），而每个横排、每次焦点滚动都要读：只读一次，给所有人用
    val bringIntoView = remember { arrayOfNulls<BringIntoViewSpec>(1) }
    CompositionLocalProvider(
        LocalBringIntoViewSpec provides (bringIntoView[0] ?: LocalBringIntoViewSpec.current.also { bringIntoView[0] = it }),
        LocalWindowSurface provides rememberUpdatedState(scheme.surface),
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

/** 是不是电视。设备类型不会变，只问系统一次：两次跨进程调用要几毫秒，而主题每次重组都要用它。 */
fun Context.isTelevision(): Boolean = television ?: run {
    val ui = getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    ui?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
        packageManager.hasSystemFeature("android.software.leanback")
}.also { television = it }

@Volatile private var television: Boolean? = null
