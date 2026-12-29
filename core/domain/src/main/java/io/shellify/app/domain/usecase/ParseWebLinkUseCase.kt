package io.shellify.app.domain.usecase

import io.shellify.app.domain.model.WebLinkResult

/**
 * Turns an address the user typed or pasted into a URL a web app may load.
 *
 * Only http and https pass. Everything else (`javascript:`, `file:`, `intent:`, `data:`, …) could run
 * code in the current page or reach outside the browser, so it is rejected rather than handed on.
 */
class ParseWebLinkUseCase {

    operator fun invoke(input: String): WebLinkResult {
        // Pasted text often carries invisible marks (zero-width space, RTL mark). They must not be
        // able to hide a scheme from the check below.
        val text = input.trim { it.isWhitespace() || isInvisible(it) }
        if (text.isEmpty() || text.any { it.isWhitespace() || isInvisible(it) }) return WebLinkResult.Invalid

        val scheme = explicitScheme(text)
        val url = when {
            scheme == null -> withDefaultScheme(text) ?: return WebLinkResult.Invalid
            scheme !in WEB_SCHEMES -> return WebLinkResult.UnsupportedScheme
            else -> scheme + text.substring(scheme.length)
        }
        return if (hasValidHost(url)) WebLinkResult.Valid(url) else WebLinkResult.Invalid
    }

    /** Returns the lower-cased scheme, or null for a bare address such as `example.com:8080`. */
    private fun explicitScheme(text: String): String? {
        val scheme = SCHEME.find(text)?.groupValues?.get(1) ?: return null
        val looksLikeHost = '.' in scheme || scheme.equals(LOCALHOST, ignoreCase = true)
        val isHostAndPort = looksLikeHost && PORT_PREFIX.containsMatchIn(text.substring(scheme.length))
        return if (isHostAndPort) null else scheme.lowercase()
    }

    private fun withDefaultScheme(text: String): String? {
        val host = hostOf(authorityOf(text))
        // A single word is far more likely a search term than an intranet host.
        val isAddress = '.' in host || host.startsWith('[') || host.equals(LOCALHOST, ignoreCase = true)
        if (!isAddress) return null
        // Onion services rarely offer HTTPS and Tor already encrypts the route. Same rule as the Add form.
        val scheme = if (host.endsWith(ONION_SUFFIX, ignoreCase = true)) "http" else "https"
        return "$scheme://$text"
    }

    private fun hasValidHost(url: String): Boolean {
        val rest = url.substringAfter(':')
        if (!rest.startsWith("//")) return false
        val authority = authorityOf(rest.removePrefix("//"))
        val host = hostOf(authority)
        val port = authority.substringAfterLast('@').removePrefix(host)
        val isHostValid = if (host.startsWith('[')) {
            IPV6.matches(host)
        } else {
            host.any { it.isLetterOrDigit() } && host.all { it.isLetterOrDigit() || it in HOST_PUNCTUATION }
        }
        return isHostValid && isPortValid(port)
    }

    private fun isPortValid(port: String): Boolean =
        port.isEmpty() || (port.startsWith(':') && port.drop(1).toIntOrNull() in 1..MAX_PORT)

    // Browsers treat a backslash like a slash, so it ends the authority too.
    private fun authorityOf(text: String): String = text.takeWhile { it !in "/?#\\" }

    private fun hostOf(authority: String): String {
        val hostAndPort = authority.substringAfterLast('@')
        return if (hostAndPort.startsWith('[')) {
            hostAndPort.substringBeforeLast(']') + "]"
        } else {
            hostAndPort.substringBefore(':')
        }
    }

    private fun isInvisible(char: Char): Boolean =
        char.isISOControl() || char.category == CharCategory.FORMAT

    private companion object {
        const val LOCALHOST = "localhost"
        const val ONION_SUFFIX = ".onion"
        const val HOST_PUNCTUATION = "-._"
        const val MAX_PORT = 65_535
        val WEB_SCHEMES = setOf("http", "https")
        val SCHEME = Regex("^([A-Za-z][A-Za-z0-9+.-]*):")
        val PORT_PREFIX = Regex("^:\\d{1,5}(?=[/?#]|$)")
        val IPV6 = Regex("\\[[0-9A-Fa-f:.]+]")
    }
}
