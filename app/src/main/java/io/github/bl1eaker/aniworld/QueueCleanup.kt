package io.github.bl1eaker.aniworld

internal val DownloadPhase.isStopped: Boolean
    get() = this == DownloadPhase.FAILED ||
        this == DownloadPhase.CANCELLED ||
        this == DownloadPhase.INTERRUPTED

// The IDs come from the user's selection. Check live phases again under the queue lock.
internal fun List<DownloadEntry>.withoutStopped(ids: Set<String>): List<DownloadEntry> =
    filterNot { it.id in ids && it.phase.isStopped }
