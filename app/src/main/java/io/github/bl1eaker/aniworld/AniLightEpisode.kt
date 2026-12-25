package io.github.bl1eaker.aniworld

/** Internal queue key. The fragment identifies an episode locally and never reaches the server. */
internal class AniLightEpisode(val slug: String, val number: Int) {
    init {
        require(slugPattern.matches(slug) && number in 1..99999) { "Invalid AniLight episode." }
    }

    val address get() = "$PREFIX$slug#episode-$number"

    fun fileName(title: String?) =
        "${safeSeriesName(title, slug)}-E${number.toString().padStart(2, '0')}.mp4"

    // AniLight catalogues releases separately. Don't invent a season number for a release.
    fun folder(title: String?) = "AniWorld/${safeSeriesName(title, slug)}/AniLight"

    companion object {
        const val PREFIX = "https://anilight.live/anime/"
        val slugPattern = Regex("[a-zA-Z0-9][a-zA-Z0-9_-]{0,199}")

        fun titleSlug(url: String): String {
            val slug = url.removePrefix(PREFIX)
            require(url.startsWith(PREFIX) && slugPattern.matches(slug)) { "Invalid AniLight title." }
            return slug
        }

        fun parse(address: String): AniLightEpisode {
            val slug = titleSlug(address.substringBefore('#'))
            val number = address.substringAfter("#episode-", "").toIntOrNull()
                ?: throw IllegalArgumentException("Invalid AniLight episode.")
            return AniLightEpisode(slug, number).also {
                require(it.address == address) { "Invalid AniLight episode." }
            }
        }
    }
}
