package com.github.mytv.box.ui.theme

import android.content.Context
import android.util.LruCache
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
    /** 种子色缓存条数（设计稿 2.1：按 vod_pic 的 URL 做键，内存 LRU 128 条）。 */
    private const val CacheSize = 128

    // LruCache 的读写天然是线程安全的：详情页、Hero 和播放器可能在不同线程同时取色。
    private val cache = LruCache<String, Int>(CacheSize)

    /** 已经算过的种子色；没算过返回 null（调用方再走 [load]）。 */
    fun cached(url: String): Int? = if (url.isBlank()) null else cache.get(url)

    /** 清空缓存（测试与「清除缓存」用）。 */
    fun clear() = cache.evictAll()

    /** 像素（ARGB）→ 种子色；挑不出合适的颜色（灰阶海报）时返回 null，保持上一次的颜色。 */
    fun seedFrom(pixels: IntArray): Int? {
        val opaque = pixels.filter { (it ushr 24) >= 0xF0 }.toIntArray()
        if (opaque.size < 16) return null
        val quantized = QuantizerCelebi.quantize(opaque, 128)
        if (quantized.isEmpty()) return null
        return Score.score(quantized, 1, null, true).firstOrNull()
    }

    /** 读海报的 64 px 缩略图（走 Coil 的缓存，详情页已经加载过的不会再下载）再取色，结果按 URL 进 LRU。 */
    suspend fun load(context: Context, url: String): Int? {
        if (url.isBlank()) return null
        cached(url)?.let { return it }
        val seed = withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(context).data(url).size(64).allowHardware(false).build()
                val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return@runCatching null
                val bitmap = result.image.toBitmap()
                val pixels = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                seedFrom(pixels)
            }.getOrNull()
        }
        // 同时有多处请求同一张海报时可能各算一次，后写入的值相同，不影响结果。
        if (seed != null) cache.put(url, seed)
        return seed
    }
}
