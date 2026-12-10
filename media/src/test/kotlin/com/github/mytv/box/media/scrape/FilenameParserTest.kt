package com.github.mytv.box.media.scrape

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilenameParserTest {

    private fun p(path: String, rootDepth: Int = 0) = FilenameParser.parse(path, rootDepth)

    // ------------------------------------------------------------------ 电影

    @Test
    fun englishMovieWithTags() {
        val r = p("The.Matrix.1999.1080p.BluRay.x264.DTS-FGT.mkv")
        assertEquals("The Matrix", r.title)
        assertEquals(1999, r.year)
        assertEquals("1080p", r.resolution)
        assertEquals("BluRay", r.source)
        assertEquals("H.264", r.videoCodec)
        assertEquals("FGT", r.releaseGroup)
        assertEquals(MediaGuess.Movie, r.guess)
        assertNull(r.season)
        assertNull(r.episode)
    }

    @Test
    fun movieWithYearInParens() {
        val r = p("Dune Part Two (2024) 2160p UHD BluRay REMUX HDR10 HEVC TrueHD Atmos 7.1.mkv")
        assertEquals("Dune Part Two", r.title)
        assertEquals(2024, r.year)
        assertEquals("2160p", r.resolution)
        assertEquals("HDR10", r.hdr)
        assertEquals("HEVC", r.videoCodec)
        assertNull(r.part)
    }

    @Test
    fun titleThatIsAYear() {
        val r = p("2012.2009.1080p.BluRay.mkv")
        assertEquals("2012", r.title)
        assertEquals(2009, r.year)
        val r2 = p("Blade.Runner.2049.2017.2160p.WEB-DL.mkv")
        assertEquals("Blade Runner 2049", r2.title)
        assertEquals(2017, r2.year)
        assertEquals("WEB-DL", r2.source)
    }

    @Test
    fun chineseEnglishBilingualMovie() {
        val r = p("流浪地球2.The.Wandering.Earth.II.2023.2160p.WEB-DL.H265.DDP5.1-HDHWEB.mkv")
        assertEquals("流浪地球2", r.title)
        assertEquals("The Wandering Earth II", r.originalTitle)
        assertEquals(2023, r.year)
        assertEquals("HEVC", r.videoCodec)
        assertEquals("HDHWEB", r.releaseGroup)
    }

    @Test
    fun chineseMovieWithAdPrefixAndBrackets() {
        val r = p("[电影天堂www.dytt89.com]让子弹飞-2010_HD国语中字.mp4")
        assertEquals("让子弹飞", r.title)
        assertEquals(2010, r.year)
        val r2 = p("【高清影视之家发布 www.HDBTHD.com】北纬零度[国语中字].2025.2160p.WEB-DL.mkv")
        assertEquals("北纬零度", r2.title)
        assertEquals(2025, r2.year)
    }

    @Test
    fun chineseMovieTitleWithNumberSuffix() {
        val r = p("流浪地球 2 (2023).mkv")
        assertEquals("流浪地球 2", r.title)
        assertEquals(2023, r.year)
    }

    @Test
    fun multiPartMovie() {
        val cd1 = p("Kill.Bill.Vol.1.2003.CD1.avi")
        assertEquals("Kill Bill Vol 1", cd1.title)
        assertEquals(2003, cd1.year)
        assertEquals(1, cd1.part)
        val pt2 = p("Avatar (2009) part2.mkv")
        assertEquals("Avatar", pt2.title)
        assertEquals(2, pt2.part)
        val disc = p("The Lord of the Rings - Disc 2.mkv")
        assertEquals(2, disc.part)
    }

    @Test
    fun partInTitleIsKept() {
        val r = p("Harry.Potter.and.the.Deathly.Hallows.Part.2.2011.1080p.mkv")
        assertEquals("Harry Potter and the Deathly Hallows Part 2", r.title)
        assertNull(r.part)
        assertEquals(2011, r.year)
    }

    @Test
    fun genericFileNameUsesFolder() {
        val r = p("/movies/Inception (2010)/movie.mkv", rootDepth = 1)
        assertEquals("Inception", r.title)
        assertEquals(2010, r.year)
        assertTrue(r.titleFromFolder)
        val bd = p("/电影/阿凡达 Avatar 2009/BDMV/STREAM/00001.m2ts", rootDepth = 1)
        assertEquals("阿凡达", bd.title)
        assertEquals("Avatar", bd.originalTitle)
        assertEquals(2009, bd.year)
        assertEquals(MediaGuess.Movie, bd.guess)
    }

    @Test
    fun folderNameAddedAsAlternative() {
        val r = p("/movies/寄生虫 (2019)/Parasite.2019.1080p.BluRay.mkv", rootDepth = 1)
        assertEquals("Parasite", r.title)
        assertTrue(r.alternativeTitles.contains("寄生虫"))
        assertTrue(r.searchTitles.containsAll(listOf("Parasite", "寄生虫")))
    }

    @Test
    fun fullWidthCharacters() {
        val r = p("满江红（２０２３）．mkv")
        assertEquals("满江红", r.title)
        assertEquals(2023, r.year)
    }

    @Test
    fun personalVideo() {
        val r = p("/相册/VID_20240513_183012.mp4")
        assertTrue(r.isPersonalVideo)
        assertEquals("", r.title)
    }

    @Test
    fun dimensionsAndHdrVariants() {
        val r = p("Oppenheimer.2023.IMAX.2160p.DV.HDR10.WEB-DL.DDP5.1.Atmos.H.265-FLUX.mkv")
        assertEquals("Oppenheimer", r.title)
        assertEquals("DV", r.hdr)
        assertEquals("FLUX", r.releaseGroup)
        val d = p("Some Movie [1920x1080].mkv")
        assertEquals("Some Movie", d.title)
        assertEquals("1080p", d.resolution)
    }

    // ------------------------------------------------------------------ 剧集

    @Test
    fun sxxeyy() {
        val r = p("Breaking.Bad.S01E02.Cats.in.the.Bag.720p.BluRay.x264-DEMAND.mkv")
        assertEquals("Breaking Bad", r.title)
        assertEquals(1, r.season)
        assertEquals(2, r.episode)
        assertEquals("Cats in the Bag", r.episodeTitle)
        assertEquals(MediaGuess.Episode, r.guess)
        assertEquals("720p", r.resolution)
    }

    @Test
    fun multiEpisode() {
        val r = p("The.Office.US.S02E01-E02.mkv")
        assertEquals(2, r.season)
        assertEquals(1, r.episode)
        assertEquals(2, r.episodeEnd)
        val r2 = p("Friends.S01E01E02.mkv")
        assertEquals(1, r2.episode)
        assertEquals(2, r2.episodeEnd)
    }

    @Test
    fun nxm() {
        val r = p("Doctor Who 5x03 Victory of the Daleks.avi")
        assertEquals("Doctor Who", r.title)
        assertEquals(5, r.season)
        assertEquals(3, r.episode)
        assertEquals("Victory of the Daleks", r.episodeTitle)
    }

    @Test
    fun chineseEpisode() {
        val r = p("/剧集/繁花/繁花 第2集.mp4", rootDepth = 1)
        assertEquals("繁花", r.title)
        assertEquals(2, r.episode)
        assertNull(r.season)
        assertEquals(MediaGuess.Episode, r.guess)
        val r2 = p("庆余年 第二季 第十二集.mkv")
        assertEquals("庆余年", r2.title)
        assertEquals(2, r2.season)
        assertEquals(12, r2.episode)
    }

    @Test
    fun epPrefix() {
        val r = p("三体.EP05.2160p.WEB-DL.mkv")
        assertEquals("三体", r.title)
        assertEquals(5, r.episode)
        val r2 = p("Show Name - E12.mkv")
        assertEquals(12, r2.episode)
    }

    @Test
    fun animeBracketEpisode() {
        val r = p("[SweetSub][Sousou no Frieren][04][WebRip][1080P][AVC 8bit][CHS].mp4")
        assertEquals("Sousou no Frieren", r.title)
        assertEquals(4, r.episode)
        assertEquals("SweetSub", r.releaseGroup)
        assertEquals("1080p", r.resolution)
        assertEquals(MediaGuess.Episode, r.guess)
    }

    @Test
    fun animeDashEpisode() {
        val r = p("[SubsPlease] Jujutsu Kaisen - 24 (1080p) [ABCD1234].mkv")
        assertEquals("Jujutsu Kaisen", r.title)
        assertEquals(24, r.episode)
        assertEquals("SubsPlease", r.releaseGroup)
        assertEquals("1080p", r.resolution)
    }

    @Test
    fun animeChineseTitleWithSlash() {
        // 文件名里不能有 `/`，发布组用全角斜杠
        val r = p("[LoliHouse] 葬送的芙莉莲 ／ Sousou no Frieren - 28 [WebRip 1080p HEVC-10bit AAC][简繁内封字幕].mkv")
        assertEquals("葬送的芙莉莲", r.title)
        assertEquals("Sousou no Frieren", r.originalTitle)
        assertEquals(28, r.episode)
    }

    @Test
    fun seasonFolderWithNumberedFiles() {
        val r = p("/TV/Breaking Bad (2008)/Season 02/03.mkv", rootDepth = 1)
        assertEquals("Breaking Bad", r.title)
        assertEquals(2008, r.year)
        assertEquals(2, r.season)
        assertEquals(3, r.episode)
        assertTrue(r.titleFromFolder)
        val r2 = p("/剧集/漫长的季节/第一季/01.mp4", rootDepth = 1)
        assertEquals("漫长的季节", r2.title)
        assertEquals(1, r2.season)
        assertEquals(1, r2.episode)
    }

    @Test
    fun episodeWithoutSeasonInSeasonFolder() {
        val r = p("/TV/Lost/Season 3/Lost - E05.mkv", rootDepth = 1)
        assertEquals("Lost", r.title)
        assertEquals(3, r.season)
        assertEquals(5, r.episode)
    }

    @Test
    fun specials() {
        val r = p("/TV/Sherlock/Specials/Sherlock.SP01.The.Abominable.Bride.mkv", rootDepth = 1)
        assertEquals("Sherlock", r.title)
        assertEquals(0, r.season)
        assertEquals(1, r.episode)
        val r2 = p("Doctor.Who.S00E05.mkv")
        assertEquals(0, r2.season)
        assertEquals(5, r2.episode)
        val r3 = p("/剧集/武林外传/特别篇/01.mp4", rootDepth = 1)
        assertEquals("武林外传", r3.title)
        assertEquals(0, r3.season)
        assertEquals(1, r3.episode)
    }

    @Test
    fun seasonOnlyInFolderName() {
        val r = p("/TV/Game.of.Thrones.S03.1080p.BluRay/Game.of.Thrones.S03E09.mkv", rootDepth = 1)
        assertEquals("Game of Thrones", r.title)
        assertEquals(3, r.season)
        assertEquals(9, r.episode)
        assertEquals(3, FilenameParser.parseFolder("Game.of.Thrones.S03.1080p.BluRay").season)
        assertEquals("Game of Thrones", FilenameParser.parseFolder("Game.of.Thrones.S03.1080p.BluRay").title)
    }

    @Test
    fun seasonFolders() {
        assertEquals(1, FilenameParser.seasonOfFolder("Season 1"))
        assertEquals(12, FilenameParser.seasonOfFolder("Season.12"))
        assertEquals(2, FilenameParser.seasonOfFolder("S02"))
        assertEquals(3, FilenameParser.seasonOfFolder("第三季"))
        assertEquals(10, FilenameParser.seasonOfFolder("第十季"))
        assertEquals(0, FilenameParser.seasonOfFolder("Specials"))
        assertEquals(0, FilenameParser.seasonOfFolder("特别篇"))
        assertNull(FilenameParser.seasonOfFolder("Breaking Bad"))
    }

    @Test
    fun chineseNumbers() {
        assertEquals(1, FilenameParser.chineseNumber("一"))
        assertEquals(10, FilenameParser.chineseNumber("十"))
        assertEquals(12, FilenameParser.chineseNumber("十二"))
        assertEquals(20, FilenameParser.chineseNumber("二十"))
        assertEquals(23, FilenameParser.chineseNumber("二十三"))
        assertEquals(105, FilenameParser.chineseNumber("一百零五"))
        assertEquals(2, FilenameParser.chineseNumber("两"))
        assertEquals(7, FilenameParser.chineseNumber("07"))
        assertNull(FilenameParser.chineseNumber("abc"))
    }

    @Test
    fun noFalseEpisodeFromCodecOrAudio() {
        val r = p("Movie.Title.2019.1080p.WEB-DL.DDP5.1.H.264-EVO.mkv")
        assertEquals("Movie Title", r.title)
        assertFalse(r.isEpisode)
        val r2 = p("Interstellar.2014.2160p.UHD.BluRay.x265.10bit.HDR.DTS-HD.MA.5.1.mkv")
        assertEquals("Interstellar", r2.title)
        assertFalse(r2.isEpisode)
        assertEquals("HDR", r2.hdr)
    }

    @Test
    fun episodeTitleAbsentWhenOnlyNoise() {
        val r = p("Severance.S02E03.1080p.ATVP.WEB-DL.DDP5.1.H.264-NTb.mkv")
        assertEquals("Severance", r.title)
        assertEquals(2, r.season)
        assertEquals(3, r.episode)
        assertNull(r.episodeTitle)
    }

    @Test
    fun splitLanguages() {
        assertEquals("让子弹飞" to "Let the Bullets Fly", FilenameParser.splitLanguages("让子弹飞 Let the Bullets Fly"))
        assertEquals("The Matrix" to null, FilenameParser.splitLanguages("The Matrix"))
        assertEquals("流浪地球 2" to null, FilenameParser.splitLanguages("流浪地球 2"))
    }
}
