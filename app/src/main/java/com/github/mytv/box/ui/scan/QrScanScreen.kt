package com.github.mytv.box.ui.scan

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.view.HapticFeedbackConstants
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.NoPhotography
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.text.font.FontWeight
import com.github.mytv.box.AppContainer
import com.github.mytv.box.ui.components.GlassIconButton
import com.github.mytv.box.ui.components.GlassPanel
import com.github.mytv.box.ui.theme.GlassLevel
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.share.Incoming
import com.github.mytv.box.ui.navigation.AddSourceRoute
import com.github.mytv.box.ui.navigation.HomeRoute
import com.github.mytv.box.ui.navigation.Navigator
import com.github.mytv.box.ui.navigation.UrlPlayerRoute
import com.github.mytv.box.ui.remote.RemoteControlRoute
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "QrScan"

/** 扫码页的状态：取景中 / 正在连电视 / 扫出认不出的文字。 */
private sealed interface ScanStage {
    data object Scanning : ScanStage
    data class Connecting(val address: String) : ScanStage
    data class Unknown(val text: String) : ScanStage
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun QrScanScreen(container: AppContainer, nav: Navigator) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val tv = LocalIsTv.current
    val snackbar = remember { SnackbarHostState() }
    var granted by remember { mutableStateOf(hasCamera(context)) }
    var asked by remember { mutableStateOf(false) }
    var stage by remember { mutableStateOf<ScanStage>(ScanStage.Scanning) }
    var torch by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    // 相机分析线程扫出结果后置位，处理完（认不出、连不上）再放开继续扫
    val paused = remember { AtomicBoolean(false) }

    fun resume() {
        stage = ScanStage.Scanning
        paused.set(false)
    }

    /** 从添加配置页点进来的：回到那一页并填好地址，不在返回栈里再叠一个添加页。 */
    fun openConfig(url: String) {
        val stack = nav.backStack
        if (stack.size >= 2 && stack[stack.lastIndex - 1] is AddSourceRoute) nav.back()
        nav.replace(AddSourceRoute(url))
    }

    fun handle(raw: String) {
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        when (val target = ScanTargets.classify(raw)) {
            is ScanTarget.Config -> openConfig(target.url)
            is ScanTarget.Play -> nav.replace(UrlPlayerRoute(title = "", urls = listOf(target.url)))
            is ScanTarget.DeepLink -> {
                // 和点外部 mybox:// 链接走同一条路：导入链接会先弹确认面板
                container.inbox.offer(Incoming.DeepLink(Uri.parse(target.url)))
                nav.switchTo(HomeRoute)
            }
            is ScanTarget.Text -> stage = ScanStage.Unknown(target.text)
            is ScanTarget.Device -> {
                val address = "${target.host}:${target.port}"
                stage = ScanStage.Connecting(address)
                scope.launch {
                    container.remote.cast.connect(address)
                        .onSuccess { d -> nav.replace(RemoteControlRoute(d.host, d.port, d.info?.name, tab = 1)) }
                        .onFailure {
                            // 不是 myBox / TVBox 的管理页：可能是局域网里放在根路径的配置，按配置地址试
                            Log.i(TAG, "扫到的局域网地址不是推送服务：$address", it)
                            openConfig(target.url)
                        }
                }
            }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        asked = true
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        paused.set(true)
        scope.launch {
            val text = withContext(Dispatchers.Default) { decodeImage(context, uri) }
            if (text != null) handle(text) else {
                paused.set(false)
                snackbar.showSnackbar("这张图里没有找到二维码")
            }
        }
    }
    LaunchedEffect(Unit) { if (!granted) permission.launch(Manifest.permission.CAMERA) }
    LaunchedEffect(torch, camera) { camera?.cameraControl?.enableTorch(torch) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (granted) {
            CameraPreview(paused, onCamera = { camera = it }, onResult = { text -> view.post { handle(text) } })
            Viewfinder(active = stage == ScanStage.Scanning)
        } else {
            NoCamera(
                askedBefore = asked,
                onGrant = {
                    if (asked) context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                    else permission.launch(Manifest.permission.CAMERA)
                },
            )
        }
        // 顶栏：返回、标题、手电筒
        // 手机（设计稿 v0.7）：返回和手电筒是压在取景画面上的玻璃圆钮
        Row(Modifier.fillMaxWidth().safeDrawingPadding().padding(if (tv) 4.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (tv) {
                IconButton(nav::back, colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回")
                }
            } else {
                GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onClick = nav::back)
            }
            Text(
                "扫码", color = Color.White,
                style = if (tv) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.weight(1f).padding(start = if (tv) 4.dp else 14.dp),
            )
            if (granted && camera?.cameraInfo?.hasFlashUnit() == true) {
                if (tv) {
                    IconButton({ torch = !torch }, colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White)) {
                        Icon(if (torch) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff, if (torch) "关闭手电筒" else "打开手电筒")
                    }
                } else {
                    GlassIconButton(if (torch) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff, if (torch) "关闭手电筒" else "打开手电筒", onClick = { torch = !torch })
                }
            }
        }
        // 底部：说明、从相册选图；扫到连不上 / 认不出时换成结果卡片
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().safeDrawingPadding().padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (val s = stage) {
                ScanStage.Scanning -> {
                    Text(
                        "扫配置二维码、mybox:// 链接，或扫电视上的推送码", color = Color.White, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
                    )
                    Text(
                        "电视上的码会认出是哪台设备，直接进推送页；配置码进添加页先预检；mybox:// 导入链接先确认再导入。",
                        color = Color.White.copy(alpha = .72f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 4.dp).widthIn(max = 420.dp),
                    )
                    Spacer(Modifier.height(16.dp))
                    FilledTonalButton(
                        { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        modifier = if (tv) Modifier else Modifier.height(52.dp),
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("从相册选图")
                    }
                }
                is ScanStage.Connecting -> ScanCard {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        LoadingIndicator(Modifier.size(40.dp))
                        Column(Modifier.padding(start = 12.dp)) {
                            Text("正在连接 ${s.address}", style = MaterialTheme.typography.titleSmall)
                            Text("确认是 myBox 或 TVBox 的推送服务", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                is ScanStage.Unknown -> UnknownCard(
                    text = s.text,
                    onCopy = {
                        val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                        cm?.setPrimaryClip(android.content.ClipData.newPlainText("扫码结果", s.text))
                        scope.launch { snackbar.showSnackbar("已复制") }
                    },
                    onAsConfig = { openConfig(s.text) },
                    onAgain = ::resume,
                )
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(bottom = 140.dp))
    }
}

@Composable
private fun UnknownCard(text: String, onCopy: () -> Unit, onAsConfig: () -> Unit, onAgain: () -> Unit) {
    ScanCard(Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("扫到的不是配置地址或推送码", style = MaterialTheme.typography.titleSmall)
            Text(
                text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp),
            )
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(onCopy) {
                    Icon(Icons.Rounded.ContentCopy, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("复制")
                }
                OutlinedButton(onAsConfig) { Text("当配置地址") }
                Button(onAgain) { Text("继续扫") }
            }
        }
    }
}

/** 取景画面上的结果卡片：电视是实心卡片；手机（设计稿 v0.7 浮层）是厚一档的玻璃面板。 */
@Composable
private fun ScanCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    if (LocalIsTv.current) Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh), content = content)
    else GlassPanel(modifier, level = GlassLevel.Thick, content = content)
}

@Composable
private fun NoCamera(askedBefore: Boolean, onGrant: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Rounded.NoPhotography, null, tint = Color.White, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(16.dp))
        Text("需要相机权限才能扫码", color = Color.White, style = MaterialTheme.typography.titleMedium)
        Text(
            "只在这一页用相机认二维码，不拍照、不录像。也可以用下面的「从相册选图」识别截图里的码。",
            color = Color.White.copy(alpha = .72f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp).widthIn(max = 360.dp),
        )
        Spacer(Modifier.height(16.dp))
        Button(onGrant) { Text(if (askedBefore) "去设置里打开" else "允许使用相机") }
    }
}

/** 取景框：四周压暗，中间留一个圆角方框，四角描主色，一条扫描线上下走。 */
@Composable
private fun Viewfinder(active: Boolean) {
    val accent = MaterialTheme.colorScheme.primary
    val sweep by rememberInfiniteTransition(label = "scan").animateFloat(
        0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Reverse), label = "sweep",
    )
    Canvas(Modifier.fillMaxSize().graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
        val side = minOf(size.width, size.height) * .68f
        val topLeft = Offset((size.width - side) / 2, (size.height - side) / 2 - size.height * .04f)
        val radius = CornerRadius(28.dp.toPx())
        drawRect(Color.Black.copy(alpha = .55f))
        drawRoundRect(Color.Transparent, topLeft, Size(side, side), radius, blendMode = BlendMode.Clear)
        // 四个角
        val len = side * .14f
        val w = 5.dp.toPx()
        val r = radius.x
        val l = topLeft.x
        val t = topLeft.y
        val rr = l + side
        val b = t + side
        val stroke = Stroke(w, cap = StrokeCap.Round)
        fun corner(sx: Float, sy: Float, dx: Float, dy: Float) {
            drawArc(accent, startAngle = when {
                dx > 0 && dy > 0 -> 180f
                dx < 0 && dy > 0 -> 270f
                dx < 0 -> 0f
                else -> 90f
            }, sweepAngle = 90f, useCenter = false,
                topLeft = Offset(if (dx > 0) sx else sx - 2 * r, if (dy > 0) sy else sy - 2 * r), size = Size(2 * r, 2 * r), style = stroke)
            drawLine(accent, Offset(sx + dx * r, sy), Offset(sx + dx * (r + len), sy), w, StrokeCap.Round)
            drawLine(accent, Offset(sx, sy + dy * r), Offset(sx, sy + dy * (r + len)), w, StrokeCap.Round)
        }
        corner(l, t, 1f, 1f)
        corner(rr, t, -1f, 1f)
        corner(l, b, 1f, -1f)
        corner(rr, b, -1f, -1f)
        if (active) {
            val y = t + side * (.08f + .84f * sweep)
            drawLine(accent.copy(alpha = .85f), Offset(l + side * .08f, y), Offset(rr - side * .08f, y), 2.dp.toPx(), StrokeCap.Round)
        }
    }
}

/** 相机预览 + 逐帧解码。扫到一个结果就暂停分析（[paused]），由页面决定是否继续。 */
@Composable
private fun CameraPreview(paused: AtomicBoolean, onCamera: (Camera?) -> Unit, onResult: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    val executor: ExecutorService = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(owner) {
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        future.addListener({
            val p = runCatching { future.get() }.getOrElse { Log.w(TAG, "相机不可用", it); return@addListener }
            provider = p
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setResolutionStrategy(ResolutionStrategy(android.util.Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                        .build(),
                )
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(executor) { image ->
                image.use {
                    if (paused.get()) return@use
                    val text = decodeFrame(it) ?: return@use
                    if (paused.compareAndSet(false, true)) onResult(text)
                }
            }
            runCatching {
                p.unbindAll()
                onCamera(p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis))
            }.onFailure {
                Log.w(TAG, "后置相机绑定失败，换前置", it)
                runCatching { onCamera(p.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, preview, analysis)) }
                    .onFailure { e -> Log.w(TAG, "相机绑定失败", e) }
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            provider?.unbindAll()
            onCamera(null)
            executor.shutdown()
        }
    }
    AndroidView({ previewView }, Modifier.fillMaxSize())
}

/** 只取 Y 平面（亮度）交给 ZXing，按行跨度裁成实际宽度。 */
private fun decodeFrame(image: ImageProxy): String? {
    val plane = image.planes.firstOrNull() ?: return null
    val buffer = plane.buffer.duplicate().apply { rewind() }
    val stride = plane.rowStride
    val data = ByteArray(buffer.remaining())
    buffer.get(data)
    val width = image.width
    val height = image.height
    if (data.size < stride * (height - 1) + width) return null
    val source = runCatching { PlanarYUVLuminanceSource(data, stride, height, 0, 0, width, height, false) }.getOrNull() ?: return null
    return QrDecoder.decode(source)
}

/** 相册里的图：缩到长边 1600 以内再解（截图、照片里的码都够用）。 */
private fun decodeImage(context: Context, uri: Uri): String? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
    val bitmap: Bitmap = context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: return@runCatching null
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    QrDecoder.decode(RGBLuminanceSource(bitmap.width, bitmap.height, pixels), tryHarder = true)
}.onFailure { Log.w(TAG, "相册图片解码失败", it) }.getOrNull()

private fun hasCamera(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
