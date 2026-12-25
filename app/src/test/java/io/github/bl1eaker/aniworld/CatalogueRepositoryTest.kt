package io.github.bl1eaker.aniworld

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogueRepositoryTest {
    private val repository = CatalogueRepository()

    @Test fun catalogueFindsBakumanAfterFirstHundredTitles() {
        val entries = (1..120).joinToString("") { number ->
            "<li><a href='/anime/title-$number'>Title $number</a></li>"
        }
        val html = "<h1>Alle Einträge</h1>$entries" +
            "<li><a href='/anime/bakuman'>Bakuman.</a></li>" +
            "<li><a href='/anime/neon-genesis-evangelion'>Neon Genesis Evangelion</a></li>"
        var requests = 0
        val catalogue = CatalogueRepository { url, maxBytes ->
            assertEquals("https://aniworld.to/animes", url)
            assertEquals(8_000_000, maxBytes)
            requests++
            url to html
        }
        val results = runBlocking { catalogue.search("Bakuman") }
        assertEquals(listOf(AnimeTitle("Bakuman.",
            "https://aniworld.to/anime/stream/bakuman")), results)
        assertEquals(results, runBlocking { catalogue.search("bakuman") })
        val neon = listOf(AnimeTitle("Neon Genesis Evangelion",
            "https://aniworld.to/anime/stream/neon-genesis-evangelion"))
        assertEquals(neon, runBlocking { catalogue.search("Neon") })
        assertEquals(neon, runBlocking { catalogue.search("Neon.") })
        assertEquals(neon, runBlocking { catalogue.search("neon") })
        assertEquals(neon, runBlocking { catalogue.search("neo gen") })
        assertEquals(neon, runBlocking { catalogue.search("neo gen eva") })
        assertEquals(1, requests)
    }

    @Test fun searchKeepsOnlyLocalTitleLinksAndDeduplicates() {
        val html = """<a href="/anime/hunter-x-hunter"><h3>Hunter x Hunter</h3></a>
            <a href="/anime/stream/hunter-x-hunter">Duplicate</a>
            <a href="https://other.example/anime/fake">Foreign</a>
            <a href="/anime/hunter-x-hunter/staffel-1/episode-1">Episode</a>"""
        val titles = repository.parseSearch(html, "https://aniworld.to/search?q=hunter")
        assertEquals(listOf(AnimeTitle("Hunter x Hunter",
            "https://aniworld.to/anime/stream/hunter-x-hunter")), titles)
    }

    @Test fun titleDiscoversSeasonsAndKeepsSeasonOne() {
        val html = """<h1>Hunter x Hunter</h1>
            <a href="/anime/hunter-x-hunter/staffel-2">Staffel 2</a>
            <a href="/anime/hunter-x-hunter/staffel-3">Staffel 3</a>"""
        val detail = repository.parseTitle(html, "https://aniworld.to/anime/hunter-x-hunter",
            AnimeTitle("Hunter", "https://aniworld.to/anime/stream/hunter-x-hunter"))
        assertEquals("Hunter x Hunter", detail.title.name)
        assertEquals(listOf("Season 1", "Season 2", "Season 3"),
            detail.seasons.map { it.label })
    }

    @Test fun episodesRejectForeignLinksAndKeepTitles() {
        val html = """<a href="/anime/hunter-x-hunter/staffel-1/episode-15"
            title="Explosion x Of x Deception!">15</a>
            <a href="/anime/stream/hunter-x-hunter/staffel-1/episode-15">Duplicate</a>
            <a href="https://other.example/anime/hunter-x-hunter/staffel-1/episode-16">Bad</a>"""
        val episodes = repository.parseEpisodes(html,
            "https://aniworld.to/anime/hunter-x-hunter/staffel-1")
        assertEquals(1, episodes.size)
        assertTrue(episodes.single().label.contains("Explosion x Of x Deception!"))
        assertEquals("https://aniworld.to/anime/stream/hunter-x-hunter/staffel-1/episode-15",
            episodes.single().url)
    }
}
