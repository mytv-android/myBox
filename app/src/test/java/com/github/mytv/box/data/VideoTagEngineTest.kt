package com.github.mytv.box.data

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoTagEngineTest {
    private val groups = listOf(
        VideoTagGroup("gs", "来源 / 平台", "#27C04F"),
        VideoTagGroup("gr", "分辨率", "#FFBE01"),
        VideoTagGroup("video-tech", "HDR / 杜比视界", "#7F8CFF"),
        VideoTagGroup("video-codec", "视频编码", "#67C7E8"),
        VideoTagGroup("gfr", "帧率", "#A9E7FF"),
        VideoTagGroup("audio-tech", "音频格式", "#F4A261"),
        VideoTagGroup("gc", "声道", "#FFD700"),
    )

    private fun filter(id: String, name: String, group: String, pattern: String, image: String? = null) =
        VideoTagFilter(id = id, name = name, pattern = pattern, groupId = group, imageURL = image)

    private val catalog = VideoTagCatalog(
        groups = groups,
        filters = listOf(
            filter("stream-001", "爱奇艺", "gs", "(?i)\\biqiyi\\b"),
            filter("r4", "4K Ultra HD", "gr", "(?i)\\b(?:2160[pi]?|4k|uhd)\\b", "https://example.test/r4.png"),
            filter("r1", "1080p Full HD", "gr", "(?i)\\b1080[pi]?\\b"),
            filter("custom_hdr10_10", "HDR10", "video-tech", "(?i)\\bhdr10\\b"),
            filter("custom_hevc_15", "HEVC", "video-codec", "(?i)\\bhevc\\b"),
            filter("fps-60", "60 FPS", "gfr", "(?i)\\b60[ ._-]*(?:fps|hz)\\b"),
            filter("custom_dolby-digital-plus_21", "Dolby Digital Plus", "audio-tech", "(?i)(?:ddp|eac3)"),
            filter("c5", "5.1 Audio", "gc", "(?i)(?<![0-9%])5[. ]1(?![0-9])"),
            filter("broken", "坏正则", "gc", "([unclosed"),
        ),
    )

    private val matcher = VideoTagMatcher(catalog)

    @Test
    fun `matches each group once in config order`() {
        val text = "Movie.2024.2160p.UHD.BluRay.HEVC.HDR10.DDP5.1.60fps.iQIYI.mkv"
        val tags = VideoTagEngine.tags(catalog, matcher, listOf(text), MediaFacts())

        assertEquals(
            listOf("爱奇艺", "4K Ultra HD", "HDR10", "HEVC", "60 FPS", "Dolby Digital Plus", "5.1 Audio"),
            tags.map { it.label },
        )
        assertEquals(groups.map { it.id }, tags.map { it.groupId })
        assertEquals("https://example.test/r4.png", tags.first { it.id == "r4" }.imageUrl)
    }

    @Test
    fun `first matching filter wins inside a group`() {
        val text = "2160p.1080p"
        val tags = VideoTagEngine.tags(catalog, matcher, listOf(text), MediaFacts())
        assertEquals(listOf("4K Ultra HD"), tags.filter { it.groupId == "gr" }.map { it.label })
    }

    @Test
    fun `disabled groups are not shown`() {
        val text = "Movie.2160p.HEVC.HDR10"
        val tags = VideoTagEngine.tags(catalog, matcher, listOf(text), MediaFacts(), disabledGroups = setOf("video-tech", "gr"))
        assertFalse(tags.any { it.groupId == "video-tech" || it.groupId == "gr" })
        assertTrue(tags.any { it.groupId == "video-codec" })
    }

    @Test
    fun `player facts beat filename matching`() {
        val facts = MediaFacts(
            width = 3840, height = 2160,
            videoMime = MimeTypes.VIDEO_H265, audioMime = "audio/eac3-joc",
            colorTransfer = C.COLOR_TRANSFER_ST2084, frameRate = 59.94f, audioChannels = 6,
            hardwareDecode = true,
        )
        val tags = VideoTagEngine.tags(catalog, matcher, listOf("show.mkv"), facts)
        val ids = tags.map { it.id }

        assertTrue("hw" in ids)
        assertTrue("r4" in ids)
        assertTrue("custom_hdr10_10" in ids)
        assertTrue("custom_hevc_15" in ids)
        assertTrue("fps-60" in ids)
        // Atmos 和 DDP 同组，实际参数取第一条
        assertTrue("custom_dolby-atmos_19" in ids)
        assertTrue("c5" in ids)
    }

    @Test
    fun `filename match fills groups the player cannot know`() {
        val tags = VideoTagEngine.tags(
            catalog, matcher,
            listOf("Movie.2024.2160p.HEVC.iQIYI.mkv"),
            MediaFacts(width = 3840, height = 2160),
        )
        assertEquals("爱奇艺", tags.first { it.groupId == "gs" }.label)
        assertEquals("4K Ultra HD", tags.first { it.groupId == "gr" }.label)
    }

    @Test
    fun `catalog json ignores unknown keys`() {
        val raw = """
            {"groups":[{"id":"gr","name":"分辨率","color":"#FFBE01","borderColor":"#00000000","isExpanded":true}],
             "filters":[{"type":"filter","id":"r4","name":"4K Ultra HD","pattern":"(?i)\\b4k\\b","groupId":"gr",
             "imageURL":"https://example.test/r4.png","isEnabled":true,"tagColor":"#00000000",
             "textColor":"#FFFFFF","borderColor":"#00000000","tagStyle":"filled"}]}
        """.trimIndent()
        val catalog = Json { ignoreUnknownKeys = true }.decodeFromString<VideoTagCatalog>(raw)
        assertEquals(1, catalog.groups.size)
        assertEquals("分辨率", catalog.groups.first().name)
        assertEquals("4K Ultra HD", catalog.filters.first().name)
        assertTrue(catalog.filters.first().isEnabled)
        assertEquals(1, VideoTagMatcher(catalog).match(listOf("movie.4k.mkv"), emptySet()).size)
    }

    @Test
    fun `match texts include decoded url`() {
        val texts = VideoTagEngine.matchTexts("影片", "https://cdn.test/%E4%B8%AD%E6%96%87.mkv")
        assertTrue(texts.any { it.contains("中文") })
        assertTrue(texts.any { it.startsWith("https://") })
    }

    @Test
    fun `color parser handles rgb argb and junk`() {
        assertEquals(0xFF27C04F.toInt(), parseTagColor("#27C04F", 0))
        assertEquals(0x8027C04F.toInt(), parseTagColor("8027C04F", 0))
        assertEquals(0, parseTagColor("nonsense", 0))
        assertEquals(-1, parseTagColor(null, -1))
    }

    @Test
    fun `tag text color adapts to background`() {
        // 声道分组是亮黄色（#FFD700），文字用深色；分辨率分组的琥珀色也偏亮
        val yellow = VideoTagEngine.tags(catalog, matcher, listOf("5.1"), MediaFacts()).first()
        assertEquals(0xFF1A1A1A.toInt(), yellow.textColor)
        val green = VideoTagEngine.tags(catalog, matcher, listOf("iQIYI"), MediaFacts()).first()
        assertEquals(0xFFFFFFFF.toInt(), green.textColor)
    }
}
