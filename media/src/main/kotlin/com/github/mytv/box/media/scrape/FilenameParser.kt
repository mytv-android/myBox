package com.github.mytv.box.media.scrape

import com.github.mytv.box.media.MediaPaths
import java.text.Normalizer

/** 文件名认出来的是电影还是某一集。 */
enum class MediaGuess { Movie, Episode }

/**
 * 文件名 / 目录名解析结果（S21「识别结果」里的 Chip：片名、年份、集数、画质）。
 * 季号缺省（只有集号）时为 null，由调用方按第 1 季处理；特别篇季号为 0。
 */
data class ParsedName(
    /** 主片名（有中文时是中文名）。空串 = 认不出片名（如手机录像 `VID_20240513`）。 */
    val title: String,
    /** 另一种语言的片名（中英双语文件名里的英文名）。 */
    val originalTitle: String? = null,
    /** 其它可以拿去搜索的名字（目录名等）。 */
    val alternativeTitles: List<String> = emptyList(),
    val year: Int? = null,
    val season: Int? = null,
    val episode: Int? = null,
    /** 多集文件（`S01E01-E02`）的最后一集。 */
    val episodeEnd: Int? = null,
    val episodeTitle: String? = null,
    /** 分段（CD1 / Part2 / Disc1）。 */
    val part: Int? = null,
    /** `2160p` / `1080p` / `720p`…… */
    val resolution: String? = null,
    /** `BluRay` / `WEB-DL` / `REMUX`…… */
    val source: String? = null,
    val videoCodec: String? = null,
    val audio: String? = null,
    /** `HDR10` / `HDR10+` / `DV` / `HLG` / `HDR`。 */
    val hdr: String? = null,
    val releaseGroup: String? = null,
    val guess: MediaGuess = MediaGuess.Movie,
    /** 片名取自目录名（文件名太笼统）。 */
    val titleFromFolder: Boolean = false,
    /** 手机 / 相机录像（`VID_20240513`），不去刮削。 */
    val isPersonalVideo: Boolean = false,
) {
    val isEpisode: Boolean get() = guess == MediaGuess.Episode

    /** 去重后的搜索词：主片名、原名、其它名字。 */
    val searchTitles: List<String>
        get() = (listOf(title) + listOfNotNull(originalTitle) + alternativeTitles).map(String::trim).filter(String::isNotEmpty).distinctBy { it.lowercase() }
}

/**
 * 文件名解析（S21「识别文件名」）：拆掉发布组、广告站点、画质 / 片源 / 编码 / HDR / 音轨 / 字幕标签，
 * 取出片名（中英双语分开）、年份、季集（`S01E02`、`1x02`、`第2集`、`EP02`、动画的 ` - 04` 与 `[04]`、
 * Season 目录、特别篇 / SP → 第 0 季）、分段（CD1 / Part2 / Disc1）。文件名太笼统（`VIDEO_TS`、`BDMV`、纯数字、
 * `movie`）时改用所在目录名。
 *
 * 规则参考了 mdcz `utils/number.ts` 的「先去噪再取号」流程（GPL-3.0，只借鉴思路，番号规则不适用于普通影视，未复制代码）。
 */
object FilenameParser {

    /**
     * 解析一个位置路径（或单纯的文件名）。[rootDepth] 是扫描根目录的层数：根目录及以上的目录名
     * 不参与（避免把「电影」「剧集」这种分类目录当片名）。
     */
    fun parse(path: String, rootDepth: Int = 0): ParsedName {
        val segments = MediaPaths.segments(path)
        if (segments.isEmpty()) return ParsedName("")
        val fileName = segments.last()
        val folders = segments.dropLast(1).drop(rootDepth)
        return parse(fileName, folders)
    }

    /** [folders] 从外到内（最后一个是文件所在目录）。 */
    fun parse(fileName: String, folders: List<String>): ParsedName {
        val base = if (MediaPaths.extension(fileName).let { it.isNotEmpty() && it.length <= 5 && !it.all(Char::isDigit) }) MediaPaths.baseName(fileName) else fileName
        val file = analyze(base)
        val context = folderContext(folders)

        if (PERSONAL_VIDEO.containsMatchIn(normalizeWidth(base))) {
            return file.toParsed(title = "", isPersonal = true)
        }

        // 纯数字文件名（`01.mkv`）笼统；但另有年份时数字就是片名（`2012.2009.mkv`、`1917 (2019).mkv`）
        val generic = file.title.isEmpty() || GENERIC_NAME.matches(file.title.replace(" ", "_")) || file.title.all { it.isDigit() || it == ' ' } && file.year == null
        var season = file.season ?: context.season
        val episodeFromNumber = if (file.episode == null && generic && context.inShow) LEADING_NUMBER.find(normalizeWidth(base))?.groupValues?.get(1)?.toIntOrNull() else null
        val episode = file.episode ?: episodeFromNumber
        val special = file.special || context.special
        if (special && season == null) season = 0
        val isEpisode = episode != null || special && (file.episode != null || context.inShow) || file.season != null && file.episode != null

        var title = file.title
        var original = file.originalTitle
        val alternatives = mutableListOf<String>()
        var fromFolder = false
        val folderTitle = context.title
        if (generic || title.isEmpty()) {
            if (folderTitle != null) {
                title = folderTitle.title
                original = folderTitle.originalTitle
                fromFolder = true
            } else if (file.title.isNotEmpty() && !file.title.all(Char::isDigit)) {
                title = file.title
            } else {
                title = ""
            }
        } else if (folderTitle != null) {
            // 剧集：目录名通常是更干净的剧名；电影：目录名也可能是另一种语言的片名
            for (t in listOfNotNull(folderTitle.title, folderTitle.originalTitle)) if (!t.equals(title, true) && !t.equals(original, true)) alternatives += t
        }
        val year = file.year ?: folderTitle?.year
        return ParsedName(
            title = title,
            originalTitle = original?.takeIf { !it.equals(title, ignoreCase = true) },
            alternativeTitles = alternatives,
            year = year,
            season = if (isEpisode) season else null,
            episode = if (isEpisode) episode else null,
            episodeEnd = if (isEpisode) file.episodeEnd else null,
            episodeTitle = if (isEpisode) file.episodeTitle else null,
            part = file.part,
            resolution = file.resolution,
            source = file.source,
            videoCodec = file.videoCodec,
            audio = file.audio,
            hdr = file.hdr,
            releaseGroup = file.releaseGroup,
            guess = if (isEpisode) MediaGuess.Episode else MediaGuess.Movie,
            titleFromFolder = fromFolder,
        )
    }

    /** 单独解析一个目录名（「北纬零度 (2025)」「Breaking.Bad.S01.1080p」）。 */
    fun parseFolder(name: String): ParsedName = analyze(name).toParsed(title = null, isPersonal = false)

    /** 目录是不是季目录（Season 1 / S01 / 第一季 / Specials / 特别篇），是的话返回季号。 */
    fun seasonOfFolder(name: String): Int? {
        val n = normalizeWidth(name).trim()
        SPECIAL_FOLDER.matchEntire(n)?.let { return 0 }
        SEASON_FOLDER.matchEntire(n)?.let { m -> return (m.groupValues[1].ifEmpty { m.groupValues[2] }).let(::chineseNumber) }
        return null
    }

    // ============================================================================================ 内部

    private data class FolderTitle(val title: String, val originalTitle: String?, val year: Int?)

    private data class FolderContext(val title: FolderTitle?, val season: Int?, val special: Boolean, val inShow: Boolean)

    private fun folderContext(folders: List<String>): FolderContext {
        var season: Int? = null
        var special = false
        var inShow = false
        for (folder in folders.asReversed()) {
            val s = seasonOfFolder(folder)
            if (s != null) {
                if (season == null) season = s
                if (s == 0) special = true
                inShow = true
                continue
            }
            val n = normalizeWidth(folder).trim()
            if (STRUCTURAL_FOLDER.matches(n) || CATEGORY_FOLDER.matches(n.lowercase())) continue
            val a = analyze(folder)
            if (a.title.isEmpty() || GENERIC_NAME.matches(a.title.replace(" ", "_")) || a.title.all(Char::isDigit) && a.year == null) continue
            if (a.season != null && season == null) season = a.season
            if (a.season != null || a.episode != null) inShow = true
            return FolderContext(FolderTitle(a.title, a.originalTitle, a.year), season, special, inShow)
        }
        return FolderContext(null, season, special, inShow)
    }

    private class Analysis(
        val title: String,
        val originalTitle: String?,
        val year: Int?,
        val season: Int?,
        val episode: Int?,
        val episodeEnd: Int?,
        val episodeTitle: String?,
        val special: Boolean,
        val part: Int?,
        val resolution: String?,
        val source: String?,
        val videoCodec: String?,
        val audio: String?,
        val hdr: String?,
        val releaseGroup: String?,
    ) {
        fun toParsed(title: String?, isPersonal: Boolean): ParsedName = ParsedName(
            title = title ?: this.title,
            originalTitle = if (title == null) originalTitle else null,
            year = year,
            season = season ?: if (special) 0 else null,
            episode = episode,
            episodeEnd = episodeEnd,
            episodeTitle = episodeTitle,
            part = part,
            resolution = resolution,
            source = source,
            videoCodec = videoCodec,
            audio = audio,
            hdr = hdr,
            releaseGroup = releaseGroup,
            guess = if (episode != null) MediaGuess.Episode else MediaGuess.Movie,
            isPersonalVideo = isPersonal,
        )
    }

    /** 一处标记在文本里的位置；[cuts] = 片名到这里为止。 */
    private class Mark(val start: Int, val end: Int, val cuts: Boolean = true)

    private fun analyze(raw: String): Analysis {
        var s = normalizeWidth(raw)
        // ---- 1. 广告站点、发布组、方括号段
        s = AD_PREFIX.replace(s, "")
        s = DOMAIN.replace(s, " ")
        var group: String? = null
        var bracketTitle: String? = null
        var bracketEpisode: Int? = null
        var bracketYear: Int? = null
        val bracketTags = StringBuilder()
        LEADING_GROUP.find(s)?.let { m ->
            val inner = m.groupValues[1].trim()
            if (!isTagText(inner) && inner.toIntOrNull() == null && !isAdText(inner)) {
                group = inner
                s = s.substring(m.range.last + 1)
            }
        }
        s = BRACKET.replace(s) { m ->
            val inner = m.value.substring(1, m.value.length - 1).trim()
            val number = NUMBER_ONLY.matchEntire(inner)?.groupValues?.get(1)?.toIntOrNull()
            when {
                inner.isEmpty() || isAdText(inner) -> " "
                YEAR_ONLY.matches(inner) -> {
                    if (bracketYear == null) bracketYear = inner.toInt()
                    " \u0001 " // 年份占位：片名到这里为止
                }
                number != null && inner.length <= 4 && number !in RESOLUTION_NUMBERS -> {
                    if (bracketEpisode == null) bracketEpisode = number
                    " \u0001 "
                }
                isTagText(inner) || NOISE_WORD.containsMatchIn(inner) && inner.length <= 12 -> {
                    bracketTags.append(' ').append(inner)
                    " \u0001 "
                }
                else -> {
                    if (bracketTitle == null) bracketTitle = inner
                    " \u0002$inner\u0002 "
                }
            }
        }
        // 方括号里的片名（`[SweetSub][Mono][01]`）：方括号外没有片名时才用
        val outside = s.replace(Regex("\u0002[^\u0002]*\u0002"), " ").replace('\u0001', ' ').trim(' ', '.', '_', '-')
        s = if (outside.isEmpty() || outside.all { !it.isLetter() }) s.replace("\u0002", "") else s.replace(Regex("\u0002[^\u0002]*\u0002"), " ")

        // ---- 2. 结尾的发布组（`x264-SPARKS`、`-FRDS`、`@HDHome`）
        TRAILING_GROUP.find(s)?.let { m ->
            val candidate = m.groupValues[1]
            // `-E02`（多集）、`-1080p`（标签）不是发布组，原样留给后面的规则
            if (!isTagText(candidate) && !EPISODE_TOKEN.matches(candidate) && candidate.length in 2..20) {
                if (group == null) group = candidate
                s = s.substring(0, m.range.first)
            }
        }

        // ---- 3. 找各类标记
        val marks = mutableListOf<Mark>()
        var season: Int? = null
        var episode: Int? = null
        var episodeEnd: Int? = null
        var special = false
        var part: Int? = null
        var episodeMarkEnd = -1

        fun episodeAt(start: Int, end: Int) {
            marks += Mark(start, end)
            if (episodeMarkEnd < 0) episodeMarkEnd = end
        }

        SXXEYY.find(s)?.let { m ->
            season = m.groupValues[1].toInt()
            episode = m.groupValues[2].toInt()
            episodeEnd = (m.groupValues[3].ifEmpty { m.groupValues[4] }).toIntOrNull()?.takeIf { it > episode!! }
            episodeAt(m.range.first, m.range.last + 1)
        }
        if (episode == null) NXM.find(s)?.let { m ->
            season = m.groupValues[1].toInt()
            episode = m.groupValues[2].toInt()
            episodeAt(m.range.first, m.range.last + 1)
        }
        CN_SEASON.find(s)?.let { m ->
            if (season == null) season = chineseNumber(m.groupValues[1])
            marks += Mark(m.range.first, m.range.last + 1)
        }
        if (season == null) SEASON_WORD.find(s)?.let { m ->
            season = m.groupValues[1].toInt()
            marks += Mark(m.range.first, m.range.last + 1)
        }
        if (episode == null) CN_EPISODE.find(s)?.let { m ->
            episode = chineseNumber(m.groupValues[1])
            episodeAt(m.range.first, m.range.last + 1)
        }
        if (episode == null) EP.find(s)?.let { m ->
            episode = m.groupValues[1].toInt()
            episodeEnd = m.groupValues[2].toIntOrNull()?.takeIf { it > episode!! }
            episodeAt(m.range.first, m.range.last + 1)
        }
        if (season == null && episode == null) SEASON_ONLY.find(s)?.let { m ->
            season = m.groupValues[1].toInt()
            marks += Mark(m.range.first, m.range.last + 1)
        }
        if (episode == null) ANIME_DASH.find(s)?.let { m ->
            episode = m.groupValues[1].toInt()
            episodeAt(m.range.first, m.range.last + 1)
        }
        SPECIAL.find(s)?.let { m ->
            special = true
            if (episode == null) m.groupValues[2].toIntOrNull()?.let { episode = it }
            marks += Mark(m.range.first, m.range.last + 1)
            if (episodeMarkEnd < 0) episodeMarkEnd = m.range.last + 1
        }
        if (season == 0) special = true
        if (episode == null && bracketEpisode != null) episode = bracketEpisode

        // 年份：「前面有片名」的年份里，取标签 / 集号之前的最后一个
        // （`2012.2009` → 片名 2012、年份 2009；`Blade.Runner.2049.2017.2160p` → 年份 2017）
        var year: Int? = null
        val tagStart = (marks.map { it.start } + listOf(RESOLUTION, SOURCE, VIDEO_CODEC, HDR, STRONG_TAG).mapNotNull { it.find(s)?.range?.first })
            .minOrNull() ?: s.length
        val years = YEAR.findAll(s).filter { m ->
            val before = s.substring(0, m.range.first).trim(' ', '.', '_', '-', '(', '[')
            before.isNotEmpty() && !before.all { it == '\u0001' || it == ' ' }
        }.toList()
        (years.lastOrNull { it.range.first < tagStart } ?: years.firstOrNull())?.let { m ->
            year = m.groupValues[1].toInt()
            marks += Mark(m.range.first, m.range.last + 1)
        }
        if (year == null) year = bracketYear

        // 画质 / 片源 / 编码 / 音轨 / HDR / 其它标签
        var resolution: String? = null
        RESOLUTION.find(s)?.let { m ->
            resolution = m.groupValues[1].lowercase().let { if (it.endsWith("i")) it.dropLast(1) + "p" else it }
            marks += Mark(m.range.first, m.range.last + 1)
        }
        if (resolution == null) RESOLUTION_WORD.find(s)?.let { m ->
            resolution = when (m.groupValues[1].uppercase()) {
                "8K" -> "4320p"
                else -> "2160p"
            }
            marks += Mark(m.range.first, m.range.last + 1)
        }
        DIMENSIONS.find(s + " " + bracketTags)?.let { m ->
            if (resolution == null) resolution = heightLabel(m.groupValues[2].toInt())
        }
        if (resolution == null) RESOLUTION.find(bracketTags)?.let { resolution = it.groupValues[1].lowercase() }
        val sourceMatch = SOURCE.find(s) ?: SOURCE.find(bracketTags)
        val source = sourceMatch?.let { canonicalSource(it.groupValues[1]) }
        SOURCE.findAll(s).forEach { marks += Mark(it.range.first, it.range.last + 1) }
        val codecMatch = VIDEO_CODEC.find(s) ?: VIDEO_CODEC.find(bracketTags)
        val videoCodec = codecMatch?.let { canonicalCodec(it.groupValues[1]) }
        VIDEO_CODEC.findAll(s).forEach { marks += Mark(it.range.first, it.range.last + 1) }
        val audioMatch = AUDIO.find(s) ?: AUDIO.find(bracketTags)
        val audio = audioMatch?.value?.trim()
        AUDIO.findAll(s).forEach { marks += Mark(it.range.first, it.range.last + 1) }
        val hdrMatches = (HDR.findAll(s) + HDR.findAll(bracketTags)).map { it.groupValues[1] }.toList()
        val hdr = canonicalHdr(hdrMatches)
        HDR.findAll(s).forEach { marks += Mark(it.range.first, it.range.last + 1) }
        STRONG_TAG.findAll(s).forEach { marks += Mark(it.range.first, it.range.last + 1) }
        s.indexOf('\u0001').takeIf { it >= 0 }?.let { marks += Mark(it, it + 1) }

        // 分段：CD / DISC 任何位置都算；PART 只在年份或其它标签之后、或在结尾时才算（否则是片名的一部分）
        PART.findAll(s).forEach { m ->
            val word = m.groupValues[1].uppercase()
            val n = m.groupValues[2].toIntOrNull() ?: return@forEach
            val firstCut = marks.filter { it.cuts }.minOfOrNull { it.start } ?: Int.MAX_VALUE
            val strong = word.startsWith("CD") || word.startsWith("DIS")
            if (strong || m.range.first >= firstCut || m.range.last + 1 >= s.trimEnd().length) {
                if (part == null) part = n
                marks += Mark(m.range.first, m.range.last + 1)
            }
        }

        // ---- 4. 片名 = 第一个标记之前的部分；集标题 = 集标记之后到下一个标记之前
        val cut = marks.filter { it.cuts }.minOfOrNull { it.start } ?: s.length
        var titleText = s.substring(0, cut)
        if (titleText.isBlank() && bracketTitle != null) titleText = bracketTitle!!
        val episodeTitle = if (episodeMarkEnd in 0 until s.length) {
            val next = marks.filter { it.start >= episodeMarkEnd }.minOfOrNull { it.start } ?: s.length
            cleanTitle(s.substring(episodeMarkEnd, next)).takeIf { it.isNotEmpty() && it.any(Char::isLetter) && !NOISE_ONLY.matches(it) }
        } else {
            null
        }
        val cleaned = stripTrailingNoise(cleanTitle(titleText))
        val (primary, secondary) = splitLanguages(cleaned)
        return Analysis(
            title = primary,
            originalTitle = secondary,
            year = year,
            season = season,
            episode = episode,
            episodeEnd = episodeEnd,
            episodeTitle = episodeTitle,
            special = special,
            part = part,
            resolution = resolution,
            source = source,
            videoCodec = videoCodec,
            audio = audio,
            hdr = hdr,
            releaseGroup = group,
        )
    }

    // ============================================================================================ 清理与切分

    /** 全角 ASCII → 半角，表意空格 → 空格，Unicode NFC。中文标点「：」「·」保留。 */
    fun normalizeWidth(text: String): String {
        val sb = StringBuilder(text.length)
        for (c in Normalizer.normalize(text, Normalizer.Form.NFC)) {
            when (c) {
                '　' -> sb.append(' ')
                in '！'..'～' -> if (c == '：') sb.append(c) else sb.append((c.code - 0xFEE0).toChar())
                '【' -> sb.append('[')
                '】' -> sb.append(']')
                '（' -> sb.append('(')
                '）' -> sb.append(')')
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    private fun cleanTitle(text: String): String {
        var t = text.replace('\u0001', ' ').replace('\u0002', ' ')
        // 点和下划线当空格；但保留「H.264」之类已经被切掉的，以及缩写里的点（`Mr.`）没法区分，统一当空格
        t = t.replace('_', ' ').replace(Regex("""(?<=[^\s])\.(?=[^\s])"""), " ").replace('.', ' ')
        t = t.replace(Regex("""\s+"""), " ")
        return t.trim(' ', '-', '–', '—', ':', '：', ',', '，', '|', '/', '&', '+', '~', '(', ')', '[', ']', '{', '}', '#', '!', '·')
    }

    private fun stripTrailingNoise(title: String): String {
        var t = title
        while (true) {
            val next = TRAILING_NOISE.replace(t, "").trim(' ', '-', '–', ':', '：', ',', '，', '(', ')', '[', ']')
            if (next == t) return t
            if (next.isEmpty()) return t
            t = next
        }
    }

    /**
     * 中英双语片名拆成两段：含中日韩文字的词归「主片名」，纯拉丁词归「原名」；紧跟在中文后面的数字仍属中文名
     * （`流浪地球 2`）。`/` 分隔的两个名字直接按段分（`葬送的芙莉莲 / Sousou no Frieren`）。
     */
    fun splitLanguages(title: String): Pair<String, String?> {
        if (title.isEmpty()) return "" to null
        if (title.contains(" / ") || title.contains('/')) {
            val parts = title.split('/').map(String::trim).filter(String::isNotEmpty)
            if (parts.size >= 2) {
                val cjk = parts.firstOrNull(::hasCjk)
                val latin = parts.firstOrNull { !hasCjk(it) }
                if (cjk != null) return cjk to latin
                return parts[0] to parts[1]
            }
        }
        if (!hasCjk(title) || title.none { it.isLetter() && !isCjk(it) }) return title to null
        val tokens = title.split(' ').filter(String::isNotEmpty)
        val cjk = mutableListOf<String>()
        val latin = mutableListOf<String>()
        var lastWasCjk = false
        for (token in tokens) {
            when {
                hasCjk(token) -> {
                    cjk += token
                    lastWasCjk = true
                }
                token.all { it.isDigit() || it in "IVX" } && lastWasCjk && latin.isEmpty() -> cjk += token
                else -> {
                    latin += token
                    lastWasCjk = false
                }
            }
        }
        val primary = cjk.joinToString(" ").trim()
        val secondary = latin.joinToString(" ").trim(' ', '-', ':').takeIf { it.any(Char::isLetter) }
        return if (primary.isEmpty()) title to null else primary to secondary
    }

    fun hasCjk(s: String): Boolean = s.any(::isCjk)

    private fun isCjk(c: Char): Boolean {
        val block = Character.UnicodeBlock.of(c)
        return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
            block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A ||
            block == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS ||
            block == Character.UnicodeBlock.HIRAGANA ||
            block == Character.UnicodeBlock.KATAKANA ||
            block == Character.UnicodeBlock.HANGUL_SYLLABLES
    }

    /** 阿拉伯数字或中文数字（「十二」「一百零五」「两」）→ Int；认不出返回 null。 */
    fun chineseNumber(text: String): Int? {
        val s = text.trim()
        if (s.isEmpty()) return null
        if (s.all(Char::isDigit)) return s.toIntOrNull()
        var total = 0
        var current = 0
        for (c in s) {
            val digit = CN_DIGITS[c]
            val unit = CN_UNITS[c]
            when {
                digit != null -> current = digit
                unit != null -> {
                    total += (if (current == 0) 1 else current) * unit
                    current = 0
                }
                c.isDigit() -> current = current * 10 + (c - '0')
                else -> return null
            }
        }
        return total + current
    }

    private fun heightLabel(height: Int): String = when {
        height >= 4000 -> "4320p"
        height >= 1600 -> "2160p"
        height >= 1300 -> "1440p"
        height >= 1000 -> "1080p"
        height >= 700 -> "720p"
        else -> "${height}p"
    }

    private fun canonicalSource(raw: String): String {
        val u = raw.uppercase().replace(Regex("[ .-]"), "")
        return when {
            u.contains("REMUX") -> "REMUX"
            u.startsWith("UHDBLURAY") || u == "UHDBD" -> "UHD BluRay"
            u.contains("BLURAY") || u == "BD" || u == "BDRIP" || u == "BRRIP" -> if (u.endsWith("RIP")) "BDRip" else "BluRay"
            u == "WEBDL" || u == "WEB" -> "WEB-DL"
            u == "WEBRIP" -> "WEBRip"
            u.startsWith("HDTV") -> "HDTV"
            u == "DVDRIP" -> "DVDRip"
            u.startsWith("DVD") -> "DVD"
            u == "HDRIP" -> "HDRip"
            else -> raw
        }
    }

    private fun canonicalCodec(raw: String): String = when (raw.uppercase().replace(".", "").replace("-", "")) {
        "X264", "H264", "AVC" -> "H.264"
        "X265", "H265", "HEVC" -> "HEVC"
        "AV1" -> "AV1"
        "VP9" -> "VP9"
        "XVID" -> "XviD"
        "DIVX" -> "DivX"
        "MPEG2" -> "MPEG-2"
        "VC1" -> "VC-1"
        else -> raw
    }

    private fun canonicalHdr(found: List<String>): String? {
        if (found.isEmpty()) return null
        val u = found.map { it.uppercase().replace(" ", "").replace(".", "") }
        return when {
            u.any { it == "DV" || it == "DOVI" || it == "DOLBYVISION" } -> "DV"
            u.any { it == "HDR10+" || it == "HDR10PLUS" } -> "HDR10+"
            u.any { it == "HDR10" } -> "HDR10"
            u.any { it == "HLG" } -> "HLG"
            u.any { it == "HDR" } -> "HDR"
            else -> null
        }
    }

    private fun isAdText(text: String): Boolean = DOMAIN_ANYWHERE.containsMatchIn(text) || AD_WORD.containsMatchIn(text)

    /** 方括号里是不是纯标签（画质、编码、字幕语言、格式……）。 */
    private fun isTagText(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return true
        val tokens = t.split(Regex("""[\s_.,+&/-]+""")).filter(String::isNotEmpty)
        if (tokens.isEmpty()) return true
        return tokens.all { tok ->
            TAG_TOKEN.matches(tok) || RESOLUTION.matches(" $tok ") || NOISE_WORD.matches(tok) || DIMENSIONS.matches(tok) ||
                SOURCE.containsMatchIn(" $tok ") && tok.length <= 8 || VIDEO_CODEC.containsMatchIn(" $tok ") || AUDIO.containsMatchIn(" $tok ") ||
                HDR.containsMatchIn(" $tok ")
        }
    }

    // ============================================================================================ 规则

    private val CN_DIGITS = mapOf('零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2, '兩' to 2, '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9)
    private val CN_UNITS = mapOf('十' to 10, '拾' to 10, '百' to 100, '佰' to 100, '千' to 1000)
    private const val CN_NUM = "[0-9零〇一二两兩三四五六七八九十拾百佰千]+"

    private val RESOLUTION_NUMBERS = setOf(360, 480, 576, 720, 1080, 1440, 2160, 4320)

    /** 手机 / 相机 / 录屏文件名。 */
    private val PERSONAL_VIDEO = Regex("""^(VID|IMG|MVI|MOV|DSC|DSCF|PXL|GOPR|GX\d{2}|DJI|WP|LV|RPReplay|Screenrecorder|Screen[ _-]?Recording|wx_camera|mmexport|video)[_-]?\d{6,}""", RegexOption.IGNORE_CASE)

    /** 太笼统、不能当片名的文件名。 */
    private val GENERIC_NAME = Regex("""(?i)(video_ts|vts_\d+_\d+|bdmv|stream|index|movie|video|main|feature|title_?\d*|disc_?\d*|t\d{2})""")

    /** 形如集号的片段（`E02`、`EP12`、`S01E02`、`12`）。 */
    private val EPISODE_TOKEN = Regex("""(?i)(?:S\d{1,2})?E?P?\d{1,4}""")

    /** 文件名开头的集号（季目录里的 `01.mkv`、`01 - Pilot.mkv`）。 */
    private val LEADING_NUMBER = Regex("""^\s*[Ee]?[Pp]?(\d{1,3})(?:v\d)?(?=$|[\s._-])""")

    private val STRUCTURAL_FOLDER = Regex("""(?i)bdmv|stream|video_ts|audio_ts|certificate|playlist|clipinf|backup|any!|disc ?\d+|cd ?\d+""")

    /** 常见的分类目录名，不当片名。 */
    private val CATEGORY_FOLDER = Regex(
        """(电影|影片|剧集|电视剧|連續劇|动画|動畫|动漫|番剧|纪录片|紀錄片|综艺|綜藝|影视|影視|视频|視頻|下载|下載|媒体|媒體|华语电影|欧美电影|日韩电影|国产剧|美剧|英剧|日剧|韩剧|港剧|台剧|""" +
            """movies?|films?|tv|tv ?shows?|series|shows|anime|animation|cartoons?|documentar(y|ies)|variety|videos?|media|downloads?|complete|4k|1080p|720p|uhd|hd|new|share|public|nas|volume\d*|homes?)""",
    )

    private val SEASON_FOLDER = Regex("""(?i)(?:season|series|s)[ ._-]?(\d{1,2})|第\s*($CN_NUM)\s*[季部]|(?:season|s)\s*($CN_NUM)""")
    private val SPECIAL_FOLDER = Regex("""(?i)specials?|special features|特别篇|特別篇|番外篇?|sp|ova|season[ ._-]?0+|s0+""")

    private val AD_PREFIX = Regex("""^.{0,24}?www\.[A-Za-z0-9-]+\.(?:com|net|org|cn|cc|tv|la|me|xyz|top|vip|info|io|co)[.\s_\-\]]*""", RegexOption.IGNORE_CASE)
    private val DOMAIN = Regex("""(?i)(?:www\.)?[A-Za-z0-9-]{2,}\.(?:com|net|org|cn|cc|la|xyz|top|vip)(?![A-Za-z])""")
    private val DOMAIN_ANYWHERE = Regex("""(?i)(www\.|\.com|\.net|\.org|\.cn\b|\.cc\b|\.la\b|\.xyz|\.top\b|\.vip\b|\.mx\b|\.tv\b|http)""")
    private val AD_WORD = Regex("""发布|發佈|发布组|下载|下載|电影天堂|阳光电影|高清影视之家|迅雷|BT之家|人人影视|片源|首发|论坛|公众号|微信|QQ群|更多|免费""")

    private val LEADING_GROUP = Regex("""^\s*\[([^\[\]]{1,40})\]""")
    private val BRACKET = Regex("""\[[^\[\]]*\]|\([^()]*\)|\{[^{}]*\}""")
    private val NUMBER_ONLY = Regex("""(\d{1,4})(?:v\d)?(?:\s*END|\s*完|\s*FIN)?""", RegexOption.IGNORE_CASE)
    private val YEAR_ONLY = Regex("""(19\d{2}|20\d{2})""")
    private val TRAILING_GROUP = Regex("""(?<=[A-Za-z0-9\])])[-@]([A-Za-z][A-Za-z0-9]{1,19}|[A-Za-z0-9]{2,19}[A-Za-z][A-Za-z0-9]*)\s*$""")

    private val SXXEYY = Regex("""(?<![A-Za-z0-9])S(\d{1,2})[ ._-]?EP?(\d{1,4})(?:-?E(\d{1,4})|-(\d{1,4})(?![0-9p]))?(?![0-9])""", RegexOption.IGNORE_CASE)
    private val NXM = Regex("""(?<![0-9A-Za-z])(\d{1,2})x(\d{2,3})(?![0-9])""")
    private val SEASON_WORD = Regex("""(?<![A-Za-z])Season[ ._-]?(\d{1,2})(?![0-9])""", RegexOption.IGNORE_CASE)
    private val SEASON_ONLY = Regex("""(?<![A-Za-z0-9])S(\d{1,2})(?![0-9A-Za-z])""", RegexOption.IGNORE_CASE)
    private val CN_SEASON = Regex("""第\s*($CN_NUM)\s*季""")
    private val CN_EPISODE = Regex("""第\s*($CN_NUM)\s*[集话話回期]""")
    private val EP = Regex("""(?<![A-Za-z])EP?[ ._-]?(\d{1,4})(?:-E?P?(\d{1,4}))?(?![0-9])(?![ ._-]?bit)""", RegexOption.IGNORE_CASE)
    private val ANIME_DASH = Regex("""\s-\s(\d{1,4})(?:v\d)?(?=\s|$|\u0001|\[|\()""")
    private val SPECIAL = Regex("""(?<![A-Za-z])(SP|OVA|OAD|Special|特别篇|特別篇|番外篇?)[ ._-]?(\d{1,3})?(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)
    private val YEAR = Regex("""(?<![0-9xX×])(19\d{2}|20\d{2})(?![0-9])(?![xX×]\d)""")
    private val RESOLUTION = Regex("""(?<![0-9A-Za-z])((?:4320|2160|1440|1080|720|576|480|360)[pPiI])(?![A-Za-z0-9])""")
    private val RESOLUTION_WORD = Regex("""(?<![A-Za-z0-9])(4K|8K|UHD)(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)
    private val DIMENSIONS = Regex("""(\d{3,4})[xX×](\d{3,4})""")
    private val SOURCE = Regex(
        """(?<![A-Za-z])(UHD[ .-]?Blu[ .-]?Ray|Blu[ .-]?Ray|BDRip|BRRip|BDRemux|REMUX|WEB[ .-]?DL|WEBRip|WEB|HDTVRip|HDTV|DVDRip|DVD9|DVD5|DVD|HDRip|BD|TVRip)(?![A-Za-z])""",
        RegexOption.IGNORE_CASE,
    )
    private val VIDEO_CODEC = Regex(
        """(?<![A-Za-z0-9])(x264|x265|h\.?264|h\.?265|HEVC|AVC|AV1|VP9|XviD|DivX|MPEG-?2|VC-?1|Hi10P|(?:8|10|12)[ -]?bit)(?![A-Za-z0-9])""",
        RegexOption.IGNORE_CASE,
    )
    private val AUDIO = Regex(
        """(?<![A-Za-z])(DTS-HD[ .]?MA|DTS-HD|DTS-?X|DTS|TrueHD|Atmos|DDP|DD\+|E-?AC-?3|AC-?3|DD|AAC|FLAC|LPCM|OPUS|MP3)(?:[ .]?[0-9]\.[0-9])?(?![A-Za-z])""",
        RegexOption.IGNORE_CASE,
    )
    private val HDR = Regex("""(?<![A-Za-z])(HDR10\+|HDR10Plus|HDR10|HDR|DV|DoVi|Dolby[ .]?Vision|HLG)(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)

    /** 只当「片名到此为止」用、不记录内容的强标签。 */
    private val STRONG_TAG = Regex(
        """(?<![A-Za-z])(REPACK|PROPER|INTERNAL|UNRATED|UNCUT|REMASTERED|IMAX|AMZN|NF|DSNP|HMAX|ATVP|HULU|PCOK|PMTP|iTunes|COMPLETE|MULTi|60fps|120fps|HFR|SDR|""" +
            """国语|國語|粤语|粵語|国粤双语|国英双语|中英双语|中英字幕|中字|中文字幕|简繁|简体|繁体|内封|内嵌|双语|雙語|高清|超清|蓝光|原盘|无删减|未删减|完整版|导演剪辑版|加长版|修复版|收藏版|抢先版|TC版|""" +
            """\d{1,3}集全|全\d{1,3}集)(?![A-Za-z])""",
        RegexOption.IGNORE_CASE,
    )
    private val PART = Regex("""(?<![A-Za-z0-9])(CD|DISC|DISK|PART|PT)[ ._-]?(\d{1,2})(?![0-9])""", RegexOption.IGNORE_CASE)

    private val NOISE_WORD = Regex(
        """(?i)(chs|cht|chi|big5|gb|sc|tc|jpsc|jptc|eng|简|繁|简体|繁体|简繁|中字|中文|中英|双语|雙語|内封|內封|内嵌|外挂|字幕|特效|srt|ass|mp4|mkv|avi|end|fin|完|完结|完結|合集|v\d|srtx\d|ma|tv|web|webrip|bdrip|hevc|avc|aac|flac|yuv\d+p\d+|10bit|8bit|baha|cr|b-global|abema|netflix|ani-one)""",
    )
    private val TAG_TOKEN = Regex("""(?i)(\d{3,4}[pi]|4k|8k|x26[45]|h\.?26[45]|hevc|avc|av1|aac\d?(\.\d)?|flac|ac3|eac3|dts|truehd|atmos|opus|\d+bit|hi10p|web-?dl|webrip|bdrip|bluray|bd|dvd|hdtv|remux|hdr10?\+?|dv|hlg|sdr|chs|cht|big5|gb|eng|jp|srt|ass|mp4|mkv|v\d|end|fin|ma|\d\.\d|\d+fps|yuv\d+p\d+)""")
    private val NOISE_ONLY = Regex("""(?i)(\s|\d|[-_.]|chs|cht|big5|end|fin|v\d)+""")

    /** 片名结尾的噪声词（版本 / 语言 / 字幕说明）。 */
    private val TRAILING_NOISE = Regex(
        """(?i)[\s\-_.]*(extended|extended cut|directors? cut|director's cut|theatrical|unrated|uncut|remastered|imax|repack|proper|limited|internal|complete|multi|dual audio|""" +
            """korean|japanese|chinese|mandarin|cantonese|french|german|italian|spanish|russian|hindi|thai|""" +
            """国语|國語|粤语|粵語|国粤双语|国英双语|中英双语|中英字幕|中字|中文字幕|双语|雙語|字幕|简繁|简体|繁体|高清|超清|蓝光|无删减|未删减|完整版|导演剪辑版|加长版|修复版|收藏版|抢先版|""" +
            """hd|hq|版)$""",
    )
}
