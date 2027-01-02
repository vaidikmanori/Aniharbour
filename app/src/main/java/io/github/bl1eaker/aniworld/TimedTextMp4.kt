package io.github.bl1eaker.aniworld

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/**
 * Adds one tx3g track to a finished, non-fragmented Media3 MP4. A free box replaces the
 * old moov at exactly the same offset, keeping every audio/video sample offset valid.
 * Only the subtitle samples and updated movie metadata are appended.
 */
internal object TimedTextMp4 {
    private fun invalid(): Nothing = throw SourceException("Cannot embed subtitles in this MP4. Try Burn in.")

    private fun bytes(write: DataOutputStream.() -> Unit): ByteArray {
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use(write)
        return buffer.toByteArray()
    }

    private fun DataOutputStream.box(type: String, write: DataOutputStream.() -> Unit) {
        val data = bytes(write)
        writeInt(8 + data.size)
        writeBytes(type)
        write(data)
    }

    private data class Movie(val offset: Long, val data: ByteArray, val id: Int, val scale: Int)

    private fun movie(input: RandomAccessFile): Movie {
        var pos = 0L
        var offset = -1L
        var content: ByteArray? = null
        var media = false
        while (pos < input.length()) {
            if (input.length() - pos < 8) invalid()
            input.seek(pos)
            var size = input.readInt().toLong() and 0xffffffffL
            val type = input.readInt()
            if (size == 1L) {
                size = input.readLong()
                if (size < 16 || type == 0x6d6f6f76) invalid()
            }
            if (size < 8 || size > input.length() - pos) invalid()
            when (type) {
                0x6d6f6f66 -> invalid() // moof
                0x6d646174 -> media = true // mdat
                0x6d6f6f76 -> { // moov
                    if (size > 32 * 1024 * 1024 || content != null) invalid()
                    offset = pos
                    content = ByteArray(size.toInt() - 8).also { input.readFully(it) }
                }
            }
            pos += size
        }
        if (!media) invalid()
        val data = content ?: invalid()
        val buffer = ByteBuffer.wrap(data)
        var nextId = 0
        var scale = 0
        while (buffer.hasRemaining()) {
            val start = buffer.position()
            if (buffer.remaining() < 8) invalid()
            val size = buffer.int
            if (size < 8 || size > data.size - start) invalid()
            when (buffer.int) {
                0x6d766578 -> invalid() // mvex
                0x6d766864 -> { // mvhd
                    if (size < 108 || scale != 0) invalid()
                    val scaleOffset = when (buffer.get(start + 8).toInt()) {
                        0 -> 20
                        1 -> if (size >= 120) 28 else invalid()
                        else -> invalid()
                    }
                    scale = buffer.getInt(start + scaleOffset)
                    nextId = buffer.getInt(start + size - 4)
                    buffer.putInt(start + size - 4, nextId + 1)
                }
            }
            buffer.position(start + size)
        }
        if (scale <= 0 || nextId !in 1 until Int.MAX_VALUE) invalid()
        return Movie(offset, data, nextId, scale)
    }

    suspend fun embed(input: File, output: File, timeline: SubtitleTimeline, progress: suspend (Int) -> Unit) {
        require(input != output) { "Subtitle export needs a separate output file." }
        val movie = RandomAccessFile(input, "r").use(::movie)
        val duration = timeline.cues.last().endMs
        val ticks = duration * movie.scale / 1000
        if (ticks !in 1..0xffffffffL) invalid()
        val samples = mutableListOf<SubtitleCue>()
        var last = 0L
        for (cue in timeline.cues) {
            if (cue.startMs > last) samples.add(SubtitleCue(last, cue.startMs, ""))
            samples.add(cue)
            last = cue.endMs
        }
        val sizes = mutableListOf<Int>()
        val payload = bytes {
            for (sample in samples) {
                val text = sample.text.toByteArray()
                writeShort(text.size)
                write(text)
                sizes.add(text.size + 2)
            }
        }
        val track = track(movie.id, ticks, duration, input.length() + 8, samples, sizes)
        input.inputStream().use { source ->
            output.outputStream().buffered().use { sink ->
                var copied = 0L
                var percent = -1
                val buffer = ByteArray(256 * 1024)
                val length = input.length()
                while (copied < length) {
                    currentCoroutineContext().ensureActive()
                    val count = source.read(buffer)
                    if (count < 0) invalid()
                    sink.write(buffer, 0, count)
                    copied += count
                    val value = (copied * 100 / length).toInt()
                    if (value != percent) progress(value)
                    percent = value
                }
            }
        }
        RandomAccessFile(output, "rw").use {
            it.seek(movie.offset + 4)
            it.writeBytes("free")
            it.seek(it.length())
            it.writeInt(payload.size + 8)
            it.writeBytes("mdat")
            it.write(payload)
            it.writeInt(8 + movie.data.size + track.size)
            it.writeBytes("moov")
            it.write(movie.data)
            it.write(track)
        }
    }

    private fun track(id: Int, ticks: Long, duration: Long, offset: Long,
                      samples: List<SubtitleCue>, sizes: List<Int>) = bytes {
        box("trak") {
            box("tkhd") {
                writeInt(3) // enabled, in movie
                writeLong(0); writeInt(id); writeInt(0); writeInt(ticks.toInt())
                writeLong(0); writeLong(0)
                // Identity transform, no fixed text box.
                writeInt(65536); writeLong(0); writeInt(0); writeInt(65536)
                writeLong(0); writeInt(0); writeInt(1 shl 30); writeLong(0)
            }
            box("mdia") {
                box("mdhd") {
                    writeInt(0); writeLong(0); writeInt(1000); writeInt(duration.toInt())
                    writeShort(0x15c7) // ISO 639-2 eng
                    writeShort(0)
                }
                box("hdlr") {
                    writeLong(0); writeBytes("sbtl"); writeLong(0); writeInt(0)
                    writeBytes("English"); writeByte(0)
                }
                box("minf") {
                    box("nmhd") { writeInt(0) }
                    box("dinf") { box("dref") { writeInt(0); writeInt(1); box("url ") { writeInt(1) } } }
                    box("stbl") {
                        box("stsd") {
                            writeInt(0); writeInt(1)
                            box("tx3g") {
                                writeLong(1); writeInt(0); writeByte(1); writeByte(-1)
                                writeInt(0); writeLong(0) // transparent background and default bounds
                                writeInt(0); writeShort(1); writeByte(0); writeByte(16); writeInt(-1)
                                box("ftab") { writeShort(1); writeShort(1); writeByte(5); writeBytes("Arial") }
                            }
                        }
                        box("stts") {
                            writeInt(0); writeInt(samples.size)
                            for (sample in samples) { writeInt(1); writeInt((sample.endMs - sample.startMs).toInt()) }
                        }
                        box("stsc") { writeInt(0); writeInt(1); writeInt(1); writeInt(samples.size); writeInt(1) }
                        box("stsz") { writeLong(0); writeInt(sizes.size); sizes.forEach(::writeInt) }
                        box("co64") { writeInt(0); writeInt(1); writeLong(offset) }
                    }
                }
            }
        }
    }
}
