package io.github.bl1eaker.aniworld

import org.jsoup.nodes.Element
import java.util.concurrent.TimeUnit

// Only public artwork paths belong in the image cache. Exclude arbitrary queries and credentials.
private val aniListCover = Regex(
    """https://(?:s4\.)?anilist\.co/file/anilistcdn/media/anime/cover/(?:large|medium|small)/[\w-][\w.-]*""",
)
private val aniWorldCover = Regex(
    """https://(?:www\.)?aniworld\.to/(?:media/images/channel/[\w-]+|storage/cover)/[\w-][\w.-]*(?:\?format=(?:webp|jpg|png))?""",
)
internal val aniWorldTitle = Regex("""https://aniworld\.to/anime/stream/[a-zA-Z0-9-]+""")

internal fun aniListPoster(url: String) = url.takeIf(aniListCover::matches)

private fun publicCover(raw: String): String? {
    val url = if (raw.startsWith('/')) "https://aniworld.to$raw" else raw
    return url.takeIf(aniWorldCover::matches)
}

internal fun aniWorldPoster(container: Element): String? {
    if (container.childrenSize() == 0) return null
    // Prefer the small WebP variant over the desktop image or an AVIF unsupported on older phones.
    val webp = container.selectFirst("source[type=image/webp]")
    for (attribute in listOf("data-srcset", "srcset")) {
        webp?.attr(attribute)?.split(',')?.firstNotNullOfOrNull {
            publicCover(it.trim().substringBefore(' '))
        }?.let { return it }
    }
    val image = container.selectFirst("img") ?: return null
    return publicCover(image.attr("data-src")) ?: publicCover(image.attr("src"))
}

internal fun titlePoster(page: Element): String? =
    page.selectFirst(".series-hero__poster, .seriesCoverBox")?.let(::aniWorldPoster)

// This record points to a cover. The image bytes have their own HTTP freshness rules.
internal fun cachedPoster(record: String, now: Long): String? {
    val saved = record.substringBefore('\n').toLongOrNull() ?: return null
    if (saved > now || saved < now - TimeUnit.DAYS.toMillis(30)) return null
    return publicCover(record.substringAfter('\n'))
}
