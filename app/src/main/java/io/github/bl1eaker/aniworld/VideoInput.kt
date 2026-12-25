package io.github.bl1eaker.aniworld

import java.net.URI

internal fun safeSeriesName(seriesTitle: String?, slug: String): String {
    val title = seriesTitle.orEmpty()
        .replace(Regex("""[\p{Cc}\\/:*?"<>|]+"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim { it.isWhitespace() || it == '.' }
        .ifEmpty {
            slug.split('-').filter { it.isNotEmpty() }.joinToString(" ") {
                it.replaceFirstChar(Char::uppercaseChar)
            }.ifEmpty { "Untitled" }
        }
    val bytes = title.take(201).toByteArray()
    return bytes.decodeToString(endIndex = minOf(bytes.size, 200))
        .removeSuffix("\uFFFD").trimEnd()
}

data class VideoInput(val url: URI, val episode: Boolean) {
    private fun seriesName(seriesTitle: String?) =
        safeSeriesName(seriesTitle, url.path.trimEnd('/').split('/').takeLast(3).first())

    /** Path below the public Movies directory. */
    fun episodeFolder(seriesTitle: String?): String {
        require(episode)
        val season = url.path.trimEnd('/').split('/').takeLast(2).first()
        val group = if (season == "filme") "Filme"
            else "Staffel ${season.substringAfter('-').padStart(2, '0')}"
        return "AniWorld/${seriesName(seriesTitle)}/$group"
    }

    fun episodeFileName(seriesTitle: String?): String {
        require(episode)
        val (_, season, item) = url.path.trimEnd('/').split('/').takeLast(3)
        val number = item.substringAfter('-').padStart(2, '0')
        val code = if (season == "filme") "Movie$number"
            else "S${season.substringAfter('-').padStart(2, '0')}E$number"
        // Leave space for the episode code, extension and Android's duplicate suffix.
        return "${seriesName(seriesTitle)}-$code.mp4"
    }

    companion object {
        fun parse(input: String): VideoInput {
            val uri = try {
                URI(input.trim())
            } catch (_: Exception) {
                throw IllegalArgumentException("Enter an AniWorld episode link or a direct HTTPS MP4 link.")
            }
            require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() &&
                uri.rawUserInfo == null && uri.port in listOf(-1, 443)) {
                "Enter an HTTPS link without login details or a custom port."
            }
            val host = uri.host.lowercase()
            if (host == "aniworld.to" || host == "www.aniworld.to") {
                val path = uri.path
                require(Regex("/anime/(stream/)?[a-zA-Z0-9-]+/(staffel-\\d+/episode-\\d+|filme/film-\\d+)/?").matches(path)) {
                    "Paste the link to an individual AniWorld episode or movie."
                }
                val canonical = if (path.startsWith("/anime/stream/")) path
                    else path.replaceFirst("/anime/", "/anime/stream/")
                return VideoInput(URI("https", "aniworld.to", canonical, null, null), true)
            }
            require(uri.path.orEmpty().endsWith(".mp4", true)) {
                "Enter an AniWorld episode link or a direct HTTPS MP4 link."
            }
            return VideoInput(URI(uri.toASCIIString().substringBefore('#')), false)
        }
    }
}
