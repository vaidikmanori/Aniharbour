package io.github.bl1eaker.aniworld

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.io.IOException
import java.net.URI
import java.net.URLEncoder

private const val SITE = "https://miruro.cx"
private const val RELEASE = """([a-zA-Z0-9_-]{1,100})/([a-zA-Z0-9_-]{1,220})"""
private val info = Regex("/info/$RELEASE/?")
private val episode = Regex("""https://miruro\.cx/watch/$RELEASE\?ep=([1-9][0-9]{0,4}(?:\.[0-9]{1,3})?)""")
private val playing = Regex("""[,;{]episodeNumber:([0-9.]+)(?=[,}])""")
private val episodeNumber = Regex("""[,;{.]number[:=]([1-9][0-9]{0,4}(?:\.[0-9]{1,3})?)(?=[,;}])""")

internal class MiruroEpisode private constructor(val address: String, val number: String, val slug: String) {
    fun fileName(title: String) = "${safeSeriesName(title, slug)}-E${number.padStart(2, '0')}.mp4"
    fun folder(title: String) = "AniWorld/${safeSeriesName(title, slug)}/Miruro"

    companion object {
        const val PREFIX = "$SITE/watch/"
        fun parse(url: String): MiruroEpisode {
            val match = episode.matchEntire(url) ?: throw IllegalArgumentException("Invalid Miruro episode.")
            return MiruroEpisode(url, match.groupValues[3], match.groupValues[2])
        }
    }
}

// Recognize only the HTTPS hosts and provider referrers verified in the metadata trial.
private val videoHosts = mapOf(
    "fetch1.nexabloom.top" to "https://megaplay.buzz/",
    "hls.krussdomi.com" to "https://krussdomi.com/",
)
private val captionHosts = mapOf(
    "0arx3.crystaldrift.world" to "https://vidtube.site/",
    "krussdomi.com" to "https://krussdomi.com/",
)
private val streams = Regex("""streams:\[\{url:"([^"]+)",format:"hls"""")
private val captions = Regex("""language:"en",label:"(English[^"]*)",file:"([^"]+)",format:"vtt"""")
private val reference = Regex("""subtitles:([a-z]),""")

internal class MiruroPair(val stream: ResolvedVideo, val captions: ResolvedVideo)

internal class MiruroRepository(
    private val get: (String, Map<String, String>, Int) -> String = { url, headers, limit ->
        EpisodeRepository().fetch(url, maxBytes = limit, headers = headers).second
    },
) : AnimeCatalogue {
    private fun page(url: String) = get(url, mapOf("Accept" to "text/html"), 4 * 1024 * 1024)

    override suspend fun search(query: String): List<AnimeTitle> = withContext(Dispatchers.IO) {
        val term = query.trim()
        require(term.length in 2..100) { "Enter between 2 and 100 characters to search." }
        val html = page("$SITE/search?q=${URLEncoder.encode(term, "UTF-8")}")
        val results = Jsoup.parse(html).select("a[href]").mapNotNull { link ->
            val path = link.attr("href").trimEnd('/')
            if (!info.matches(path)) return@mapNotNull null
            val name = link.selectFirst("h2,h3,h4")?.text()?.takeIf { it.isNotBlank() }
                ?: link.selectFirst("img[alt]")?.attr("alt")?.takeIf { it.isNotBlank() }
                ?: link.ownText().ifBlank { path.substringAfterLast('/').replace('-', ' ') }
            AnimeTitle(name.take(180), SITE + path, link.selectFirst("img[src]")?.attr("src")?.let(::aniListPoster))
        }.distinctBy { it.url }.take(100)
        if (results.isEmpty() && !html.contains("items:[]")) throw SourceException("Could not read Miruro search results.")
        results
    }

    override suspend fun title(item: AnimeTitle): AnimeDetail {
        validateTitle(item.url)
        return AnimeDetail(item, listOf(AnimeSeason("Episodes", item.url)))
    }

    private fun validateTitle(url: String) {
        require(url.startsWith(SITE) && info.matches(url.removePrefix(SITE))) { "Invalid Miruro release." }
    }

    override suspend fun episodes(season: AnimeSeason): List<AnimeEpisode> = withContext(Dispatchers.IO) {
        validateTitle(season.url)
        val base = MiruroEpisode.PREFIX + season.url.substringAfter("/info/").trimEnd('/') + "?ep="
        val html = page(base + "1")
        if (!html.contains("episodes:[")) throw SourceException("Miruro episode list unavailable.")
        val numbers = episodeNumber.findAll(html).map { it.groupValues[1] }.distinct().sortedBy { it.toDouble() }.toList()
        if (numbers.isEmpty()) throw SourceException("No numbered episodes available on Miruro.")
        numbers.map { AnimeEpisode("Episode $it", base + it, setOf(EpisodeLanguage.ENGLISH_SUB)) }
    }

    private fun source(raw: String, hosts: Map<String, String>, provider: String): ResolvedVideo? {
        val uri = runCatching { URI(raw.replace("\\u0026", "&")) }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.rawUserInfo != null || uri.port != -1 || uri.fragment != null) return null
        val referrer = hosts[uri.host] ?: return null
        if (!provider.contains("Referer:\"$referrer\"")) return null
        return ResolvedVideo(uri.toASCIIString(), referrer)
    }

    // Read page data as text. Never execute scripts or pair streams across providers.
    internal fun pairs(html: String): List<MiruroPair> {
        val tracks = html.substringAfter("tracks:[", "").substringBefore("],config:")
        val sub = tracks.split("{track:").firstOrNull { it.startsWith("\"ssub\",") } ?: return emptyList()
        return sub.split("{provider:").drop(1).take(12).mapNotNull { provider ->
            val stream = streams.findAll(provider).firstNotNullOfOrNull {
                source(it.groupValues[1], videoHosts, provider)
            } ?: return@mapNotNull null
            val variable = reference.find(provider)?.groupValues?.get(1)
            val list = if (variable == null) provider.substringAfter("subtitles:[", "").substringBefore("]")
                else Regex("""[;,]$variable\[\d+]=\{language:"en",[^}]+""")
                    .findAll(html.substringBefore("tracks:[")).joinToString { it.value }
            val track = captions.findAll(list).firstNotNullOfOrNull {
                if (it.groupValues[1].contains("sign", true) || it.groupValues[1].contains("forced", true)) null
                else source(it.groupValues[2], captionHosts, provider)
            } ?: return@mapNotNull null
            MiruroPair(stream, track)
        }
    }

    internal suspend fun resolve(item: MiruroEpisode): Pair<ResolvedVideo, String> = withContext(Dispatchers.IO) {
        val html = page(item.address)
        if (playing.find(html)?.groupValues?.get(1) != item.number) {
            throw SourceException("Miruro did not return the requested episode. Try another release.")
        }
        for (pair in pairs(html)) {
            ensureActive()
            try {
                val raw = get(pair.captions.url, mapOf("Referer" to pair.captions.referer), MAX_CAPTION_BYTES)
                if (!raw.removePrefix("\uFEFF").startsWith("WEBVTT")) continue
                SubtitleTimeline.parse(raw)
                ensureActive()
                val playlist = get(pair.stream.url, mapOf("Referer" to pair.stream.referer), 512 * 1024)
                if (playlist.startsWith("#EXTM3U") && (playlist.contains("#EXT-X-STREAM-INF") ||
                        playlist.contains("#EXTINF:"))) return@withContext pair.stream to raw
            } catch (_: IOException) {
                // A different provider may offer its own complete video and subtitle pair.
            }
        }
        throw SourceException("No matching video and English subtitles available on Miruro. Try another release.")
    }
}
