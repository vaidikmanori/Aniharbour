package io.github.bl1eaker.aniworld

import org.junit.Assert.*
import org.junit.Test

class DownloadSchedulingTest {
    private val queued = (1..4).map {
        DownloadEntry("$it", "Episode $it", DownloadKind.EPISODE, DownloadPhase.QUEUED, "Queued")
    }

    private fun List<DownloadEntry>.fillSlots(parallel: Boolean): List<DownloadEntry> {
        val result = toMutableList()
        while (true) {
            val next = nextReadyDownload(result, parallel) ?: return result
            result[result.indexOf(next)] = next.copy(phase = DownloadPhase.RUNNING)
        }
    }

    private fun List<DownloadEntry>.active() = filter { it.phase == DownloadPhase.RUNNING }.map { it.id }

    @Test fun enablingParallelAddsOneJobInOrderAndNeverStartsAThird() {
        val serial = queued.fillSlots(false)
        assertEquals(listOf("1"), serial.active())
        val parallel = serial.fillSlots(true)
        assertEquals(listOf("1", "2"), parallel.active())
        assertNull(nextReadyDownload(parallel, true))
    }

    @Test fun disablingParallelLetsBothFinishBeforeStartingAnother() {
        val entries = queued.fillSlots(true).toMutableList()
        assertEquals(listOf("1", "2"), entries.fillSlots(false).active())
        entries[1] = entries[1].copy(phase = DownloadPhase.COMPLETED)
        assertNull(nextReadyDownload(entries, false))
        entries[0] = entries[0].copy(phase = DownloadPhase.COMPLETED)
        assertEquals(listOf("3"), entries.fillSlots(false).active())
    }

    @Test fun finishingEitherJobReleasesExactlyItsOwnSlot() {
        for (phase in listOf(DownloadPhase.COMPLETED, DownloadPhase.CANCELLED, DownloadPhase.FAILED)) {
            for (index in 0..1) {
                val entries = queued.fillSlots(true).toMutableList()
                entries[index] = entries[index].copy(phase = phase)
                assertEquals(listOf(entries[1 - index].id, "3"), entries.fillSlots(true).active())
            }
        }
    }

    @Test fun systemDownloadsShareTheLimitAndSurviveRestart() {
        val direct = queued.first().copy(kind = DownloadKind.DIRECT, phase = DownloadPhase.RUNNING, managerId = 42)
        val mixed = listOf(direct) + queued.drop(1)
        assertNull(nextReadyDownload(mixed, false))
        val running = mixed.fillSlots(true)
        assertEquals(listOf("1", "2"), running.active())
        val restored = restoreQueueEntries(running)
        assertEquals(listOf("1"), restored.active())
        assertTrue(restored.drop(1).all { it.phase == DownloadPhase.INTERRUPTED })
    }

    @Test fun queuedCancellationAndRetryPreserveTheLimit() {
        val entries = queued.fillSlots(true).toMutableList()
        entries[2] = entries[2].copy(phase = DownloadPhase.CANCELLED)
        entries[0] = entries[0].copy(phase = DownloadPhase.FAILED)
        val updated = entries.fillSlots(true).toMutableList()
        assertEquals(listOf("2", "4"), updated.active())
        updated[0] = queued[0]
        assertNull(nextReadyDownload(updated, true))
    }
}
