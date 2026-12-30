package io.github.bl1eaker.aniworld

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.net.URI

private const val SITE = "https://anilight.live"
private const val API = "https://api.anilight.live"
private const val ANILIST_TITLE = "https://anilist.co/anime/"
private const val TITLE_QUERY = "query(\$term: String!) { Page(page: 1, perPage: 50) { " +
    "media(type: ANIME, search: \$term) { id title { english romaji native } synonyms coverImage { large medium } } } }"

/** Sessions and playback links are local to a single resolve, including after a retry. */
internal class AniLightRepository(
    private val searchTitles: (String) -> String = { term ->
        val body = JsonObject().apply {
            addProperty("query", TITLE_QUERY)
            add("variables", JsonObject().apply { addProperty("term", term) })
        }
        EpisodeRepository().fetch("https://graphql.anilist.co", jsonBody = body.toString()).second
    },
    private val get: (String, Map<String, String>) -> String = { url, headers ->
        EpisodeRepository().fetch(url, headers = headers, checkResponse = ::checkAniLightResponse).second
    },
) : AnimeCatalogue {
    override suspend fun search(query: String): List<AnimeTitle> = withContext(Dispatchers.IO) {
        val term = query.trim()
        require(term.length in 2..100) { "Enter between 2 and 100 characters to search." }
        val match = AniLightTitleQuery(term)
        for (search in match.searches) {
            ensureActive()
            val candidates = searchPage(search)
            ensureActive()
            val ranked = candidates.mapNotNull { candidate ->
                val score = candidate.names.mapNotNull(match::score).minOrNull() ?: return@mapNotNull null
                score to candidate.title
            }.sortedBy { it.first }.map { it.second }.distinctBy { it.url }
            if (ranked.isNotEmpty()) return@withContext ranked
        }
        emptyList()
    }

    private data class Candidate(val title: AnimeTitle, val names: List<String>)

    private fun searchPage(term: String): List<Candidate> {
        // Map only the chosen release to AniLight, avoiding one request per search result.
        val rows = parse(searchTitles(term)).obj()?.get("Page")?.rows("media")
            ?: throw SourceException("Could not read AniList search results.")
        val titles = rows.mapNotNull { row ->
            val item = row.obj() ?: return@mapNotNull null
            val id = item.text("id")?.toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            val title = item.get("title")?.obj() ?: return@mapNotNull null
            val names = listOf("english", "romaji", "native").mapNotNull { title.text(it) }
            val display = names.firstOrNull() ?: return@mapNotNull null
            val synonyms = item.rows("synonyms")?.mapNotNull { it.scalar() }.orEmpty()
            val cover = item.get("coverImage")?.obj()
            val poster = listOf("large", "medium").firstNotNullOfOrNull { size ->
                cover?.text(size)?.let(::aniListPoster)
            }
            Candidate(AnimeTitle(display, ANILIST_TITLE + id, poster), (names + synonyms).distinct())
        }
        if (rows.size() > 0 && titles.isEmpty()) throw SourceException("Could not read AniList titles.")
        return titles
    }

    override suspend fun title(item: AnimeTitle): AnimeDetail = withContext(Dispatchers.IO) {
        val id = item.url.removePrefix(ANILIST_TITLE).toLongOrNull()
        require(id != null && id > 0 && item.url == ANILIST_TITLE + id) { "Invalid AniList title." }
        val match = request("/anime/check-exists?anilistId=$id").obj()
        val slug = match?.text("slug") ?: match?.get("anime")?.obj()?.text("slug")
        if (match?.text("exists") == "false" || slug == null || !AniLightEpisode.slugPattern.matches(slug))
            throw SourceException("This release was not found on AniLight. Try another result or AniWorld.")
        val title = item.copy(url = AniLightEpisode.PREFIX + slug)
        AnimeDetail(title, listOf(AnimeSeason("Episodes", title.url)))
    }

    override suspend fun episodes(season: AnimeSeason): List<AnimeEpisode> = withContext(Dispatchers.IO) {
        val slug = AniLightEpisode.titleSlug(season.url)
        val info = watch(slug)
        parseEpisodes(info, slug)
    }

    private fun parseEpisodes(info: JsonObject, slug: String): List<AnimeEpisode> {
        val list = info.rows("episodes", "episodeList")
        val episodes = if (list != null) {
            list.mapNotNull { row ->
                val item = row.obj()
                val number = (item?.text("number", "episodeNumber", "episode") ?: row.scalar())
                    ?.toIntOrNull()?.takeIf { it in 1..99999 } ?: return@mapNotNull null
                val name = item?.text("title", "name")
                val label = if (name == null) "Episode $number" else "Episode $number · ${name.take(160)}"
                val modes = item?.languages()
                AnimeEpisode(label, AniLightEpisode(slug, number).address, modes)
            }.distinctBy { it.url }
        } else {
            val counts = info.get("episodes")?.obj() ?: info
            val sub = counts.text("sub", "subCount")?.toIntOrNull()
            val dub = counts.text("dub", "dubCount")?.toIntOrNull()
            val total = maxOf(sub ?: 0, dub ?: 0)
            if (total !in 1..5000) throw SourceException("Could not read AniLight episode counts.")
            (1..total).map { number ->
                val modes = buildSet {
                    if (number <= (sub ?: 0)) add(EpisodeLanguage.ENGLISH_SUB)
                    if (number <= (dub ?: 0)) add(EpisodeLanguage.ENGLISH_DUB)
                }
                AnimeEpisode("Episode $number", AniLightEpisode(slug, number).address, modes)
            }
        }
        if (episodes.isEmpty() && list != null && list.size() > 0)
            throw SourceException("Could not read AniLight episodes.")
        return episodes
    }

    suspend fun resolve(episode: AniLightEpisode, language: EpisodeLanguage): ResolvedVideo =
        withContext(Dispatchers.IO) {
            val mode = when (language) {
                EpisodeLanguage.ENGLISH_SUB -> "sub"
                EpisodeLanguage.ENGLISH_DUB -> "dub"
                else -> throw SourceException("AniLight requires an English version.")
            }
            val info = watch(episode.slug)
            val current = parseEpisodes(info, episode.slug).firstOrNull { it.url == episode.address }
            if (current == null || current.languages?.contains(language) == false)
                throw SourceException("${language.label} is unavailable on AniLight for this episode.")
            val id = (info.get("anime")?.obj()?.text("id") ?: info.text("animeId", "id"))
                ?.toLongOrNull()?.takeIf { it > 0 }
                ?: throw SourceException("Could not identify this AniLight release.")
            val session = info.text("sourceSession", "sourceSessionToken")
            val result = request("/sources?animeId=$id&episode=${episode.number}&type=$mode&server=ryu", session)
            val url = stream(result, mode, info)
                ?: throw SourceException("No compatible ${language.label} video on AniLight. Try another version or source.")
            ResolvedVideo(url, "$SITE/")
        }

    private fun watch(slug: String): JsonObject {
        val info = request("/watch/$slug").obj()
            ?: throw SourceException("Could not read the AniLight release.")
        val returned = info.get("anime")?.obj()?.text("slug") ?: info.text("slug")
        if (returned != null && returned != slug) throw SourceException("AniLight returned a different title.")
        return info
    }

    private fun request(path: String, session: String? = null): JsonElement {
        val headers = mutableMapOf("Accept" to "application/json", "Origin" to SITE, "Referer" to "$SITE/")
        if (session != null) {
            if (session.length > 4096 || session.any { it.code !in 33..126 })
                throw SourceException("Invalid AniLight session.")
            headers["x-source-session"] = session
        }
        return parse(get("$API/api$path", headers))
    }

    private fun parse(json: String): JsonElement {
        val root = try {
            JsonParser.parseString(json)
        } catch (_: RuntimeException) {
            throw SourceException("The catalogue did not return readable data.")
        }
        val envelope = root.obj() ?: return root
        val data = envelope.get("data") ?: return root
        // Keep associated response metadata when the episode or source data is wrapped.
        if (data.isJsonObject) {
            for (key in listOf("sourceSession", "sourceSessionToken", "streamProxies")) {
                if (envelope.has(key) && !data.asJsonObject.has(key)) data.asJsonObject.add(key, envelope.get(key))
            }
        }
        return data
    }

    // Only use the progressive AnimeGG route. A soft-sub playlist would lose its captions on export.
    private fun stream(payload: JsonElement, mode: String, info: JsonObject): String? {
        val objectData = payload.obj()
        val proxies = (objectData?.get("streamProxies") ?: info.get("streamProxies"))
            ?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { it.scalar() }.orEmpty()
        fun matches(item: JsonObject): Boolean {
            val server = item.text("server", "provider")?.lowercase()
            val type = item.text("type")?.lowercase()
            if (server != null && server !in setOf("ryu", "animegg")) return false
            // A source can declare the version in several fields. Reject contradictory labels.
            if ((type == "sub" || type == "dub") && type != mode) return false
            for (key in listOf("audio", "mode", "category")) {
                val version = item.text(key) ?: continue
                if (!version.equals(mode, ignoreCase = true)) return false
            }
            if (type in setOf("hls", "dash", "iframe") || item.text("isM3U8") == "true") return false
            if (mode == "dub") return true
            return item.text("hardSub", "hardsub") != "false" &&
                (item.rows("subtitles")?.size() ?: 0) == 0 &&
                (item.rows("captions")?.size() ?: 0) == 0
        }
        if (objectData != null && !matches(objectData)) return null
        val rows = payload.rows("sources", "streams", "videos")?.toList() ?: listOf(payload)
        return rows.mapNotNull { row ->
            val item = row.obj()?.takeIf(::matches) ?: return@mapNotNull null
            val server = item.text("server", "provider") ?: objectData?.text("server", "provider")
            val hardSub = item.text("hardSub", "hardsub") ?: objectData?.text("hardSub", "hardsub")
            if (mode == "sub" && server == null && hardSub != "true") return@mapNotNull null
            val token = item.text("token")?.takeIf { it.matches(Regex("[A-Za-z0-9._~-]{1,8192}")) }
            val raw = item.text("url", "file", "src") ?: if (token != null && proxies.isNotEmpty())
                "${proxies.first().trimEnd('/')}/e/$token" else return@mapNotNull null
            val address = if (raw.startsWith("/") && !raw.startsWith("//")) API + raw else raw
            val uri = runCatching { URI(address) }.getOrNull() ?: return@mapNotNull null
            if (uri.scheme != "https" || uri.host.isNullOrBlank() || uri.rawUserInfo != null ||
                uri.rawFragment != null || uri.port !in listOf(-1, 443) ||
                uri.path.endsWith(".m3u8", true) || uri.path.endsWith(".mpd", true)) return@mapNotNull null
            if (server == null && !uri.path.endsWith(".mp4", true) &&
                !uri.path.startsWith("/e/") && !uri.path.startsWith("/api/proxy/")) return@mapNotNull null
            val quality = item.text("quality", "label", "height")?.removeSuffix("p")?.toIntOrNull() ?: 0
            quality to address
        }.maxByOrNull { it.first }?.second
    }
}

private fun JsonElement.obj() = if (isJsonObject) asJsonObject else null
private fun JsonElement.scalar() = if (isJsonPrimitive) asString.trim().ifBlank { null } else null
private fun JsonObject.text(vararg keys: String) = keys.firstNotNullOfOrNull { get(it)?.scalar() }
private fun JsonElement.rows(vararg keys: String) =
    if (isJsonArray) asJsonArray else keys.firstNotNullOfOrNull { key ->
        obj()?.get(key)?.takeIf { it.isJsonArray }?.asJsonArray
    }

private fun JsonObject.languages(): Set<EpisodeLanguage>? {
    val sub = text("hasSub", "sub")?.toBooleanStrictOrNull()
    val dub = text("hasDub", "dub")?.toBooleanStrictOrNull()
    if (sub == null && dub == null) return null
    return buildSet {
        if (sub != false) add(EpisodeLanguage.ENGLISH_SUB)
        if (dub != false) add(EpisodeLanguage.ENGLISH_DUB)
    }
}
