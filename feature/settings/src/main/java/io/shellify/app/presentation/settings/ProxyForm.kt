package io.shellify.app.presentation.settings

import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.ProxyType

/** What is typed into the proxy dialog. It becomes the proxy of the app only once it is saved without an error. */
data class ProxyForm(
    val type: ProxyType = ProxyType.SOCKS5,
    val host: String = "",
    val port: String = "",
    val username: String = "",
    val password: String = "",
    /** Errors are named from the first attempt to save on, not while the form is still being filled in. */
    val showErrors: Boolean = false,
) {
    constructor(proxy: CustomProxy) : this(
        type = proxy.type,
        host = proxy.host,
        port = proxy.port.toString(),
        username = proxy.username.orEmpty(),
        password = proxy.password.orEmpty(),
    )

    enum class UsernameError { MISSING, COLON }

    private val portNumber = port.trim().toIntOrNull()?.takeIf { it in CustomProxy.PORTS }

    /** GeckoView cannot log in to a SOCKS5 proxy, so a login is neither asked for nor stored. */
    val hasLogin: Boolean get() = type == ProxyType.HTTP
    val isHostValid: Boolean get() = CustomProxy.normalizeHost(host) != null
    val isPortValid: Boolean get() = portNumber != null
    val usernameError: UsernameError?
        get() = when {
            !hasLogin -> null
            // Basic authentication separates name and password with it.
            ':' in username -> UsernameError.COLON
            username.isEmpty() && password.isNotEmpty() -> UsernameError.MISSING
            else -> null
        }

    /** Null while something is missing or wrong. */
    fun toProxy(): CustomProxy? {
        val validHost = CustomProxy.normalizeHost(host) ?: return null
        val validPort = portNumber ?: return null
        if (usernameError != null) return null
        val isLoginSet = hasLogin && username.isNotEmpty()
        return CustomProxy(type, validHost, validPort, username.takeIf { isLoginSet }, password.takeIf { isLoginSet })
    }

    override fun toString(): String = "ProxyForm(type=$type)"
}
