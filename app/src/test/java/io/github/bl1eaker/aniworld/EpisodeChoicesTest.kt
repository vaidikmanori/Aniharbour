package io.github.bl1eaker.aniworld

import org.junit.Assert.*
import org.junit.Test

class EpisodeChoicesTest {
    private val repository = EpisodeRepository()
    private val page = "https://aniworld.to/anime/hunter-x-hunter/staffel-1/episode-15"

    @Test fun pastedEpisodeUsesMatchingSeriesLinkForItsFileName() {
        val html = """<a href="/anime/example">Related series</a>
            <a href="/anime/stream/hunter-x-hunter/">Hunter × Hunter</a>""" +
            button("3", "/r?t=sample")
        val choice = repository.parseChoices(html, page).single()
        assertEquals("Hunter × Hunter-S01E15.mp4", VideoInput.parse(page).episodeFileName(choice.seriesTitle))
    }

    @Test fun readsCurrentEpisodeButtonsAndTheirLanguages() {
        val html = javaClass.getResource("/episode-provider-options.html")!!.readText()
        val choices = repository.parseChoices(html, page)
        assertEquals(
            listOf(EpisodeLanguage.DEUTSCH_SUB, EpisodeLanguage.DEUTSCH_DUB, EpisodeLanguage.ENGLISH_SUB),
            choices.map { it.language },
        )
        assertTrue(choices.all { it.provider == "VOE" && it.url.startsWith("https://aniworld.to/r?t=fixture-") })
        assertFalse(choices.any { it.language == EpisodeLanguage.ENGLISH_DUB })
    }

    @Test fun includesEnglishDubOnlyWhenThePageOffersIt() {
        val choices = repository.parseChoices(button("4", "/r?t=english-dub"), page)
        assertEquals(EpisodeLanguage.ENGLISH_DUB, choices.single().language)
        assertEquals("English Dub", choices.single().label)
    }

    @Test fun preservesEncodedRedirectTokenAndQueryParameters() {
        val choices = repository.parseChoices(
            button("3", "/r?t=sample%2Btoken%3D%3D&amp;mode=embed"), page,
        )
        assertEquals("https://aniworld.to/r?t=sample%2Btoken%3D%3D&mode=embed", choices.single().url)
    }

    @Test fun stillReadsLegacyProviderRows() {
        val html = """
            <li data-lang-key="1"><h4>VOE</h4>
                <a class="watchEpisode" href="/redirect/123">Play</a></li>
        """
        val choice = repository.parseChoices(html, page).single()
        assertEquals(EpisodeLanguage.DEUTSCH_DUB, choice.language)
        assertEquals("https://aniworld.to/redirect/123", choice.url)
    }

    @Test fun skipsMalformedRowsWithoutDiscardingValidChoices() {
        val html = button("99", "/r?t=unknown-language") +
            button("1", "https://other.example/r?t=wrong-origin") +
            button("1", "/r?t=") +
            button("1", "/login") +
            button("1", "https://user:pass@aniworld.to/r?t=credentials") +
            button("3", "/r?t=valid")
        val choices = repository.parseChoices(html, page)
        assertEquals(EpisodeLanguage.DEUTSCH_SUB, choices.single().language)
    }

    @Test fun removesDuplicateButtonsWithoutCombiningLanguages() {
        val html = button("3", "/r?t=german-sub") + button("3", "/r?t=german-sub") +
            button("1", "/r?t=german-dub")
        assertEquals(2, repository.parseChoices(html, page).size)
    }

    @Test fun doesNotLabelAnotherProviderAsVoe() {
        assertThrows(SourceException::class.java) {
            repository.parseChoices(button("1", "/r?t=other").replace("VOE", "Filemoon"), page)
        }
    }

    private fun button(language: String, link: String) =
        """<button data-provider-name="VOE" data-language-id="$language" data-play-url="$link"></button>"""
}
