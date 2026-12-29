package io.shellify.app.core.adblock

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Hosts to block. A rule names one host; with a leading `*.` it names a domain and everything below it.
 * The latter is only for domains that serve nothing but ads or tracking: many companies in the lists
 * also run ordinary sites on theirs, which people may use as an app.
 */
internal class HostRules {
    private val hosts = CopyOnWriteArraySet<String>()
    private val domains = CopyOnWriteArraySet<String>()

    fun add(rules: Collection<String>) {
        val (wide, exact) = rules.map { it.lowercase() }.partition { it.startsWith(DOMAIN_PREFIX) }
        domains.addAll(wide.map { it.removePrefix(DOMAIN_PREFIX) })
        hosts.addAll(exact.map { it.removePrefix("www.") })
    }

    operator fun contains(host: String): Boolean =
        host in hosts || generateSequence(host) { it.substringAfter('.', "").ifEmpty { null } }.any { it in domains }

    private companion object {
        const val DOMAIN_PREFIX = "*."
    }
}

/** Hosts, and pieces of text that a blocked address contains. Safe to read while rules are added. */
class AdBlockRules(filters: List<String> = emptyList()) {
    internal val hosts = HostRules()
    internal val patterns = CopyOnWriteArrayList<String>()

    init {
        addFilters(filters)
    }

    /** Accepts `example.com`, `||example.com^` (with subdomains, as in other ad blockers) and `/some/path`. */
    fun addFilters(filters: List<String>) {
        filters.map { it.trim().substringBefore('$') }.forEach { filter ->
            val rule = filter.removePrefix(DOMAIN_ANCHOR).removeSuffix("^")
            when {
                rule.isEmpty() -> Unit
                rule.contains('/') -> patterns += rule
                filter.startsWith(DOMAIN_ANCHOR) -> hosts.add(listOf("*." + rule.removePrefix("www.")))
                else -> hosts.add(listOf(rule))
            }
        }
    }

    fun matches(url: String): Boolean {
        val host = hostOf(url) ?: return false
        return host in hosts || patterns.any { url.contains(it, ignoreCase = true) }
    }

    private companion object {
        const val DOMAIN_ANCHOR = "||"
    }
}

/** Without port and leading `www.`, or null if [url] has no scheme. */
internal fun hostOf(url: String): String? {
    val start = url.indexOf("://").takeIf { it >= 0 }?.plus("://".length) ?: return null
    val end = url.indexOfAny(charArrayOf('/', '?', '#'), start).takeIf { it >= 0 } ?: url.length
    return url.substring(start, end).substringAfterLast('@').substringBefore(':').lowercase().removePrefix("www.")
}
