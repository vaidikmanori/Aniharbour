package io.github.bl1eaker.aniworld.miruro.regression

import io.github.bl1eaker.aniworld.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MiruroExportTest {
    private val address = "https://miruro.cx/watch/abc/sample?ep=1"
    private val episode = MiruroEpisode.parse(address)
    private val video = "https://hls.krussdomi.com/first.m3u8"
    private val track = "https://krussdomi.com/first.vtt"
    private val provider = """{provider:"test",streams:[{url:"$video",format:"hls"}],subtitles:[{language:"en",label:"English",file:"$track",format:"vtt"}],headers:{Referer:"https://krussdomi.com/"}}"""
    private val watch = """{episodeNumber:1,episodes:[{number:2},{number:1}],tracks:[{track:"ssub",providers:[$provider,${provider.replace("first", "second")}]}],config:{}}"""
    private val vtt = "WEBVTT\n\n00:01.000 --> 00:02.000\nHello"

    @Test fun browseAndResolveTheSecondCompletePairAfterInvalidCaptions() = runBlocking {
        val seen = mutableListOf<String>()
        val repository = MiruroRepository { url, headers, limit ->
            seen.add(url)
            if (!url.startsWith("https://miruro.cx/")) assertEquals("https://krussdomi.com/", headers["Referer"])
            when (url) {
                "https://miruro.cx/search?q=Sample+film" ->
                    """<a href="/info/abc/sample"><h3>Sample film</h3></a><a href="https://other.example/info/a/b">Wrong</a>"""
                address -> watch
                track -> "WEBVTT"
                track.replace("first", "second") -> { assertEquals(MAX_CAPTION_BYTES, limit); vtt }
                video.replace("first", "second") -> "#EXTM3U\n#EXTINF:2,\nsegment.ts"
                else -> error("Unexpected provider request")
            }
        }
        val title = repository.search("Sample film").single()
        assertEquals("Sample film", title.name)
        val episodes = repository.episodes(repository.title(title).seasons.single())
        assertEquals(listOf(address, address.dropLast(1) + "2"), episodes.map { it.url })
        val entry = EpisodeBatch(title.name, episodes, EpisodeLanguage.ENGLISH_SUB, CatalogueSource.MIRURO)
            .newEntries(emptyList()).first()
        val result = entry.resolveForExport(null, miruro = repository)
        assertEquals(video.replace("first", "second"), result.video.url)
        assertEquals(vtt, result.captions)
        assertFalse(video in seen)
        assertEquals(address, entry.episodeUrl)
        assertEquals("AniWorld/Sample film/Miruro", result.folder)
    }

    @Test fun noOutputForMissingCaptionsOrUnplayablePlaylist() {
        for (broken in listOf("", "<html>denied</html>", "#EXTM3U")) {
            val repository = MiruroRepository { url, _, _ ->
                if (url == address) watch else if (url.endsWith(".vtt")) vtt else broken
            }
            assertThrows(SourceException::class.java) { runBlocking { repository.resolve(episode) } }
        }
    }

    @Test fun rejectsUnexpectedEpisodeBeforeContactingProviders() {
        var calls = 0
        val repository = MiruroRepository { _, _, _ -> calls++; watch.replace("episodeNumber:1", "episodeNumber:9") }
        assertThrows(SourceException::class.java) { runBlocking { repository.resolve(episode) } }
        assertEquals(1, calls)
    }
}
