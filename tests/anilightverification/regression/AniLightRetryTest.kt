package io.github.bl1eaker.aniworld.anilightverification

import io.github.bl1eaker.aniworld.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.*
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AniLightRetryTest {
    private val light = FakeCatalogue()
    private val world = FakeCatalogue()
    private val model = DownloadViewModel(unifiedSearch = true, aniWorld = world, aniLight = light, miruro = FakeCatalogue())
    private val state get() = model.browse.value

    @Before fun setup() = Dispatchers.setMain(StandardTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.openMadoka() {
        model.editQuery("Madoka")
        model.search()
        advanceUntilIdle()
        model.openTitle(state.results.items.single { it.source == CatalogueSource.ANILIGHT })
        advanceUntilIdle()
    }

    @Test fun explicitRetryLoadsEpisodesOnceAndPreservesCombinedResults() = runTest {
        light.lookupError = AniLightChallenge()
        openMadoka()
        val results = state.results
        assertEquals(3, results.items.size)
        assertEquals(ANILIGHT_HOME, state.verificationPage)
        assertEquals(1, light.lookups)
        assertEquals(0, light.lists)
        light.lookupError = null
        model.retryAniLight()
        assertTrue(state.busy)
        assertNull(state.verificationPage)
        model.retryAniLight()
        advanceUntilIdle()
        assertEquals(2, light.lookups)
        assertEquals(1, light.lists)
        assertEquals("Episode 1", state.episodes.single().label)
        assertNull(state.verificationPage)
        assertFalse(state.busy)
        assertEquals(0, world.lookups)
        model.backToResults()
        assertEquals("Madoka", state.query)
        assertEquals(results, state.results)
        assertTrue(state.unifiedSearch)
    }

    @Test fun episodeChallengeRetriesTheKnownReleaseWithoutMatchingAgain() = runTest {
        light.listError = AniLightChallenge()
        openMadoka()
        repeat(2) {
            assertEquals("https://anilight.live/anime/madoka", state.verificationPage)
            assertTrue(state.episodes.isEmpty())
            model.retryAniLight()
            assertNull(state.verificationPage)
            advanceUntilIdle()
        }
        assertEquals(1, light.lookups)
        assertEquals(3, light.lists)
        light.listError = null
        model.retryAniLight()
        advanceUntilIdle()
        assertNull(state.verificationPage)
        assertEquals(1, state.episodes.size)
        assertEquals(1, light.lookups)
    }

    @Test fun repeatChallengeEndsWhenTheUserLeavesTheTitle() = runTest {
        light.lookupError = AniLightChallenge()
        openMadoka()
        model.retryAniLight()
        advanceUntilIdle()
        assertEquals(2, light.lookups)
        assertEquals(ANILIGHT_HOME, state.verificationPage)
        model.backToResults()
        model.retryAniLight()
        advanceUntilIdle()
        assertNull(state.title)
        assertNull(state.verificationPage)
        assertEquals(2, light.lookups)
        model.openTitle(state.results.items.first { it.source == CatalogueSource.ANIWORLD })
        advanceUntilIdle()
        assertNull(state.verificationPage)
        assertEquals(1, world.lists)
    }

    @Test fun leavingDuringRetryDiscardsThePendingResponse() = runTest {
        light.lookupError = AniLightChallenge()
        openMadoka()
        light.lookupError = null
        val gate = CompletableDeferred<Unit>()
        light.gate = gate
        model.retryAniLight()
        runCurrent()
        assertTrue(state.busy)
        model.backToResults()
        gate.complete(Unit)
        advanceUntilIdle()
        assertNull(state.verificationPage)
        assertNull(state.title)
        assertFalse(state.busy)
        assertEquals(0, light.lists)
    }

    @Test fun missingReleaseAfterAChallengeClearsThePrompt() = runTest {
        light.lookupError = AniLightChallenge()
        openMadoka()
        light.lookupError = SourceException("This release was not found on AniLight.")
        model.retryAniLight()
        advanceUntilIdle()
        assertNull(state.verificationPage)
        assertTrue(state.message.contains("not found"))
        assertTrue(state.episodes.isEmpty())
        assertEquals(0, light.lists)
    }

    @Test fun aLateFailureCannotReplaceAnotherTitlesEpisodes() = runTest {
        val gate = CompletableDeferred<Unit>()
        light.gate = gate
        light.lookupError = AniLightChallenge()
        openMadoka()
        assertTrue(state.busy)
        model.backToResults()
        model.openTitle(state.results.items.first { it.source == CatalogueSource.ANIWORLD })
        runCurrent()
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(CatalogueSource.ANIWORLD, state.source)
        assertNull(state.verificationPage)
        assertEquals("", state.message)
        assertEquals(1, state.episodes.size)
    }

    private class FakeCatalogue : AnimeCatalogue {
        var lookups = 0
        var lists = 0
        var lookupError: Exception? = null
        var listError: Exception? = null
        var gate: CompletableDeferred<Unit>? = null
        override suspend fun search(query: String) =
            listOf(AnimeTitle(query, "https://anilist.co/anime/9756"))

        override suspend fun title(item: AnimeTitle): AnimeDetail {
            lookups++
            // A blocking network call can still finish after its owner has navigated away.
            gate?.let { withContext(NonCancellable) { it.await() } }
            lookupError?.let { throw it }
            val release = item.copy(url = "https://anilight.live/anime/madoka")
            return AnimeDetail(release, listOf(AnimeSeason("Episodes", release.url)))
        }

        override suspend fun episodes(season: AnimeSeason): List<AnimeEpisode> {
            lists++
            listError?.let { throw it }
            return listOf(AnimeEpisode("Episode 1", season.url + "#episode-1"))
        }
    }
}
