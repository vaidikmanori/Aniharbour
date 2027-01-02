package io.github.bl1eaker.aniworld

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.Jsoup
import java.io.IOException
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.Base64
import javax.net.ssl.HttpsURLConnection

enum class EpisodeLanguage(val siteId: String, val label: String, val description: String) {
    DEUTSCH_SUB("3", "Deutsch Sub", "Japanese audio · German subtitles"),
    DEUTSCH_DUB("1", "Deutsch Dub", "German audio"),
    ENGLISH_DUB("4", "English Dub", "English audio"),
    ENGLISH_SUB("2", "English Sub", "Japanese audio · English subtitles"),
}

data class EpisodeChoice(
    val label: String,
    val url: String,
    val provider: String,
    val language: EpisodeLanguage? = null,
    val seriesTitle: String? = null,
    val subtitleMode: SubtitleMode? = null,
    val subtitleBackground: SubtitleBackground = SubtitleBackground.BLACK,
)
data class ResolvedVideo(val url: String, val referer: String = "") {
    val origin: String get() = referer.trimEnd('/')
}

class EpisodeRepository(private val loadPage: ((String) -> Pair<String, String>)? = null) {
    private fun page(url: String) = loadPage?.invoke(url) ?: fetch(url)

    suspend fun choices(input: VideoInput): List<EpisodeChoice> = withContext(Dispatchers.IO) {
        if (!input.episode) return@withContext listOf(
            EpisodeChoice("MP4 video", input.url.toASCIIString(), "Direct"),
        )
        val (pageUrl, html) = page(input.url.toASCIIString())
        parseChoices(html, pageUrl)
    }

    internal fun parseChoices(html: String, pageUrl: String): List<EpisodeChoice> {
        val doc = Jsoup.parse(html, pageUrl)
        // A pasted link has no catalogue selection. Look for the matching series link.
        val slug = Regex("""/anime/(?:stream/)?([a-zA-Z0-9-]+)/""").find(pageUrl)?.groupValues?.get(1)
        val seriesTitle = slug?.let { series ->
            doc.select("a[href]").firstNotNullOfOrNull { link ->
                val href = link.attr("abs:href").trimEnd('/')
                if (href == "https://aniworld.to/anime/$series" || href == "https://aniworld.to/anime/stream/$series")
                    link.text().takeIf { it.isNotBlank() } else null
            }
        }
        val rows = doc.select(
            "[data-provider-name][data-language-id][data-play-url], li[data-lang-key]",
        )
        val choices = rows.mapNotNull { row ->
            val modern = row.hasAttr("data-play-url")
            val provider = if (modern) row.attr("data-provider-name")
                else row.selectFirst("h4")?.text().orEmpty()
            if (!provider.trim().equals("VOE", true)) return@mapNotNull null
            val languageId = row.attr(if (modern) "data-language-id" else "data-lang-key")
            val language = EpisodeLanguage.entries.find { it.siteId == languageId.trim() }
                ?: return@mapNotNull null
            val link = if (modern) row.attr("data-play-url")
                else row.selectFirst("a.watchEpisode[href]")?.attr("href").orEmpty()
            val uri = runCatching { URI(pageUrl).resolve(link.trim()) }.getOrNull()
                ?: return@mapNotNull null
            val validPath = Regex("/redirect/\\d+/?").matches(uri.path.orEmpty()) ||
                (uri.path == "/r" && uri.rawQuery.orEmpty().split('&').any {
                    it.startsWith("t=") && it.length > 2
                })
            if (uri.scheme != "https" || uri.host?.lowercase() !in setOf("aniworld.to", "www.aniworld.to") ||
                uri.userInfo != null || uri.port !in listOf(-1, 443) || !validPath
            ) return@mapNotNull null
            EpisodeChoice(language.label, uri.toASCIIString(), "VOE", language, seriesTitle)
        }.distinctBy { it.language to it.url }
            .sortedBy { it.language?.ordinal }
        if (choices.isEmpty()) throw SourceException(
            "The app could not read any VOE language options from this page. Check that the link opens an episode and try again.",
        )
        return choices
    }

    suspend fun resolve(choice: EpisodeChoice): ResolvedVideo = withContext(Dispatchers.IO) {
        if (choice.provider == "Direct") return@withContext ResolvedVideo(choice.url)
        var url = choice.url
        repeat(4) {
            coroutineContext.ensureActive()
            val (finalUrl, html) = page(url)
            val source = voeSource(html, finalUrl)
            if (source != null) {
                return@withContext ResolvedVideo(source, "https://voe.sx/")
            }
            val redirect = Regex("""["']((?:https?:)?//[^"'<>\s]+/e/[^"'<>\s]+)["']""")
                .findAll(html).mapNotNull {
                    SourceAddress.normalize(it.groupValues[1], finalUrl)
                }.firstOrNull { it != finalUrl }
            if (redirect == null || redirect == finalUrl) {
                throw SourceException("VOE did not return a video. The link may have expired or require browser verification.")
            }
            url = redirect
        }
        throw SourceException("VOE redirected too many times. Try this episode again later.")
    }

    // Adapted from AniWorld-Downloader's MIT-licensed VOE extractor.
    // The complete upstream notice is packaged in assets/upstream-license.txt.
    internal fun voeSource(html: String, pageUrl: String): String? {
        val doc = Jsoup.parse(html)
        for (script in doc.select("script[type=application/json]")) {
            val payload = runCatching { JSONTokener(script.data()).nextValue() }.getOrNull()
            val candidates = when (payload) {
                is String -> listOf(payload)
                is JSONArray -> (0 until payload.length()).mapNotNull { payload.opt(it) as? String }
                else -> emptyList()
            }
            for (candidate in candidates) {
                decodeVoe(candidate)?.let { SourceAddress.normalize(it, pageUrl) }?.let { return it }
            }
        }
        for (match in Regex("""var\s+a168c\s*=\s*'([^']+)'""").findAll(html)) {
            decodeVoe(match.groupValues[1])
                ?.let { SourceAddress.normalize(it, pageUrl) }?.let { return it }
        }
        for (match in Regex("""['"]hls['"]\s*:\s*['"]([^'"]+)['"]""").findAll(html)) {
            SourceAddress.normalize(match.groupValues[1], pageUrl)?.let { return it }
        }
        return Regex("""https?://[^\s'"<>]+?\.m3u8[^\s'"<>]*""")
            .findAll(html).firstNotNullOfOrNull {
                SourceAddress.normalize(it.value, pageUrl)
            }
    }

    private fun decodeVoe(encoded: String): String? = runCatching {
        var text = encoded.map {
            when (it) {
                in 'a'..'z' -> ('a'.code + (it.code - 'a'.code + 13) % 26).toChar()
                in 'A'..'Z' -> ('A'.code + (it.code - 'A'.code + 13) % 26).toChar()
                else -> it
            }
        }.joinToString("")
        for (junk in listOf("@$", "^^", "~@", "%?", "*~", "!!", "#&", "_")) {
            text = text.replace(junk, "")
        }
        val shifted = String(Base64.getDecoder().decode(text), Charsets.UTF_8)
            .map { (it.code - 3).toChar() }.joinToString("").reversed()
        JSONObject(String(Base64.getDecoder().decode(shifted), Charsets.UTF_8))
            .opt("source").let { it as? String }?.takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun requireHttps(url: String) {
        val uri = runCatching { URI(url) }.getOrNull()
        if (uri?.scheme != "https" || uri.host.isNullOrBlank() || uri.userInfo != null) {
            throw SourceException("The provider page returned an invalid HTTPS redirect.")
        }
    }

    internal fun fetch(
        input: String, maxBytes: Int = 2_000_000, headers: Map<String, String> = emptyMap(),
        jsonBody: String? = null,
        checkResponse: ((status: Int, mitigation: String?) -> Unit)? = null,
    ): Pair<String, String> {
        var url = input
        repeat(8) {
            requireHttps(url)
            val connection = URI(url).toURL().openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 15_000
                connection.readTimeout = 20_000
                connection.setRequestProperty("User-Agent", USER_AGENT)
                headers.forEach { (key, value) -> connection.setRequestProperty(key, value) }
                if (jsonBody != null) {
                    connection.requestMethod = "POST"
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.outputStream.use { it.write(jsonBody.toByteArray()) }
                }
                val code = connection.responseCode
                checkResponse?.invoke(code, connection.getHeaderField("cf-mitigated"))
                if (code in listOf(301, 302, 303, 307, 308)) {
                    // Never forward source sessions to a redirect destination.
                    if (headers.isNotEmpty() || jsonBody != null) throw SourceException("Unexpected catalogue redirect.")
                    val location = connection.getHeaderField("Location")
                        ?: throw SourceException("The source returned an incomplete redirect.")
                    val redirect = runCatching {
                        URI(url).resolve(location.trim()).toASCIIString()
                    }.getOrNull()
                    url = redirect?.let { SourceAddress.normalize(it, url) }
                        ?: throw SourceException("The provider page returned an invalid HTTPS redirect.")
                } else {
                    if (code !in 200..299) throw SourceException("The source returned HTTP $code. Try again later.")
                    val bytes = connection.inputStream.use { stream ->
                        val result = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (result.size() <= maxBytes) {
                            val count = stream.read(buffer)
                            if (count < 0) break
                            result.write(buffer, 0, count)
                        }
                        result.toByteArray()
                    }
                    if (bytes.size > maxBytes) throw SourceException("The source page is too large to process.")
                    return url to String(bytes, Charsets.UTF_8)
                }
            } finally {
                connection.disconnect()
            }
        }
        throw SourceException("The source redirected too many times.")
    }

    companion object {
        const val USER_AGENT = "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }
}

internal open class SourceException(message: String) : IOException(message)
