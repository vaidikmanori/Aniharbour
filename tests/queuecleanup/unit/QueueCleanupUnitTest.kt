package io.github.bl1eaker.aniworld.queuecleanup.unit

import io.github.bl1eaker.aniworld.*
import org.junit.Assert.assertEquals
import org.junit.Test

class QueueCleanupUnitTest {
    private fun entry(id: String, phase: DownloadPhase, kind: DownloadKind = DownloadKind.EPISODE) =
        DownloadEntry(id, "Same title", kind, phase, "Status")

    @Test fun removesEveryStoppedPhaseForBothKinds() {
        for (phase in listOf(DownloadPhase.FAILED, DownloadPhase.CANCELLED, DownloadPhase.INTERRUPTED)) {
            for (kind in DownloadKind.entries) {
                val row = entry("selected", phase, kind)
                assertEquals("$phase $kind", emptyList<DownloadEntry>(), listOf(row).withoutStopped(setOf(row.id)))
            }
        }
    }

    @Test fun protectsWaitingRunningAndCompletedEvenWhenSelected() {
        val protected = listOf(
            entry("waiting", DownloadPhase.QUEUED),
            entry("active", DownloadPhase.RUNNING),
            entry("saved", DownloadPhase.COMPLETED).copy(savedUri = "content://media/1"),
        )
        assertEquals(protected, protected.withoutStopped(setOf("waiting", "active", "saved")))
    }

    @Test fun removesOnlyTheRequestedIdAmongIdenticalLabels() {
        val first = entry("1", DownloadPhase.FAILED)
        val second = first.copy(id = "2")
        val third = first.copy(id = "3")
        assertEquals(listOf(first, third), listOf(first, second, third).withoutStopped(setOf("2")))
    }

    @Test fun emptyMissingAndRepeatedSelectionsAreHarmless() {
        val queue = listOf(entry("a", DownloadPhase.CANCELLED), entry("b", DownloadPhase.INTERRUPTED))
        assertEquals(queue, queue.withoutStopped(emptySet()))
        assertEquals(queue, queue.withoutStopped(setOf("gone")))
        val once = queue.withoutStopped(setOf("a"))
        assertEquals(listOf(queue.last()), once.withoutStopped(setOf("a")))
        assertEquals(emptyList<DownloadEntry>(), emptyList<DownloadEntry>().withoutStopped(setOf("a")))
    }
}
