package io.github.bl1eaker.aniworld

import org.junit.Assert.*
import org.junit.Test

class VideoInputTest {
    @Test fun namesEpisodesFromSeriesAndCanonicalNumbers() {
        val input = VideoInput.parse("https://aniworld.to/anime/bakuman/staffel-1/episode-5/")
        assertEquals("Bakuman-S01E05.mp4", input.episodeFileName("Bakuman."))
        val longSeries = VideoInput.parse("https://aniworld.to/anime/stream/one-piece/staffel-12/episode-123")
        assertEquals("One Piece-S12E123.mp4", longSeries.episodeFileName(null))
    }

    @Test fun groupsEpisodesAndMoviesUnderSanitizedSeriesFolders() {
        val episode = VideoInput.parse("https://aniworld.to/anime/stream/bakuman/staffel-1/episode-5")
        assertEquals("AniWorld/Bakuman/Staffel 01", episode.episodeFolder("Bakuman."))
        val movie = VideoInput.parse("https://aniworld.to/anime/example/filme/film-2")
        assertEquals("AniWorld/魔法 Arc 2/Filme", movie.episodeFolder("../魔法: Arc / 2?"))
    }

    @Test fun keepsFileNamesSafeAndPreservesTheNumberForLongUnicodeTitles() {
        val movie = VideoInput.parse("https://aniworld.to/anime/example/filme/film-2")
        assertEquals("魔法 Arc 2-Movie02.mp4", movie.episodeFileName("../魔法: Arc / 2?"))
        val name = movie.episodeFileName("星".repeat(150))
        assertEquals("星".repeat(66) + "-Movie02.mp4", name)
    }

    @Test fun normalizesEpisodeLinkWithoutStream() {
        val input = VideoInput.parse("https://aniworld.to/anime/garden-of-sinners/staffel-1/episode-2")
        assertTrue(input.episode)
        assertEquals(
            "https://aniworld.to/anime/stream/garden-of-sinners/staffel-1/episode-2",
            input.url.toString(),
        )
    }

    @Test fun acceptsCanonicalAndMovieLinks() {
        for (path in listOf("staffel-1/episode-2", "filme/film-1")) {
            val url = "https://aniworld.to/anime/stream/example/$path"
            assertEquals(url, VideoInput.parse(url).url.toString())
        }
    }

    @Test fun preservesMp4QueryParameters() {
        val input = VideoInput.parse("https://media.example/video.MP4?test=value")
        assertFalse(input.episode)
        assertEquals("test=value", input.url.rawQuery)
    }

    @Test fun rejectsUnsupportedAndDeceptiveLinks() {
        for (url in listOf(
            "http://media.example/video.mp4",
            "https://aniworld.to.attacker.example/anime/example/staffel-1/episode-2",
            "https://user:password@media.example/video.mp4",
            "https://aniworld.to/anime/stream/example",
            "https://media.example/page.html",
            "https://media.example:8080/video.mp4",
        )) {
            assertThrows(IllegalArgumentException::class.java) { VideoInput.parse(url) }
        }
    }
}
