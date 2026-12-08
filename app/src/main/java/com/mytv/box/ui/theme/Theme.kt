package com.mytv.box.ui.theme

import android.app.UiModeManager
import android.content.Context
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
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.material3.dynamicColorScheme
import com.mytv.box.data.AppSettings
import com.mytv.box.data.PaletteChoice
import com.mytv.box.data.ThemeMode

/** 品牌种子色「丝绒红」：设计稿 BRAND_SEED，也是启动器图标的底色。 */
val BrandSeed = Color(0xFF9C2C2C)

/** 是否在电视上：界面密度、焦点样式、模糊策略都据此调整。 */
val LocalIsTv = staticCompositionLocalOf { false }

private fun PaletteChoice.style() = when (this) {
    PaletteChoice.TonalSpot -> PaletteStyle.TonalSpot
    PaletteChoice.Vibrant -> PaletteStyle.Vibrant
    PaletteChoice.Expressive -> PaletteStyle.Expressive
    PaletteChoice.Fidelity -> PaletteStyle.Fidelity
}

/** 外观设置 → 深浅色。电视一律深色：客厅里大面积浅色太刺眼（设计稿 S15）。 */
fun useDarkTheme(settings: AppSettings, tv: Boolean, systemDark: Boolean): Boolean = tv || when (settings.themeMode) {
    ThemeMode.System -> systemDark
    ThemeMode.Light -> false
    ThemeMode.Dark -> true
}

/** 种子色 → 配色。不是 Composable：启动屏（[appColorScheme]）与 Compose 主题共用这一份逻辑。 */
fun seedColorScheme(seed: Color, dark: Boolean, palette: PaletteChoice): ColorScheme = dynamicColorScheme(
    seedColor = seed,
    isDark = dark,
    isAmoled = false,
    style = palette.style(),
    specVersion = ColorSpec.SpecVersion.SPEC_2025,
)

/** 外观设置 → 配色：系统取色（Android 12+）或品牌种子色。 */
fun appColorScheme(context: Context, settings: AppSettings, dark: Boolean, seed: Color = BrandSeed): ColorScheme =
    if (settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        seedColorScheme(seed, dark, settings.palette)
    }

/** 不在 Compose 里时（启动屏接管窗口背景）按当前配置算深浅色，与 [MyBoxTheme] 的结果一致。 */
fun Context.useDarkTheme(settings: AppSettings): Boolean = useDarkTheme(
    settings,
    tv = isTelevision(),
    systemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES,
)

@Composable
fun MyBoxTheme(settings: AppSettings, seed: Color = BrandSeed, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val tv = context.isTelevision()
    val dark = useDarkTheme(settings, tv, isSystemInDarkTheme())
    val scheme = remember(context, settings.dynamicColor, settings.palette, dark, seed) {
        appColorScheme(context, settings, dark, seed)
    }
    CompositionLocalProvider(LocalIsTv provides tv) {
        MaterialExpressiveTheme(
            colorScheme = scheme,
            motionScheme = MotionScheme.expressive(),
            content = content,
        )
    }
}

fun Context.isTelevision(): Boolean {
    val ui = getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    return ui?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
        packageManager.hasSystemFeature("android.software.leanback")
}
