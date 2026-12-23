package dev.shirox.android

import androidx.media3.common.MimeTypes
import dev.shirox.core.SkipKind
import dev.shirox.core.SkipSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerTest {
    @Test
    fun findsWhatCanBeSkipped() {
        val intro = SkipSegment(SkipKind.INTRO, 6_000, 96_000)
        val preview = SkipSegment(SkipKind.PREVIEW, 1_380_000, null)
        // Times from a much longer cut.
        val wrong = SkipSegment(SkipKind.RECAP, 100_000, 1_200_000)
        val all = listOf(intro, wrong, preview)
        fun at(position: Long) = segmentAt(all, position, 1_400_000)
        assertNull(at(0))
        assertEquals(intro, at(6_000))
        assertNull(at(95_500))
        assertNull(at(200_000))
        assertEquals(preview, at(1_390_000))
        assertNull(segmentAt(all, 6_000, 0))
    }

    @Test
    fun knowsSubtitlesByAddressOrContent() {
        assertEquals(MimeTypes.TEXT_SSA, subtitleMime("https://a.example/Show.01.ASS?token=x.vtt"))
        assertEquals(MimeTypes.TEXT_VTT, subtitleMime("https://a.example/en.vtt"))
        assertNull(subtitleMime("https://a.example/subtitle?id=12"))
        assertEquals(MimeTypes.TEXT_SSA, subtitleMime("\uFEFF[Script Info]\nTitle: x".toByteArray()))
        assertEquals(MimeTypes.TEXT_SSA, subtitleMime("[Script Info]".toByteArray(Charsets.UTF_16LE)))
        assertEquals(MimeTypes.TEXT_VTT, subtitleMime("WEBVTT\n\n".toByteArray()))
        assertEquals(MimeTypes.APPLICATION_SUBRIP, subtitleMime("1\n00:00:01,000 --> 00:00:02,000\nHi".toByteArray()))
    }

    @Test
    fun takesOnlyLinksForModules() {
        assertEquals(true, isWebLink("https://example.com/animex.json"))
        for (other in listOf("", "https://", "javascript:alert(1)", "see https://a.example", "https://a.example two")) assertEquals(other, false, isWebLink(other))
    }
}
