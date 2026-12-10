package com.github.mytv.box.ui.player

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 进度条拖动预览缩略图（设计稿 S10「拖动时上方出现预览缩略图」）。
 *
 * 用 [MediaMetadataRetriever] 按目标时间取最近的关键帧，缩到 320 宽后放进小型内存缓存（24 张）。
 * 同一个播放地址复用同一个 retriever；地址变了或 [release] 时释放。取不到时返回 null，界面退回文字。
 */
class ThumbnailLoader {
    private val cache = object : LruCache<String, Bitmap>(24) {
        override fun sizeOf(key: String, value: Bitmap): Int = 1
    }
    private val mutex = Mutex()
    private var currentUrl: String? = null
    private var retriever: MediaMetadataRetriever? = null

    suspend fun frame(media: PlayableMedia, timeMs: Long): Bitmap? = withContext(Dispatchers.IO) {
        val bucket = (timeMs.coerceAtLeast(0) / BUCKET_MS) * BUCKET_MS
        val key = "${media.url}@$bucket"
        cache.get(key)?.let { return@withContext it }
        mutex.withLock {
            cache.get(key)?.let { return@withLock it }
            val r = retrieverFor(media) ?: return@withLock null
            val raw = runCatching {
                r.getFrameAtTime(bucket * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }.getOrNull() ?: return@withLock null
            val scaled = scale(raw)
            if (scaled != null) cache.put(key, scaled)
            scaled
        }
    }

    private fun retrieverFor(media: PlayableMedia): MediaMetadataRetriever? {
        if (currentUrl == media.url) return retriever
        release()
        val r = MediaMetadataRetriever()
        val ok = runCatching {
            if (media.url.startsWith("http", ignoreCase = true)) {
                r.setDataSource(media.url, media.headers)
            } else {
                r.setDataSource(media.url)
            }
        }.isSuccess
        if (!ok) {
            runCatching { r.release() }
            return null
        }
        currentUrl = media.url
        retriever = r
        return r
    }

    private fun scale(src: Bitmap): Bitmap? {
        val width = src.width
        if (width <= 0) return src
        if (width <= MAX_WIDTH) return src
        val height = (src.height.toFloat() * MAX_WIDTH / width).toInt().coerceAtLeast(1)
        val out = Bitmap.createScaledBitmap(src, MAX_WIDTH, height, true)
        if (out !== src) src.recycle()
        return out
    }

    fun release() {
        runCatching { retriever?.release() }
        retriever = null
        currentUrl = null
    }

    companion object {
        /** 预览按 5 秒取帧，缓存命中率高一些。 */
        const val BUCKET_MS = 5_000L
        const val MAX_WIDTH = 320
    }
}

/**
 * 取 [timeMs] 时刻的预览帧。没拖动、没有媒体或取不到时返回 null（调用方显示文字）。
 */
@Composable
fun rememberSeekThumbnail(loader: ThumbnailLoader?, media: PlayableMedia?, timeMs: Long?): Bitmap? {
    val bucket = timeMs?.let { (it.coerceAtLeast(0) / ThumbnailLoader.BUCKET_MS) * ThumbnailLoader.BUCKET_MS }
    val state = produceState<Bitmap?>(initialValue = null, loader, media?.url, bucket) {
        value = if (loader != null && media != null && bucket != null) loader.frame(media, bucket) else null
    }
    return state.value
}
