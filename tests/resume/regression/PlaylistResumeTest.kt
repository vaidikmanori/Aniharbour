package io.github.bl1eaker.aniworld.resume.regression

import io.github.bl1eaker.aniworld.*
import org.junit.Assert.*
import org.junit.Test

class PlaylistResumeTest {
    private fun playlist(signature: String, track: String = "de") = (0 until 40).map {
        VodSegment("https://cdn.example/$it.ts?track=$track&signature=$signature&expires=$signature",
            0, -1, 2_000_000, 0)
    }

    @Test fun refreshedSignaturesReuseTheFirstFivePercent() {
        val first = playlist("one")
        val refreshed = playlist("two")
        val original = vodKeys(0, first)
        val next = vodKeys(0, refreshed)
        val saved = first.take(2).map { original.getValue(it.requestKey) }
        assertEquals(2, refreshed.indexOfFirst { next.getValue(it.requestKey) !in saved })
        assertEquals(40, next.values.distinct().size)
    }

    @Test fun aDifferentRenditionOrTimelineMustMiss() {
        val first = playlist("one")
        val old = vodKeys(0, first).values.toSet()
        val changed = first.toMutableList()
        changed[39] = changed.last().copy(durationUs = 1_000_000)
        assertTrue(old.intersect(vodKeys(0, changed).values.toSet()).isEmpty())
        assertTrue(old.intersect(vodKeys(42, first).values.toSet()).isEmpty())
        assertTrue(old.intersect(vodKeys(0, playlist("two", "en")).values.toSet()).isEmpty())
        val samePath = listOf(first.first(), playlist("two").first())
        assertTrue(vodKeys(0, samePath).isEmpty())
    }

    @Test fun progressSeparatesLocalReplayFromActualRestart() {
        assertEquals(5, exportProgress(5, null, reused = false, requested = false).percent)
        val replay = exportProgress(5, 1, reused = true, requested = false)
        assertEquals(5, replay.percent)
        assertEquals("Processing saved segments · 5%", replay.text)
        assertEquals(5, exportProgress(5, 1, reused = true, requested = true).percent)
        assertEquals(6, exportProgress(5, 6, reused = true, requested = true).percent)
        assertEquals(1, exportProgress(5, 1, reused = false, requested = true).percent)
    }
}
