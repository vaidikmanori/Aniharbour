package io.github.bl1eaker.aniworld

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

class CatalogueSearchTest {
    private val world = CatalogueSource.ANIWORLD
    private val light = CatalogueSource.ANILIGHT
    private val unified = BrowseState(query = "Bakuman")
    private val first = AnimeTitle("Bakuman", "https://aniworld.to/anime/stream/bakuman")
    private val second = AnimeTitle("Bakuman", "https://anilist.co/anime/12")

    private fun fake(searchTitles: suspend () -> List<AnimeTitle>) = object : AnimeCatalogue {
        override suspend fun search(query: String): List<AnimeTitle> {
            assertEquals("Bakuman", query)
            return searchTitles()
        }
        override suspend fun title(item: AnimeTitle): AnimeDetail = error("Unexpected release lookup")
        override suspend fun episodes(season: AnimeSeason): List<AnimeEpisode> = error("Unexpected episode lookup")
    }

    @Test fun defaultIncludesAllAndSingleFilterQueriesOnlyTheSelectedSource() = runBlocking {
        assertEquals(CatalogueSource.entries, BrowseState().searchSources)
        val separate = unified.forSource(light)
        assertEquals(light, separate.sourceFilter)
        val results = searchCatalogues(separate.query, separate.searchSources) { source ->
            assertEquals(light, source)
            fake { listOf(second) }
        }.last()
        assertEquals(listOf(CatalogueResult(second, light)), results.items)
    }

    @Test fun fastResultsRemainUsableAndFinalOrderPreservesBothRankings() = runBlocking {
        val releaseWorld = CompletableDeferred<Unit>()
        val extra = first.copy(name = "Bakuman special", url = first.url + "-special")
        val results = withTimeout(5.seconds) {
            searchCatalogues(unified.query, unified.searchSources) { source ->
                if (source == CatalogueSource.MIRURO) fake { emptyList() }
                else if (source == world) fake { releaseWorld.await(); listOf(first, extra) }
                else fake { listOf(second) }
            }.onEach { partial ->
                if (partial.busy && partial.items.isNotEmpty()) {
                    assertEquals(listOf(CatalogueResult(second, light)), partial.items)
                    assertEquals("", partial.message)
                    releaseWorld.complete(Unit)
                }
            }.last()
        }
        assertFalse(results.busy)
        assertEquals(listOf(CatalogueResult(first, world), CatalogueResult(second, light),
            CatalogueResult(extra, world)), results.items)
    }

    @Test fun sourceFailureKeepsOtherMatchesAndNamesTheFailedSource() = runBlocking {
        for (failed in CatalogueSource.entries) {
            val results = searchCatalogues(unified.query, unified.searchSources) { source ->
                fake {
                    if (source == failed) throw SourceException("Unavailable")
                    listOf(if (source == world) first else second)
                }
            }.last()
            assertEquals(CatalogueSource.entries.toSet() - failed, results.items.map { it.source }.toSet())
            assertTrue(results.message.contains(failed.label))
            assertTrue(results.message.contains("Unavailable"))
            assertFalse(results.busy)
        }
    }

    @Test fun noMatchesIsDistinctFromAllSourcesFailing() = runBlocking {
        val empty = searchCatalogues(unified.query, unified.searchSources) { fake { emptyList() } }.last()
        assertEquals("No titles found. Try another name.", empty.message)
        val failed = searchCatalogues(unified.query, unified.searchSources) {
            fake { throw SourceException("Unavailable") }
        }.last()
        assertTrue(failed.message.contains(world.label) && failed.message.contains(light.label))
        assertFalse(failed.message.contains("No titles found"))
    }

    @Test fun openingEachResultRoutesLanguagesAndBatchToItsOwnSource() {
        val aniLight = unified.open(CatalogueResult(second, light))
        val episode = AnimeEpisode("Episode 1", AniLightEpisode("bakuman", 1).address)
        val selected = aniLight.copy(episodes = listOf(episode), checkedUrls = setOf(episode.url))
        assertEquals(light.languages, selected.batchLanguages())
        assertTrue(selected.batch(EpisodeLanguage.ENGLISH_SUB).newEntries(emptyList()).single().isAniLight)
        val aniWorld = selected.open(CatalogueResult(first, world))
        assertEquals(world, aniWorld.source)
        assertTrue(aniWorld.checkedUrls.isEmpty())
        assertNull(aniWorld.sourceFilter)
        assertEquals(CatalogueSource.entries, aniWorld.searchSources)
    }
}
