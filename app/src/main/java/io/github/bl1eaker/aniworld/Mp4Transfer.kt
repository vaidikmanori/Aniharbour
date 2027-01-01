package io.github.bl1eaker.aniworld

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal class ExpiredLink : SourceException("Link unavailable. Retry with a fresh link.")

/** Runs on IO. Recheck the response identity before appending even if the server accepted Range. */
internal suspend fun transferMp4(
    video: ResolvedVideo,
    directory: File,
    connect: (URL) -> HttpURLConnection = { it.openConnection() as HttpsURLConnection },
    progress: suspend (Int?, Boolean) -> Unit,
): File {
    val file = File(directory, "partial.mp4")
    val metadata = File(directory, "validator")
    val hadPartial = file.length() > 0
    val saved = if (metadata.isFile) metadata.readText() else null
    var offset = if (saved != null) file.length() else 0L
    while (true) {
        currentCoroutineContext().ensureActive()
        val connection = connect(URL(video.url))
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.useCaches = false
            connection.setRequestProperty("User-Agent", EpisodeRepository.USER_AGENT)
            connection.setRequestProperty("Accept-Encoding", "identity")
            if (video.referer.isNotEmpty()) {
                connection.setRequestProperty("Referer", video.referer)
                connection.setRequestProperty("Origin", video.origin)
            }
            if (offset > 0) connection.setRequestProperty("Range", "bytes=$offset-")
            val status = connection.responseCode
            if (status in setOf(401, 403, 404, 410)) throw ExpiredLink()
            val length = connection.contentLengthLong
            val range = ByteRange.parse(connection.getHeaderField("Content-Range"))
            val total = if (status == 206) range?.total ?: -1L else length
            val validator = representation(connection.url.toString(), connection.getHeaderField("ETag"), total)
            val append = status == 206 && offset > 0 && acceptsRange(offset, range, length, saved, validator)
            if (offset > 0 && !append && (status == 206 || status == 416)) {
                offset = 0
                continue
            }
            if (!append && status != 200) throw IOException("MP4 request failed")
            if (connection.contentEncoding?.equals("identity", true) == false ||
                connection.contentType.orEmpty().startsWith("text/", true)) {
                throw SourceException("The source did not return an MP4 video.")
            }
            currentCoroutineContext().ensureActive()
            connection.inputStream.use { input ->
                if (!append) {
                    // Invalidate the old identity before truncating or replacing its bytes.
                    if (metadata.exists() && !metadata.delete()) throw IOException("Cannot reset download")
                    offset = 0
                }
                java.io.FileOutputStream(file, append).use { output ->
                    if (!append && validator != null) metadata.writeText(validator)
                    var done = offset
                    var previous = -1
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        currentCoroutineContext().ensureActive()
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        done += count
                        val percent = if (total > 0) (done * 100.0 / total).toInt().coerceIn(0, 100) else 0
                        if (percent != previous) {
                            progress(percent.takeIf { total > 0 }, hadPartial && !append)
                            previous = percent
                        }
                    }
                    if (done == 0L || (total >= 0 && done != total)) throw IOException("Incomplete video")
                }
            }
            val header = ByteArray(8)
            file.inputStream().use { input ->
                if (input.read(header) != 8 || String(header, 4, 4, Charsets.US_ASCII) != "ftyp") {
                    throw SourceException("The source did not return an MP4 video.")
                }
            }
            return file
        } finally {
            connection.disconnect()
        }
    }
}
