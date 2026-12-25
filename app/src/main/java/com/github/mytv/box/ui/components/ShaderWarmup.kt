package com.github.mytv.box.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.graphics.Paint
import android.os.Build
import android.util.Base64
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.box.ui.theme.FilmTitleXlStyle
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.UserInput
import com.github.mytv.box.ui.theme.glass
import com.github.mytv.box.ui.vod.tvFocusLook
import kotlinx.coroutines.delay

/**
 * 着色器预热：装好或更新后第一次启动时，趁没人操作，把界面上用到的画法各画一遍。
 *
 * 显卡第一次遇到一种画法（圆角裁切的海报、带发光的焦点卡片、渐变压暗……）要现场编译着色器，每种 20–60 ms，画面就停在
 * 那里。编译结果系统会存进应用的 code_cache，下次启动直接用，但每次安装、更新都会清空，于是用户更新完头几下操作总是
 * 一顿一顿的。这里提前画好，编译的停顿就落在静止的画面上；中途有操作就让开，等手停下来再接着画。
 *
 * 样品画进一张离屏图层，再以 1/255 的不透明度贴到界面上：着色器照常编译，肉眼看不见。
 */
@Composable
internal fun ShaderWarmup(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val tv = LocalIsTv.current
    var step by remember { mutableIntStateOf(-1) }
    var samples by remember { mutableStateOf<List<Sample>>(emptyList()) }
    val colors by rememberUpdatedState(MaterialTheme.colorScheme)
    LaunchedEffect(tv) {
        val installedAt = installedAt(context) ?: return@LaunchedEffect
        val prefs = context.getSharedPreferences("shader_warmup", Context.MODE_PRIVATE)
        // 电视和手机界面的画法不一样，各预热一次
        val key = if (tv) "tv" else "touch"
        if (prefs.getLong(key, 0) == installedAt) return@LaunchedEffect
        delay(StartDelayMs)
        samples = samplesOf(colors, tv)
        for (i in samples.indices step PerStep) {
            step = -1 // 等待时不留样品：看不见，但带投影的控件会挡住下面的点按
            UserInput.awaitQuiet(QuietMs)
            step = i
            repeat(2) { withFrameNanos {} }
        }
        withFrameNanos {}
        step = -1
        samples = emptyList()
        delay(SaveDelayMs) // 系统隔几秒才把编译结果写进磁盘，写完才算数
        prefs.edit().putLong(key, installedAt).apply()
        Log.i("ShaderWarmup", "done: $key")
    }
    if (step >= 0) {
        Box(
            modifier.clearAndSetSemantics {}.requiredSize(220.dp, 260.dp)
                .graphicsLayer { alpha = 1f / 255; compositingStrategy = CompositingStrategy.Offscreen },
            contentAlignment = Alignment.Center,
        ) {
            for (i in step until minOf(step + PerStep, samples.size)) Cell(samples[i])
        }
    }
}

private const val StartDelayMs = 1_500L
private const val QuietMs = 700L
private const val SaveDelayMs = 6_000L

/** 一步画几样：多了一步要停太久，正好碰上按键就看得出来。 */
private const val PerStep = 2

private fun installedAt(context: Context): Long? =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrNull()

/**
 * 一种画法。着色器由「画什么 × 怎么裁 × 缩放旋转」共同决定，所以按组合成批生成；重复的组合已经编译过，再画一遍几乎不花时间。
 * [focused] 为 true 时套上电视焦点卡片的底色、描边和外发光。
 */
private class Sample(
    val clip: Shape?,
    val scale: Float = 1f,
    val turn: Float = 0f,
    val focused: Boolean = false,
    val glow: Boolean = false,
    /** 焦点框和图片是不是同一个轮廓（站点海报）；false 是整列一个框、里面图片再裁一次（目录海报）。 */
    val sameOutline: Boolean = false,
    /** 不为 null 时先画进离屏图层，再按这个不透明度贴上去。 */
    val layerAlpha: Float? = null,
    /** 离屏图层在裁切的里面：贴的时候还要裁一次。 */
    val layerInside: Boolean = false,
    /** 带投影的控件、带字影的大标题：投影是另外的画法，照原样放一个进去。 */
    val widget: (@Composable () -> Unit)? = null,
    val draw: DrawScope.() -> Unit = {},
)

@Composable
private fun Cell(sample: Sample) {
    val content = Modifier.size(100.dp, 130.dp)
        .graphicsLayer {
            if (!sample.focused) {
                scaleX = sample.scale
                scaleY = sample.scale
            }
            rotationZ = sample.turn
            if (!sample.layerInside) offscreen(sample.layerAlpha)
        }
        .then(if (sample.clip != null) Modifier.clip(sample.clip) else if (sample.widget == null) Modifier.clipToBounds() else Modifier)
        .then(if (sample.layerInside) Modifier.graphicsLayer { offscreen(sample.layerAlpha) } else Modifier)
        .drawBehind(sample.draw)
    // 图标和文字各自又是一种画法，跟着每种裁切、缩放一起画
    if (sample.widget != null) {
        // 贴着图层左上角放：系统画投影时，有没有位移是两种着色器，真按钮淡入淡出时就在自己图层的原点
        Box(content) { sample.widget.invoke() }
    } else if (sample.focused) {
        Column(Modifier.padding(20.dp).tvFocusLook(sample.clip ?: CardCorner, sample.scale, sample.glow)) {
            Box(content) {
                Icon(Icons.Rounded.Movie, null)
                if (sample.sameOutline) Text("片名 Aa", style = MaterialTheme.typography.bodyMedium)
            }
            if (!sample.sameOutline) Text("片名 Aa", style = MaterialTheme.typography.bodyMedium)
        }
    } else {
        Box(content, contentAlignment = Alignment.BottomCenter) {
            Icon(Icons.Rounded.Movie, null, Modifier.align(Alignment.TopCenter))
            Text("片名 Aa", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private fun GraphicsLayerScope.offscreen(opacity: Float?) {
    if (opacity == null) return
    alpha = opacity
    compositingStrategy = CompositingStrategy.Offscreen
}

private val CardCorner = RoundedCornerShape(14.dp)
private val Saturated = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1.4f) })

private fun samplesOf(c: ColorScheme, tv: Boolean): List<Sample> {
    val pictures = listOf(picture(opaque = true), picture(opaque = false)) + profiledPictures(opaque = true)
    // 图片：原样 / 淡入中；四周有富余的（按比例裁切）和海报一样
    fun draws(of: List<ImageBitmap>) = of.flatMap { p ->
        listOf(1f, .5f).map { a ->
            val draw: DrawScope.() -> Unit = { drawImage(p, dstSize = IntSize(size.width.toInt(), (size.height * 1.2f).toInt()), alpha = a) }
            draw
        }
    }
    val images = draws(pictures)
    val clear = Color.Transparent
    val dim = c.surface
    val brushes = listOf(
        Brush.verticalGradient(listOf(clear, Color.Black.copy(alpha = .62f))),
        Brush.verticalGradient(0f to clear, .5f to dim.copy(alpha = .5f), 1f to dim),
        Brush.horizontalGradient(0f to dim.copy(alpha = .92f), .45f to dim.copy(alpha = .4f), .75f to clear),
        Brush.verticalGradient(0f to clear, .3f to clear, .6f to dim.copy(alpha = .8f), 1f to dim),
        // 不透明的渐变、放射渐变（工具页的品牌色底）各是一种
        Brush.linearGradient(listOf(c.primaryContainer, c.tertiaryContainer)),
        Brush.linearGradient(listOf(c.surfaceContainerHigh, c.surfaceContainerHighest, c.surfaceContainerHigh)),
        Brush.radialGradient(0f to c.primary.copy(alpha = .42f), .72f to clear),
    )
    val fills = listOf<DrawScope.() -> Unit>({ drawRect(c.surfaceContainerHigh) }, { drawRect(c.primary.copy(alpha = .12f)) }) +
        brushes.map { b ->
            val draw: DrawScope.() -> Unit = { drawRect(b) }
            draw
        }
    val shapes = listOf<DrawScope.() -> Unit>(
        { drawRoundRect(c.surfaceContainerHigh, cornerRadius = CornerRadius(40f)) },
        { drawRoundRect(c.tertiary.copy(alpha = .16f), cornerRadius = CornerRadius(20f)) },
        { drawRoundRect(c.outline, cornerRadius = CornerRadius(40f), style = Stroke(3f)) },
        { drawOutline(RoundedCornerShape(bottomStart = 8.dp).createOutline(size, layoutDirection, this), c.tertiaryContainer.copy(alpha = .94f)) },
        { drawCircle(c.primary) },
        { drawCircle(c.onSurface.copy(alpha = .1f)) },
        { drawCircle(c.outline, style = Stroke(3f)) },
        { drawLine(c.outline, center.copy(x = 0f), center.copy(x = size.width), 2f) },
    )
    val states = listOf<DrawScope.() -> Unit>(
        // 拿到焦点、按下时盖在上面的状态色：半径比卡片大，边缘靠卡片的裁切
        { drawCircle(c.onSurface.copy(alpha = .1f), radius = size.maxDimension) },
        // 图里的进度条：圆角卡片里再裁一条小圆角
        {
            val bar = Path().apply { addRoundRect(RoundRect(8f, 100f, size.width - 8f, 108f, CornerRadius(4f))) }
            clipPath(bar) {
                drawRect(Color.White.copy(alpha = .3f))
                drawRect(c.primary, size = size.copy(width = size.width / 2))
            }
        },
        // 搜索进度条：格子的边不在整像素上，要多算一道抗锯齿
        { for (i in 0..3) drawRect(c.onSurface.copy(alpha = .16f + i * .2f), Offset(-3f + i * 40.4f, -2.6f), Size(37.3f, size.height + 9f)) },
    )
    val scales = if (tv) listOf(1f, 1.043f) else listOf(1f)
    val all = images + fills + shapes + states
    return buildList {
        for (s in scales) for (clip in listOf(CardCorner, null)) all.forEach { add(Sample(clip, s, draw = it)) }
        // 带色彩描述又带透明通道的封面很少见，只备海报的样子
        for (s in scales) for (draw in draws(profiledPictures(opaque = false))) add(Sample(CardCorner, s, draw = draw))
        (images + fills.take(2) + shapes).forEach { add(Sample(CircleShape, draw = it)) }
        // 播放、详情、我的这些页的氛围底：小图拉大、调过饱和度。它是普通位图，和海报用的硬件位图不是一种贴图
        for (opaque in listOf(true, false)) {
            val small = softPicture(opaque)
            add(Sample(null, 1.15f) { drawImage(small, dstSize = IntSize(size.width.toInt(), size.height.toInt()), colorFilter = Saturated, filterQuality = FilterQuality.Low) })
        }
        // 圆形玻璃按钮：底色、描边和裁切同一个圆
        add(Sample(null, widget = { Box(Modifier.size(60.dp).glass(CircleShape)) }))
        // 电视上没有焦点的「继续观看」卡片整张 85% 不透明
        for (s in scales) for (draw in listOf(images.first(), states[1])) add(Sample(CardCorner, s, layerAlpha = .85f, layerInside = true, draw = draw))
        for (turn in listOf(-10f, 10f)) add(Sample(RoundedCornerShape(7.dp), turn = turn, draw = images.first()))
        // 内容边缘淡出、背景大图：先画到离屏图层再贴上去
        pictures.forEach { p ->
            add(Sample(null, layerAlpha = 1f) {
                drawImage(p, dstSize = IntSize(size.width.toInt(), (size.height * 1.2f).toInt()))
                drawRect(Brush.horizontalGradient(0f to clear, .1f to Color.Black, 1f to Color.Black), blendMode = BlendMode.DstIn)
                drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Black.copy(alpha = .9f))), blendMode = BlendMode.DstIn)
                drawRect(Brush.verticalGradient(0f to Color.Black, .46f to Color.Black, .72f to Color.Black.copy(alpha = .55f), 1f to clear), blendMode = BlendMode.DstIn)
            })
            for (a in listOf(1f, .5f)) add(Sample(null, layerAlpha = 1f) {
                drawRect(dim)
                drawImage(p, dstSize = IntSize(size.width.toInt(), (size.height * 1.2f).toInt()), alpha = a)
                brushes.forEach { drawRect(it) }
            })
        }
        // 手机首页：大图上的片名，悬浮按钮停着时和淡入缩放时
        if (!tv) {
            add(Sample(null, widget = { Text("片名", style = FilmTitleXlStyle.copy(fontSize = 42.sp), maxLines = 1) }))
            for (a in listOf(null, .5f)) add(Sample(null, if (a == null) 1f else .9f, layerAlpha = a, widget = { FloatingLook(c) }))
            // 滑到头时的边缘发光（安卓 11 及以下）是一段压扁的圆
            add(Sample(null) { scale(1f, .4f, Offset(center.x, 0f)) { drawCircle(c.primary.copy(alpha = .15f), size.width, Offset(center.x, 0f), blendMode = BlendMode.SrcAtop) } })
            // 下拉刷新、下载进度的圆弧
            for (cap in listOf(StrokeCap.Butt, StrokeCap.Round)) add(Sample(null) { drawArc(c.primary, -90f, 250f, false, style = Stroke(6f, cap = cap)) })
        }
        // 站点头像：裁成饼干形，靠模板缓冲裁切
        add(Sample(null, widget = {
            Box(Modifier.size(48.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(c.primary), contentAlignment = Alignment.Center) {
                Text("片", color = c.onPrimary, style = MaterialTheme.typography.labelLarge)
            }
        }))
        // 胶囊里的小方块（搜索结果的来源标签）：四角露在胶囊外面一点，两道圆角裁切要同时算
        add(Sample(null, widget = {
            Box(Modifier.size(90.dp, 28.dp).clip(CircleShape).background(c.surfaceContainerHighest.copy(alpha = .55f)), contentAlignment = Alignment.CenterStart) {
                Box(Modifier.padding(start = 4.dp).size(20.dp).clip(RoundedCornerShape(7.dp)).background(c.primary)) { Text("片", color = c.onPrimary, fontSize = 11.sp) }
            }
        }))
        GlyphPages.chunked(GlyphsPerSample).forEach { add(Sample(null) { drawGlyphs(it) }) }
        if (tv) {
            val inCard = images + fills + shapes.take(4) + states
            // 刚拿到焦点还没开始放大的那一帧
            for (same in listOf(true, false)) for (draw in listOf(images[0], images[2], fills[0], fills[1], fills[2], shapes[3]) + states) {
                add(Sample(CardCorner, 1f, focused = true, glow = true, sameOutline = same, draw = draw))
            }
            // 放大途中和放大到位各一次：文字和边缘的画法不同
            for (s in listOf(1.043f, 1.08f)) {
                for (glow in listOf(true, false)) inCard.forEach { add(Sample(CardCorner, s, focused = true, glow = glow, draw = it)) }
                for (shape in listOf(CardCorner, CircleShape)) inCard.forEach { add(Sample(shape, s, focused = true, glow = true, sameOutline = true, draw = it)) }
            }
        }
    }
}

/**
 * 把字形图集撑到第二页：显卡把画过的字存进一张大图，存满再开一张，而「从几张图里取字」各是一种着色器。首页轮播的大标题
 * 带模糊阴影，很占地方，翻几张就会开第二页，所以这里先用一批大字把它撑开。久不用的页系统会自己收回。
 */
private const val GlyphPages = "的一是在不了有和人这中大为上个国我以要他时来用们生到作地于出就分对成会可主发年动同工也能下过子说产种面而方后多定行学法所民得经十三之进着等部度家电力里如水化高自二理起小物现实加量都两体制机当使点从业本去把性好应开它合还因由其些然前外天政四日那社义事平形相全表间样与关各重新线内数正心反你明看原又么利比或但质气第向道命此变条"
private const val GlyphsPerSample = 5

private val GlyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 210f }

private fun DrawScope.drawGlyphs(text: String) {
    val canvas = drawContext.canvas.nativeCanvas
    text.forEach { canvas.drawText(it.toString(), 0f, 200f, GlyphPaint) }
}

/** 悬浮按钮的样子：投影、底色、图标和字。 */
@Composable
private fun FloatingLook(c: ColorScheme) {
    Surface(shape = RoundedCornerShape(18.dp), color = c.primary, contentColor = c.onPrimary, shadowElevation = 6.dp) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Movie, null)
            Text("片源", style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** 和海报一样用硬件位图；照片（不透明）和带透明通道的图着色器不同。 */
private fun picture(opaque: Boolean): ImageBitmap =
    Bitmap.createBitmap(48, 72, Bitmap.Config.ARGB_8888).apply { setHasAlpha(!opaque) }.filled()

private fun softPicture(opaque: Boolean): ImageBitmap =
    Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF607D8B.toInt()); setHasAlpha(!opaque) }.asImageBitmap()

/**
 * 带色彩描述的图（相机、修图软件导出的海报常见），画的时候要多一步色彩转换。
 * 色域和亮度曲线都不是 sRGB（Display P3）、只有亮度曲线不是，是两种着色器；后一种用只写了 gAMA 的小 PNG，
 * 用 [ColorSpace] 现造的色域会差一点点，对不上真图片。
 */
private fun profiledPictures(opaque: Boolean): List<ImageBitmap> {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return emptyList()
    val wide = Bitmap.createBitmap(48, 72, Bitmap.Config.ARGB_8888, !opaque, ColorSpace.get(ColorSpace.Named.DISPLAY_P3)).filled()
    val png = Base64.decode(if (opaque) GammaPng else GammaAlphaPng, Base64.DEFAULT)
    val gamma = BitmapFactory.decodeByteArray(png, 0, png.size, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.HARDWARE })
    return listOfNotNull(wide, gamma?.asImageBitmap())
}

private const val GammaPng = "iVBORw0KGgoAAAANSUhEUgAAAAQAAAAECAIAAAAmkwkpAAAABGdBTUEAANkE3LLaAgAAABBJREFUeNpjSKjthiMG4jgARqIWgYyG3w4AAAAASUVORK5CYII="
private const val GammaAlphaPng = "iVBORw0KGgoAAAANSUhEUgAAAAQAAAAECAYAAACp8Z5+AAAABGdBTUEAANkE3LLaAgAAABJJREFUeNpjSKjtPoCMGUgXAACMECKB+CF7qAAAAABJRU5ErkJggg=="

private fun Bitmap.filled(): ImageBitmap {
    val soft = apply { eraseColor(0xFF607D8B.toInt()) }
    val hard = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) runCatching { soft.copy(Bitmap.Config.HARDWARE, false) }.getOrNull() else null
    return (hard ?: soft).asImageBitmap()
}
