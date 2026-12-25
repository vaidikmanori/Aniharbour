package io.github.bl1eaker.aniworld

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AniLightSearchTest {
    private fun page(vararg rows: String) =
        """{"data":{"Page":{"media":[${rows.joinToString(",")}]}}}"""

    private fun title(id: Int, name: String) = """{"id":$id,"title":{"english":"$name"}}"""

    @Test fun partialTitlesAndWordPrefixesRankAboveIncidentalMatches() = runBlocking {
        val repo = AniLightRepository(searchTitles = {
            page(title(1, "The Neon Genesis Collection"), title(2, "Neon Genesis Evangelion"),
                title(3, "Evangelion: Death"), title(4, "Unrelated"))
        })
        for (query in listOf("neon", "neo", "neo gen")) {
            val results = repo.search(query)
            assertEquals(query, "Neon Genesis Evangelion", results.first().name)
            assertEquals(query, 2, results.size)
        }
        for (query in listOf("neo gen eva", "neon evang")) {
            assertEquals(query, "Neon Genesis Evangelion", repo.search(query).single().name)
        }
    }

    @Test fun partialPhraseCanFindReleaseThroughASingleFragment() = runBlocking {
        val repo = AniLightRepository(searchTitles = { term ->
            when (term) {
                "neo gen" -> page()
                "neo" -> page(title(1, "Neon City"), title(2, "Neon Genesis Evangelion"))
                else -> error("Unexpected extra search")
            }
        })
        assertEquals("Neon Genesis Evangelion", repo.search("neo gen").single().name)
    }

    @Test fun emptyOrIrrelevantResultsTriggerBoundedWiderSearch() = runBlocking {
        val requests = mutableListOf<String>()
        val repo = AniLightRepository(searchTitles = { term ->
            requests += term
            when (term) {
                "bakumna" -> page()
                "bak" -> page(title(1, "Bakemonogatari"), title(2, "Bakuman."))
                else -> error("Unexpected extra search")
            }
        })
        assertEquals(listOf(AnimeTitle("Bakuman.", "https://anilist.co/anime/2")), repo.search("bakumna"))
        assertEquals(listOf("bakumna", "bak"), requests)
    }

    @Test fun fallbackCanRecoverAnErrorAtTheStartOfAWord() = runBlocking {
        val requests = mutableListOf<String>()
        val repo = AniLightRepository(searchTitles = { term ->
            requests += term
            if (term == "uto") page(title(1, "Naruto")) else page(title(2, "Unrelated"))
        })
        assertEquals("Naruto", repo.search("xaruto").single().name)
        assertEquals(listOf("xaruto", "xar", "uto"), requests)
    }

    @Test fun exactThenPartialThenTypoWithStableIdsAndNoExtraRequests() = runBlocking {
        val repo = AniLightRepository(searchTitles = { term ->
            assertEquals("BAKUMAN.", term)
            page(title(1, "Bakuman 2"), title(2, "Bakuman!"), title(3, "Bakuman 3"),
                title(4, "Bakumania"), title(5, "Bakuman".dropLast(1)), title(2, "Bakuman"))
        })
        assertEquals(listOf("Bakuman!", "Bakuman 2", "Bakuman 3", "Bakumania", "Bakuma"),
            repo.search("BAKUMAN.").map { it.name })
    }

    @Test fun alternateSpellingsFindTheSameReleaseAndKeepItsDisplayTitle() = runBlocking {
        val repo = AniLightRepository(searchTitles = {
            page("""{"id":7,"title":{"english":"Attack on Titan","romaji":"Shingeki no Kyojin",
                "native":"進撃の巨人"},"synonyms":["AoT"]}""")
        })
        for (term in listOf("aot", "進撃の巨人", "shingeki kyojn", "Titan attack", "attack-on-titán", "AttackOnTitan")) {
            assertEquals(term, AnimeTitle("Attack on Titan", "https://anilist.co/anime/7"),
                repo.search(term).single())
        }
    }

    @Test fun punctuationAndShortTermsDoNotYieldUnrelatedResults() = runBlocking {
        val requests = mutableListOf<String>()
        val repo = AniLightRepository(searchTitles = { term ->
            requests += term
            page(title(1, "Neon Genesis Evangelion"), title(2, "Bakuman 2"))
        })
        assertEquals("Neon Genesis Evangelion", repo.search("Neon.").single().name)
        assertTrue(repo.search("Nox").isEmpty())
        assertTrue(repo.search("Bakuman 3").isEmpty())
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repo.search("...") } }
        assertEquals(listOf("Neon.", "Nox", "Bakuman 3", "bakuman"), requests)
    }
}
