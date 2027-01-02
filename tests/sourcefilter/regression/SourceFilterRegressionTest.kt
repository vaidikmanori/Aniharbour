package io.github.bl1eaker.aniworld.sourcefilter.regression

import io.github.bl1eaker.aniworld.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SourceFilterRegressionTest {
    private val world = CatalogueSource.ANIWORLD
    private val light = CatalogueSource.ANILIGHT
    private val miruro = CatalogueSource.MIRURO
    private val sources = CatalogueSource.entries.associateWith { FakeCatalogue() }
    private val model = DownloadViewModel(sources.getValue(world), sources.getValue(light), sources.getValue(miruro))
    private val state get() = model.browse.value
    private val visible get() = state.results.items.map { it.source }

    @Before fun setup() = Dispatchers.setMain(StandardTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun allToSingleAndBackReusesResultsAndRoutesTheSelectedTitle() = runTest {
        model.editQuery("Bakuman")
        model.search()
        advanceUntilIdle()
        val combined = state.results.items
        assertEquals(CatalogueSource.entries, visible)
        for (source in CatalogueSource.entries) {
            model.switchSource(source)
            assertEquals(listOf(source), visible)
            model.openTitle(combined.first { it.source != source })
            assertNull(state.title)
            model.openTitle(state.results.items.single())
            advanceUntilIdle()
            assertEquals(source, state.source)
            assertEquals(1, sources.getValue(source).opens)
            model.backToResults()
            assertEquals(source, state.sourceFilter)
            assertEquals("Bakuman", state.query)
        }
        model.switchSource(null)
        advanceUntilIdle()
        assertEquals(combined, state.results.items)
        assertTrue(sources.values.all { it.queries == listOf("Bakuman") })
    }

    @Test fun startingWithOneSourceOnlyFetchesMissingCataloguesOnExpansion() = runTest {
        model.editQuery("Neon")
        model.switchSource(miruro)
        advanceUntilIdle()
        assertTrue(sources.values.all { it.queries.isEmpty() })
        model.search()
        advanceUntilIdle()
        assertEquals(listOf(miruro), visible)
        assertTrue(sources.getValue(world).queries.isEmpty())
        assertTrue(sources.getValue(light).queries.isEmpty())
        model.switchSource(null)
        advanceUntilIdle()
        assertEquals(CatalogueSource.entries, visible)
        assertTrue(sources.values.all { it.queries == listOf("Neon") })
        model.switchSource(world)
        model.editQuery("Bakuman")
        assertEquals(world, state.sourceFilter)
        assertTrue(visible.isEmpty())
        model.search()
        advanceUntilIdle()
        assertEquals(listOf("Neon", "Bakuman"), sources.getValue(world).queries)
        assertEquals(listOf("Neon"), sources.getValue(miruro).queries)
    }

    @Test fun lateResponseCannotChangeTheVisibleFilterOrOpenTitle() = runTest {
        val gate = CompletableDeferred<Unit>()
        sources.getValue(light).gate = gate
        model.editQuery("Madoka")
        model.search()
        runCurrent()
        assertTrue(state.results.busy)
        model.switchSource(miruro)
        assertFalse(state.results.busy)
        model.openTitle(state.results.items.single())
        runCurrent()
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(miruro, state.source)
        assertEquals("Madoka", state.title?.name)
        assertEquals(listOf(miruro), visible)
        model.backToResults()
        model.switchSource(null)
        assertEquals(CatalogueSource.entries, visible)
    }

    @Test fun editingAQueryDiscardsPendingAndCompletedResponses() = runTest {
        val gate = CompletableDeferred<Unit>()
        sources.getValue(light).gate = gate
        model.editQuery("Old")
        model.search()
        runCurrent()
        model.switchSource(world)
        model.editQuery("New")
        model.search()
        gate.complete(Unit)
        advanceUntilIdle()
        model.switchSource(null)
        advanceUntilIdle()
        assertEquals(listOf("New", "New", "New"), state.results.items.map { it.title.name })
    }

    private class FakeCatalogue : AnimeCatalogue {
        val queries = mutableListOf<String>()
        var opens = 0
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun search(query: String): List<AnimeTitle> {
            queries.add(query)
            gate?.let { withContext(NonCancellable) { it.await() } }
            return listOf(AnimeTitle(query, "https://example.org/title"))
        }

        override suspend fun title(item: AnimeTitle): AnimeDetail {
            opens++
            return AnimeDetail(item, emptyList())
        }

        override suspend fun episodes(season: AnimeSeason): List<AnimeEpisode> = error("No season selected")
    }
}
