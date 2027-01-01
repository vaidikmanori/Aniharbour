package io.github.bl1eaker.aniworld.resume.unit

import io.github.bl1eaker.aniworld.*
import org.junit.Assert.*
import org.junit.Test

class ResumeTest {
    @Test fun onlyExactRemainingBytesWithMatchingValidatorCanAppend() {
        val range = ByteRange.parse("bytes 40-99/100")!!
        assertTrue(acceptsRange(40, range, 60, "same", "same"))
        assertFalse(acceptsRange(39, range, -1, "same", "same"))
        assertFalse(acceptsRange(40, range, 60, "old", "changed"))
        assertFalse(acceptsRange(40, range, 60, null, null))
        assertFalse(acceptsRange(40, range.copy(end = 98), 60, "same", "same"))
        assertFalse(acceptsRange(40, range, 61, "same", "same"))
        assertNull(ByteRange.parse("bytes */100"))
    }

    @Test fun identitiesAreScopedToContentAndDoNotStoreSignedLinks() {
        val url = "https://example.org/file.mp4?signature=secret"
        val tag = "\"v1\""
        val key = representation(url, tag, 400)!!
        assertFalse(key.contains("secret"))
        assertEquals(key, representation(url.substringBefore('?'), tag, 400))
        assertNotEquals(key, representation(url, tag, 401))
        assertNotEquals(key, representation(url, "\"v2\"", 400))
        assertNull(representation(url, "W/$tag", 400))
        assertNull(representation(url, null, 400))
        val segment = segmentKey(url, 1, 80)
        assertFalse(segment.contains("secret"))
        assertNotEquals(segment, segmentKey(url, 2, 80))
        assertNotEquals(segment, segmentKey(url, 1, 81))
        assertNotEquals(segment, segmentKey(url + "2", 1, 80))
    }

    @Test fun pauseReleasesSlotAndSurvivesRestartAndCleanup() {
        val batch = EpisodeBatch("Sample", (1..2).map {
            AnimeEpisode("Episode $it", "https://aniworld.to/anime/stream/sample/staffel-1/episode-$it")
        }, EpisodeLanguage.ENGLISH_SUB)
        val (one, two) = batch.newEntries(emptyList())
        val paused = one.copy(phase = DownloadPhase.PAUSED, progress = 70)
        assertTrue(one.canPause)
        assertTrue(one.copy(phase = DownloadPhase.RUNNING).canPause)
        assertFalse(paused.canPause)
        assertTrue(paused.canRestart)
        assertFalse(one.canRestart)
        assertFalse(one.copy(managerId = 3L).canPause)
        assertFalse(paused.copy(managerId = 3L).canRestart)
        assertEquals(listOf(paused), restoreQueueEntries(listOf(paused)).withoutStopped(setOf(one.id)))
        assertEquals(two, nextReadyDownload(listOf(paused, two), parallel = false))
        assertTrue(batch.newEntries(listOf(paused, two)).isEmpty())
    }
}
