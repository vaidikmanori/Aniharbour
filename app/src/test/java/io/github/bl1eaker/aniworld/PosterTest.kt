package io.github.bl1eaker.aniworld

import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.TimeUnit

class PosterTest {
    private val mobile = "/media/images/channel/mobile/sample-123?format=webp"
    private val cover = "https://aniworld.to$mobile"
    private val cdn = "https://s4.anilist.co/file/anilistcdn/media/anime/cover"

    @Test fun titlePagePrefersMobileWebpOverBackdropAndDesktop() {
        val html = """
            <meta property="og:image" content="/media/images/backdrop/orig/sample">
            <img src="/assets/logo.svg">
            <div class="series-hero__poster"><picture>
              <source type="image/avif" data-srcset="/media/images/channel/mobile/sample?format=avif 375w">
              <source type="image/webp" data-srcset="
                $mobile     375w, /media/images/channel/tablet/sample?format=webp 768w">
              <img data-src="/media/images/channel/desktop/sample?format=jpg">
            </picture></div>
        """
        assertEquals(cover, titlePoster(Jsoup.parse(html)))
        assertNull(titlePoster(Jsoup.parse("<img src='$mobile'>")))
    }

    @Test fun catalogueUsesInlineCoversWithoutChangingTitleIdentityOrRequiringArtwork() {
        val repo = CatalogueRepository()
        val results = repo.parseSearch("""
            <a href="/anime/first"><img data-src="$mobile" src="placeholder">First</a>
            <a href="/anime/second"><img src="https://bad.example/poster.jpg">Second</a>
            <a href="/anime/third">Third</a>
        """, "https://aniworld.to/animes")
        assertEquals(listOf(cover, null, null), results.map { it.posterUrl })
        val first = results.first()
        assertEquals("https://aniworld.to/anime/stream/first", first.url)
        assertEquals(first, repo.parseTitle("<h1>First</h1>", first.url, first).title)
    }

    @Test fun aniListSelectsLargeThenMediumWithoutDiscardingReleases() = runBlocking {
        val repo = AniLightRepository(searchTitles = {
            """{"data":{"Page":{"media":[
                {"id":1,"title":{"english":"Neon"},"coverImage":{"large":"$cdn/medium/a.jpg","medium":"$cdn/small/a.jpg"}},
                {"id":2,"title":{"english":"Neon"},"coverImage":{"large":"https://bad.example/x","medium":"$cdn/small/b.png"}},
                {"id":3,"title":{"english":"Neon"},"coverImage":null},
                {"id":4,"title":{"english":"Neon"},"coverImage":{"large":"$cdn/large/c.jpg?token=test"}}
            ]}}}"""
        })
        val results = repo.search("Neon")
        assertEquals(listOf("$cdn/medium/a.jpg", "$cdn/small/b.png", null, null), results.map { it.posterUrl })
        assertEquals(4, results.map { it.url }.distinct().size)
    }

    @Test fun posterKeysAreRestrictedToPublicHttpsArtwork() {
        for (url in listOf("http://aniworld.to$mobile", "https://other.example$mobile",
                "https://user@aniworld.to$mobile", "https://aniworld.to:8080$mobile",
                "$cover&token=test", "$cover#fragment", "/media/images/backdrop/orig/sample",
                "/media/images/channel/mobile/%2e%2e", "//other.example$mobile")) {
            assertNull(url, aniWorldPoster(Jsoup.parse("<img src='$url'>")))
        }
        assertTrue(aniWorldTitle.matches("https://aniworld.to/anime/stream/bakuman"))
        assertFalse(aniWorldTitle.matches("https://anilist.co/anime/1"))
        assertFalse(aniWorldTitle.matches("https://aniworld.to/anime/stream/bakuman/staffel-1"))
    }

    @Test fun posterLookupExpiresAndRejectsInvalidDiskRecords() {
        val now = TimeUnit.DAYS.toMillis(100)
        val day = TimeUnit.DAYS.toMillis(1)
        assertEquals(cover, cachedPoster("${now - day}\n$cover", now))
        assertNull(cachedPoster("${now - 31 * day}\n$cover", now))
        assertNull(cachedPoster("${now + day}\n$cover", now))
        assertNull(cachedPoster("$now\nhttps://bad.example/cover", now))
        assertNull(cachedPoster("broken", now))
    }
}
