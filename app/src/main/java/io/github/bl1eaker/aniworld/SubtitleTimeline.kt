package io.github.bl1eaker.aniworld

import org.jsoup.parser.Parser

enum class SubtitleMode(val label: String) {
    EMBED("Embed subtitles"), BURN_IN("Burn in subtitles");

    // Default sizing/positioning keeps older ready files usable. Players style embedded tracks.
    fun outputKey(background: SubtitleBackground, layout: SubtitleLayout = SubtitleLayout()): String = buildString {
        append(name)
        if (this@SubtitleMode == BURN_IN && background == SubtitleBackground.TRANSPARENT) append("_TRANSPARENT")
        if (this@SubtitleMode == BURN_IN) {
            if (layout.size != SubtitleSize.MEDIUM) append("_${layout.size.name}")
            if (layout.position != SubtitlePosition.BOTTOM) append("_${layout.position.name}")
        }
    }

    companion object {
        fun fromPreference(name: String?) = entries.firstOrNull { it.name == name } ?: EMBED
    }
}

enum class SubtitleBackground(val label: String) {
    BLACK("Black"), TRANSPARENT("Transparent");

    companion object {
        fun fromPreference(name: String?) = entries.firstOrNull { it.name == name } ?: BLACK
    }
}

enum class SubtitleSize(val label: String, val scale: Float) {
    SMALL("Small", 0.8f), MEDIUM("Medium", 1f), LARGE("Large", 1.25f)
}

enum class SubtitlePosition(val label: String, val inset: Float) {
    BOTTOM("Bottom", 0.06f), RAISED("Raised", 0.18f), TOP("Top", 0.06f);

    // Media3 uses normalized coordinates with +1 at the top. The preview uses pixels.
    internal val overlayY get() = if (this == TOP) 1f else -1f
    internal val frameY get() = overlayY * (1f - 2f * inset)

    internal fun top(frameHeight: Float, textHeight: Float): Float =
        (1f - frameY) * frameHeight / 2f - (1f - overlayY) * textHeight / 2f
}

data class SubtitleLayout(
    val size: SubtitleSize = SubtitleSize.MEDIUM,
    val position: SubtitlePosition = SubtitlePosition.BOTTOM,
) : java.io.Serializable {
    internal fun textSize(width: Int, height: Int) =
        (minOf(height * 0.054f, width * 0.052f) * size.scale).coerceAtLeast(1f)

    companion object {
        fun restore(size: String?, position: String?) = SubtitleLayout(
            SubtitleSize.entries.firstOrNull { it.name == size } ?: SubtitleSize.MEDIUM,
            SubtitlePosition.entries.firstOrNull { it.name == position } ?: SubtitlePosition.BOTTOM,
        )
    }
}

data class SubtitleSettings(
    val mode: SubtitleMode,
    val background: SubtitleBackground = SubtitleBackground.BLACK,
    val layout: SubtitleLayout = SubtitleLayout(),
) : java.io.Serializable {
    fun resetStyle() = SubtitleSettings(mode)
}

internal const val MAX_CAPTION_BYTES = 2 * 1024 * 1024
internal data class SubtitleCue(val startMs: Long, val endMs: Long, val text: String)

/** Disjoint intervals shared by timed text and video overlays. Ends are exclusive. */
internal class SubtitleTimeline private constructor(val cues: List<SubtitleCue>) {
    fun textAt(timeUs: Long): String {
        if (timeUs < 0) return ""
        val ms = timeUs / 1000
        val index = cues.binarySearchBy(ms) { it.startMs }
        val cue = cues.getOrNull(if (index < 0) -index - 2 else index)
        return if (cue != null && ms < cue.endMs) cue.text else ""
    }

    fun forVideo(durationMs: Long): SubtitleTimeline {
        val last = cues.last()
        if (last.startMs >= durationMs || last.endMs > durationMs + 5000) {
            throw SourceException("English subtitle timing does not match this video. Try another release.")
        }
        return if (last.endMs <= durationMs) this
            else SubtitleTimeline(cues.dropLast(1) + last.copy(endMs = durationMs))
    }

    companion object {
        private val stamp = Regex("""(?:(\d{1,2}):)?(\d{2}):(\d{2})[.,](\d{3})""")
        private val blocks = Regex("""\n[ \t]*\n+""")
        private val metadata = setOf("WEBVTT", "STYLE", "REGION", "NOTE")
        private val tags = Regex("<[^>\\n]{1,256}>")
        private fun invalid(): Nothing =
            throw SourceException("Cannot read the English subtitle track. Try another release.")

        private fun time(value: String): Long {
            val (_, hours, minutes, seconds, millis) = stamp.matchEntire(value)?.groupValues ?: invalid()
            if (minutes.toInt() >= 60 || seconds.toInt() >= 60) invalid()
            return ((hours.toLongOrNull() ?: 0L) * 3600 + minutes.toLong() * 60 + seconds.toLong()) * 1000 +
                millis.toLong()
        }

        fun parse(raw: String): SubtitleTimeline {
            if (raw.length > MAX_CAPTION_BYTES || '\u0000' in raw || '\uFFFD' in raw) invalid()
            val text = raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').trim()
            val vtt = text.startsWith("WEBVTT")
            val starts = sortedMapOf<Long, MutableList<SubtitleCue>>()
            var count = 0
            for (block in blocks.splitToSequence(text)) {
                if (block.length > 8192) invalid()
                val lines = block.trim().lines()
                val head = lines.first()
                if (head.isBlank() || (vtt && head.substringBefore(' ').substringBefore('\t') in metadata)) continue
                val i = if ("-->" in head) 0 else 1
                if (i >= lines.lastIndex || "-->" !in lines[i] || (!vtt && i == 1 && head.toIntOrNull() == null)) invalid()
                val start = time(lines[i].substringBefore("-->").trim())
                val end = time(lines[i].substringAfter("-->").trim().substringBefore(' ').substringBefore('\t'))
                val body = lines.drop(i + 1).joinToString("\n")
                if (end <= start || "-->" in body || body.length > 4096 || ++count > 20000) invalid()
                val plain = Parser.unescapeEntities(tags.replace(body, ""), false).trim()
                if (plain.isBlank()) continue
                starts.getOrPut(start) { mutableListOf() }.add(SubtitleCue(start, end, plain))
                starts.getOrPut(end) { mutableListOf() }
            }
            // Split overlaps so a single tx3g sample displays all simultaneous lines.
            val active = linkedMapOf<String, Long>()
            val result = mutableListOf<SubtitleCue>()
            var previous = 0L
            var total = 0
            for ((at, added) in starts) {
                if (active.isNotEmpty()) {
                    val combined = active.keys.joinToString("\n")
                    total += combined.length
                    if (combined.length > 4096 || total > MAX_CAPTION_BYTES * 2) invalid()
                    result.add(SubtitleCue(previous, at, combined))
                }
                active.values.removeAll { it <= at }
                // Some VTT conversions repeat an identical caption hundreds of times for styling.
                for (cue in added) {
                    active[cue.text] = maxOf(active[cue.text] ?: 0L, cue.endMs)
                    if (active.size > 16) invalid()
                }
                previous = at
            }
            if (result.isEmpty()) invalid()
            return SubtitleTimeline(result)
        }
    }
}
