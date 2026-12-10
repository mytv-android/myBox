package com.github.mytv.box.ui.theme

import android.os.Build
import android.util.LruCache
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * v0.7「大气、通透」（设计稿 2.2）：界面从下往上三层。
 * 1. 氛围底 [AmbientBackdrop]：当前封面解码成 32 px 小图再放大铺满，越往下越沉进表面色；没有封面时是品牌色网格。
 * 2. 玻璃面板 [glass]：内容分组的着色层（44%），封面色从下面透上来。压在氛围底上时下面本来就是糊的，
 *    只画着色层、不占 Haze 的模糊名额；压在清晰大图上时用 [glassOver] 挂真正的 Haze。
 * 3. 浮层：顶栏、底栏、控件、面板，沿用 [frosted] 五档材质。
 * 电视保持不透明（客厅里大面积半透明看不清，低端盒子也画不动），这里的组件在电视上都退成实心色。
 */

/** v0.7 间距与尺寸：页边距 24 dp，分区之间至少 24 dp，列表行 60 dp 起，面板圆角 28 dp。 */
object Space {
    val Page = 24.dp
    val Section = 24.dp
    val RowMin = 60.dp
    val Panel = 28.dp
}

/** 玻璃面板、片源卡片、列表分组的统一圆角（Expressive 的大圆角）。 */
val PanelShape = RoundedCornerShape(Space.Panel)

/** 一级页面的大标题（M3 Expressive Large flexible top app bar，黑体 700 / 34 sp）。 */
val LargeTitleStyle = TextStyle(
    fontFamily = AppSansFont, fontWeight = FontWeight.Bold,
    fontSize = 34.sp, lineHeight = 42.sp, letterSpacing = (-0.5).sp,
)

/** 大标题下的副标题（15 sp）。 */
val PageSubtitleStyle = TextStyle(fontFamily = AppSansFont, fontSize = 15.sp, lineHeight = 22.sp)

/** 分区标题（「继续观看」「本周播出」，黑体 700 / 21 sp）。 */
val SectionTitleStyle = TextStyle(
    fontFamily = AppSansFont, fontWeight = FontWeight.Bold,
    fontSize = 21.sp, lineHeight = 28.sp, letterSpacing = (-0.2).sp,
)

/** 详情与 Hero 的大片名（宋体 900 / 46 sp），压在大图与氛围底的交界处，白字带一层柔和投影。 */
val FilmTitleXlStyle = TextStyle(
    fontFamily = FilmTitleFont, fontWeight = FontWeight.Black,
    fontSize = 46.sp, lineHeight = 50.sp, letterSpacing = 0.9.sp,
    color = Color.White,
    shadow = Shadow(color = Color.Black.copy(alpha = .35f), offset = Offset(0f, 2f), blurRadius = 24f),
)

/** 页面是否铺在氛围底上：玻璃面板据此只画着色层，不再申请模糊。 */
val LocalOnAmbient = staticCompositionLocalOf { false }

/** 氛围底的压暗方式：默认越往下越沉；deep 给详情这类下半屏全是内容的页面；even 是均匀压暗（折叠屏、浅色海报）。 */
enum class AmbientShade { Normal, Deep, Even }

/** 实时模糊可用：Android 12 起、且外观里的「模糊材质」打开。 */
private val blurAvailable: Boolean
    @Composable get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && LocalBlurEnabled.current

/** 小图缓存：同一张封面在详情、我的、首页之间来回切时不再解码。 */
private val ambientCache = LruCache<String, ImageBitmap>(24)

/** 饱和度 ×1.7、亮度 ×0.92：小图放大后颜色会发灰，先把色彩提起来（对应设计稿 `.amb` 的 saturate / brightness）。 */
private val AmbientFilter: ColorFilter = ColorFilter.colorMatrix(
    ColorMatrix().apply {
        setToSaturation(1.7f)
        timesAssign(ColorMatrix().apply { setToScale(.92f, .92f, .92f, 1f) })
    },
)

/**
 * 氛围底（设计稿 2.2 ①）：[image] 是封面地址，空的时候画品牌色网格 [BrandMesh]。
 * 缩放本身就是模糊，不依赖 RenderEffect，所有 Android 版本效果一致；Android 12 起再补一层静态模糊把像素边磨平，
 * 这一层只在换封面时重画，滚动时不参与。换封面时 600 ms 交叉淡入。电视上直接是不透明表面色。
 */
@Composable
fun AmbientBackdrop(image: String?, modifier: Modifier = Modifier, shade: AmbientShade = AmbientShade.Normal) {
    val surface = MaterialTheme.colorScheme.surface
    if (LocalIsTv.current) {
        Box(modifier.fillMaxSize().background(surface))
        return
    }
    val bitmap = rememberAmbientBitmap(image)
    Box(modifier.fillMaxSize().background(surface)) {
        Crossfade(bitmap, animationSpec = tween(600), label = "ambient") { bmp ->
            if (bmp == null) {
                BrandMesh(Modifier.fillMaxSize())
            } else {
                Box(Modifier.fillMaxSize()) {
                    Image(
                        bmp, contentDescription = null,
                        contentScale = ContentScale.Crop, filterQuality = FilterQuality.Low, colorFilter = AmbientFilter,
                        modifier = Modifier.fillMaxSize()
                            .graphicsLayer { scaleX = 1.15f; scaleY = 1.15f }
                            .then(if (blurAvailable) Modifier.blur(40.dp, BlurredEdgeTreatment.Unbounded) else Modifier),
                    )
                    Box(Modifier.fillMaxSize().background(shadeBrush(shade, surface)))
                }
            }
        }
    }
}

private fun shadeBrush(shade: AmbientShade, surface: Color): Brush = when (shade) {
    AmbientShade.Normal -> Brush.verticalGradient(
        0f to surface.copy(alpha = .18f), .34f to surface.copy(alpha = .46f),
        .64f to surface.copy(alpha = .74f), 1f to surface.copy(alpha = .90f),
    )
    AmbientShade.Deep -> Brush.verticalGradient(
        0f to surface.copy(alpha = .30f), .40f to surface.copy(alpha = .62f),
        .72f to surface.copy(alpha = .88f), 1f to surface,
    )
    AmbientShade.Even -> SolidColor(surface.copy(alpha = .58f))
}

/** 封面 → 32 px 小图。加载期间保留上一张，换图时不闪回品牌网格。 */
@Composable
private fun rememberAmbientBitmap(image: String?): ImageBitmap? {
    val context = LocalContext.current
    var bitmap by remember { mutableStateOf(image?.takeIf(String::isNotBlank)?.let(ambientCache::get)) }
    LaunchedEffect(image) {
        if (image.isNullOrBlank()) {
            bitmap = null
            return@LaunchedEffect
        }
        ambientCache.get(image)?.let { bitmap = it; return@LaunchedEffect }
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(context).data(image).size(32).allowHardware(false).build()
                (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()?.asImageBitmap()
            }.getOrNull()
        }
        if (loaded != null) {
            ambientCache.put(image, loaded)
            bitmap = loaded
        }
    }
    return bitmap
}

/**
 * 品牌色网格（设计稿 `.amb.brand`）：设置、源中心这类没有封面的工具页用它当幕布。
 * 主色在左上、第三色在右上、第二色在中部，都随当前主题色变化。
 */
@Composable
fun BrandMesh(modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Box(
        modifier.background(c.surface).drawBehind {
            val r = (size.width * .6f + size.height * .36f) / 2f
            fun blob(color: Color, alpha: Float, x: Float, y: Float, scale: Float) = drawRect(
                Brush.radialGradient(
                    0f to color.copy(alpha = alpha), .72f to Color.Transparent,
                    center = Offset(size.width * x, size.height * y), radius = r * scale,
                ),
            )
            blob(c.primary, .42f, .14f, .08f, 1.2f)
            blob(c.tertiary, .34f, .96f, .22f, 1.05f)
            blob(c.secondary, .16f, .40f, .52f, 1.35f)
        },
    )
}

/** 玻璃的三档着色：thin 28%（导航轨、吸顶条），regular 44%（内容分组），thick 72%（压在杂乱内容上的面板）。 */
enum class GlassLevel(val alpha: Float) { Thin(.28f), Regular(.44f), Thick(.72f) }

/** 玻璃着色：surfaceContainerHigh 按档位透明；不能实时模糊时加厚到 72%；电视上是实心色。 */
@Composable
fun glassColor(level: GlassLevel = GlassLevel.Regular): Color {
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    if (LocalIsTv.current) return base
    return base.copy(alpha = if (blurAvailable) level.alpha else maxOf(level.alpha, GlassLevel.Thick.alpha))
}

/** 玻璃描边：深色主题是一圈 7% 的白色高光，浅色主题用更亮的白边勾出面板。 */
@Composable
private fun glassEdge(): Color {
    val dark = MaterialTheme.colorScheme.surface.luminance() < .5f
    return Color.White.copy(alpha = if (dark) .07f else .45f)
}

/**
 * 玻璃面板（设计稿 `.glass`）：片源卡片、列表分组、选集、设置分组都放在它上面。
 * 默认压在氛围底上，只画着色层，不申请模糊。
 */
@Composable
fun Modifier.glass(shape: Shape = PanelShape, level: GlassLevel = GlassLevel.Regular): Modifier {
    val color = glassColor(level)
    val edge = if (LocalIsTv.current) Color.Transparent else glassEdge()
    return this.clip(shape).background(color, shape).border(1.dp, edge, shape)
}

/** 主色玻璃（设计稿 `.glass.pri`）：选中的片源、当前线路这类需要强调的面板。 */
@Composable
fun Modifier.glassPrimary(shape: Shape = PanelShape): Modifier {
    val c = MaterialTheme.colorScheme
    val tv = LocalIsTv.current
    val color = if (tv) c.primaryContainer else c.primaryContainer.copy(alpha = if (blurAvailable) .5f else .8f)
    return this.clip(shape).background(color, shape).border(1.dp, if (tv) Color.Transparent else glassEdge(), shape)
}

/**
 * 压在清晰大图上的玻璃（详情大图上的按钮组、Hero 上的动作）：这里下面不是糊的，需要真正的 Haze 模糊；
 * [state] 是大图所在容器的 hazeSource。不能实时模糊时与 [glass] 一样退成加厚的着色层。
 */
@Composable
fun Modifier.glassOver(state: HazeState, shape: Shape = PanelShape, level: GlassLevel = GlassLevel.Regular): Modifier {
    if (!blurAvailable || LocalIsTv.current) return glass(shape, level)
    val frost = when (level) {
        GlassLevel.Thin -> FrostLevel.UltraThin
        GlassLevel.Regular -> FrostLevel.Thin
        GlassLevel.Thick -> FrostLevel.Regular
    }
    return this.clip(shape).frosted(state, frost).border(1.dp, glassEdge(), shape)
}

/**
 * 列表里一组连续的行拼成一张玻璃面板（设计稿 S14「按日期分组，每组一张玻璃面板」）：
 * 每行是一个 Lazy 项，首行带上圆角、末行带下圆角，中间直角，着色层连成一片。
 * 面板很长时也只组合看得见的行。
 */
@Composable
fun Modifier.glassSegment(index: Int, count: Int, level: GlassLevel = GlassLevel.Regular): Modifier {
    val r = Space.Panel
    val top = if (index == 0) r else 0.dp
    val bottom = if (index == count - 1) r else 0.dp
    val shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
    return this.clip(shape).background(glassColor(level), shape)
}

/**
 * 底部面板的厚玻璃色（设计稿 2.2 浮层：底部面板用 thick）。面板在独立窗口里，Haze 取不到下面的内容，
 * 没有模糊时，哪怕只留几个百分点的透明，下面的文字也会和面板里的字叠在一起，所以用实心的 surfaceContainer；
 * 「玻璃感」靠 32 dp 大圆角、36% 遮罩和描边。
 */
@Composable
fun sheetGlassColor(): Color = MaterialTheme.colorScheme.surfaceContainer
