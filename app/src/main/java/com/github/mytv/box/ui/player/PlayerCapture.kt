package com.github.mytv.box.ui.player

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import kotlinx.coroutines.suspendCancellableCoroutine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume

/**
 * 播放画面截图（设计稿 S10 的相机按钮）：记住当前渲染视图，点按钮时用 PixelCopy 抓一帧存进相册。
 * FSPlayer 与 Media3 的 SurfaceView / TextureView 都支持。
 */
class PlayerCapture {
    private var surface: SurfaceView? = null
    private var texture: TextureView? = null

    fun attach(view: View?) {
        surface = view as? SurfaceView
        texture = view as? TextureView
    }

    fun detach() {
        surface = null
        texture = null
    }

    suspend fun grab(): Bitmap? {
        val sv = surface
        val tv = texture
        val w = (sv?.width ?: tv?.width ?: 0)
        val h = (sv?.height ?: tv?.height ?: 0)
        if (w <= 0 || h <= 0) return null
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        if (sv != null) {
            return suspendCancellableCoroutine { cont ->
                runCatching {
                    PixelCopy.request(
                        sv, bitmap,
                        { result -> if (cont.isActive) cont.resume(if (result == PixelCopy.SUCCESS) bitmap else null) },
                        Handler(Looper.getMainLooper()),
                    )
                }.onFailure { if (cont.isActive) cont.resume(null) }
            }
        }
        if (tv != null && tv.isAvailable) return tv.bitmap
        return null
    }
}

/** 存进系统相册的 `Pictures/myBox`；Android 10 以下走旧的插入接口。 */
fun savePlayerCapture(context: Context, bitmap: Bitmap): Boolean {
    val name = "myBox_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".png"
    return runCatching {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/myBox")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } else {
            @Suppress("DEPRECATION")
            MediaStore.Images.Media.insertImage(context.contentResolver, bitmap, name, "myBox 截图")
        }
        true
    }.getOrDefault(false)
}
