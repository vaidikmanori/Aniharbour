package io.github.bl1eaker.aniworld

import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Opt-in smoke check of the production resolver. Never fetch video segments or log signed links. */
class MiruroLiveTest {
    @Test fun bakuman() = checkEpisode("Bakuman", "bakuman", 25)
    @Test fun madoka() = checkEpisode("Madoka", "puella-magi-madoka-magica", 12)

    private fun checkEpisode(query: String, slug: String, expected: Int) {
        assumeTrue(System.getenv("CHECK_MIRURO") == "1")
        var stage = "search"
        try {
            runBlocking {
                val repository = MiruroRepository()
                val title = repository.search(query).first { it.url.endsWith("/$slug") }
                stage = "episode list"
                val episodes = repository.episodes(repository.title(title).seasons.single())
                check(episodes.size == expected)
                stage = "HLS and timed English subtitles"
                val entry = EpisodeBatch(title.name, listOf(episodes.first()), EpisodeLanguage.ENGLISH_SUB,
                    CatalogueSource.MIRURO).newEntries(emptyList()).single()
                val source = entry.resolveForExport(null, miruro = repository)
                check(source.captions?.contains("WEBVTT") == true)
            }
        } catch (error: Exception) {
            throw AssertionError("Miruro $stage failed (${error.javaClass.simpleName})")
        }
    }
}
