package io.github.bl1eaker.aniworld

import org.junit.Assert.*
import org.junit.Test

class EpisodeBatchTest {
    private val base = "https://aniworld.to/anime/stream/bakuman"
    private val episodes = (1..3).map { AnimeEpisode("Episode $it", "$base/staffel-1/episode-$it") }
    private val language = EpisodeLanguage.DEUTSCH_DUB
    private val batch = EpisodeBatch("Bakuman.", episodes, language)

    @Test fun noncontiguousSelectionUsesCatalogueOrderAndKeepsPerEpisodeMetadata() {
        val browse = BrowseState(title = AnimeTitle("Bakuman.", base), episodes = episodes,
            checkedUrls = setOf(episodes[2].url, episodes[0].url, "$base/staffel-2/episode-1"))
        val entries = browse.batch(language).newEntries(emptyList())
        assertEquals(listOf(episodes[0].url, episodes[2].url), entries.map { it.episodeUrl })
        assertEquals(listOf("Bakuman-S01E01.mp4", "Bakuman-S01E03.mp4"), entries.map { it.fileName })
        assertEquals(2, entries.map { it.id }.distinct().size)
        assertTrue(entries.all { it.folder == "AniWorld/Bakuman/Staffel 01" &&
            it.phase == DownloadPhase.QUEUED && it.languageId == language.siteId &&
            it.kind == DownloadKind.EPISODE && it.label.contains(language.label) })
    }

    @Test fun selectAllSkipsOnlyMatchingActiveOrCompletedLanguage() {
        val first = batch.newEntries(emptyList())
        val existing = listOf(first[0].copy(episodeUrl = episodes[0].url + "/"),
            first[1].copy(phase = DownloadPhase.RUNNING), first[2].copy(phase = DownloadPhase.COMPLETED))
        assertTrue(batch.newEntries(existing).isEmpty())
        assertEquals(3, batch.copy(language = EpisodeLanguage.ENGLISH_SUB).newEntries(existing).size)
        val stopped = listOf(DownloadPhase.FAILED, DownloadPhase.CANCELLED, DownloadPhase.INTERRUPTED)
        assertEquals(3, batch.newEntries(first.mapIndexed { i, entry -> entry.copy(phase = stopped[i]) }).size)
    }

    @Test fun normalizedMoviesAreQueuedOnceWithoutQueriesOrFragments() {
        val movie = AnimeEpisode("Movie 1", "$base/filme/film-1")
        val alias = movie.copy(url = movie.url.replace("/stream/", "/") + "/?test=value#section")
        val entry = batch.copy(episodes = listOf(alias, movie)).newEntries(emptyList()).single()
        assertEquals(movie.url, entry.episodeUrl)
        assertEquals("Bakuman-Movie01.mp4", entry.fileName)
        assertEquals("AniWorld/Bakuman/Filme", entry.folder)
    }

    @Test fun invalidSelectionCannotCreateAPartialBatch() {
        for (items in listOf(emptyList(), episodes + AnimeEpisode("Invalid", "https://example.org/test.mp4"),
            episodes + AnimeEpisode("Invalid", "http://example.org"))) {
            assertThrows(IllegalArgumentException::class.java) {
                batch.copy(episodes = items).newEntries(emptyList())
            }
        }
    }

    @Test fun restartPreservesLanguageAndAddressesForEachRetry() {
        val original = batch.newEntries(emptyList())
        val restored = restoreQueueEntries(original)
        assertTrue(restored.all { it.phase == DownloadPhase.INTERRUPTED })
        assertEquals(original.map { it.id to it.episodeUrl }, restored.map { it.id to it.episodeUrl })
        assertTrue(restored.all { it.languageId == language.siteId })
    }
}
