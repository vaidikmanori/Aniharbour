package io.github.bl1eaker.aniworld

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadQueueTest {
    @Test fun folderScanRecoversMissingVideosWithoutDuplicatingKnownFiles() {
        val existing = DownloadEntry("saved", "Episode 1", DownloadKind.EPISODE,
            DownloadPhase.COMPLETED, "Saved", fileName = "Anime-S01E01.mp4",
            folder = "AniWorld/Anime/Staffel 01", savedUri = "content://media/1")
        val known = setOf(existing.folder to existing.fileName!!)
        val duplicate = RecoveredVideo("content://tree/1", existing.fileName,
            existing.folder!!, 1)
        val oldMovie = RecoveredVideo("content://tree/2", "Anime-Movie01.mp4",
            "AniWorld/Anime/Filme", 2)

        val recovered = mergeRecoveredEntries(listOf(existing), listOf(duplicate, oldMovie), known)
        assertEquals(2, recovered.size)
        assertEquals("content://tree/2", recovered.last().savedUri)
        assertEquals(true, recovered.last().imported)
        assertEquals(recovered, restoreQueueEntries(recovered))

        val rescanned = mergeRecoveredEntries(recovered, listOf(oldMovie), known)
        assertEquals(recovered, rescanned)
        assertEquals(listOf(existing), mergeRecoveredEntries(recovered, emptyList(), known))
    }

    @Test fun processRestartMarksUnfinishedEpisodeWorkForRetry() {
        val running = DownloadEntry("running", "Episode 1", DownloadKind.EPISODE,
            DownloadPhase.RUNNING, "Downloading video · 42%", progress = 42)
        val waiting = DownloadEntry("waiting", "Episode 2", DownloadKind.EPISODE,
            DownloadPhase.QUEUED, "Queued")

        val restored = restoreQueueEntries(listOf(running, waiting))

        assertEquals(listOf(DownloadPhase.INTERRUPTED, DownloadPhase.INTERRUPTED),
            restored.map { it.phase })
        assertEquals(listOf(null, null), restored.map { it.progress })
    }

    @Test fun systemDownloadAndCompletedVideoSurviveProcessRestart() {
        val systemDownload = DownloadEntry("direct", "Direct MP4", DownloadKind.DIRECT,
            DownloadPhase.RUNNING, "Android is downloading the video…", managerId = 42)
        val completed = DownloadEntry("saved", "Episode 3", DownloadKind.EPISODE,
            DownloadPhase.COMPLETED, "Video saved in Downloads.",
            savedUri = "content://media/external/downloads/7")

        assertEquals(listOf(systemDownload, completed),
            restoreQueueEntries(listOf(systemDownload, completed)))
    }

    @Test fun unscheduledDirectLinkRequiresReentryAfterProcessRestart() {
        val queued = DownloadEntry("direct", "Direct MP4", DownloadKind.DIRECT,
            DownloadPhase.QUEUED, "Queued")

        val restored = restoreQueueEntries(listOf(queued)).single()

        assertEquals(DownloadPhase.INTERRUPTED, restored.phase)
        assertEquals("Paste the MP4 link again to retry this download.", restored.message)
    }
}
