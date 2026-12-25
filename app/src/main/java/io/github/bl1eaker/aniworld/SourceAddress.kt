package io.github.bl1eaker.aniworld

import org.jsoup.parser.Parser
import java.net.URI
import java.util.Base64

/** Converts provider string values to HTTPS without changing signed query parameters. */
internal object SourceAddress {
    fun normalize(value: String, pageUrl: String): String? {
        if (value.length > 65_536) return null
        val cleaned = unescape(value)
        absoluteHttps(cleaned, pageUrl)?.let { return it }
        // Some player configurations store the HLS address as Base64.
        val compact = cleaned.filterNot { it.isWhitespace() }
        for (decoder in listOf(Base64.getDecoder(), Base64.getUrlDecoder())) {
            val decoded = runCatching {
                String(decoder.decode(compact), Charsets.UTF_8)
            }.getOrNull() ?: continue
            absoluteHttps(unescape(decoded), pageUrl)?.let { return it }
        }
        return null
    }

    private fun unescape(value: String): String {
        val unicode = Regex("""\\(?:u([0-9a-fA-F]{4})|x([0-9a-fA-F]{2}))""")
            .replace(value.trim()) { match ->
                val hex = match.groupValues[1].ifEmpty { match.groupValues[2] }
                hex.toInt(16).toChar().toString()
            }
        return Parser.unescapeEntities(unicode.replace("\\/", "/"), false).trim()
    }

    private fun absoluteHttps(value: String, pageUrl: String): String? {
        val address = when {
            value.startsWith("//") -> "https:$value"
            value.startsWith("/") || value.startsWith("./") || value.startsWith("../") ->
                runCatching { URI(pageUrl).resolve(value).toString() }.getOrNull() ?: return null
            else -> value
        }
        val uri = runCatching { URI(address) }.getOrNull() ?: return null
        if (!(uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) ||
            uri.host.isNullOrBlank() || uri.rawUserInfo != null ||
            uri.port !in listOf(-1, 443) || uri.rawFragment != null
        ) return null
        // Attempt the provider's HTTPS endpoint even when it advertises HTTP.
        // Keep the raw path/query intact, including percent escapes and '+' characters.
        return "https" + address.substring(address.indexOf(':'))
    }
}
