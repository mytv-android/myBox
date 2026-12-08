package com.mytv.box.ui.theme

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.material3.rememberDynamicColorScheme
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

@Composable
fun MyBoxTheme(settings: AppSettings, seed: Color = BrandSeed, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val tv = context.isTelevision()
    // 电视一律深色：客厅里大面积浅色太刺眼（设计稿 S15）
    val dark = tv || when (settings.themeMode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val scheme = if (settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        rememberDynamicColorScheme(
            seedColor = seed,
            isDark = dark,
            isAmoled = false,
            style = settings.palette.style(),
            specVersion = ColorSpec.SpecVersion.SPEC_2025,
        )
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
