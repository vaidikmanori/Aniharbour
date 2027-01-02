package io.github.bl1eaker.aniworld.subtitleexport.unit

import io.github.bl1eaker.aniworld.*
import org.junit.Assert.*
import org.junit.Test

class SubtitleTimelineTest {
    private val vtt = """
        WEBVTT

        NOTE English
        ignore

        cue 1
        00:01.000 --> 00:03.001 align:start
        <i>Fish &amp; chips</i>
        東京

        00:00:02.000 --> 00:00:04.000
        Second

        00:00:05.000 --> 00:00:06.000
        Last
    """.trimIndent()

    @Test fun gapsAndEndsAreEmptyEvenAfterSeeking() {
        val text = SubtitleTimeline.parse("\uFEFF" + vtt.replace("\n", "\r\n"))
        assertEquals("", text.textAt(999_999))
        assertEquals("Fish & chips\n東京", text.textAt(1_000_000))
        assertEquals("", text.textAt(4_000_000))
        assertEquals("Last", text.textAt(5_000_001))
        assertEquals("", text.textAt(6_000_000))
        assertEquals("Second", text.textAt(3_001_000))
    }

    @Test fun overlapsPreserveBothLinesWithoutRepeatingStylingLayers() {
        val repeated = "\n\n00:00:02.000 --> 00:00:03.500\nSecond".repeat(254)
        val text = SubtitleTimeline.parse(vtt + repeated)
        assertEquals("Fish & chips\n東京\nSecond", text.textAt(3_000_999))
        assertEquals("Second", text.textAt(3_999_999))
    }

    @Test fun srtHoursAndMilliseconds() {
        val text = SubtitleTimeline.parse("1\n01:02:03,456 --> 01:02:05,000\nOne")
        assertEquals(SubtitleCue(3723456, 3725000, "One"), text.cues.single())
    }

    @Test fun rejectsBadAndOversizeTracks() {
        for (value in listOf("", "WEBVTT", "<html>blocked</html>", "WEBVTT\n\n00:60.000 --> 01:01.000\nBad",
                "00:03.000 --> 00:02.000\nReversed", "00:01.000 --> 00:01.000\nEmpty",
                "00:01.000 --> 00:02.000\n" + "x".repeat(4097), vtt + "\u0000", vtt + " ".repeat(MAX_CAPTION_BYTES))) {
            assertThrows(SourceException::class.java) { SubtitleTimeline.parse(value) }
        }
    }

    @Test fun timeOutsideVideoIsRejectedAndFinalCueCanBeClipped() {
        val text = SubtitleTimeline.parse(vtt)
        assertThrows(SourceException::class.java) { text.forVideo(5000) }
        assertEquals(5900L, text.forVideo(5900).cues.last().endMs)
        assertEquals(6000L, text.forVideo(10000).cues.last().endMs)
    }

    @Test fun missingAndUnknownSettingsDefaultToEmbed() {
        assertEquals(SubtitleMode.EMBED, SubtitleMode.fromPreference(null))
        assertEquals(SubtitleMode.EMBED, SubtitleMode.fromPreference("AUTO"))
        assertEquals(SubtitleMode.BURN_IN, SubtitleMode.fromPreference("BURN_IN"))
    }

    @Test fun missingAndUnknownBackgroundsPreserveBlackBurns() {
        assertEquals(SubtitleBackground.BLACK, SubtitleBackground.fromPreference(null))
        assertEquals(SubtitleBackground.BLACK, SubtitleBackground.fromPreference(""))
        assertEquals(SubtitleBackground.BLACK, SubtitleBackground.fromPreference("UNKNOWN"))
        assertEquals(SubtitleBackground.TRANSPARENT, SubtitleBackground.fromPreference("TRANSPARENT"))
    }
}
