package com.github.mytv.box.torrent

/** 种子里的一个文件。 */
data class TorrentFile(
    val index: Int,
    /** 种子内路径（含目录）。 */
    val path: String,
    val size: Long,
    /** 在整个种子数据里的偏移，算分片用。 */
    val offset: Long,
) {
    val name: String get() = path.replace('\\', '/').substringAfterLast('/')
    val extension: String get() = name.substringAfterLast('.', "").lowercase()
    val isVideo: Boolean get() = extension in VIDEO
    val isSubtitle: Boolean get() = extension in SUBTITLE
    val baseName: String get() = name.substringBeforeLast('.')

    companion object {
        val VIDEO = setOf("mp4", "mkv", "avi", "mov", "m4v", "ts", "m2ts", "mts", "flv", "webm", "wmv", "rmvb", "rm", "mpg", "mpeg", "vob", "3gp", "iso")
        val SUBTITLE = setOf("srt", "ass", "ssa", "vtt", "sub", "idx", "sup")
    }
}

/**
 * 选文件（设计稿 S11「种子里有多个文件时默认选最大的视频文件，同名字幕自动勾上，非视频文件灰掉」）。
 */
object TorrentSelection {
    /** 最大的视频文件；种子里没有视频扩展名时退回最大的文件。 */
    fun defaultFile(files: List<TorrentFile>): TorrentFile? =
        files.filter { it.isVideo }.maxByOrNull { it.size } ?: files.maxByOrNull { it.size }

    /**
     * [video] 的同名字幕：文件名去扩展名后相同，或以视频名开头（`片名.zh-CN.ass`）；
     * 种子里只有一个视频时，所有字幕都算它的。
     */
    fun subtitlesFor(video: TorrentFile, files: List<TorrentFile>): List<TorrentFile> {
        val subs = files.filter { it.isSubtitle }
        if (files.count { it.isVideo } <= 1) return subs
        val base = video.baseName.lowercase()
        return subs.filter { s ->
            val b = s.baseName.lowercase()
            b == base || b.startsWith("$base.") || b.startsWith("$base ") || b.startsWith("${base}_")
        }
    }

    /** 字幕文件名里的语言标记：`.zh-CN.ass` → `zh-CN`。 */
    fun subtitleLanguage(subtitle: TorrentFile, video: TorrentFile): String? {
        val rest = subtitle.baseName.removePrefix(video.baseName).trim('.', ' ', '_', '-')
        return rest.takeIf { it.isNotEmpty() && it.length <= 12 }
    }
}

/** 文件字节区间 → 分片区间。 */
object PieceMath {
    /** 文件 [file] 内 [start, start+length) 覆盖的分片下标（闭区间）。 */
    fun pieces(file: TorrentFile, pieceLength: Int, start: Long, length: Long): IntRange {
        require(pieceLength > 0)
        if (file.size == 0L || length <= 0) {
            val p = (file.offset / pieceLength).toInt()
            return p..p
        }
        val s = file.offset + start.coerceIn(0, file.size - 1)
        val e = file.offset + (start + length - 1).coerceIn(0, file.size - 1)
        return (s / pieceLength).toInt()..(e / pieceLength).toInt()
    }

    fun pieceAt(file: TorrentFile, pieceLength: Int, position: Long): Int =
        ((file.offset + position.coerceIn(0, (file.size - 1).coerceAtLeast(0))) / pieceLength).toInt()
}
