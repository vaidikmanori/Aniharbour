package io.github.bl1eaker.aniworld.subtitleexport.regression

import io.github.bl1eaker.aniworld.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SubtitleQueueTest {
    @get:Rule val temp = TemporaryFolder()
    private val batch = EpisodeBatch("Sample", (1..2).map {
        AnimeEpisode("Episode $it", "https://miruro.cx/watch/abc/sample?ep=$it")
    }, EpisodeLanguage.ENGLISH_SUB, CatalogueSource.MIRURO)

    @Test fun modeBelongsToTheJobAcrossInterruptionAndDuplicateChecks() {
        val embedded = batch.newEntries(emptyList())
        assertEquals(listOf(SubtitleMode.EMBED, SubtitleMode.EMBED), embedded.map { it.subtitleMode })
        assertTrue(batch.newEntries(embedded).isEmpty())
        val burn = batch.copy(subtitleMode = SubtitleMode.BURN_IN).newEntries(embedded)
        assertEquals(2, burn.size)
        val retry = restoreQueueEntries(burn.map { it.copy(phase = DownloadPhase.RUNNING) })
        assertTrue(retry.all { it.phase == DownloadPhase.INTERRUPTED && it.subtitleMode == SubtitleMode.BURN_IN })
        assertEquals(burn.map { it.checkpoint }, retry.map { it.checkpoint })
    }

    @Test fun otherSourcesIgnoreSubtitlePreferenceAndMiruroRejectsDub() {
        assertThrows(IllegalArgumentException::class.java) {
            batch.copy(language = EpisodeLanguage.ENGLISH_DUB).newEntries(emptyList())
        }
        val normal = batch.copy(source = CatalogueSource.ANIWORLD, subtitleMode = SubtitleMode.BURN_IN,
            episodes = listOf(AnimeEpisode("Episode 1", "https://aniworld.to/anime/stream/bakuman/staffel-1/episode-1")))
        assertNull(normal.newEntries(emptyList()).single().subtitleMode)
    }

    @Test fun retryCanReuseInputsButNeverPublishesAnotherModesOutput() {
        val dir = temp.newFolder()
        val files = SubtitleFiles(dir, SubtitleMode.EMBED)
        val input = temp.newFile().apply { writeText("source") }
        files.segments.mkdirs()
        files.segments.resolve("part").writeText("partial")
        files.retain(input, "WEBVTT\n\n00:00.000 --> 00:01.000\nHello")
        assertFalse(input.exists())
        assertFalse(files.segments.exists())
        assertTrue(files.hasInputs)
        assertEquals("Hello", files.timeline().textAt(0))
        files.work.createNewFile()
        assertThrows(SourceException::class.java) { files.complete() }
        assertFalse(files.finished.exists())
        files.work.writeText("validated")
        files.complete()
        assertEquals("validated", SubtitleFiles(dir, SubtitleMode.EMBED).finished.readText())
        val other = SubtitleFiles(dir, SubtitleMode.BURN_IN)
        assertTrue(other.hasInputs)
        assertFalse(other.finished.exists())
        assertFalse(SubtitleFiles(temp.newFolder(), SubtitleMode.EMBED).hasInputs)
    }

    @Test fun burnBackgroundSurvivesInterruptionAndDistinguishesBatchOutputs() {
        val black = batch.copy(subtitleMode = SubtitleMode.BURN_IN)
        val transparent = black.copy(subtitleBackground = SubtitleBackground.TRANSPARENT)
        val saved = black.newEntries(emptyList()).map { it.copy(phase = DownloadPhase.COMPLETED) }
        assertTrue(black.newEntries(saved).isEmpty())
        val queued = transparent.newEntries(saved)
        assertEquals(2, queued.size)
        assertTrue(transparent.newEntries(queued).isEmpty())
        val restored = restoreQueueEntries(queued.map { it.copy(phase = DownloadPhase.RUNNING) })
        assertTrue(restored.all { it.subtitleBackground == SubtitleBackground.TRANSPARENT })
        assertTrue(restored.all { it.displayLabel.contains("Transparent background") })
    }

    @Test fun embeddedDownloadsIgnoreBackgroundWhenMatching() {
        val existing = batch.newEntries(emptyList())
        val changed = batch.copy(subtitleBackground = SubtitleBackground.TRANSPARENT)
        assertTrue(changed.newEntries(existing).isEmpty())
        assertFalse(changed.newEntries(emptyList()).first().displayLabel.contains("background"))
    }

    @Test fun retryNeverPublishesACompletedBurnFromTheOtherBackground() {
        val dir = temp.newFolder()
        val black = SubtitleFiles(dir, SubtitleMode.BURN_IN)
        assertEquals("ready-BURN_IN.mp4", black.finished.name)
        black.finished.writeText("legacy")
        val transparent = SubtitleFiles(dir, SubtitleMode.BURN_IN, SubtitleBackground.TRANSPARENT)
        assertFalse(transparent.finished.exists())
        assertEquals(black.video, transparent.video)
        assertEquals(SubtitleFiles(dir, SubtitleMode.EMBED).finished,
            SubtitleFiles(dir, SubtitleMode.EMBED, SubtitleBackground.TRANSPARENT).finished)
    }

    @Test fun aQueuedBatchRetainsItsOwnLayoutAndOnlyMatchesIdenticalBurns() {
        val style = SubtitleLayout(SubtitleSize.LARGE, SubtitlePosition.RAISED)
        val burn = batch.copy(subtitleMode = SubtitleMode.BURN_IN)
        val jobs = burn.newEntries(emptyList(), style)
        assertEquals(listOf(style, style), jobs.map { it.subtitleLayout })
        val paused = restoreQueueEntries(jobs.map { it.copy(phase = DownloadPhase.PAUSED) })
        assertTrue(burn.newEntries(paused, style).isEmpty())
        assertEquals(2, burn.newEntries(paused, style.copy(size = SubtitleSize.SMALL)).size)
        assertEquals(2, burn.newEntries(paused, style.copy(position = SubtitlePosition.TOP)).size)
        assertTrue(paused.all { it.subtitleLayout == style })
        assertTrue(batch.newEntries(batch.newEntries(emptyList()), style).isEmpty())
    }

    @Test fun readyFilesDistinguishBurnLayoutsAndRetainDefaultFileNames() {
        val dir = temp.newFolder()
        val outputs = SubtitleSize.entries.flatMap { size ->
            SubtitlePosition.entries.map { position ->
                SubtitleFiles(dir, SubtitleMode.BURN_IN, SubtitleBackground.TRANSPARENT,
                    SubtitleLayout(size, position)).finished.name
            }
        }
        assertEquals(9, outputs.distinct().size)
        assertTrue("ready-BURN_IN_TRANSPARENT.mp4" in outputs)
        val layout = SubtitleLayout(SubtitleSize.SMALL, SubtitlePosition.TOP)
        assertEquals("ready-EMBED.mp4", SubtitleFiles(dir, SubtitleMode.EMBED, layout = layout).finished.name)
    }
}
