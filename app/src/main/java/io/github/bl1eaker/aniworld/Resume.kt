package io.github.bl1eaker.aniworld

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64

internal val DownloadEntry.canPause: Boolean
    get() = managerId == null && (phase == DownloadPhase.RUNNING || phase == DownloadPhase.QUEUED)

internal val DownloadEntry.canRestart: Boolean
    get() = managerId == null && (phase == DownloadPhase.PAUSED || phase.isStopped)

// Neither signed addresses nor server-supplied validators belong in file names or metadata.
internal fun fingerprint(value: String): String = Base64.getUrlEncoder().withoutPadding()
    .encodeToString(MessageDigest.getInstance("SHA-256").digest(value.toByteArray()))

internal fun segmentKey(url: String, position: Long, length: Long) =
    fingerprint("$position:$length:$url")

/** A segment is reusable only after the entire requested range has arrived. */
internal class SegmentWriter(private val target: File, private val expected: Long) {
    private val part = File.createTempFile("segment-", ".tmp", target.parentFile)
    private val output = part.outputStream().buffered()
    private var size = 0L

    fun write(bytes: ByteArray, offset: Int, length: Int) {
        output.write(bytes, offset, length)
        size += length
    }

    fun finish(eof: Boolean) {
        try {
            output.close()
            if (size > 0 && (size == expected || (expected < 0 && eof))) {
                if (!part.renameTo(target)) throw IOException("Cannot save segment")
            }
        } finally {
            part.delete()
        }
    }
}

internal data class ByteRange(val start: Long, val end: Long, val total: Long) {
    companion object {
        fun parse(header: String?): ByteRange? {
            val match = Regex("""bytes (\d+)-(\d+)/(\d+)""").matchEntire(header ?: return null) ?: return null
            val (start, end, total) = match.groupValues.drop(1).map { it.toLongOrNull() ?: return null }
            return ByteRange(start, end, total)
        }
    }
}

internal fun acceptsRange(
    offset: Long, range: ByteRange?, length: Long, saved: String?, current: String?,
): Boolean = range != null && range.start == offset && range.end == range.total - 1 &&
    offset < range.total && (length < 0 || length == range.total - offset) &&
    current != null && current == saved

internal fun representation(url: String, tag: String?, total: Long): String? {
    if (total <= 0 || tag == null || !tag.matches(Regex("\"[^\"]*\""))) return null
    return fingerprint("${url.substringBefore('?')}\n$tag\n$total")
}

// Normalize only known authorization fields, never arbitrary query selectors such as track or quality.
private val signingFields = setOf(
    "signature", "sig", "token", "expires", "exp", "policy", "key-pair-id",
    "x-amz-signature", "x-amz-expires", "x-amz-date", "x-amz-credential", "x-amz-security-token",
)

private fun mediaAddress(url: String): String {
    if ('?' !in url) return url
    val selectors = url.substringAfter('?').split('&').filterNot {
        it.substringBefore('=').lowercase() in signingFields
    }
    return url.substringBefore('?') + if (selectors.isEmpty()) "" else selectors.joinToString("&", prefix = "?")
}

internal data class VodSegment(
    val url: String, val position: Long, val length: Long, val durationUs: Long, val discontinuity: Int,
) {
    val requestKey get() = segmentKey(url, position, length)
}

/** Scope a segment to this complete rendition. Never guess when URLs become ambiguous. */
internal fun vodKeys(sequence: Long, segments: List<VodSegment>): Map<String, String> {
    val resources = segments.map { segment ->
        segmentKey(mediaAddress(segment.url), segment.position, segment.length)
    }
    if (resources.distinct().size != resources.size) return emptyMap()
    val timeline = fingerprint(buildString {
        append(sequence)
        segments.forEachIndexed { index, segment ->
            append("|${resources[index]}:${segment.durationUs}:${segment.discontinuity}")
        }
    })
    return segments.mapIndexed { index, segment -> segment.requestKey to fingerprint("$timeline:$index") }.toMap()
}

internal data class ExportProgress(val text: String, val percent: Int?)

internal fun exportProgress(saved: Int?, current: Int?, reused: Boolean, requested: Boolean): ExportProgress {
    if (saved != null && saved > 0 && (current == null || current < saved)) {
        if (reused) return ExportProgress("Processing saved segments · $saved%", saved)
        if (!requested) return ExportProgress("Checking saved segments · $saved%", saved)
        return ExportProgress("Downloading missing segments" + current?.let { " · $it%" }.orEmpty(), current)
    }
    return ExportProgress("Downloading video" + current?.let { " · $it%" }.orEmpty(), current)
}
