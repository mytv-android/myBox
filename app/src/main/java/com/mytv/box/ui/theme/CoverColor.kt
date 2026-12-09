package com.mytv.box.ui.theme

import android.content.Context
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.materialkolor.quantize.QuantizerCelebi
import com.materialkolor.score.Score
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 封面取色（设计稿 S18「主题色从哪里来 › 封面取色」）：把海报缩成小图，用 MaterialKolor 的 Celebi 量化 + Score 挑出
 * 最适合当主题种子的颜色——和 Android 12 从壁纸取色是同一套算法。
 */
object CoverColor {
    /** 像素（ARGB）→ 种子色；挑不出合适的颜色（灰阶海报）时返回 null，保持上一次的颜色。 */
    fun seedFrom(pixels: IntArray): Int? {
        val opaque = pixels.filter { (it ushr 24) >= 0xF0 }.toIntArray()
        if (opaque.size < 16) return null
        val quantized = QuantizerCelebi.quantize(opaque, 128)
        if (quantized.isEmpty()) return null
        return Score.score(quantized, 1, null, true).firstOrNull()
    }

    /** 读海报的 64 px 缩略图（走 Coil 的缓存，详情页已经加载过的不会再下载）再取色。 */
    suspend fun load(context: Context, url: String): Int? = withContext(Dispatchers.IO) {
        runCatching {
            val request = ImageRequest.Builder(context).data(url).size(64).allowHardware(false).build()
            val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return@runCatching null
            val bitmap = result.image.toBitmap()
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            seedFrom(pixels)
        }.getOrNull()
    }
}
