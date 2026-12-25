package io.github.bl1eaker.aniworld

import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class SourceAddressTest {
    private val page = "https://provider.example/e/sample"
    private val media = "https://cdn.example/master.m3u8?test=a%2Fb+c&other=x%26y"

    @Test fun preservesSignedQueryBytes() {
        assertEquals(media, SourceAddress.normalize(media, page))
        assertEquals(media, SourceAddress.normalize("  $media  ", page))
    }

    @Test fun decodesBase64PlayerValue() {
        for (encoder in listOf(Base64.getEncoder(), Base64.getUrlEncoder().withoutPadding())) {
            val encoded = encoder.encodeToString(media.toByteArray())
            assertEquals(media, SourceAddress.normalize(encoded, page))
        }
    }

    @Test fun decodesJavascriptAndHtmlEscapes() {
        val escaped = """https:\/\/cdn.example\/master.m3u8?test=a%2Fb+c\u0026other=x%26y"""
        assertEquals(media, SourceAddress.normalize(escaped, page))
        assertEquals(media, SourceAddress.normalize(media.replace("&", "&amp;"), page))
    }

    @Test fun resolvesProtocolAndPathRelativeAddresses() {
        assertEquals(media, SourceAddress.normalize(media.removePrefix("https:"), page))
        assertEquals("https://provider.example/master.m3u8",
            SourceAddress.normalize("/master.m3u8", page))
        assertEquals("https://provider.example/e/master.m3u8",
            SourceAddress.normalize("./master.m3u8", page))
    }

    @Test fun attemptsOnlyHttpsForHttpProviderAddress() {
        assertEquals(media, SourceAddress.normalize(media.replace("https:", "http:"), page))
        assertEquals(media, SourceAddress.normalize(media.replace("https:", "HTTPS:"), page))
    }

    @Test fun skipsMalformedAndNonNetworkCandidates() {
        for (candidate in listOf(
            "", "null", "false", "undefined", "not-a-url",
            "javascript:alert(1)", "file:///tmp/video.mp4", "data:text/plain,video",
            "https://user:password@cdn.example/master.m3u8",
            "https://cdn.example:80/master.m3u8", "https://cdn.example/video.m3u8#fragment",
            "https:///missing-host.m3u8", "https://cdn.example/bad path.m3u8",
        )) {
            assertNull(candidate, SourceAddress.normalize(candidate, page))
        }
    }
}
