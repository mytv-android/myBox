package com.github.mytv.box.harness

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 图片作为「证据」发送前的本地处理：相册 / 相机 / 截图先在本地缩到长边 ≤ 1568、压成 ≤ 2 MB 的 JPEG，
 * 重新编码会天然剥离 EXIF（拍摄地点、设备等），不上传原图；每张有上限，最多 4 张。
 */
object HarnessImages {
    const val MAX_IMAGES = 4
    const val MAX_LONG_EDGE = 1568
    const val TARGET_BYTES = 2 * 1024 * 1024

    fun newCameraFile(context: Context): File {
        val dir = File(context.cacheDir, "harness").apply { mkdirs() }
        return File.createTempFile("camera_", ".jpg", dir)
    }

    suspend fun processUri(context: Context, uri: Uri, nameHint: String? = null): ImageAttachment = withContext(Dispatchers.IO) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open(context, uri).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IllegalArgumentException("这不是一张可读取的图片")
        val sample = sampleSize(bounds.outWidth, bounds.outHeight, MAX_LONG_EDGE * 2)
        val decoded = open(context, uri).use { input ->
            BitmapFactory.decodeStream(input, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: throw IllegalArgumentException("图片解码失败，可能是格式不受支持")

        val orientation = runCatching {
            open(context, uri).use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val rotated = rotateForExif(decoded, orientation)
        if (rotated !== decoded) decoded.recycle()
        val scaled = scaleToLongEdge(rotated, MAX_LONG_EDGE)
        if (scaled !== rotated) rotated.recycle()
        try {
            val bytes = compressToTarget(scaled)
            val base = (nameHint ?: uri.lastPathSegment.orEmpty()).substringAfterLast('/').substringAfterLast(':')
                .substringBeforeLast('.').ifBlank { "图片" }.take(40)
            ImageAttachment(
                mimeType = "image/jpeg",
                base64 = Base64.encodeToString(bytes, Base64.NO_WRAP),
                name = "$base.jpg",
            )
        } finally {
            scaled.recycle()
        }
    }

    private fun open(context: Context, uri: Uri) = when (uri.scheme?.lowercase()) {
        "file" -> FileInputStream(uri.path ?: throw IllegalArgumentException("图片路径为空"))
        else -> context.contentResolver.openInputStream(uri) ?: throw IllegalArgumentException("打不开这张图片")
    }

    private fun sampleSize(width: Int, height: Int, limit: Int): Int {
        var sample = 1
        var longEdge = maxOf(width, height)
        while (longEdge / 2 >= limit) {
            longEdge /= 2
            sample *= 2
        }
        return sample
    }

    private fun scaleToLongEdge(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val longEdge = maxOf(bitmap.width, bitmap.height)
        if (longEdge <= maxEdge) return bitmap
        val ratio = maxEdge.toFloat() / longEdge
        val w = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val h = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }

    private fun rotateForExif(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun compressToTarget(source: Bitmap): ByteArray {
        var bitmap = source
        var own = false
        try {
            var quality = 86
            while (true) {
                val out = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
                val bytes = out.toByteArray()
                if (bytes.size <= TARGET_BYTES) return bytes
                if (quality > 52) {
                    quality -= 8
                    continue
                }
                val ratio = maxOf(0.72, sqrtBytes((TARGET_BYTES.toDouble() / bytes.size) * 0.9).toDouble())
                val next = scaleToLongEdge(bitmap, (maxOf(bitmap.width, bitmap.height) * ratio).toInt().coerceAtLeast(320))
                if (own) bitmap.recycle()
                bitmap = next
                own = bitmap !== source
                quality = 78
            }
        } finally {
            if (own) bitmap.recycle()
        }
    }

    private fun sqrtBytes(ratio: Double): Float = kotlin.math.sqrt(ratio.coerceIn(0.1, 1.0)).toFloat()
}
