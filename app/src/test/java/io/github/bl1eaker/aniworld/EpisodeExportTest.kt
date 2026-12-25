package io.github.bl1eaker.aniworld

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Exercise the service's queue-to-export path with local provider responses. */
class EpisodeExportTest {
    private val sub = EpisodeLanguage.ENGLISH_SUB
    private val dub = EpisodeLanguage.ENGLISH_DUB
    private val light = CatalogueSource.ANILIGHT
    private val episode = AnimeEpisode("Episode 1", AniLightEpisode("sample", 1).address)
    private val worldUrl = "https://aniworld.to/anime/stream/sample/staffel-1/episode-1"
    private val noWorld = EpisodeRepository { error("Unexpected AniWorld request") }
    private val noLight = AniLightRepository { _, _ -> error("Unexpected AniLight request") }

    @Test fun interruptedAniLightDubRefreshesSessionAndKeepsDestination() = runBlocking {
        val queued = EpisodeBatch("Sample Series", listOf(episode), dub, light).newEntries(emptyList()).single()
        var watches = 0
        val repository = AniLightRepository { url, headers ->
            when {
                url.endsWith("/watch/sample") -> {
                    watches++
                    """{"id":77,"episodes":[1],"sourceSession":"test-$watches"}"""
                }
                url.endsWith("/sources?animeId=77&episode=1&type=dub&server=ryu") -> {
                    assertEquals("test-$watches", headers["x-source-session"])
                    """{"server":"ryu","mode":"dub","url":"https://example.org/attempt-$watches.mp4"}"""
                }
                else -> error("Unexpected episode or version")
            }
        }
        val first = queued.resolveForExport(EpisodeChoice("", episode.url, light.label), repository, noWorld)
        val running = queued.copy(phase = DownloadPhase.RUNNING, progress = 42)
        val restored = restoreQueueEntries(listOf(running)).single()
        assertEquals(DownloadPhase.INTERRUPTED, restored.phase)
        assertNull(restored.progress)
        assertEquals(episode.url, restored.episodeUrl)
        val retry = restored.copy(phase = DownloadPhase.QUEUED).resolveForExport(null, repository, noWorld)
        assertEquals(2, watches)
        assertNotEquals(first.video.url, retry.video.url)
        assertEquals("https://anilight.live/", retry.video.referer)
        assertEquals("https://anilight.live", retry.video.origin)
        assertEquals("Sample Series-E01.mp4", retry.fileName)
        assertEquals("AniWorld/Sample Series/AniLight", retry.folder)
    }

    @Test fun unavailableDubFailsOnlyItsOwnBatchEntry() {
        val repository = AniLightRepository { url, _ ->
            when {
                url.endsWith("/watch/sample") -> """{"id":77,"episodes":[
                    {"number":1,"hasDub":false},{"number":2,"hasDub":true}]}"""
                url.endsWith("/sources?animeId=77&episode=2&type=dub&server=ryu") ->
                    """{"server":"ryu","mode":"dub","url":"https://example.org/dub.mp4"}"""
                else -> error("Should only request the available dub")
            }
        }
        val title = AnimeTitle("Sample", "https://anilight.live/anime/sample")
        val episodes = runBlocking { repository.episodes(AnimeSeason("Episodes", title.url)) }
        val browse = BrowseState(title = title, episodes = episodes, source = light,
            checkedUrls = episodes.map { it.url }.toSet())
        assertTrue(dub in browse.batchLanguages())
        val entries = browse.batch(dub).newEntries(emptyList())
        val first = requireNotNull(nextReadyDownload(entries, parallel = false))
        assertThrows(SourceException::class.java) {
            runBlocking { first.resolveForExport(null, repository, noWorld) }
        }
        val afterFailure = listOf(first.copy(phase = DownloadPhase.FAILED), entries.last())
        val second = requireNotNull(nextReadyDownload(afterFailure, parallel = false))
        val resolved = runBlocking { second.resolveForExport(null, repository, noWorld) }
        assertEquals("Sample-E02.mp4", resolved.fileName)
        assertEquals("https://example.org/dub.mp4", resolved.video.url)
    }

    @Test fun invalidSavedLanguageNeverRequestsAVideo() {
        val entry = EpisodeBatch("Sample", listOf(episode), sub, light).newEntries(emptyList()).single()
        for (id in listOf(null, "unknown", EpisodeLanguage.DEUTSCH_DUB.siteId)) {
            assertThrows(SourceException::class.java) {
                runBlocking { entry.copy(languageId = id).resolveForExport(null, noLight, noWorld) }
            }
        }
    }

    @Test fun aniWorldRetrySelectsRequestedVoeLanguageAndKeepsSeasonFolder() = runBlocking {
        val batch = EpisodeBatch("Sample", listOf(AnimeEpisode("Episode 1", worldUrl)), sub)
        val entry = batch.newEntries(emptyList()).single()
        val repository = EpisodeRepository { url ->
            when (url) {
                worldUrl -> url to """
                    <button data-provider-name="VOE" data-language-id="1" data-play-url="/redirect/11"></button>
                    <button data-provider-name="VOE" data-language-id="2" data-play-url="/redirect/22"></button>
                """
                "https://aniworld.to/redirect/22" -> "https://voe.sx/e/sample" to
                    """<script>var sources = {"hls":"https://example.org/sub.m3u8"};</script>"""
                else -> error("Unexpected episode or VOE language")
            }
        }
        val resolved = entry.resolveForExport(null, noLight, repository)
        assertEquals("https://example.org/sub.m3u8", resolved.video.url)
        assertEquals("https://voe.sx/", resolved.video.referer)
        assertEquals("Sample-S01E01.mp4", resolved.fileName)
        assertEquals("AniWorld/Sample/Staffel 01", resolved.folder)
    }
}
