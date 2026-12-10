package com.github.mytv.box.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaFilesTest {

    private fun file(name: String, dir: String = "/电影") = MediaEntry(MediaPaths.join(dir, name), name, false, 100)

    @Test
    fun subtitleSidecars() {
        val video = file("北纬零度.2025.2160p.mkv")
        val siblings = listOf(
            video,
            file("北纬零度.2025.2160p.srt"),
            file("北纬零度.2025.2160p.chs.ass"),
            file("北纬零度.2025.2160p.chs&eng.srt"),
            file("北纬零度.2025.2160p.cht.srt"),
            file("北纬零度.2025.2160p.en.forced.srt"),
            file("北纬零度.2025.2160p (1).srt"), // 另一份副本，不算
            file("北纬零度.2025.2160p.idx"), // VobSub 的 idx 不单独列
            file("别的片子.srt"),
            file("poster.jpg"),
        )
        val subs = MediaFiles.findSubtitles(video, siblings)
        assertEquals(5, subs.size)
        // 简体中文的 ASS 排第一，作为默认
        assertEquals("北纬零度.2025.2160p.chs.ass", subs.first().entry.name)
        assertEquals(subs.first(), MediaFiles.preferredSubtitle(subs))
        val byName = subs.associateBy { it.entry.name }
        assertEquals("中英双语", byName.getValue("北纬零度.2025.2160p.chs&eng.srt").label)
        assertEquals("zh-Hant", byName.getValue("北纬零度.2025.2160p.cht.srt").language)
        val forced = byName.getValue("北纬零度.2025.2160p.en.forced.srt")
        assertTrue(forced.isForced)
        assertEquals("en", forced.language)
        assertEquals("同名字幕", byName.getValue("北纬零度.2025.2160p.srt").label)
    }

    @Test
    fun subtitlesBelongToLongestMatchingVideo() {
        val a = file("Movie.mkv")
        val b = file("Movie.part2.mkv")
        val siblings = listOf(a, b, file("Movie.srt"), file("Movie.part2.srt"))
        assertEquals(listOf("Movie.srt"), MediaFiles.findSubtitles(a, siblings).map { it.entry.name })
        assertEquals(listOf("Movie.part2.srt"), MediaFiles.findSubtitles(b, siblings).map { it.entry.name })
    }

    @Test
    fun nfoAndArtwork() {
        val video = file("Inception.2010.mkv", "/m/Inception")
        val siblings = listOf(video, file("movie.nfo", "/m/Inception"), file("poster.jpg", "/m/Inception"), file("fanart.jpg", "/m/Inception"), file("Inception.2010-clearlogo.png", "/m/Inception"))
        assertEquals("movie.nfo", MediaFiles.findNfo(video, siblings)?.name)
        val art = MediaFiles.findArtwork(video, siblings).associate { it.type to it.entry.name }
        assertEquals("poster.jpg", art[ArtworkType.Poster])
        assertEquals("fanart.jpg", art[ArtworkType.Fanart])
        assertEquals("Inception.2010-clearlogo.png", art[ArtworkType.Logo])
        // 多个视频时 movie.nfo / poster.jpg 不能归某一个
        val other = file("Other.mkv", "/m/Inception")
        assertNull(MediaFiles.findNfo(video, siblings + other))
        assertFalse(MediaFiles.findArtwork(video, siblings + other).any { it.entry.name == "poster.jpg" })
        assertEquals(ArtworkType.SeasonPoster, MediaFiles.findFolderArtwork(listOf(file("season01-poster.jpg"))).single().type)
    }

    @Test
    fun ignoredFiles() {
        assertTrue(MediaFiles.isIgnoredDirectory("@eaDir"))
        assertTrue(MediaFiles.isIgnoredDirectory("#recycle"))
        assertTrue(MediaFiles.isIgnoredDirectory("Extras"))
        assertTrue(MediaFiles.isIgnoredDirectory("花絮"))
        assertTrue(MediaFiles.isIgnoredDirectory("私人", listOf("私人")))
        assertFalse(MediaFiles.isIgnoredDirectory("Season 1"))
        assertTrue(MediaFiles.isIgnoredVideo("Movie.2020.sample.mkv"))
        assertTrue(MediaFiles.isIgnoredVideo("预告片.mp4"))
        assertFalse(MediaFiles.isIgnoredVideo("Sampler.2020.mkv"))
        assertTrue(MediaFiles.isVideo("a.M2TS"))
        assertEquals("video/x-matroska", MediaFiles.mimeType("a.mkv"))
    }

    @Test
    fun naturalSort() {
        val names = listOf("第10集.mp4", "第2集.mp4", "第1集.mp4", "EP100.mkv", "EP9.mkv")
        assertEquals(listOf("EP9.mkv", "EP100.mkv", "第1集.mp4", "第2集.mp4", "第10集.mp4"), names.sortedWith(MediaFiles.naturalOrder))
    }

    @Test
    fun paths() {
        assertEquals("/a/b", MediaPaths.normalize("a//b/./c/../"))
        assertEquals("/", MediaPaths.parent("/a"))
        assertEquals("/a/b c.mkv", MediaPaths.join("/a/", "b c.mkv"))
        assertEquals("mkv", MediaPaths.extension("x.MKV"))
        assertEquals("x.y", MediaPaths.baseName("x.y.z"))
        assertTrue(MediaPaths.isUnder("/a/b", "/a"))
        assertFalse(MediaPaths.isUnder("/ab", "/a"))
    }
}
