package io.github.bl1eaker.aniworld.sourcefilter.unit

import io.github.bl1eaker.aniworld.*
import org.junit.Assert.*
import org.junit.Test

class SourceFilterTest {
    private val world = CatalogueSource.ANIWORLD
    private val light = CatalogueSource.ANILIGHT
    private val miruro = CatalogueSource.MIRURO
    private val title = AnimeTitle("Bakuman", "https://example.org/bakuman")
    private val all = SearchResults(listOf(
        SourceResults(world, listOf(title)),
        SourceResults(light, error = "Unavailable"),
        SourceResults(miruro, loading = true),
    ))

    @Test fun allIsTheInitialScopeAndEachChipSelectsOneSource() {
        val initial = BrowseState()
        assertNull(initial.sourceFilter)
        assertEquals(listOf(world, light, miruro), initial.searchSources)
        for (source in CatalogueSource.entries) {
            assertEquals(listOf(source), initial.forSource(source).searchSources)
        }
    }

    @Test fun filteringIsolatesRowsErrorsAndProgress() {
        val selected = all.copy(filter = world)
        assertEquals(listOf(CatalogueResult(title, world)), selected.items)
        assertFalse(selected.busy)
        assertEquals("", selected.message)
        val failed = all.copy(filter = light)
        assertEquals("Unavailable", failed.message)
        assertTrue(failed.items.isEmpty())
        assertFalse(failed.busy)
        val waiting = all.copy(filter = miruro)
        assertTrue(waiting.busy)
        assertTrue(waiting.items.isEmpty())
        assertEquals("", waiting.message)
        assertEquals("AniLight · Unavailable", all.message)
        assertTrue(all.busy)
    }

    @Test fun emptyMessageRequiresACompletedSearchInTheVisibleSource() {
        assertEquals("", SearchResults(filter = light).message)
        val results = SearchResults(listOf(SourceResults(world, listOf(title)), SourceResults(light)))
        assertEquals("No titles found. Try another name.", results.copy(filter = light).message)
        assertEquals("", results.message)
    }
}
