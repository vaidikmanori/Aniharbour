package io.github.bl1eaker.aniworld

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AniLightRepositoryTest {
    private val sub = EpisodeLanguage.ENGLISH_SUB
    private val dub = EpisodeLanguage.ENGLISH_DUB
    private val light = CatalogueSource.ANILIGHT
    private val series = "https://anilight.live/anime/sample"
    private val watch = """{"anime":{"id":77,"slug":"sample"},"episodes":[
        {"number":1,"hasSub":true,"hasDub":true},
        {"number":2,"hasSub":true,"hasDub":false}]}"""

    @Test fun browseSwitchPreservesQueryAndDropsOldSelections() {
        val state = BrowseState(query = "Sample", title = AnimeTitle("Sample", series),
            busy = true, checkedUrls = setOf("old"), source = light)
        assertEquals(BrowseState(query = "Sample", results = SearchResults(filter = CatalogueSource.ANIWORLD)),
            state.forSource(CatalogueSource.ANIWORLD))
    }

    @Test fun catalogueAndQueueKeepLanguageAndSourceAcrossRestart() = runBlocking {
        val repository = AniLightRepository(searchTitles = { term ->
            assertEquals("A&B", term)
            """{"data":{"Page":{"media":[
                {"id":12,"title":{"english":"A & B"}},
                {"id":12,"title":{"english":"Duplicate"}},
                {"id":-1,"title":{"english":"Invalid"}}]}}}"""
        }) { url, _ ->
            when {
                url.endsWith("/anime/check-exists?anilistId=12") -> """{"exists":true,"slug":"sample"}"""
                url.endsWith("/watch/sample") -> watch
                else -> error("Unexpected request")
            }
        }
        val result = repository.search(" A&B ").single()
        assertEquals(AnimeTitle("A & B", "https://anilist.co/anime/12"), result)
        val season = repository.title(result).seasons.single()
        val episodes = repository.episodes(season)
        assertEquals(setOf(sub, dub), episodes.first().languages)
        val state = BrowseState(title = result, episodes = episodes, source = light,
            checkedUrls = setOf(episodes.last().url))
        assertEquals(listOf(sub), state.batchLanguages())
        val batch = state.batch(sub)
        val entry = batch.newEntries(emptyList()).single()
        assertTrue(entry.isAniLight)
        assertEquals("A & B-E02.mp4", entry.fileName)
        assertEquals("AniWorld/A & B/AniLight", entry.folder)
        assertEquals("$series#episode-2", entry.episodeUrl)
        assertEquals(entry.episodeUrl, restoreQueueEntries(listOf(entry)).single().episodeUrl)
        assertTrue(batch.newEntries(listOf(entry)).isEmpty())
        val world = entry.copy(episodeUrl = "https://aniworld.to/anime/stream/sample/staffel-1/episode-2")
        assertFalse(world.isAniLight)
        assertEquals(1, batch.newEntries(listOf(world)).size)
        assertEquals(1, batch.copy(language = dub).newEntries(listOf(entry)).size)
    }

    @Test fun retryUsesFreshSessionAndChoosesHighestCompatibleQuality() = runBlocking {
        var watches = 0
        val repository = AniLightRepository { url, headers ->
            if (url.endsWith("/watch/sample")) {
                assertFalse(headers.containsKey("x-source-session"))
                watches++
                """{"data":{"id":77,"episodes":[1]},"sourceSession":"test-$watches"}"""
            } else {
                assertTrue(url.contains("animeId=77&episode=1&type=sub&server=ryu"))
                assertEquals("test-$watches", headers["x-source-session"])
                """{"server":"ryu","sources":[{"type":"dub","url":"https://example.org/dub.mp4","quality":1080},
                    {"url":"https://example.org/low.mp4","quality":360},
                    {"url":"https://example.org/video.mp4","label":"720p"}]}"""
            }
        }
        repeat(2) {
            val resolved = repository.resolve(AniLightEpisode("sample", 1), sub)
            assertEquals("https://example.org/video.mp4", resolved.url)
            assertEquals("https://anilight.live", resolved.origin)
        }
        assertEquals(2, watches)
    }

    @Test fun unavailableVersionDoesNotFallBackOrLoseExternalSubtitles() {
        val repository = AniLightRepository { url, _ ->
            if (url.endsWith("/watch/sample")) watch else """{"sources":[
                {"url":"https://example.org/video.mp4","audio":"dub"},
                {"url":"https://example.org/video.mp4","server":"other"},
                {"url":"https://example.org/unlabelled.mp4"},
                {"server":"ryu","url":"https://example.org/video.mp4","subtitles":[{"lang":"English"}]},
                {"url":"https://example.org/video.m3u8"},
                {"url":"http://example.org/video.mp4"}]}"""
        }
        for (language in listOf(sub, dub, EpisodeLanguage.DEUTSCH_DUB)) {
            assertThrows(SourceException::class.java) {
                runBlocking { repository.resolve(AniLightEpisode("sample", 2), language) }
            }
        }
    }

    @Test fun countsAndProxyTokensKeepDubSeparateFromSub() = runBlocking {
        val repository = AniLightRepository { url, _ ->
            if (url.endsWith("/watch/sample"))
                """{"id":77,"episodes":{"sub":3,"dub":1},"streamProxies":["https://video.example.org"]}"""
            else """{"server":"ryu","mode":"dub","sources":[{"token":"sample","quality":720}]}"""
        }
        val episodes = repository.episodes(AnimeSeason("Episodes", series))
        assertEquals(3, episodes.size)
        assertEquals(setOf(sub), episodes.last().languages)
        val resolved = repository.resolve(AniLightEpisode.parse(episodes.first().url), dub)
        assertEquals("https://video.example.org/e/sample", resolved.url)
    }

    @Test fun conflictingVersionLabelsCannotOutrankACompatibleVideo() = runBlocking {
        for ((language, mode, other) in listOf(Triple(sub, "sub", "dub"), Triple(dub, "dub", "sub"))) {
            val repository = AniLightRepository { url, _ ->
                if (url.endsWith("/watch/sample")) watch else """{"server":"ryu","sources":[
                    {"audio":"$mode","type":"$other","quality":1080,"url":"https://example.org/conflict.mp4"},
                    {"mode":"$mode","category":"$other","quality":900,"url":"https://example.org/mixed.mp4"},
                    {"audio":"$mode","type":"mp4","quality":720,"url":"https://example.org/right.mp4"}]}"""
            }
            assertEquals("https://example.org/right.mp4", repository.resolve(AniLightEpisode("sample", 1), language).url)
        }
    }

    @Test fun externalCaptionsAreDetectedEvenWhenSubtitlesListIsEmpty() {
        val repository = AniLightRepository { url, _ ->
            if (url.endsWith("/watch/sample")) watch else """{"server":"ryu","sources":[
                {"subtitles":[],"captions":[{"lang":"English"}],"url":"https://example.org/video.mp4"}]}"""
        }
        assertThrows(SourceException::class.java) {
            runBlocking { repository.resolve(AniLightEpisode("sample", 1), sub) }
        }
    }

    @Test fun invalidOrPlaylistAddressesAreSkippedBeforeQualityRanking() = runBlocking {
        val repository = AniLightRepository { url, _ ->
            if (url.endsWith("/watch/sample")) watch else """{"server":"ryu","sources":[
                {"url":"http://example.org/plain.mp4","quality":1080},
                {"url":"https://user@example.org/file.mp4","quality":1080},
                {"url":"https://example.org:8080/file.mp4","quality":1080},
                {"url":"https://example.org/file.mp4#fragment","quality":1080},
                {"url":"https://example.org/live.M3U8?format=mp4","quality":1080},
                {"url":"https://example.org/live.mpd","quality":1080},
                {"url":"https://example.org/valid.mp4","quality":360}]}"""
        }
        assertEquals("https://example.org/valid.mp4", repository.resolve(AniLightEpisode("sample", 1), sub).url)
    }

    @Test fun changedReleaseOrRemovedEpisodeStopsBeforeRequestingSources() {
        for (body in listOf(watch.replace("sample", "other"), """{"id":77,"episodes":[2]}""")) {
            val repository = AniLightRepository { url, _ ->
                assertTrue("Unexpected source request", url.endsWith("/watch/sample"))
                body
            }
            assertThrows(SourceException::class.java) {
                runBlocking { repository.resolve(AniLightEpisode("sample", 1), sub) }
            }
        }
    }

    @Test fun queueCannotPersistStreamAddressesOrForeignEpisodes() {
        for (bad in listOf("$series?key=test#episode-1", "$series#episode-0",
                "$series#episode-2?query=1", "https://other.example/anime/sample#episode-1",
                "https://anilight.live/anime/../sample#episode-1", "https://example.org/file.mp4")) {
            val batch = EpisodeBatch("Sample", listOf(AnimeEpisode("Bad", bad)), sub, light)
            assertThrows(IllegalArgumentException::class.java) { batch.newEntries(emptyList()) }
        }
    }

    @Test fun errorsAreDistinctFromNoResults() {
        for (body in listOf("<html>Unavailable</html>", """{"error":true}""", """[{"name":"Bad"}]""")) {
            assertThrows(SourceException::class.java) {
                runBlocking { AniLightRepository(searchTitles = { body }).search("Sample") }
            }
        }
        val empty = """{"data":{"Page":{"media":[]}}}"""
        assertTrue(runBlocking { AniLightRepository(searchTitles = { empty }).search("Sample") }.isEmpty())
    }

    @Test fun absentReleaseOrMalformedSlugCannotTriggerAWatchRequest() {
        val title = AnimeTitle("Example", "https://anilist.co/anime/42")
        for (body in listOf("""{"exists":false}""", """{"slug":"../other"}""")) {
            assertThrows(SourceException::class.java) {
                runBlocking { AniLightRepository { _, _ -> body }.title(title) }
            }
        }
    }
}
