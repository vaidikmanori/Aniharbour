package io.github.bl1eaker.aniworld.anilightverification

import io.github.bl1eaker.aniworld.*
import org.junit.Assert.*
import org.junit.Test
import java.net.SocketTimeoutException

class AniLightVerificationTest {
    private val title = AnimeTitle("Madoka", "https://anilist.co/anime/9756")
    private val state = BrowseState(source = CatalogueSource.ANILIGHT, title = title, busy = true)

    @Test fun challengeIsIdentifiedByTheHeader() {
        for (code in listOf(200, 403, 503)) {
            assertThrows(AniLightChallenge::class.java) { checkAniLightResponse(code, "challenge") }
        }
        checkAniLightResponse(200, null)
        checkAniLightResponse(503, "other")
    }

    @Test fun ordinaryDenialIsNotVerification() {
        for (value in listOf(null, "blocked", "not-a-challenge")) {
            val failure = assertThrows(SourceException::class.java) { checkAniLightResponse(403, value) }
            val result = state.browseFailure(failure)
            assertNull(result.verificationPage)
            assertTrue(result.message.contains("denied access"))
            assertFalse(result.busy)
        }
    }

    @Test fun onlySelectedAniLightTitlesCanOfferTheBrowser() {
        assertNull(state.copy(source = CatalogueSource.ANIWORLD).browseFailure(AniLightChallenge()).verificationPage)
        assertNull(state.copy(title = null).browseFailure(AniLightChallenge()).verificationPage)
        val failure = state.browseFailure(AniLightChallenge())
        assertEquals("https://anilight.live/", failure.verificationPage)
        assertNull(failure.browseFailure(SocketTimeoutException()).verificationPage)
        assertTrue(failure.browseFailure(SocketTimeoutException()).message.contains("timed out"))
        assertNull(failure.browseFailure(SourceException("Browser verification")).verificationPage)
    }

    @Test fun onlyValidatedReleaseAddressesCanReplaceTheHomepage() {
        fun destination(url: String) = state.copy(season = AnimeSeason("Episodes", url))
            .browseFailure(AniLightChallenge()).verificationPage
        val release = "https://anilight.live/anime/madoka-1"
        assertEquals(release, destination(release))
        for (url in listOf(title.url, "https://other.example/anime/madoka", "madoka",
            "$release#episode-1", "$release?query=test", "$release/../other", "https://anilight.live/anime/")) {
            assertEquals(ANILIGHT_HOME, destination(url))
        }
    }

    @Test fun navigationStaysOnTheExactHttpsOrigin() {
        assertTrue(isAniLightNavigation("https://anilight.live/"))
        assertTrue(isAniLightNavigation("https://anilight.live:443/anime/test?q=title#episodes"))
        for (url in listOf("http://anilight.live/", "https://anilight.live:8080/",
            "https://anilight.live.example/", "https://ads.anilight.live/", "https://example@anilight.live/",
            "https://anilight.live@example.org/", "https://anilight.live\\@evil.example/",
            "javascript:void(0)", "data:text/html,test", "file:///data/local/", "intent://anilight.live",
            "//anilight.live", "https://anilight.live%2F.example", "invalid url")) {
            assertFalse(url, isAniLightNavigation(url))
        }
    }
}
