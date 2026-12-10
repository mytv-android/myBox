package com.github.mytv.box.tvbox.subtitle

import com.github.mytv.box.tvbox.Subtitle
import java.net.URLDecoder
import java.util.Locale

/**
 * 字幕格式 → ExoPlayer（Media3）MIME（规范 §5.12 / §5.12.1：`subs[].format` 是 MIME，由扩展名转换）。
 *
 * | 扩展名 | MIME |
 * | --- | --- |
 * | `.srt` | `application/x-subrip` |
 * | `.ass` / `.ssa` | `text/x-ssa` |
 * | `.vtt` | `text/vtt` |
 * | `.ttml` / `.dfxp` / `.xml` | `application/ttml+xml` |
 * | `.sup` | `application/pgs` |
 * | `.idx` / `.sub` | `application/vobsub` |
 *
 * ⚠️ `.ttml` 必须映射到 TTML：M3 的分派表把 `.ttml` 映到 `FormatSTL` 是已知 bug（规范 §5.12.1 / §9.3 第 40 条），这里不照抄。
 * 扩展名表参考 FongMi/TV `SubtitleFile.java`（GPL-3.0），并补上位图字幕。
 */
object SubtitleFormats {
    const val SUBRIP = "application/x-subrip"
    const val SSA = "text/x-ssa"
    const val VTT = "text/vtt"
    const val TTML = "application/ttml+xml"
    const val PGS = "application/pgs"
    const val VOBSUB = "application/vobsub"

    /**
     * 按地址或文件名的扩展名取 MIME（忽略大小写、`?query` 与 `#fragment`）；扩展名不认识时再看查询参数里的提示
     * （`?ext=ass`、`&format=srt`、`?file=a.vtt` 这类）。认不出返回 null。
     */
    fun mimeType(urlOrName: String?): String? {
        val text = urlOrName?.trim().orEmpty()
        if (text.isEmpty()) return null
        val withoutFragment = text.substringBefore('#')
        val path = withoutFragment.substringBefore('?')
        extensionOf(path)?.let { ext -> BY_EXTENSION[ext]?.let { return it } }
        val query = withoutFragment.substringAfter('?', "")
        return if (query.isEmpty()) null else mimeFromQuery(query)
    }

    /** 地址/文件名是不是一个认得出的字幕文件。 */
    fun isSubtitle(urlOrName: String?): Boolean = mimeType(urlOrName) != null

    /**
     * 按内容判格式：PGS（`PG` 段头）、VobSub（MPEG-PS 包头 / `# VobSub index file`）、
     * `WEBVTT`、`[Script Info]` 等 ASS 段名、`<tt>` 根元素（TTML/DFXP）、SRT 时间轴 `00:00:01,000 --> …`。
     * 编码先经 [SubtitleCharset] 识别（UTF-16 字幕同样认得）。认不出返回 null。
     */
    fun sniff(content: ByteArray): String? {
        if (isPgs(content)) return PGS
        if (content.size >= 4 && content[0].toInt() == 0 && content[1].toInt() == 0 &&
            content[2].toInt() == 1 && (content[3].toInt() and 0xFF) == 0xBA
        ) {
            return VOBSUB
        }
        val head = if (content.size > SNIFF_BYTES) content.copyOf(SNIFF_BYTES) else content
        return sniff(SubtitleCharset.decode(head))
    }

    /** 文本版 [sniff]。 */
    fun sniff(content: String): String? {
        val head = content.take(SNIFF_CHARS).removePrefix("﻿").trimStart()
        if (head.isEmpty()) return null
        return when {
            head.startsWith("WEBVTT") -> VTT
            head.startsWith("# VobSub index file", ignoreCase = true) -> VOBSUB
            SSA_SECTION.containsMatchIn(head) -> SSA
            isTtml(head) -> TTML
            SRT_TIMING.containsMatchIn(head) -> SUBRIP
            else -> null
        }
    }

    /**
     * 综合判断：有内容时内容优先（`.srt` 后缀里装的是 WebVTT 这类情况很常见），内容认不出再看扩展名。
     * 例外：`.xml` 后缀在给了内容、内容又不是 TTML 时返回 null（多半是弹幕 XML 之类，不是字幕）。
     */
    fun resolve(urlOrName: String?, content: ByteArray? = null): String? {
        val byName = mimeType(urlOrName)
        if (content == null || content.isEmpty()) return byName
        sniff(content)?.let { return it }
        val ext = extensionOf(urlOrName?.trim().orEmpty().substringBefore('#').substringBefore('?'))
        if (ext == "xml") return null
        return byName
    }

    /**
     * 把 [format] 归一化成 MIME：已是 MIME 的原样返回（常见别名如 `text/srt`、`text/x-ass`、`text/webvtt` 换成标准值），
     * 裸扩展名（`srt`、`.ass`）按扩展名表换算；空白或认不出返回 null。
     */
    fun normalize(format: String?): String? {
        val value = format?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (value.isEmpty()) return null
        if ('/' in value) return MIME_ALIASES[value] ?: value
        return BY_EXTENSION[value.removePrefix(".")]
    }

    /**
     * 补全 [Subtitle.mimeType]：已有值时只做 [normalize]；为空时依次按内容（若给了 [content]）、`url`、`name` 判断，
     * 都认不出时按 FongMi 的做法兜底为 SubRip（ExoPlayer 外挂字幕必须带 MIME）。
     */
    fun fill(subtitle: Subtitle, content: ByteArray? = null): Subtitle {
        val current = normalize(subtitle.mimeType)
        if (current != null) return if (current == subtitle.mimeType) subtitle else subtitle.copy(mimeType = current)
        val mime = resolve(subtitle.url, content) ?: mimeType(subtitle.name) ?: SUBRIP
        return subtitle.copy(mimeType = mime)
    }

    // ---------------------------------------------------------------------------------------------

    private fun extensionOf(path: String): String? {
        val name = path.substringAfterLast('/').substringAfterLast('\\')
        val dot = name.lastIndexOf('.')
        if (dot < 0 || dot == name.length - 1) return null
        return name.substring(dot + 1).lowercase(Locale.ROOT)
    }

    private fun mimeFromQuery(query: String): String? {
        for (pair in query.split('&')) {
            val key = pair.substringBefore('=').lowercase(Locale.ROOT)
            val value = decode(pair.substringAfter('=', "")).trim()
            if (value.isEmpty()) continue
            if (key in HINT_KEYS) normalize(value)?.takeIf { it in KNOWN_MIMES }?.let { return it }
            extensionOf(value)?.let { ext -> BY_EXTENSION[ext]?.let { return it } }
        }
        return null
    }

    private fun decode(value: String): String = try {
        URLDecoder.decode(value, "UTF-8")
    } catch (_: IllegalArgumentException) {
        value
    }

    /** 根元素是 `tt`（可带命名空间前缀）：跳过 XML 声明、处理指令、注释与 DOCTYPE 后看第一个标签。 */
    private fun isTtml(head: String): Boolean {
        var rest = head
        while (true) {
            rest = rest.trimStart()
            rest = when {
                rest.startsWith("<?") -> rest.substringAfter("?>", "")
                rest.startsWith("<!--") -> rest.substringAfter("-->", "")
                rest.startsWith("<!") -> rest.substringAfter(">", "")
                else -> return TTML_ROOT.matchesAt(rest, 0)
            }
        }
    }

    /** PGS（.sup）段头：`PG` + PTS(4) + DTS(4) + 段类型（0x14/0x15/0x16/0x17/0x80）+ 段长(2)。 */
    private fun isPgs(content: ByteArray): Boolean {
        if (content.size < 13 || content[0] != 'P'.code.toByte() || content[1] != 'G'.code.toByte()) return false
        return (content[10].toInt() and 0xFF) in PGS_SEGMENT_TYPES
    }

    private const val SNIFF_BYTES = 8 * 1024
    private const val SNIFF_CHARS = 4 * 1024

    private val BY_EXTENSION = mapOf(
        "srt" to SUBRIP,
        "ass" to SSA,
        "ssa" to SSA,
        "vtt" to VTT,
        "webvtt" to VTT,
        "ttml" to TTML,
        "dfxp" to TTML,
        "xml" to TTML,
        "sup" to PGS,
        "idx" to VOBSUB,
        "sub" to VOBSUB,
    )

    private val MIME_ALIASES = mapOf(
        "text/srt" to SUBRIP,
        "text/x-subrip" to SUBRIP,
        "application/srt" to SUBRIP,
        "application/x-srt" to SUBRIP,
        "text/ass" to SSA,
        "text/ssa" to SSA,
        "text/x-ass" to SSA,
        "application/x-ass" to SSA,
        "application/x-ssa" to SSA,
        "text/webvtt" to VTT,
        "application/ttml" to TTML,
        "application/ttaf+xml" to TTML,
    )

    private val KNOWN_MIMES = BY_EXTENSION.values.toSet()

    private val HINT_KEYS = setOf("ext", "format", "fmt", "type", "subtype")

    private val PGS_SEGMENT_TYPES = setOf(0x14, 0x15, 0x16, 0x17, 0x80)

    private val SSA_SECTION = Regex("^\\s*\\[(?:Script Info|V4\\+? Styles|Events)]", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))

    /** `<tt …>`、`<tt>`、`<tt:tt …>`（带命名空间前缀）。 */
    private val TTML_ROOT = Regex("<(?:[\\w.-]+:)?tt[\\s>/]")

    private val SRT_TIMING = Regex("\\d{1,3}:\\d{2}:\\d{2}[,.]\\d{1,3}\\s*-->\\s*\\d{1,3}:\\d{2}:\\d{2}[,.]\\d{1,3}")
}
