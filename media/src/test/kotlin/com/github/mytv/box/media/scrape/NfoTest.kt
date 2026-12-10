package com.github.mytv.box.media.scrape

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NfoTest {

    private val movieNfo = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<!-- 由 tinyMediaManager 生成 -->
<movie>
  <title>黑客帝国</title>
  <originaltitle>The Matrix</originaltitle>
  <sorttitle>Matrix 1</sorttitle>
  <ratings>
    <rating name="themoviedb" max="10" default="true">
      <value>8.2</value>
      <votes>25000</votes>
    </rating>
    <rating name="imdb" max="10">
      <value>8.7</value>
      <votes>2,100,000</votes>
    </rating>
  </ratings>
  <userrating>9</userrating>
  <plot>一名黑客发现世界是虚拟的。</plot>
  <runtime>136</runtime>
  <thumb aspect="poster" preview="https://image.tmdb.org/t/p/w342/matrix.jpg">https://image.tmdb.org/t/p/original/matrix.jpg</thumb>
  <thumb aspect="clearlogo">https://example.com/logo.png</thumb>
  <fanart><thumb>https://image.tmdb.org/t/p/original/bg.jpg</thumb></fanart>
  <mpaa>R</mpaa>
  <id>tt0133093</id>
  <uniqueid type="tmdb" default="true">603</uniqueid>
  <genre>动作 / 科幻</genre>
  <country>美国</country>
  <set><name>黑客帝国（系列）</name><overview>系列简介</overview></set>
  <credits>Lilly Wachowski</credits>
  <director>Lana Wachowski</director>
  <premiered>1999-03-30</premiered>
  <studio>Warner Bros.</studio>
  <actor><name>Keanu Reeves</name><role>Neo</role><order>0</order><thumb>https://example.com/keanu.jpg</thumb></actor>
  <actor><name>Carrie-Anne Moss</name><role>Trinity</role></actor>
  <fileinfo><streamdetails><video><codec>h264</codec><width>1920</width></video></streamdetails></fileinfo>
  <dateadded>2025-01-01 10:00:00</dateadded>
  <lockedfields>Name|Overview</lockedfields>
</movie>
"""

    @Test
    fun readMovie() {
        val nfo = Nfo.read(movieNfo).single()
        assertEquals(NfoKind.Movie, nfo.kind)
        assertEquals("黑客帝国", nfo.title)
        assertEquals("The Matrix", nfo.originalTitle)
        assertEquals(1999, nfo.year)
        assertEquals(603, nfo.tmdbId)
        assertEquals("tt0133093", nfo.imdbId)
        assertEquals(8.2, nfo.defaultRating!!.value, 1e-9)
        assertEquals(2_100_000, nfo.ratings[1].votes)
        assertEquals(listOf("动作", "科幻"), nfo.genres)
        assertEquals("黑客帝国（系列）", nfo.setName)
        assertEquals(listOf("Lilly Wachowski"), nfo.writers)
        assertEquals("https://image.tmdb.org/t/p/original/matrix.jpg", nfo.posterUrl)
        assertEquals(listOf("https://image.tmdb.org/t/p/original/bg.jpg"), nfo.fanart)
        assertEquals(2, nfo.actors.size)
        assertEquals("Neo", nfo.actors[0].role)
        assertEquals(136, nfo.runtimeMinutes)
        assertTrue(nfo.isLocked(NfoField.Name))
        assertFalse(nfo.isLocked(NfoField.Genres))
        assertTrue(nfo.hasMetadata)
    }

    @Test
    fun legacyIdAndSetForms() {
        val nfo = Nfo.read("<movie><title>X</title><tmdbid>11</tmdbid><set>星球大战（系列）</set><rating>7.5</rating><votes>100</votes></movie>").single()
        assertEquals(11, nfo.tmdbId)
        assertEquals("星球大战（系列）", nfo.setName)
        assertEquals(7.5, nfo.defaultRating!!.value, 1e-9)
        assertEquals(100, nfo.defaultRating!!.votes)
    }

    @Test
    fun multiEpisodeNfo() {
        val text = """<?xml version="1.0" encoding="UTF-8"?>
<episodedetails><title>Pilot</title><season>1</season><episode>1</episode><aired>2008-01-20</aired><uniqueid type="tvdb">349232</uniqueid></episodedetails>
<episodedetails><title>Cat's in the Bag...</title><season>1</season><episode>2</episode></episodedetails>"""
        val list = Nfo.read(text)
        assertEquals(2, list.size)
        assertEquals(NfoKind.Episode, list[0].kind)
        assertEquals(1, list[0].episode)
        assertEquals("2008-01-20", list[0].aired)
        assertEquals(2, list[1].episode)
        assertEquals(349232, list[0].tvdbId)
    }

    @Test
    fun urlOnlyAndXmlPlusUrl() {
        val urlOnly = Nfo.read("https://www.themoviedb.org/movie/603-the-matrix\n").single()
        assertEquals(NfoKind.Movie, urlOnly.kind)
        assertFalse(urlOnly.hasMetadata)
        assertEquals(603, urlOnly.tmdbId)
        val tv = Nfo.read("https://www.themoviedb.org/tv/1396").single()
        assertEquals(NfoKind.TvShow, tv.kind)
        val combo = Nfo.read("<tvshow><title>绝命毒师</title></tvshow>\nhttps://www.imdb.com/title/tt0903747/").single()
        assertEquals("绝命毒师", combo.title)
        assertEquals("tt0903747", combo.imdbId)
        assertTrue(Nfo.read("garbage without xml").isEmpty())
        assertTrue(Nfo.read("").isEmpty())
    }

    @Test
    fun writeNewAndReadBack() {
        val data = NfoData(
            kind = NfoKind.Episode,
            title = "猫在袋中",
            showTitle = "绝命毒师",
            season = 1,
            episode = 2,
            plot = "沃尔特和杰西处理尸体 & 善后。",
            aired = "2008-01-27",
            ratings = listOf(NfoRating("themoviedb", 7.9, 100, 10, true)),
            directors = listOf("Adam Bernstein"),
            uniqueIds = mapOf("tmdb" to "62086"),
            thumbs = listOf(NfoArtwork("https://img/e2.jpg")),
            stamp = NfoStamp("tmdb", "2026-12-08T00:00:00Z", 123L, 456L),
        )
        val bytes = Nfo.write(data)!!
        val text = bytes.toString(Charsets.UTF_8)
        assertTrue(text, text.startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"))
        assertTrue(text, text.contains("<uniqueid type=\"tmdb\" default=\"true\">62086</uniqueid>"))
        assertTrue(text, text.contains("&amp; 善后"))
        val back = Nfo.read(bytes).single()
        assertEquals("猫在袋中", back.title)
        assertEquals("绝命毒师", back.showTitle)
        assertEquals(2, back.episode)
        assertEquals(62086, back.tmdbId)
        assertEquals(7.9, back.defaultRating!!.value, 1e-9)
        assertEquals("2008-01-27", back.aired)
        assertEquals(NfoStamp("tmdb", "2026-12-08T00:00:00Z", 123L, 456L), back.stamp)
    }

    @Test
    fun existingNfoWinsAndUnknownTagsSurvive() {
        val fresh = NfoData(
            kind = NfoKind.Movie,
            title = "The Matrix",
            plot = "TMDB 的简介",
            tagline = "Welcome to the Real World.",
            genres = listOf("Action"),
            uniqueIds = mapOf("tmdb" to "603", "imdb" to "tt0133093"),
            stamp = NfoStamp("tmdb"),
        )
        val merged = Nfo.write(fresh, movieNfo.toByteArray())!!.toString(Charsets.UTF_8)
        val back = Nfo.read(merged).single()
        // 已有的保留
        assertEquals("黑客帝国", back.title)
        assertEquals("一名黑客发现世界是虚拟的。", back.plot)
        assertEquals(listOf("动作", "科幻"), back.genres)
        // 缺的补上
        assertEquals("Welcome to the Real World.", back.tagline)
        // 读不懂的标签原样保留
        assertTrue(merged, merged.contains("<fileinfo>"))
        assertTrue(merged, merged.contains("<width>1920</width>"))
        assertTrue(merged, merged.contains("<dateadded>2025-01-01 10:00:00</dateadded>"))
        // 不是 myBox 写的 NFO 不加记号，旧式 <id> 改成 uniqueid
        assertNull(back.stamp)
        assertFalse(merged, merged.contains("<id>"))
        assertEquals("tt0133093", back.imdbId)
        assertEquals(603, back.tmdbId)
    }

    @Test
    fun lockDataRefusesWrite() {
        val locked = "<movie><title>手动整理</title><lockdata>true</lockdata></movie>"
        assertNull(Nfo.write(NfoData(NfoKind.Movie, title = "别改"), locked.toByteArray()))
    }

    @Test
    fun ownNfoIsRefreshedExceptLockedFields() {
        val own = Nfo.write(NfoData(NfoKind.Movie, title = "旧标题", plot = "旧简介", genres = listOf("旧"), stamp = NfoStamp("tmdb")))!!
            .toString(Charsets.UTF_8)
            .replace("</movie>", "<lockedfields>Overview</lockedfields></movie>")
        val refreshed = Nfo.read(Nfo.write(NfoData(NfoKind.Movie, title = "新标题", plot = "新简介", genres = listOf("新"), stamp = NfoStamp("tmdb")), own.toByteArray())!!).single()
        assertEquals("新标题", refreshed.title)
        assertEquals(listOf("新"), refreshed.genres)
        assertEquals("旧简介", refreshed.plot)
        assertEquals(setOf("Overview"), refreshed.lockedFields)
    }

    @Test
    fun differentKindIsNotMerged() {
        // 已有的是 tvshow.nfo，写 movie 时不合并，直接生成新的
        val out = Nfo.write(NfoData(NfoKind.Movie, title = "A"), "<tvshow><title>B</title></tvshow>".toByteArray())!!.toString(Charsets.UTF_8)
        assertTrue(out.contains("<movie>"))
        assertEquals("A", Nfo.read(out).single().title)
    }
}
