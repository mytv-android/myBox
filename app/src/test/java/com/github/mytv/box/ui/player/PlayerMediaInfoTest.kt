package com.github.mytv.box.ui.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerMediaInfoTest {
    @Test
    fun selectedTrackIsUsedInsteadOfFirstTrack() {
        val aac = Format.Builder().setId("aac").setSampleMimeType(MimeTypes.AUDIO_AAC).build()
        val eac3 = Format.Builder().setId("eac3").setSampleMimeType(MimeTypes.AUDIO_E_AC3).build()
        val tracks = tracksOf(listOf(aac, eac3), selected = 1)

        assertEquals(eac3, selectedTrackFormat(tracks, C.TRACK_TYPE_AUDIO))
        assertNull(selectedTrackFormat(tracksOf(listOf(aac, eac3)), C.TRACK_TYPE_AUDIO))
        assertEquals(aac, selectedTrackFormat(tracksOf(listOf(aac)), C.TRACK_TYPE_AUDIO))
    }

    @Test
    fun videoUsesActualSizeAndFrameRateWithTrackMetadataFallback() {
        val selected = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_H265)
            .setCodecs("hev1.1.6.L120.90")
            .setWidth(3840).setHeight(2160)
            .setFrameRate(23.976f)
            .setAverageBitrate(8_000_000)
            .build()
        val actual = Format.Builder().setWidth(1920).setHeight(1080).setFrameRate(29.97f).build()

        val fields = videoInfoFields(actual, selected, VideoSize(1920, 1080)).associate { it.label to it.value }

        assertEquals("H.265", fields["编码"])
        assertEquals("1920 × 1080 · 1080P", fields["分辨率"])
        assertEquals("29.97 fps", fields["帧率"])
        assertEquals("8.0 Mbps", fields["码率"])
        assertEquals("hev1.1.6.L120.90", fields["编码标识"])
    }

    @Test
    fun audioFieldsAreReadableAndComplete() {
        val audio = Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_AAC)
            .setChannelCount(6)
            .setSampleRate(48_000)
            .setAverageBitrate(640_000)
            .setLanguage("zh-CN")
            .setLabel("国语配音")
            .build()

        val fields = audioInfoFields(null, audio).associate { it.label to it.value }

        assertEquals("AAC", fields["编码"])
        assertEquals("5.1", fields["声道"])
        assertEquals("48 kHz", fields["采样率"])
        assertEquals("640 kbps", fields["码率"])
        assertEquals("国语", fields["语言"])
        assertEquals("国语配音", fields["轨道"])
    }

    @Test
    fun missingMetadataDoesNotInventValues() {
        assertTrue(videoInfoFields(null, null, VideoSize.UNKNOWN).isEmpty())
        assertTrue(audioInfoFields(null, null).isEmpty())

        val fields = videoInfoFields(Format.Builder().build(), null, VideoSize.UNKNOWN)
        assertEquals(listOf(MediaInfoField("编码", "未知")), fields)
    }

    private fun tracksOf(formats: List<Format>, selected: Int = -1): Tracks {
        val group = TrackGroup(*formats.toTypedArray())
        return Tracks(
            listOf(
                Tracks.Group(
                    group, false,
                    IntArray(formats.size) { C.FORMAT_HANDLED },
                    BooleanArray(formats.size) { it == selected },
                ),
            ),
        )
    }
}
