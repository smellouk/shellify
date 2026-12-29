package io.shellify.app.core.pwa

import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.UnknownHostException

/** An onion address only exists inside Tor. Anyone else who sees it only learns that this device is interested in it. */
internal fun isOnionHost(host: String): Boolean = host.trimEnd('.').endsWith(".onion", ignoreCase = true)

/** For anything that [okhttp3.HttpUrl] rejects this is false, and such an address cannot be requested either. */
internal fun isOnionUrl(url: String): Boolean = url.toHttpUrlOrNull()?.let { isOnionHost(it.host) } == true

/**
 * This client without any contact for onion addresses, neither with a name server nor with a proxy of the
 * network. It is not an interceptor because those do not run before every redirect connects.
 */
internal fun OkHttpClient.withoutOnions(): OkHttpClient = newBuilder()
    .dns(OnionBlockingDns(dns))
    .proxySelector(OnionBlockingProxySelector(proxySelector))
    .build()

// Both are data classes because OkHttp only reuses a connection if these are equal.
private data class OnionBlockingDns(private val dns: Dns) : Dns {
    override fun lookup(hostname: String): List<InetAddress> =
        if (isOnionHost(hostname)) throw UnknownHostException(hostname) else dns.lookup(hostname)
}

/** An HTTP proxy resolves names itself, so [OnionBlockingDns] would not be asked. */
private data class OnionBlockingProxySelector(private val selector: ProxySelector) : ProxySelector() {
    override fun select(uri: URI): List<Proxy> =
        if (isOnionUrl(uri.toString())) listOf(Proxy.NO_PROXY) else selector.select(uri)

    override fun connectFailed(uri: URI, address: SocketAddress, failure: IOException) =
        selector.connectFailed(uri, address, failure)
}
