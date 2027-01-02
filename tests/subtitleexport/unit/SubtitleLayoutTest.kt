package io.github.bl1eaker.aniworld.subtitleexport.unit

import io.github.bl1eaker.aniworld.*
import org.junit.Assert.*
import org.junit.Test

class SubtitleLayoutTest {
    @Test fun missingAndUnknownSettingsKeepExistingSizeAndPosition() {
        val original = SubtitleLayout(SubtitleSize.MEDIUM, SubtitlePosition.BOTTOM)
        assertEquals(original, SubtitleLayout.restore(null, null))
        assertEquals(original, SubtitleLayout.restore("UNKNOWN", "UNKNOWN"))
        assertEquals(original, SubtitleLayout())
        assertEquals(SubtitlePosition.RAISED, SubtitleLayout.restore(null, "RAISED").position)
        assertEquals(SubtitleSize.LARGE, SubtitleLayout.restore("LARGE", null).size)
    }

    @Test fun sizesScaleFromTheExistingCaptionHeightAndRespectWidth() {
        val actual = SubtitleSize.entries.map { SubtitleLayout(size = it).textSize(1152, 720) }
        assertEquals(38.88f, actual[1], 0.01f)
        assertTrue(actual[0] < actual[1] && actual[1] < actual[2])
        assertEquals(10.4f, SubtitleLayout().textSize(200, 720), 0.01f)
    }

    @Test fun previewAndExportUseTheSameAnchorsForMultilineText() {
        val positions = listOf(SubtitlePosition.BOTTOM, SubtitlePosition.RAISED, SubtitlePosition.TOP)
        val expected = listOf(840f, 720f, 60f)
        for ((index, position) in positions.withIndex()) {
            assertEquals(expected[index], position.top(1000f, 100f), 0.001f)
            assertEquals(if (position == SubtitlePosition.TOP) 1f else -1f, position.overlayY, 0f)
            val top = position.top(1000f, 600f)
            assertTrue(top >= 0 && top + 600 <= 1000)
        }
    }

    @Test fun resettingStyleKeepsBurnInEnabled() {
        val selected = SubtitleSettings(SubtitleMode.BURN_IN, SubtitleBackground.TRANSPARENT,
            SubtitleLayout(SubtitleSize.LARGE, SubtitlePosition.TOP))
        assertEquals(SubtitleSettings(SubtitleMode.BURN_IN, SubtitleBackground.BLACK,
            SubtitleLayout(SubtitleSize.MEDIUM, SubtitlePosition.BOTTOM)), selected.resetStyle())
    }
}
