package com.github.mytv.box.media

import java.text.Normalizer

/** 同目录同名字幕（S16「字幕配对」）。 */
data class SidecarSubtitle(
    val entry: MediaEntry,
    /** 文件名里视频名之后、扩展名之前的部分，如 `.zh-CN`；完全同名为空串。 */
    val suffix: String,
    /** BCP 47 风格的语言：`zh-Hans`、`zh-Hant`、`en`……；认不出为 null。 */
    val language: String?,
    /** 给人看的名字：「简体中文」「English」「中英双语」。 */
    val label: String,
    val isChinese: Boolean,
    val isForced: Boolean,
    /** 格式（扩展名）：srt / ass / ssa / vtt / sub / sup…… */
    val format: String,
)

/** 视频旁边的图片（海报、背景）。 */
data class SidecarArtwork(val entry: MediaEntry, val type: ArtworkType)

enum class ArtworkType { Poster, Fanart, Thumb, Logo, Banner, Clearart, Disc, SeasonPoster }

/**
 * 文件分类、排序与旁挂文件（字幕 / NFO / 海报）的发现规则。
 * 字幕配对规则参考 mdcz `subtitleSidecars.ts` 的思路（GPL-3.0，仅借鉴规则，未复制代码）：
 * 完全同名，或以视频名开头、紧跟分隔符再多一段后缀；若更长的同目录视频名也能配上，归那个视频。
 */
object MediaFiles {
    val VIDEO_EXTENSIONS: Set<String> = setOf(
        "mp4", "m4v", "mkv", "avi", "mov", "wmv", "asf", "flv", "f4v", "ts", "m2ts", "mts", "tp", "trp", "webm",
        "mpg", "mpeg", "mpe", "vob", "iso", "rmvb", "rm", "3gp", "3g2", "ogv", "divx", "dv", "strm",
    )
    val AUDIO_EXTENSIONS: Set<String> = setOf("mp3", "flac", "aac", "m4a", "ogg", "opus", "wav", "ape", "wma", "alac", "dsf", "dff")
    val SUBTITLE_EXTENSIONS: Set<String> = setOf("srt", "ass", "ssa", "vtt", "sub", "idx", "smi", "sami", "sup", "ttml", "dfxp", "scc", "stl", "lrc")
    val IMAGE_EXTENSIONS: Set<String> = setOf("jpg", "jpeg", "png", "webp", "bmp", "gif", "tbn", "avif")

    fun kindOf(name: String): MediaKind = when (MediaPaths.extension(name)) {
        in VIDEO_EXTENSIONS -> MediaKind.Video
        in AUDIO_EXTENSIONS -> MediaKind.Audio
        in SUBTITLE_EXTENSIONS -> MediaKind.Subtitle
        in IMAGE_EXTENSIONS -> MediaKind.Image
        "nfo" -> MediaKind.Nfo
        else -> MediaKind.Other
    }

    fun isVideo(name: String): Boolean = MediaPaths.extension(name) in VIDEO_EXTENSIONS

    fun isSubtitle(name: String): Boolean = MediaPaths.extension(name) in SUBTITLE_EXTENSIONS

    /** 按扩展名猜 MIME；播放器据此选解封装器。 */
    fun mimeType(name: String): String? = when (MediaPaths.extension(name)) {
        "mp4", "m4v" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "avi", "divx" -> "video/x-msvideo"
        "mov" -> "video/quicktime"
        "wmv", "asf" -> "video/x-ms-wmv"
        "flv", "f4v" -> "video/x-flv"
        "ts", "m2ts", "mts", "tp", "trp" -> "video/mp2t"
        "mpg", "mpeg", "mpe", "vob" -> "video/mpeg"
        "3gp" -> "video/3gpp"
        "3g2" -> "video/3gpp2"
        "ogv" -> "video/ogg"
        "rmvb", "rm" -> "application/vnd.rn-realmedia-vbr"
        "iso" -> "application/x-iso9660-image"
        "m3u8" -> "application/vnd.apple.mpegurl"
        "mp3" -> "audio/mpeg"
        "flac" -> "audio/flac"
        "aac" -> "audio/aac"
        "m4a" -> "audio/mp4"
        "ogg", "opus" -> "audio/ogg"
        "wav" -> "audio/wav"
        "srt" -> "application/x-subrip"
        "ass", "ssa" -> "text/x-ssa"
        "vtt" -> "text/vtt"
        "ttml", "dfxp" -> "application/ttml+xml"
        "jpg", "jpeg", "tbn" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        "nfo", "xml" -> "text/xml"
        "txt" -> "text/plain"
        else -> null
    }

    // ------------------------------------------------------------------ 排序

    enum class SortKey { Name, Size, Modified }

    /** 自然序比较（`E2` < `E10`），忽略大小写；目录在前由 [sorted] 决定。 */
    val naturalOrder: Comparator<String> = Comparator { a, b -> compareNatural(a, b) }

    /** S16 默认：文件夹在前、按名称升序（自然序）。 */
    fun sorted(
        entries: List<MediaEntry>,
        key: SortKey = SortKey.Name,
        ascending: Boolean = true,
        foldersFirst: Boolean = true,
    ): List<MediaEntry> {
        val byKey: Comparator<MediaEntry> = when (key) {
            SortKey.Name -> Comparator { a, b -> compareNatural(a.name, b.name) }
            SortKey.Size -> compareBy<MediaEntry> { it.size }.thenComparator { a, b -> compareNatural(a.name, b.name) }
            SortKey.Modified -> compareBy<MediaEntry> { it.modified ?: 0L }.thenComparator { a, b -> compareNatural(a.name, b.name) }
        }
        val directional = if (ascending) byKey else byKey.reversed()
        val comparator = if (foldersFirst) compareBy<MediaEntry> { !it.isDirectory }.then(directional) else directional
        return entries.sortedWith(comparator)
    }

    private fun compareNatural(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                val si = i
                val sj = j
                while (i < a.length && a[i].isDigit()) i++
                while (j < b.length && b[j].isDigit()) j++
                val na = a.substring(si, i).trimStart('0')
                val nb = b.substring(sj, j).trimStart('0')
                if (na.length != nb.length) return na.length - nb.length
                val c = na.compareTo(nb)
                if (c != 0) return c
            } else {
                val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (c != 0) return c
                i++
                j++
            }
        }
        return (a.length - i) - (b.length - j)
    }

    // ------------------------------------------------------------------ 旁挂文件

    private fun nfc(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFC)

    private const val SIDE_SEPARATORS = "-_. "

    /** [sidecarBase] 是否属于视频 [videoBase]；返回后缀（同名为空串），不属于返回 null。 */
    private fun matchSidecar(sidecarBase: String, videoBase: String): String? {
        val s = nfc(sidecarBase)
        val v = nfc(videoBase)
        if (s.equals(v, ignoreCase = true)) return ""
        if (s.length <= v.length || !s.regionMatches(0, v, 0, v.length, ignoreCase = true)) return null
        val suffix = s.substring(v.length)
        if (suffix[0] !in SIDE_SEPARATORS) return null
        // `视频 (1).srt` 这种是另一份副本，不算
        if (suffix.trimStart().startsWith("(") && suffix.trim().removePrefix("(").takeWhile(Char::isDigit).isNotEmpty()) return null
        return suffix
    }

    /**
     * 同目录的配对字幕：完全同名，或 `视频名 + 分隔符 + 语言等后缀`。
     * 同目录里更长的视频名也能配上时，字幕归那个视频（`a.mkv` 与 `a.part2.mkv` 的字幕不串）。
     */
    fun findSubtitles(video: MediaEntry, siblings: List<MediaEntry>): List<SidecarSubtitle> {
        val videoBase = MediaPaths.baseName(video.name)
        val otherVideos = siblings.filter { !it.isDirectory && it.path != video.path && isVideo(it.name) }
            .map { MediaPaths.baseName(it.name) }
        return siblings.asSequence()
            .filter { !it.isDirectory && isSubtitle(it.name) && MediaPaths.extension(it.name) != "idx" }
            .mapNotNull { sub ->
                val subBase = MediaPaths.baseName(sub.name)
                val suffix = matchSidecar(subBase, videoBase) ?: return@mapNotNull null
                val ownedByLonger = otherVideos.any { other -> other.length > videoBase.length && matchSidecar(subBase, other) != null }
                if (ownedByLonger) return@mapNotNull null
                describeSubtitle(sub, suffix)
            }
            .sortedWith(compareByDescending<SidecarSubtitle> { subtitleRank(it) }.thenBy { it.entry.name })
            .toList()
    }

    /** 默认选中：简体中文 > 中英双语 > 其它中文 > 第一个。 */
    fun preferredSubtitle(subtitles: List<SidecarSubtitle>): SidecarSubtitle? = subtitles.maxByOrNull(::subtitleRank)

    private fun subtitleRank(s: SidecarSubtitle): Int = when {
        s.isForced -> 0
        s.language == "zh-Hans" && s.label == "中英双语" -> 9
        s.language == "zh-Hans" -> 10
        s.language == "zh-Hant" -> 8
        s.isChinese -> 7
        s.language == null -> 3
        else -> 2
    } * 10 + when (s.format) {
        "ass", "ssa" -> 3
        "srt" -> 2
        "vtt" -> 1
        else -> 0
    }

    private data class Lang(val code: String, val label: String, val chinese: Boolean)

    private val LANG_TOKENS: Map<String, Lang> = buildMap {
        val hans = Lang("zh-Hans", "简体中文", true)
        val hant = Lang("zh-Hant", "繁体中文", true)
        val bi = Lang("zh-Hans", "中英双语", true)
        listOf("zh-cn", "zh_cn", "zh-hans", "zh_hans", "zh-sg", "chs", "sc", "gb", "简体", "简中", "简", "中文", "中字", "chinese", "zh", "chi", "zho", "cn", "简体中文")
            .forEach { put(it, hans) }
        listOf("zh-tw", "zh_tw", "zh-hk", "zh_hk", "zh-hant", "zh_hant", "cht", "tc", "big5", "繁体", "繁體", "繁中", "繁", "繁体中文", "繁體中文")
            .forEach { put(it, hant) }
        listOf("chs&eng", "chs.eng", "chs_eng", "chs-eng", "简英", "中英", "双语", "雙語", "简英双语", "中英双语", "chi&eng", "zh-en", "bilingual")
            .forEach { put(it, bi) }
        listOf("en", "eng", "english", "en-us", "en_us", "en-gb").forEach { put(it, Lang("en", "English", false)) }
        listOf("ja", "jp", "jpn", "japanese", "日语", "日文").forEach { put(it, Lang("ja", "日本語", false)) }
        listOf("ko", "kor", "korean", "韩语", "韩文").forEach { put(it, Lang("ko", "한국어", false)) }
        listOf("fr", "fre", "fra", "french").forEach { put(it, Lang("fr", "Français", false)) }
        listOf("de", "ger", "deu", "german").forEach { put(it, Lang("de", "Deutsch", false)) }
        listOf("es", "spa", "spanish").forEach { put(it, Lang("es", "Español", false)) }
        listOf("ru", "rus", "russian").forEach { put(it, Lang("ru", "Русский", false)) }
        listOf("it", "ita", "italian").forEach { put(it, Lang("it", "Italiano", false)) }
        listOf("pt", "por", "portuguese", "pt-br").forEach { put(it, Lang("pt", "Português", false)) }
        listOf("th", "tha", "thai").forEach { put(it, Lang("th", "ไทย", false)) }
        listOf("vi", "vie").forEach { put(it, Lang("vi", "Tiếng Việt", false)) }
    }

    /** 从后缀（`.zh-CN.forced`、`.chs&eng`、`.简体`）认语言。 */
    fun describeSubtitle(entry: MediaEntry, suffix: String): SidecarSubtitle {
        val lower = suffix.lowercase()
        val tokens = lower.split('.', '_', ' ', '[', ']', '(', ')').map { it.trim('-') }.filter(String::isNotEmpty)
        val forced = tokens.any { it == "forced" || it == "强制" }
        // 先整体匹配（`chs&eng`、`zh-cn`），再逐段匹配，最后按连字符拆（`en-us`）
        val whole = lower.trim('.', '-', '_', ' ')
        val lang = LANG_TOKENS[whole]
            ?: tokens.firstNotNullOfOrNull { LANG_TOKENS[it] }
            ?: tokens.flatMap { it.split('-') }.firstNotNullOfOrNull { LANG_TOKENS[it] }
        val format = MediaPaths.extension(entry.name)
        val label = lang?.label ?: if (suffix.isEmpty()) "同名字幕" else suffix.trim('.', '-', '_', ' ')
        return SidecarSubtitle(entry, suffix, lang?.code, label, lang?.chinese ?: false, forced, format)
    }

    /** NFO：`<视频名>.nfo`，或目录里只有这一个视频时的 `movie.nfo`（光盘目录也用它）。 */
    fun findNfo(video: MediaEntry, siblings: List<MediaEntry>): MediaEntry? {
        val base = MediaPaths.baseName(video.name)
        val nfos = siblings.filter { !it.isDirectory && MediaPaths.extension(it.name) == "nfo" }
        nfos.firstOrNull { MediaPaths.baseName(it.name).equals(base, ignoreCase = true) }?.let { return it }
        val videoCount = siblings.count { !it.isDirectory && isVideo(it.name) }
        return if (videoCount <= 1) nfos.firstOrNull { it.name.equals("movie.nfo", ignoreCase = true) } else null
    }

    /** 剧集目录的 `tvshow.nfo`。 */
    fun findTvShowNfo(entries: List<MediaEntry>): MediaEntry? =
        entries.firstOrNull { !it.isDirectory && it.name.equals("tvshow.nfo", ignoreCase = true) }

    /**
     * 视频旁的海报 / 背景：`<视频名>-poster.jpg`、`<视频名>-fanart.jpg`、`<视频名>.jpg`；
     * 目录里只有一个视频时再认 `poster.jpg`、`folder.jpg`、`cover.jpg`、`fanart.jpg`、`backdrop.jpg`……
     */
    fun findArtwork(video: MediaEntry, siblings: List<MediaEntry>): List<SidecarArtwork> {
        val base = MediaPaths.baseName(video.name).lowercase()
        val images = siblings.filter { !it.isDirectory && MediaPaths.extension(it.name) in IMAGE_EXTENSIONS }
        val single = siblings.count { !it.isDirectory && isVideo(it.name) } <= 1
        val result = mutableListOf<SidecarArtwork>()
        for (image in images) {
            val name = MediaPaths.baseName(image.name).lowercase()
            val type = when {
                name == "$base-poster" || name == "$base.poster" || name == base -> ArtworkType.Poster
                name == "$base-fanart" || name == "$base.fanart" || name == "$base-backdrop" -> ArtworkType.Fanart
                name == "$base-thumb" || name == "$base-landscape" -> ArtworkType.Thumb
                name == "$base-clearlogo" || name == "$base-logo" -> ArtworkType.Logo
                single -> folderArtworkType(name)
                else -> null
            }
            if (type != null) result += SidecarArtwork(image, type)
        }
        return result.sortedBy { it.type.ordinal }
    }

    /** 目录级图片：`poster.jpg`、`folder.jpg`、`fanart.jpg`、`season01-poster.jpg`…… */
    fun findFolderArtwork(entries: List<MediaEntry>): List<SidecarArtwork> = entries
        .filter { !it.isDirectory && MediaPaths.extension(it.name) in IMAGE_EXTENSIONS }
        .mapNotNull { image -> folderArtworkType(MediaPaths.baseName(image.name).lowercase())?.let { SidecarArtwork(image, it) } }
        .sortedBy { it.type.ordinal }

    private fun folderArtworkType(name: String): ArtworkType? = when {
        name in setOf("poster", "folder", "cover", "default", "movie", "show") -> ArtworkType.Poster
        name in setOf("fanart", "backdrop", "background", "art") -> ArtworkType.Fanart
        name in setOf("thumb", "landscape") -> ArtworkType.Thumb
        name in setOf("logo", "clearlogo") -> ArtworkType.Logo
        name == "banner" -> ArtworkType.Banner
        name == "clearart" -> ArtworkType.Clearart
        name == "disc" || name == "discart" -> ArtworkType.Disc
        SEASON_POSTER.matches(name) -> ArtworkType.SeasonPoster
        else -> null
    }

    private val SEASON_POSTER = Regex("""season(\d{1,3}|-specials|-all)(-poster)?""")

    // ------------------------------------------------------------------ 刮削时忽略的东西

    private val IGNORED_DIRS = setOf(
        "@eadir", "#recycle", "\$recycle.bin", "system volume information", ".trash", ".trashes", "lost+found",
        "#snapshot", ".@__thumb", ".appledouble", "@recycle", ".deletedbytmm",
    )

    /** 花絮 / 预告这类附加内容目录（Jellyfin / Kodi 的约定名 + 中文）。 */
    private val EXTRAS_DIRS = setOf(
        "extras", "extra", "featurettes", "featurette", "behind the scenes", "deleted scenes", "interviews", "scenes",
        "shorts", "trailers", "trailer", "samples", "sample", "other", "others", "bonus", "specials features",
        "花絮", "预告", "预告片", "幕后", "特典", "样片",
    )

    /** 刮削时不进的目录：系统目录、隐藏目录、花絮目录、光盘结构内部。 */
    fun isIgnoredDirectory(name: String, extraIgnoreWords: Collection<String> = emptyList()): Boolean {
        val n = name.trim().lowercase()
        if (n.startsWith('.') || n in IGNORED_DIRS || n in EXTRAS_DIRS) return true
        return extraIgnoreWords.any { it.isNotBlank() && n.contains(it.trim().lowercase()) }
    }

    private val SAMPLE_NAME = Regex("""(^|[-_. \[(])(sample|trailer|预告片?|样片)([-_. \])]|$)""", RegexOption.IGNORE_CASE)

    /** 刮削时跳过的视频：样片、预告、`.` 开头、用户的忽略词。 */
    fun isIgnoredVideo(name: String, extraIgnoreWords: Collection<String> = emptyList()): Boolean {
        if (name.startsWith('.')) return true
        val base = MediaPaths.baseName(name)
        if (SAMPLE_NAME.containsMatchIn(base)) return true
        val lower = base.lowercase()
        return extraIgnoreWords.any { it.isNotBlank() && lower.contains(it.trim().lowercase()) }
    }
}
