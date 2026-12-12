package com.github.mytv.box.data

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import java.io.File
import java.net.URLDecoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

// ---------------------------------------------------------------------------------------------
// 视频标签（设计稿「视频标签」）：播放时点出控制层，在画面上显示分辨率、编码、HDR、声道等技术标签。
// 标签目录来自 badges-noframe.json：分组带颜色，每条 filter 带正则（匹配片名 / 地址）和徽章图片。
// 实际播放参数（分辨率、编码、HDR、帧率、声道）优先从播放内核读取，读不到再用正则匹配片名和地址。
// ---------------------------------------------------------------------------------------------

const val DEFAULT_VIDEO_TAG_URL = "https://streambridge-studio-markers.vercel.app/badges-noframe.json"

/** 徽章图片目录：`badges/tint19n/<id>.png`，目录配置拿不到时用它按 id 直接取图。 */
private const val DEFAULT_TAG_IMAGE_BASE = "https://streambridge-studio-markers.vercel.app/badges/tint19n/"

private const val MATCH_TEXT_LIMIT = 2048
private const val MAX_TAGS = 8

@Serializable
data class VideoTagGroup(
    val id: String,
    val name: String,
    val color: String = "#FFFFFF",
    val borderColor: String? = null,
)

@Serializable
data class VideoTagFilter(
    val id: String,
    val name: String,
    val pattern: String = "",
    val groupId: String = "",
    val imageURL: String? = null,
    val isEnabled: Boolean = true,
    val tagColor: String? = null,
    val textColor: String? = null,
    val borderColor: String? = null,
    val tagStyle: String? = null,
    val type: String? = null,
)

@Serializable
data class VideoTagCatalog(
    val groups: List<VideoTagGroup> = emptyList(),
    val filters: List<VideoTagFilter> = emptyList(),
)

/** 播放器里的一枚标签。[imageUrl] 为空（配置里没有、或离线还没取到）时按文字画。 */
data class VideoTag(
    val id: String,
    val groupId: String,
    val label: String,
    val imageUrl: String?,
    val color: Int,
    val background: Int,
    val textColor: Int,
)

/** 从播放内核读到的实际参数。都不是编造的：拿不到就留默认值，不参与识别。 */
data class MediaFacts(
    val width: Int = 0,
    val height: Int = 0,
    val videoMime: String? = null,
    val audioMime: String? = null,
    val colorTransfer: Int = 0,
    val frameRate: Float = 0f,
    val audioChannels: Int = 0,
    val hardwareDecode: Boolean = false,
)

/** 内置分组：和配置里的 15 组同名同色，离线时设置页和标签照样可用。 */
val DEFAULT_VIDEO_TAG_GROUPS: List<VideoTagGroup> = listOf(
    VideoTagGroup("gs", "来源 / 平台", "#27C04F"),
    VideoTagGroup("gr", "分辨率", "#FFBE01"),
    VideoTagGroup("video-tech", "HDR / 杜比视界", "#7F8CFF"),
    VideoTagGroup("video-codec", "视频编码", "#67C7E8"),
    VideoTagGroup("bit-depth", "色深", "#D99DFF"),
    VideoTagGroup("gfr", "帧率", "#A9E7FF"),
    VideoTagGroup("audio-tech", "音频格式", "#F4A261"),
    VideoTagGroup("gc", "声道", "#FFD700"),
    VideoTagGroup("grl", "片源类型", "#27C04F"),
    VideoTagGroup("gq", "片源评级", "#FF8582"),
    VideoTagGroup("gms", "发布组分级", "#FF8582"),
    VideoTagGroup("gst", "版本 / 特殊标签", "#E9C46A"),
    VideoTagGroup("gl", "音轨语言", "#8AB4F8"),
    VideoTagGroup("gsub", "字幕", "#8AB4F8"),
    VideoTagGroup("grg", "制作组", "#A3B46B"),
    /** 不是配置里的分组：由播放器当前解码方式直接得出。 */
    VideoTagGroup("hw", "硬件解码", "#9AA6B8"),
)

private val BUILTIN_GROUP_COLORS = DEFAULT_VIDEO_TAG_GROUPS.associate { it.id to it.color }

private val BUILTIN_TAGS: Map<String, Pair<String, String>> = mapOf(
    "r4" to ("gr" to "4K UHD"),
    "res-8k" to ("gr" to "8K"),
    "res-1440" to ("gr" to "1440p 2K"),
    "r1" to ("gr" to "1080p"),
    "r7" to ("gr" to "720p"),
    "res-sd" to ("gr" to "SD"),
    "custom_dolby-vision_8" to ("video-tech" to "Dolby Vision"),
    "custom_hdr10_10" to ("video-tech" to "HDR10"),
    "video-hlg" to ("video-tech" to "HLG"),
    "custom_hevc_15" to ("video-codec" to "HEVC"),
    "custom_avc_16" to ("video-codec" to "AVC"),
    "f9" to ("video-codec" to "AV1"),
    "codec-vp9" to ("video-codec" to "VP9"),
    "codec-vvc" to ("video-codec" to "VVC"),
    "codec-mpeg2" to ("video-codec" to "MPEG-2"),
    "codec-vc1" to ("video-codec" to "VC-1"),
    "fps-120" to ("gfr" to "120 FPS"),
    "fps-60" to ("gfr" to "60 FPS"),
    "fps-50" to ("gfr" to "50 FPS"),
    "custom_dolby-atmos_19" to ("audio-tech" to "Dolby Atmos"),
    "custom_truehd_20" to ("audio-tech" to "TrueHD"),
    "custom_dolby-digital-plus_21" to ("audio-tech" to "Dolby Digital Plus"),
    "custom_dolby-digital_22" to ("audio-tech" to "Dolby Digital"),
    "custom_dts-x_23" to ("audio-tech" to "DTS:X"),
    "custom_dts-hd-master-audio_24" to ("audio-tech" to "DTS-HD MA"),
    "custom_dts-hd_25" to ("audio-tech" to "DTS-HD"),
    "custom_dts_26" to ("audio-tech" to "DTS"),
    "a-aac" to ("audio-tech" to "AAC"),
    "a-flac" to ("audio-tech" to "FLAC"),
    "a-opus" to ("audio-tech" to "OPUS"),
    "a-mp3" to ("audio-tech" to "MP3"),
    "a-pcm" to ("audio-tech" to "PCM"),
    "c7" to ("gc" to "7.1"),
    "c5" to ("gc" to "5.1"),
    "ch-61" to ("gc" to "6.1"),
    "ch-20" to ("gc" to "2.0"),
    "hw" to ("hw" to "HW"),
)

private val BUILTIN_FILTERS: Map<String, VideoTagFilter> = BUILTIN_TAGS.mapValues { (id, v) ->
    VideoTagFilter(id = id, name = v.second, groupId = v.first, imageURL = DEFAULT_TAG_IMAGE_BASE + id + ".png")
}

/** `#RRGGBB` / `#AARRGGBB` → ARGB Int；解析不了用 [fallback]。 */
fun parseTagColor(value: String?, fallback: Int): Int {
    if (value.isNullOrBlank()) return fallback
    val hex = value.removePrefix("#")
    return when (hex.length) {
        6 -> runCatching { (0xFF000000L or hex.toLong(16)).toInt() }.getOrDefault(fallback)
        8 -> runCatching { hex.toLong(16).toInt() }.getOrDefault(fallback)
        else -> fallback
    }
}

private fun textColorFor(background: Int): Int {
    val r = (background shr 16) and 0xFF
    val g = (background shr 8) and 0xFF
    val b = background and 0xFF
    val luminance = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
    return if (luminance > 0.62) 0xFF1A1A1A.toInt() else 0xFFFFFFFF.toInt()
}

/** 把一条 filter 变成可画的标签：图片优先用配置里的 imageURL，颜色回退到分组色。 */
private fun toTag(filter: VideoTagFilter, catalog: VideoTagCatalog): VideoTag {
    val group = catalog.groups.firstOrNull { it.id == filter.groupId }
        ?: DEFAULT_VIDEO_TAG_GROUPS.firstOrNull { it.id == filter.groupId }
    val groupColor = parseTagColor(group?.color, 0xFF6B7280.toInt())
    val tagColor = parseTagColor(filter.tagColor, 0)
    val background = if (tagColor ushr 24 == 0) groupColor else tagColor
    val textColor = parseTagColor(filter.textColor, 0)
    return VideoTag(
        id = filter.id,
        groupId = filter.groupId,
        label = filter.name,
        imageUrl = filter.imageURL?.takeIf { it.isNotBlank() },
        color = groupColor,
        background = background,
        textColor = if (textColor ushr 24 == 0) textColorFor(background) else textColor,
    )
}

/**
 * 编译好的正则目录。310 条正则在后台编译一次，播放时只做匹配；
 * 同一分组按配置顺序取第一条命中的标签。
 */
class VideoTagMatcher(catalog: VideoTagCatalog) {
    private class Entry(val filter: VideoTagFilter, val regex: Regex)

    private val entries: List<Entry> = catalog.filters
        .asSequence()
        .filter { it.isEnabled && it.pattern.isNotBlank() && it.groupId.isNotBlank() }
        .filter { it.type == null || it.type == "filter" }
        .mapNotNull { f -> runCatching { Entry(f, Regex(f.pattern)) }.getOrNull() }
        .toList()

    /** 每条文本分别匹配，按分组取第一条。 */
    fun match(texts: List<String>, disabledGroups: Set<String>): Map<String, VideoTagFilter> {
        if (entries.isEmpty() || texts.isEmpty()) return emptyMap()
        val candidates = texts.asSequence().map { it.take(MATCH_TEXT_LIMIT) }.filter { it.isNotBlank() }.toList()
        if (candidates.isEmpty()) return emptyMap()
        val hits = LinkedHashMap<String, VideoTagFilter>()
        for (entry in entries) {
            val group = entry.filter.groupId
            if (group in disabledGroups || hits.containsKey(group)) continue
            if (candidates.any { contains(entry.regex, it) }) hits[group] = entry.filter
        }
        return hits
    }

    private fun contains(regex: Regex, text: String): Boolean = try {
        regex.containsMatchIn(text)
    } catch (_: Exception) {
        false
    } catch (_: StackOverflowError) {
        false
    }
}

/** 标签识别：实际参数优先，正则匹配补齐来源 / 片源 / 语言这类内核拿不到的信息。 */
object VideoTagEngine {
    fun facts(
        width: Int,
        height: Int,
        videoMime: String?,
        audioMime: String?,
        colorTransfer: Int,
        frameRate: Float,
        audioChannels: Int,
        hardwareDecode: Boolean,
    ) = MediaFacts(width, height, videoMime, audioMime, colorTransfer, frameRate, audioChannels, hardwareDecode)

    /** 从片名、集名和地址里拆出要匹配的文本；URL 同时留原文和解码后的中文。 */
    fun matchTexts(vararg values: String?): List<String> = buildList {
        values.filterNotNull().map { it.trim() }.filter { it.isNotEmpty() }.forEach { add(it) }
        values.filterNotNull().filter { it.startsWith("http", ignoreCase = true) }.forEach { raw ->
            runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrNull()?.takeIf { it != raw }?.let(::add)
        }
    }.distinct()

    fun tags(
        catalog: VideoTagCatalog,
        matcher: VideoTagMatcher?,
        texts: List<String>,
        facts: MediaFacts,
        disabledGroups: Set<String> = emptySet(),
    ): List<VideoTag> {
        val byGroup = LinkedHashMap<String, VideoTag>()

        fun put(filter: VideoTagFilter) {
            if (filter.groupId in disabledGroups || filter.groupId.isBlank()) return
            if (byGroup.containsKey(filter.groupId)) return
            byGroup[filter.groupId] = toTag(filter, catalog)
        }

        derivedFilters(facts).forEach { id -> filterOf(id, catalog)?.let(::put) }
        matcher?.match(texts, disabledGroups)?.values?.forEach(::put)

        val order = (listOf("hw") + catalog.groups.ifEmpty { DEFAULT_VIDEO_TAG_GROUPS }.map { it.id })
            .distinct().withIndex().associate { it.value to it.index }
        return byGroup.values
            .sortedBy { order[it.groupId] ?: Int.MAX_VALUE }
            .take(MAX_TAGS)
    }

    /** 实际参数能确定的标签（按分组顺序）。 */
    fun derivedFilters(facts: MediaFacts): List<String> = buildList {
        if (facts.hardwareDecode) add("hw")

        val height = maxOf(facts.height, 0)
        when {
            height >= 2000 -> add("r4")
            height >= 1400 -> add("res-1440")
            height >= 1000 -> add("r1")
            height >= 700 -> add("r7")
            height > 0 -> add("res-sd")
        }

        val video = facts.videoMime.orEmpty().lowercase()
        when {
            video == MimeTypes.VIDEO_DOLBY_VISION || video.contains("dolby-vision") || video.contains("dovi") -> add("custom_dolby-vision_8")
            facts.colorTransfer == C.COLOR_TRANSFER_ST2084 -> add("custom_hdr10_10")
            facts.colorTransfer == C.COLOR_TRANSFER_HLG -> add("video-hlg")
        }
        when {
            video.contains("hevc") || video.contains("h265") || video.contains("hvc1") || video.contains("hev1") -> add("custom_hevc_15")
            video.contains("avc") || video.contains("h264") || video.contains("avc1") -> add("custom_avc_16")
            video.contains("av01") || video.contains("av1") -> add("f9")
            video.contains("vp9") -> add("codec-vp9")
            video.contains("vvc") || video.contains("h266") -> add("codec-vvc")
            video.contains("mpeg2") -> add("codec-mpeg2")
            video.contains("vc-1") || video.contains("vc1") -> add("codec-vc1")
        }

        val fps = facts.frameRate
        when {
            fps >= 100f -> add("fps-120")
            fps >= 55f -> add("fps-60")
            fps >= 45f -> add("fps-50")
        }

        audioFilter(facts.audioMime.orEmpty().lowercase())?.let(::add)

        val channels = facts.audioChannels
        when {
            channels >= 8 -> add("c7")
            channels == 7 -> add("ch-61")
            channels == 6 -> add("c5")
            channels == 2 -> add("ch-20")
        }
    }

    private fun audioFilter(mime: String): String? = when {
        mime.contains("eac3-joc") || mime.contains("e-ac-3-joc") || mime.contains("joc") -> "custom_dolby-atmos_19"
        mime.contains("eac3") || mime.contains("e-ac-3") -> "custom_dolby-digital-plus_21"
        mime.contains("truehd") || mime.contains("true-hd") -> "custom_truehd_20"
        mime.contains("dts.uhd") || mime.contains("dtsx") -> "custom_dts-x_23"
        mime.contains("dts.hd") || mime.contains("dts-hd") -> "custom_dts-hd_25"
        mime.contains("ac3") || mime.contains("ac-3") -> "custom_dolby-digital_22"
        mime.contains("dts") -> "custom_dts_26"
        mime.contains("aac") -> "a-aac"
        mime.contains("flac") -> "a-flac"
        mime.contains("opus") -> "a-opus"
        mime.contains("mpeg") || mime.contains("mp3") -> "a-mp3"
        mime.contains("pcm") || mime.contains("raw") -> "a-pcm"
        else -> null
    }

    private fun filterOf(id: String, catalog: VideoTagCatalog): VideoTagFilter? {
        val configured = catalog.filters.firstOrNull { it.id == id }
        if (configured != null) return configured.takeIf { it.isEnabled }
        return BUILTIN_FILTERS[id]
    }
}

/** 标签目录的加载状态：先用磁盘缓存，再后台刷新；正则在这里（IO 线程）编译。 */
data class VideoTagState(
    val catalog: VideoTagCatalog = VideoTagCatalog(),
    val matcher: VideoTagMatcher? = null,
    val loading: Boolean = false,
    val error: String? = null,
    /** 「网络」/「缓存」；null = 还没加载过。 */
    val source: String? = null,
) {
    val groupCount: Int get() = catalog.groups.size
    val filterCount: Int get() = catalog.filters.size
}

class VideoTagRepository(
    context: Context,
    private val client: OkHttpClient,
    private val scope: CoroutineScope,
) {
    private val dir = File(context.filesDir, "video_tags")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val _state = MutableStateFlow(VideoTagState())
    val state: StateFlow<VideoTagState> = _state.asStateFlow()

    private var loadedUrl: String? = null
    private var loadingUrl: String? = null

    /** 播放页 / 设置页进入时调用：有缓存先亮出来，再后台拉最新的；同一地址不重复拉。 */
    fun ensureLoaded(url: String = DEFAULT_VIDEO_TAG_URL) {
        val effective = url.ifBlank { DEFAULT_VIDEO_TAG_URL }
        if (effective == loadedUrl || effective == loadingUrl) return
        load(effective)
    }

    fun refresh(url: String = DEFAULT_VIDEO_TAG_URL, force: Boolean = false) {
        val effective = url.ifBlank { DEFAULT_VIDEO_TAG_URL }
        if (force) loadedUrl = null
        if (effective == loadingUrl) return
        if (!force && effective == loadedUrl) return
        load(effective)
    }

    private fun load(url: String) {
        loadingUrl = url
        scope.launch(Dispatchers.IO) {
            val cached = readCache(url)
            if (cached != null) publish(cached, "缓存")
            _state.value = _state.value.copy(loading = true, error = null)

            val fetched = fetch(url)
            if (fetched != null) {
                writeCache(url, fetched)
                publish(fetched, "网络")
            } else if (cached == null) {
                _state.value = _state.value.copy(loading = false, error = "取不到标签配置")
            } else {
                _state.value = _state.value.copy(loading = false, error = "这次没取到，先用缓存")
            }
            // 没缓存也没拉到时不记成已加载，下次进播放页再试
            if (fetched != null || cached != null) loadedUrl = url
            if (loadingUrl == url) loadingUrl = null
        }
    }

    private fun publish(catalog: VideoTagCatalog, source: String) {
        val matcher = VideoTagMatcher(catalog)
        _state.value = VideoTagState(catalog = catalog, matcher = matcher, loading = false, source = source)
    }

    private fun readCache(url: String): VideoTagCatalog? = runCatching {
        val file = cacheFile(url)
        if (!file.isFile || file.length() == 0L) return@runCatching null
        json.decodeFromString<VideoTagCatalog>(file.readText()).takeIf { it.filters.isNotEmpty() }
    }.getOrNull()

    private fun writeCache(url: String, catalog: VideoTagCatalog) = runCatching {
        dir.mkdirs()
        cacheFile(url).writeText(json.encodeToString(VideoTagCatalog.serializer(), catalog))
    }

    private fun cacheFile(url: String) = File(dir, "${url.hashCode().toUInt().toString(16)}.json")

    private fun fetch(url: String): VideoTagCatalog? = runCatching {
        val request = Request.Builder().url(url).header("Cache-Control", "no-cache").get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val body = response.body.string()
            if (body.isBlank()) return@use null
            json.decodeFromString<VideoTagCatalog>(body).takeIf { it.filters.isNotEmpty() }
        }
    }.getOrNull()
}
