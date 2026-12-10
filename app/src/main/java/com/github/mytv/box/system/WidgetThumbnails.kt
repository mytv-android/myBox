package com.github.mytv.box.system

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/** 源图里取哪一块做缩略图（像素）。纯计算，便于单元测试。 */
data class CropWindow(val left: Int, val top: Int, val width: Int, val height: Int)

/**
 * 小组件的缩略图：经应用的 Coil 单例（同一个 OkHttp、同一份磁盘缓存）下载封面，裁成 16:9、缩到 [WIDTH]×[HEIGHT]，
 * RGB_565 存成 JPEG 放在 `filesDir/widget/`。两张图加起来约 350 KB，RemoteViews 的位图内存很小。
 */
internal class WidgetThumbnails(private val context: Context) {
    private val dir = File(context.filesDir, "widget")

    private fun file(url: String) = File(dir, md5(url) + ".jpg")

    /** 已缓存的缩略图；没有或读不出来时返回 null。 */
    fun cached(url: String): Bitmap? {
        val f = file(url)
        if (!f.isFile) return null
        return runCatching {
            BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 })
        }.getOrNull()
    }

    /** 先读缓存，没有再下载；超时、失败返回 null（小组件上显示占位底色）。 */
    suspend fun load(url: String): Bitmap? = withContext(Dispatchers.IO) {
        cached(url)?.let { return@withContext it }
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(WIDTH, HEIGHT)
            .scale(Scale.FILL)
            .precision(Precision.INEXACT)
            .allowHardware(false)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .build()
        val result = withTimeoutOrNull(LOAD_TIMEOUT_MS) {
            runCatching { SingletonImageLoader.get(context).execute(request) }.getOrNull()
        } as? SuccessResult ?: return@withContext null
        runCatching {
            val thumb = crop(result.image.toBitmap())
            save(thumb, file(url))
            thumb
        }.onFailure { Log.w(TAG, "thumbnail failed: $url", it) }.getOrNull()
    }

    /** 只留这次显示的几张，其余删掉。 */
    fun retain(urls: Collection<String>) {
        val keep = urls.mapTo(HashSet()) { file(it).name }
        dir.listFiles()?.forEach { if (it.name !in keep) it.delete() }
    }

    /** 最后一个小组件被移除时清空。 */
    fun clear() {
        dir.deleteRecursively()
    }

    private fun crop(src: Bitmap): Bitmap {
        val w = cropWindow(src.width, src.height, WIDTH, HEIGHT)
        val out = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.RGB_565)
        Canvas(out).drawBitmap(
            src,
            Rect(w.left, w.top, w.left + w.width, w.top + w.height),
            Rect(0, 0, WIDTH, HEIGHT),
            Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG),
        )
        return out
    }

    private fun save(bitmap: Bitmap, target: File) {
        dir.mkdirs()
        val tmp = File(dir, target.name + ".tmp")
        FileOutputStream(tmp).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }

    companion object {
        private const val TAG = "WidgetThumbnails"

        /** 16:9；手机上一列约 160dp 宽，xxhdpi 下 400px 足够清楚。 */
        const val WIDTH = 400
        const val HEIGHT = 225
        private const val LOAD_TIMEOUT_MS = 6_000L

        /**
         * 把 [srcW]×[srcH] 的图裁成 [dstW]:[dstH] 的比例：横图取正中，竖版海报（2:3）取偏上的一段——
         * 片名和人物多在上半部分。
         */
        fun cropWindow(srcW: Int, srcH: Int, dstW: Int, dstH: Int, topBias: Float = 0.3f): CropWindow {
            if (srcW <= 0 || srcH <= 0) return CropWindow(0, 0, srcW.coerceAtLeast(0), srcH.coerceAtLeast(0))
            // 比较 srcW/srcH 与 dstW/dstH，交叉相乘避免浮点误差
            return if (srcW.toLong() * dstH >= srcH.toLong() * dstW) {
                val w = (srcH.toLong() * dstW / dstH).toInt().coerceIn(1, srcW)
                CropWindow((srcW - w) / 2, 0, w, srcH)
            } else {
                val h = (srcW.toLong() * dstH / dstW).toInt().coerceIn(1, srcH)
                CropWindow(0, ((srcH - h) * topBias).toInt(), srcW, h)
            }
        }

        private fun md5(s: String): String =
            MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
