package io.shellify.app.domain.model

import java.net.IDN

enum class ProxyType { SOCKS5, HTTP }

/**
 * The proxy one app reaches the internet through.
 *
 * An address that is not [isValid], for example from a damaged row, still counts as a proxy: such an app must be
 * refused, because without its proxy it would show the user's own address.
 */
data class CustomProxy(
    val type: ProxyType,
    val host: String,
    val port: Int,
    val username: String? = null,
    val password: String? = null,
) {
    val isValid: Boolean get() = port in PORTS && host.isNotEmpty() && host == normalizeHost(host)

    /** Null for SOCKS5: GeckoView has no way to log in to such a proxy. */
    val login: ProxyLogin?
        get() = username?.takeIf { type == ProxyType.HTTP && it.isNotEmpty() }?.let { ProxyLogin(it, password.orEmpty()) }

    /** `host:port`, with an IPv6 address in brackets. */
    val address: String get() = if (':' in host) "[$host]:$port" else "$host:$port"

    /** Never names the login, because objects end up in logs and crash reports. */
    override fun toString(): String = "CustomProxy(type=$type, address=$address, hasLogin=${login != null})"

    companion object {
        val PORTS = 1..65_535
        private const val MAX_HOST = 253
        private const val IPV6_GROUPS = 8
        private val HOST_NAME = Regex("[A-Za-z0-9_-]+(\\.[A-Za-z0-9_-]+)*")
        private val NUMERIC = Regex("[0-9.]+")
        private val IPV4 = Regex("((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(?!$)|$)){4}")
        private val IPV6_GROUP = Regex("[0-9A-Fa-f]{1,4}")

        /** Returns [raw] as the plain host name or IP address the engines expect, or null if it is neither. */
        fun normalizeHost(raw: String): String? {
            val text = raw.trim()
            if (':' in text) return text.removeSurrounding("[", "]").lowercase().takeIf(::isIpv6)
            val ascii = runCatching { IDN.toASCII(text) }.getOrNull()?.lowercase() ?: return null
            return ascii.takeIf {
                it.length <= MAX_HOST && it.matches(HOST_NAME) && (!it.matches(NUMERIC) || it.matches(IPV4))
            }
        }

        private fun isIpv6(text: String): Boolean {
            val halves = text.split("::")
            val groups = halves.flatMap { half -> if (half.isEmpty()) emptyList() else half.split(':') }
            val isComplete = if (halves.size == 1) groups.size == IPV6_GROUPS else groups.size < IPV6_GROUPS
            return halves.size <= 2 && isComplete && groups.all { it.matches(IPV6_GROUP) }
        }
    }
}

data class ProxyLogin(val username: String, val password: String) {
    override fun toString(): String = "ProxyLogin"
}
