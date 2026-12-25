package io.github.bl1eaker.aniworld

import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Opt-in catalogue and source check. Never print session values, response bodies or media URLs. */
class AniLightLiveTest {
    @Test fun searchListAndResolveEnglishSub() {
        assumeTrue(System.getenv("CHECK_ANILIGHT") == "1")
        val repository = AniLightRepository()
        var stage = "search"
        try {
            runBlocking {
                val title = repository.search("Bakuman").first { it.name.contains("Bakuman", ignoreCase = true) }
                stage = "release lookup"
                val season = repository.title(title).seasons.first()
                stage = "episode list"
                val episode = repository.episodes(season).first { it.languages?.contains(EpisodeLanguage.ENGLISH_SUB) != false }
                stage = "English sub resolution"
                repository.resolve(AniLightEpisode.parse(episode.url), EpisodeLanguage.ENGLISH_SUB)
            }
        } catch (error: Exception) {
            val detail = if (error is SourceException) error.message else error.javaClass.simpleName
            throw AssertionError("AniLight $stage failed ($detail)")
        }
    }
}
