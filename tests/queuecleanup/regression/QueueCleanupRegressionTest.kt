package io.github.bl1eaker.aniworld.queuecleanup.regression

import io.github.bl1eaker.aniworld.*
import org.junit.Assert.assertEquals
import org.junit.Test

class QueueCleanupRegressionTest {
    private fun episode(id: String, phase: DownloadPhase) =
        DownloadEntry(id, "Episode $id", DownloadKind.EPISODE, phase, "Status")

    @Test fun confirmationProtectsRetriesCompletionsAndNewFailures() {
        // The user opens Clear stopped. The queue changes before they confirm.
        val selected = setOf("retry", "saved", "failed", "cancelled")
        val retry = episode("retry", DownloadPhase.QUEUED)
        val saved = episode("saved", DownloadPhase.COMPLETED).copy(savedUri = "content://media/2")
        val later = episode("new", DownloadPhase.FAILED)
        val current = listOf(episode("failed", DownloadPhase.FAILED), retry, saved,
            episode("cancelled", DownloadPhase.CANCELLED), later)
        assertEquals(listOf(retry, saved, later), current.withoutStopped(selected))
    }

    @Test fun clearingAfterRestartKeepsSystemTransferAndRecoveredLibrary() {
        val exporting = episode("export", DownloadPhase.RUNNING)
        val waiting = episode("waiting", DownloadPhase.QUEUED).copy(kind = DownloadKind.DIRECT)
        val system = waiting.copy(id = "system", phase = DownloadPhase.RUNNING, managerId = 42)
        val recovered = episode("library", DownloadPhase.COMPLETED).copy(
            imported = true, savedUri = "content://tree/1", fileName = "Saved.mp4",
        )
        val restored = restoreQueueEntries(listOf(exporting, system, waiting, recovered))
        val stoppedIds = restored.filter { it.phase.isStopped }.map { it.id }.toSet()
        assertEquals(setOf("export", "waiting"), stoppedIds)
        val cleaned = restored.withoutStopped(stoppedIds)
        assertEquals(listOf(system, recovered), restoreQueueEntries(cleaned))
    }

    @Test fun cleanupPreservesSchedulingAndBatchDuplicateChecks() {
        val batch = EpisodeBatch("Sample", (1..3).map {
            AnimeEpisode("Episode $it", "https://aniworld.to/anime/stream/sample/staffel-1/episode-$it")
        }, EpisodeLanguage.ENGLISH_SUB)
        val (first, second, third) = batch.newEntries(emptyList())
        val saved = first.copy(phase = DownloadPhase.COMPLETED, savedUri = "content://media/1")
        val stopped = episode("old", DownloadPhase.INTERRUPTED)
        val cleaned = listOf(saved, second, stopped, third).withoutStopped(setOf(stopped.id))
        assertEquals(second, nextReadyDownload(cleaned, parallel = false))
        assertEquals(emptyList<DownloadEntry>(), batch.newEntries(cleaned))
    }
}
