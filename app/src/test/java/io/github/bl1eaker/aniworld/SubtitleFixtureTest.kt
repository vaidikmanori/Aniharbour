package io.github.bl1eaker.aniworld

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class SubtitleFixtureTest {
    /** Optional generated media. Pass a directory containing input.mp4 and captions.vtt. */
    @Test fun exportGeneratedVideo() {
        val location = System.getenv("SUBTITLE_FIXTURE")
        assumeTrue(!location.isNullOrEmpty())
        val dir = File(location!!)
        val output = dir.resolve("embedded.mp4")
        require(!output.exists())
        runBlocking {
            TimedTextMp4.embed(dir.resolve("input.mp4"), output,
                SubtitleTimeline.parse(dir.resolve("captions.vtt").readText())) {}
        }
        assertTrue(output.length() > dir.resolve("input.mp4").length())
    }
}
