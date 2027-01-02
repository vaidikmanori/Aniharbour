package io.github.bl1eaker.aniworld.miruro.unit

import io.github.bl1eaker.aniworld.*
import org.junit.Assert.*
import org.junit.Test

class MiruroPairTest {
    private val repository = MiruroRepository()
    private val video = """streams:[{url:"https://fetch1.nexabloom.top/video.m3u8",format:"hls",headers:{Referer:"https://megaplay.buzz/"}}]"""
    private val text = """{language:"en",label:"English",file:"https://0arx3.crystaldrift.world/test.vtt",format:"vtt"}"""
    private val headers = """headers:{Referer:"https://vidtube.site/"}"""
    private fun page(items: String, type: String = "ssub") =
        """tracks:[{track:"$type",providers:[{provider:"A",$items}]}],config:{}"""
    private val valid = page("$video,subtitles:[$text],$headers")

    @Test fun acceptsOnlySeparateEnglishDialogue() {
        assertEquals(1, repository.pairs(valid).size)
        for (bad in listOf(valid.replace("ssub", "dub"), valid.replace("ssub", "sub"),
            valid.replace("English", "English Signs & Songs"), valid.replace("English", "English forced"),
            valid.replace("\"en\"", "\"fr\""), valid.replace("vtt", "ass"))) {
            assertTrue(repository.pairs(bad).isEmpty())
        }
    }

    @Test fun rejectsUnverifiedHostsCredentialsAndHeaders() {
        for (bad in listOf(valid.replace("https://fetch", "http://fetch"),
            valid.replace("https://0arx3", "https://wrong@0arx3"), valid.replace(".top/", ".top.example/"),
            valid.replace(".world/", ".world:9000/"), valid.replace("vidtube.site", "example.org"))) {
            assertTrue(repository.pairs(bad).isEmpty())
        }
    }

    @Test fun neverPairsAcrossProvidersOrTracks() {
        assertTrue(repository.pairs(page("""$video},{provider:"B",subtitles:[$text],$headers""")).isEmpty())
        assertTrue(repository.pairs(page("""$video}]},{track:"dub",providers:[{provider:"B",subtitles:[$text],$headers""")).isEmpty())
    }

    @Test fun resolvesReferencedSubtitleArraysOnlyForTheirOwner() {
        val hoisted = ";c[0]=$text;d[0]=" + text.replace("test.vtt", "wrong.vtt") + ";"
        val result = repository.pairs(hoisted + page("$video,subtitles:c,$headers"))
        assertEquals(listOf("https://0arx3.crystaldrift.world/test.vtt"), result.map { it.captions.url })
    }

    @Test fun queueAddressCannotCarryPrivateParameters() {
        val validUrl = "https://miruro.cx/watch/abc/series?ep=2.5"
        assertEquals("2.5", MiruroEpisode.parse(validUrl).number)
        for (bad in listOf(validUrl + "&token=x", validUrl.replace("cx/", "cx.example/"),
                validUrl.replace("2.5", "0"), validUrl.replace("series", ".."))) {
            assertThrows(IllegalArgumentException::class.java) { MiruroEpisode.parse(bad) }
        }
    }
}
