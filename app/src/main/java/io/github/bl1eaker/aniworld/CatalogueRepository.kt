package io.github.bl1eaker.aniworld

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URI
import java.text.Normalizer
import java.util.Locale

data class AnimeTitle(val name: String, val url: String, val posterUrl: String? = null)
data class AnimeSeason(val label: String, val url: String)
data class AnimeEpisode(
    val label: String,
    val url: String,
    val languages: Set<EpisodeLanguage>? = null,
)
data class AnimeDetail(val title: AnimeTitle, val seasons: List<AnimeSeason>)

enum class CatalogueSource(val label: String) {
    ANIWORLD("AniWorld"),
    ANILIGHT("AniLight"),
    MIRURO("Miruro");

    val languages: List<EpisodeLanguage>
        get() = when (this) {
            ANIWORLD -> EpisodeLanguage.entries
            MIRURO -> listOf(EpisodeLanguage.ENGLISH_SUB)
            ANILIGHT -> listOf(EpisodeLanguage.ENGLISH_SUB, EpisodeLanguage.ENGLISH_DUB)
        }
}

interface AnimeCatalogue {
    suspend fun search(query: String): List<AnimeTitle>
    suspend fun title(item: AnimeTitle): AnimeDetail
    suspend fun episodes(season: AnimeSeason): List<AnimeEpisode>
}

private val combiningMarks = Regex("\\p{M}+")
private val titleSeparators = Regex("[^\\p{L}\\p{N}]+")

internal fun normalizeTitle(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFKD)
        .replace(combiningMarks, "")
        .lowercase(Locale.ROOT)
        .replace(titleSeparators, " ")
        .trim()

/** Reads only AniWorld catalogue links; provider resolution remains in EpisodeRepository. */
class CatalogueRepository(
    private val fetchPage: (String, Int) -> Pair<String, String> =
        { url, maxBytes -> EpisodeRepository().fetch(url, maxBytes) },
) : AnimeCatalogue {
    private var cachedTitles: List<AnimeTitle>? = null

    override suspend fun search(query: String): List<AnimeTitle> = withContext(Dispatchers.IO) {
        val term = query.trim()
        require(term.length in 2..100) { "Enter at least two characters to search." }
        val titles = cachedTitles ?: run {
            val (pageUrl, html) = fetchPage("https://aniworld.to/animes", 8_000_000)
            parseSearch(html, pageUrl).also { found ->
                if (found.size < 100) throw SourceException(
                    "AniWorld returned an incomplete anime catalogue. Try again later.",
                )
                cachedTitles = found
            }
        }
        val words = searchWords(term)
        require(words.isNotEmpty()) { "Enter an anime title to search." }
        titles.filter { title ->
            val normalized = normalizeTitle(title.name)
            words.all { word -> normalized.contains(word) }
        }.take(100)
    }

    override suspend fun title(item: AnimeTitle): AnimeDetail = withContext(Dispatchers.IO) {
        val (pageUrl, html) = fetchPage(item.url, 2_000_000)
        parseTitle(html, pageUrl, item)
    }

    override suspend fun episodes(season: AnimeSeason): List<AnimeEpisode> = withContext(Dispatchers.IO) {
        val (pageUrl, html) = fetchPage(season.url, 2_000_000)
        parseEpisodes(html, pageUrl)
    }

    internal fun parseSearch(html: String, pageUrl: String): List<AnimeTitle> =
        Jsoup.parse(html, pageUrl).select("a[href]").mapNotNull { anchor ->
            val url = canonical(anchor.attr("href"), pageUrl, TITLE) ?: return@mapNotNull null
            val name = anchor.selectFirst("h1,h2,h3,h4")?.text()?.trim()
                ?: anchor.attr("title").trim().ifEmpty { anchor.text().trim() }
                    .ifEmpty { anchor.selectFirst("img[alt]")?.attr("alt")?.trim().orEmpty() }
            name.takeIf { it.isNotBlank() }?.let { AnimeTitle(it, url, aniWorldPoster(anchor)) }
        }.distinctBy { it.url }

    internal fun parseTitle(html: String, pageUrl: String, fallback: AnimeTitle): AnimeDetail {
        val doc = Jsoup.parse(html, pageUrl)
        val titleUrl = canonical(pageUrl, pageUrl, TITLE) ?: fallback.url
        val name = doc.selectFirst("h1")?.text()?.trim().orEmpty().ifEmpty { fallback.name }
        val seasons = doc.select("a[href]").mapNotNull { anchor ->
            val url = canonical(anchor.attr("href"), pageUrl, SEASON) ?: return@mapNotNull null
            if (!url.startsWith("$titleUrl/")) return@mapNotNull null
            val number = Regex("/staffel-(\\d+)$").find(URI(url).path)?.groupValues?.get(1)
            AnimeSeason(if (number == null) "Movies" else "Season $number", url)
        }.distinctBy { it.url }.sortedWith(compareBy { season ->
            Regex("\\d+").find(season.label)?.value?.toIntOrNull() ?: Int.MAX_VALUE
        })
        // A title page normally shows season one, even if its navigation has no self-link.
        val current = canonical(pageUrl, pageUrl, SEASON)
        val seasonOne = if (current == null && seasons.none { it.url.endsWith("/staffel-1") } &&
            (seasons.isEmpty() || seasons.any { it.url.contains("/staffel-") }))
            AnimeSeason("Season 1", "$titleUrl/staffel-1") else null
        val all = (listOfNotNull(seasonOne) + seasons + listOfNotNull(current?.let {
            val number = Regex("/staffel-(\\d+)$").find(URI(it).path)?.groupValues?.get(1)
            AnimeSeason(if (number == null) "Movies" else "Season $number", it)
        })).distinctBy { it.url }
        val available = all.ifEmpty { listOf(AnimeSeason("Season 1", "$titleUrl/staffel-1")) }
        return AnimeDetail(AnimeTitle(name, titleUrl, titlePoster(doc) ?: fallback.posterUrl), available)
    }

    internal fun parseEpisodes(html: String, pageUrl: String): List<AnimeEpisode> {
        val seasonUrl = canonical(pageUrl, pageUrl, SEASON)
            ?: throw SourceException("The selected season has an invalid address.")
        return Jsoup.parse(html, pageUrl).select("a[href]").mapNotNull { anchor ->
            val url = canonical(anchor.attr("href"), pageUrl, EPISODE) ?: return@mapNotNull null
            if (!url.startsWith("$seasonUrl/")) return@mapNotNull null
            val path = URI(url).path
            val number = Regex("/(?:episode|film)-(\\d+)$").find(path)?.groupValues?.get(1)
                ?: return@mapNotNull null
            val text = episodeText(anchor)
            val prefix = if (path.contains("/filme/")) "Movie $number" else "Episode $number"
            AnimeEpisode(if (text.isEmpty() || text == number) prefix else "$prefix · $text", url)
        }.distinctBy { it.url }.take(500)
    }

    private fun episodeText(anchor: Element): String =
        (anchor.attr("title").ifBlank { anchor.text() }).trim().take(160)

    private fun searchWords(value: String): List<String> =
        normalizeTitle(value).split(' ').filter { it.isNotEmpty() }

    private fun canonical(href: String, base: String, kind: Regex): String? {
        val uri = runCatching { URI(base).resolve(href.trim()) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", true) || uri.host?.lowercase() !in HOSTS ||
            uri.rawUserInfo != null || uri.port !in listOf(-1, 443)) return null
        val path = uri.path.removeSuffix("/").replaceFirst("/anime/stream/", "/anime/")
        if (!kind.matches(path)) return null
        return "https://aniworld.to" + path.replaceFirst("/anime/", "/anime/stream/")
    }

    private companion object {
        val HOSTS = setOf("aniworld.to", "www.aniworld.to")
        val TITLE = Regex("/anime/[a-zA-Z0-9-]+")
        val SEASON = Regex("/anime/[a-zA-Z0-9-]+/(?:staffel-\\d+|filme)")
        val EPISODE = Regex("/anime/[a-zA-Z0-9-]+/(?:staffel-\\d+/episode-\\d+|filme/film-\\d+)")
    }
}
