package io.github.bl1eaker.aniworld

import android.media.MediaMetadataRetriever
import java.io.File

internal data class SubtitleVideo(val durationMs: Long, val audio: Boolean) {
    companion object {
        fun inspect(file: File): SubtitleVideo {
            val reader = MediaMetadataRetriever()
            try {
                reader.setDataSource(file.path)
                val duration = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                if (duration == null || duration <= 0 || reader.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) != "yes") {
                    throw SourceException("Could not validate subtitle video.")
                }
                return SubtitleVideo(duration, reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes")
            } finally {
                reader.release()
            }
        }
    }
}
