package io.github.bl1eaker.aniworld

import java.net.URI

internal const val ANILIGHT_HOME = "https://anilight.live/"

internal class AniLightChallenge : SourceException("AniLight requires browser verification.")

// Only AniLight API requests use this check. AniList search and other sources stay independent.
internal fun checkAniLightResponse(status: Int, mitigation: String?) {
    if (mitigation.equals("challenge", ignoreCase = true)) throw AniLightChallenge()
    if (status == 403) throw SourceException("AniLight denied access (HTTP 403). Try again later or use AniWorld.")
}

internal fun BrowseState.browseFailure(error: Exception): BrowseState {
    val challenge = source == CatalogueSource.ANILIGHT && title != null && error is AniLightChallenge
    return copy(
        busy = false,
        message = if (challenge) "" else error.userMessage(),
        verificationPage = if (challenge) {
            // Before release lookup succeeds, the title still points to AniList.
            season?.url?.takeIf(::isAniLightRelease) ?: ANILIGHT_HOME
        } else null,
    )
}

internal fun isAniLightRelease(url: String) =
    url.startsWith(AniLightEpisode.PREFIX) &&
        AniLightEpisode.slugPattern.matches(url.removePrefix(AniLightEpisode.PREFIX))

// Keep navigation on the exact HTTPS origin, including redirects and links opened by scripts.
internal fun isAniLightNavigation(url: String): Boolean {
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    return uri.scheme == "https" && uri.host == "anilight.live" &&
        uri.rawUserInfo == null && uri.port in listOf(-1, 443)
}
