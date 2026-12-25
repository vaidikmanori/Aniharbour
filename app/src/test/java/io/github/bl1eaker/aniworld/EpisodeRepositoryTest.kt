package io.github.bl1eaker.aniworld

import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class EpisodeRepositoryTest {
    private val repository = EpisodeRepository()
    private val page = "https://provider.example/e/sample"
    private val media = "https://cdn.example/master.m3u8?test=a%2Fb+c&other=2"

    @Test fun extractsBase64HlsAsUsableHttpsAddress() {
        val encoded = Base64.getEncoder().encodeToString(media.toByteArray())
        assertEquals(media, repository.voeSource("<script>var sources = {'hls': '$encoded'};</script>", page))
    }

    @Test fun invalidHlsCandidateDoesNotHideLaterCandidate() {
        val html = "<script>var unused = {'hls': 'undefined'}; var sources = {'hls': '$media'};</script>"
        assertEquals(media, repository.voeSource(html, page))
    }

    @Test fun invalidHlsCandidateDoesNotHidePlaylistFallback() {
        val html = "<script>var sources = {'hls': 'null'}; var playlist = '$media';</script>"
        assertEquals(media, repository.voeSource(html, page))
    }

    @Test fun rejectsPageWithoutUsableSource() {
        assertNull(repository.voeSource("<script>var sources = {'hls': 'null'};</script>", page))
    }
}
