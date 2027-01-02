package io.github.bl1eaker.aniworld.subtitleexport.regression

import io.github.bl1eaker.aniworld.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer

class LocalMp4Test {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun rejectInvalidContainerBeforeCreatingOutput() {
        val dest = File(temporary.root, "result.mp4")
        assertThrows(SourceException::class.java) {
            runBlocking {
                TimedTextMp4.embed(temporary.newFile(), dest,
                    SubtitleTimeline.parse("00:00:01,000 --> 00:00:03,000\nHello")) {}
            }
        }
        assertFalse(dest.exists())
    }

    private fun source(): ByteArray = ByteBuffer.allocate(130).apply {
        putInt(14).put("mdat".toByteArray()).put("video!".toByteArray())
        putInt(116).put("moov".toByteArray())
        putInt(108).put("mvhd".toByteArray())
        putInt(22 + 20, 90000)
        putInt(22 + 104, 3)
    }.array()

    @Test fun embedLeavesOffsetsIntactAndAddsEnglishSampleTableWithGap() {
        val src = temporary.newFile()
        val bytes = source()
        src.writeBytes(bytes)
        val dest = temporary.newFile()
        val progress = mutableListOf<Int>()
        runBlocking {
            TimedTextMp4.embed(src, dest, SubtitleTimeline.parse("00:01.000 --> 00:02.500\nHi")) { progress.add(it) }
        }
        val output = dest.readBytes()
        val boxes = output.toString(Charsets.ISO_8859_1)
        val data = ByteBuffer.wrap(output)
        assertArrayEquals(bytes, src.readBytes())
        assertArrayEquals(bytes.copyOf(14), output.copyOf(14))
        assertEquals("free", boxes.substring(18, 22))
        assertEquals("mdat", boxes.substring(134, 138))
        assertEquals("Hi", boxes.substring(142, 144))
        assertEquals(138L, data.getLong(boxes.indexOf("co64") + 12))
        assertEquals(3, data.getInt(boxes.indexOf("mvhd") + 100)) // original metadata inside free
        assertEquals(4, data.getInt(boxes.lastIndexOf("mvhd") + 100))
        assertEquals(3, data.getInt(boxes.indexOf("tkhd") + 16))
        assertTrue(boxes.contains("tx3g") && boxes.contains("English"))
        val stts = boxes.indexOf("stts")
        assertEquals(2, data.getInt(stts + 8))
        assertEquals(1000, data.getInt(stts + 16))
        assertEquals(1500, data.getInt(stts + 24))
        assertEquals(100, progress.last())
    }

    @Test fun truncatedAndFragmentedMoviesCannotProduceAnOutput() {
        val src = temporary.newFile()
        val dest = File(temporary.root, "invalid.mp4")
        for (bytes in listOf(source().copyOf(80), source().apply { "moof".toByteArray().copyInto(this, 4) },
            source().apply { this[30] = 2 }, source().apply { "mvex".toByteArray().copyInto(this, 26) })) {
            src.writeBytes(bytes)
            assertThrows(SourceException::class.java) {
                runBlocking {
                    TimedTextMp4.embed(src, dest, SubtitleTimeline.parse("00:01.000 --> 00:02.000\nHi")) {}
                }
            }
            assertFalse(dest.exists())
        }
    }
}
