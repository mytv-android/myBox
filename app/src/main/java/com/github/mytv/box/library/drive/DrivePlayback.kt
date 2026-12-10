package com.github.mytv.box.library.drive

import com.github.mytv.box.data.HistoryRepository
import com.github.mytv.box.media.MediaEntry
import com.github.mytv.box.media.MediaFileRef
import com.github.mytv.box.media.MediaFiles
import com.github.mytv.box.media.MediaPaths
import com.github.mytv.box.media.SidecarSubtitle
import com.github.mytv.box.media.scrape.LibraryFile
import com.github.mytv.box.ui.navigation.SubtitleRef
import com.github.mytv.box.ui.navigation.UrlPlayerRoute

/**
 * 位置里的文件（SMB / WebDAV / AList / 本机）→ 播放页路由。
 *
 * 进度按「drive:<位置 id> + 路径」记在历史里：文件夹视图和影视库看同一个文件，进度是同一份。
 */
class DrivePlayback(private val drives: DriveRepository, private val history: HistoryRepository) {

    /**
     * @param subtitles 同目录的字幕；[chosen] 放在第一个（播放器按顺序列出），为 null 且 [subtitlesOff] 为假时用推荐的那条。
     * @param startPositionMs null = 从上次的位置继续；0 = 从头。
     */
    suspend fun route(
        driveId: String,
        path: String,
        title: String,
        pic: String? = null,
        subtitles: List<SidecarSubtitle> = emptyList(),
        chosen: SidecarSubtitle? = null,
        subtitlesOff: Boolean = false,
        startPositionMs: Long? = null,
    ): UrlPlayerRoute {
        val playable = drives.playerPlayable(driveId, path)
        val ordered = when {
            subtitlesOff -> emptyList()
            else -> {
                val first = chosen ?: MediaFiles.preferredSubtitle(subtitles)
                listOfNotNull(first) + subtitles.filter { it != first }
            }
        }
        val refs = ordered.mapNotNull { s ->
            val url = drives.headerlessUrl(MediaFileRef(driveId, s.entry.path)) ?: return@mapNotNull null
            SubtitleRef(url, s.label + if (s.isForced) "（强制）" else "", MediaFiles.mimeType(s.entry.name), s.language)
        }
        val start = startPositionMs ?: resumePosition(driveId, path)
        return UrlPlayerRoute(
            title = title,
            urls = listOf(playable.url),
            headers = playable.headers,
            subtitles = refs,
            sourceKey = Drive.SOURCE_PREFIX + driveId,
            itemId = MediaPaths.normalize(path),
            pic = pic,
            startPositionMs = start,
        )
    }

    /** 影视库里的一个文件（版本）：字幕用刮削时记下的同名字幕。 */
    suspend fun route(file: LibraryFile, title: String, pic: String?, startPositionMs: Long? = null): UrlPlayerRoute =
        route(file.ref.sourceId, file.ref.path, title, pic, sidecars(file), startPositionMs = startPositionMs)

    /** 上次看到哪里；看完了的从头开始。 */
    suspend fun resumePosition(driveId: String, path: String): Long {
        val record = history.get(Drive.SOURCE_PREFIX + driveId, MediaPaths.normalize(path)) ?: return 0
        return if (record.finished) 0 else record.positionMs
    }

    companion object {
        /** 刮削记下的字幕路径 → [SidecarSubtitle]（语言从文件名后缀认）。 */
        fun sidecars(file: LibraryFile): List<SidecarSubtitle> {
            val videoBase = MediaPaths.baseName(MediaPaths.name(file.ref.path))
            return file.subtitles.map { path ->
                val name = MediaPaths.name(path)
                val base = MediaPaths.baseName(name)
                val suffix = if (base.startsWith(videoBase)) base.removePrefix(videoBase) else ""
                MediaFiles.describeSubtitle(MediaEntry(path, name, false), suffix)
            }
        }
    }
}
