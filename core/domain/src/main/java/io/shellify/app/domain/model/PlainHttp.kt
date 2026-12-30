package io.shellify.app.domain.model

private const val HTTP_SCHEME = "http:"
private const val ONION_SUFFIX = ".onion"
private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1", "10.0.2.2")
private val HOST_NAME = Regex("[A-Za-z0-9._-]+")

/**
 * Whether [url] must not be requested because it would go out unencrypted. Android can only allow or forbid
 * plain HTTP for all of Shellify, so every request of an app has to be checked with this instead.
 *
 * This device and the emulator's host never put the request on a network, and Tor encrypts the way to an
 * onion service, so those are always allowed. An address whose host is not clear counts as blocked.
 */
fun isPlainHttpBlocked(url: String, allowHttp: Boolean): Boolean {
    val address = url.trim()
    if (allowHttp || !address.startsWith(HTTP_SCHEME, ignoreCase = true)) return false
    val host = hostOf(address.drop(HTTP_SCHEME.length)) ?: return true
    val isLocal = LOCAL_HOSTS.any { host == it || host.endsWith(".$it") }
    return !isLocal && !host.endsWith(ONION_SUFFIX)
}

// Not java.net.URI: it finds no host in a name with an underscore, which onion services can have. A backslash
// or an escaped character is read differently by each parser, so such a host does not count as known.
private fun hostOf(address: String): String? {
    if (!address.startsWith("//")) return null
    val authority = address.drop(2).takeWhile { it !in "/?#" }
    if ('\\' in authority) return null
    val host = authority.substringAfterLast('@').substringBefore(':')
    return host.takeIf(HOST_NAME::matches)?.trimEnd('.')?.lowercase()
}
