package io.github.bl1eaker.aniworld

import java.io.File
import java.io.IOException

/** A directory belongs to exactly one queued episode and checkpoint, never to the whole series. */
internal class SubtitleFiles(
    directory: File, mode: SubtitleMode, val background: SubtitleBackground = SubtitleBackground.BLACK,
    val layout: SubtitleLayout = SubtitleLayout(),
) {
    val segments = directory.resolve("segments")
    val video = directory.resolve("source.mp4")
    private val text = directory.resolve("captions.vtt")
    val work = directory.resolve("processing.mp4")
    val finished = directory.resolve("ready-${mode.outputKey(background, layout)}.mp4")
    val hasInputs get() = video.isFile && text.isFile

    // Install the completed video last. A process stop between writes leaves no usable pair.
    fun retain(input: File, captions: String) {
        if (video.exists() && !video.delete()) throw IOException("Cannot replace incomplete source")
        text.writeText(captions)
        if (!input.renameTo(video)) throw IOException("Cannot retain video")
        // The complete MP4 is now the recovery point. Reclaim the HLS cache before encoding.
        segments.deleteRecursively()
    }

    fun timeline() = SubtitleTimeline.parse(text.readText())

    fun complete() {
        if (!work.isFile || work.length() == 0L || !work.renameTo(finished)) {
            throw SourceException("Could not save the subtitled video. Check available storage.")
        }
    }
}
