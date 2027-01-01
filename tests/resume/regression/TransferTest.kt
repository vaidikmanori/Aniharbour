package io.github.bl1eaker.aniworld.resume.regression

import io.github.bl1eaker.aniworld.*
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TransferTest {
    @get:Rule val temp = TemporaryFolder()
    private val video = ResolvedVideo("https://example.org/movie.mp4?token=private")
    private val original = "0000ftyporiginal movie bytes".toByteArray()

    private class Response(
        url: URL,
        val bytes: ByteArray,
        val start: Int = 0,
        val stop: Int = bytes.size,
        val tag: String? = "\"original\"",
    ) : HttpURLConnection(url) {
        override fun getResponseCode() = if (start > 0) 206 else 200
        override fun getContentLengthLong() = (bytes.size - start).toLong()
        override fun getInputStream() = bytes.copyOfRange(start, stop).inputStream()
        override fun getHeaderField(name: String?) = when (name) {
            "Content-Range" -> "bytes $start-${bytes.lastIndex}/${bytes.size}"
            "ETag" -> tag
            else -> null
        }
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
    }

    private suspend fun failPartway() {
        try {
            transferMp4(video, temp.root, { Response(it, original, stop = 12) }) { _, _ -> }
            fail("Truncation must not succeed")
        } catch (_: IOException) {
            assertEquals(12L, File(temp.root, "partial.mp4").length())
            assertFalse(File(temp.root, "validator").readText().contains("private"))
        }
    }

    @Test fun retryUsesRealFileOffsetAfterInterruptedResponse() = runBlocking {
        failPartway()
        val reply = Response(URL(video.url), original, start = 12)
        val file = transferMp4(video.copy(url = video.url + "2"), temp.root, { reply }) { _, _ -> }
        assertEquals("bytes=12-", reply.getRequestProperty("Range"))
        assertArrayEquals(original, file.readBytes())
    }

    @Test fun ignoredRangeReplacesInsteadOfAppending() = runBlocking {
        failPartway()
        val file = transferMp4(video, temp.root, { Response(it, original) }) { _, restart -> assertTrue(restart) }
        assertArrayEquals(original, file.readBytes())
    }

    @Test fun changedEntityRetriesWithoutRange() = runBlocking {
        failPartway()
        val changed = original.clone().apply { this[8] = 77 }
        val calls = mutableListOf<Response>()
        val file = transferMp4(video, temp.root, {
            Response(it, changed, start = if (calls.isEmpty()) 12 else 0, tag = "\"new\"").also(calls::add)
        }) { _, _ -> }
        assertEquals(2, calls.size)
        assertNull(calls.last().getRequestProperty("Range"))
        assertArrayEquals(changed, file.readBytes())
    }

    @Test fun onlyCompleteSegmentsSurviveAnInterruptedExport() {
        val segment = File(temp.root, "sample")
        fun write(expected: Long, eof: Boolean) {
            val writer = SegmentWriter(segment, expected)
            writer.write(original, 0, 10)
            writer.finish(eof)
        }
        write(20, false)
        assertFalse(segment.exists())
        write(-1, false)
        assertFalse(segment.exists())
        write(10, false)
        assertArrayEquals(original.copyOf(10), segment.readBytes())
        segment.delete()
        write(-1, true)
        assertTrue(segment.exists())
        assertEquals(1, temp.root.listFiles()!!.size)
    }
}
