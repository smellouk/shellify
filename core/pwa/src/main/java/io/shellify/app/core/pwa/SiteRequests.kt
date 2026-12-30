package io.shellify.app.core.pwa

import io.shellify.app.domain.model.CustomProxy
import io.shellify.app.domain.model.ProxyLogin
import io.shellify.app.domain.model.ProxyType
import io.shellify.app.domain.model.isPlainHttpBlocked
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Authenticator
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Credentials
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

// A proxy adds a detour to every round trip, and a Tor circuit several.
private const val PROXY_TIMEOUT_SECONDS = 30L

/**
 * This client on [route]. The proxy also applies to redirects. OkHttp hands host names to a SOCKS proxy
 * unresolved, and has no direct fallback for a proxy that was set explicitly. Onion addresses fail on the direct
 * route without leaving the device, and so does plain HTTP unless [allowHttp].
 */
internal fun OkHttpClient.on(route: SiteRoute, allowHttp: Boolean): OkHttpClient {
    val routed = when (route) {
        SiteRoute.Direct -> withoutOnions()
        is SiteRoute.Tor -> through(route.proxy)
        is SiteRoute.Custom -> through(route.proxy)
    }
    return if (allowHttp) routed else routed.withoutPlainHttp()
}

private fun OkHttpClient.through(proxy: Proxy, login: ProxyLogin? = null): OkHttpClient = newBuilder()
    .proxy(proxy)
    .proxyAuthenticator(if (login == null) Authenticator.NONE else ProxyLoginAuthenticator(login))
    .connectTimeout(PROXY_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    .readTimeout(PROXY_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    .build()

private fun OkHttpClient.through(proxy: CustomProxy): OkHttpClient {
    // A damaged address must not turn into a direct request.
    if (!proxy.isValid) return newBuilder().addInterceptor { throw IOException("The proxy of the app is not usable") }.build()
    val type = if (proxy.type == ProxyType.SOCKS5) Proxy.Type.SOCKS else Proxy.Type.HTTP
    return through(Proxy(type, InetSocketAddress.createUnresolved(proxy.host, proxy.port)), proxy.login)
}

/** Logs in to an HTTP proxy, once per request. */
internal class ProxyLoginAuthenticator(private val login: ProxyLogin) : Authenticator {
    override fun authenticate(route: Route?, response: Response): Request? {
        val request = response.request
        // Inside the tunnel to an https site only that site can answer, and it must not get the login.
        val isFromSite = request.isHttps && request.method != "CONNECT"
        if (isFromSite || request.header(HEADER) != null) return null
        return request.newBuilder().header(HEADER, Credentials.basic(login.username, login.password, Charsets.UTF_8)).build()
    }

    private companion object {
        const val HEADER = "Proxy-Authorization"
    }
}

// Once before the first connection, and once per redirect, which only a network interceptor sees. That one
// runs after connecting, but before anything is sent.
private fun OkHttpClient.withoutPlainHttp(): OkHttpClient {
    val guard = Interceptor { chain ->
        val request = chain.request()
        if (isPlainHttpBlocked(request.url.toString(), allowHttp = false)) throw IOException("Plain HTTP is not allowed")
        chain.proceed(request)
    }
    return newBuilder().addInterceptor(guard).addNetworkInterceptor(guard).build()
}

/**
 * Loads [url] and returns what [read] makes of the response, or null if anything fails. Cancelling the
 * coroutine also ends the request, so none goes on by a route that is no longer wanted.
 */
internal suspend fun <T : Any> OkHttpClient.load(url: String, userAgent: String? = null, read: (Response) -> T?): T? {
    val request = runCatching {
        Request.Builder().url(url).apply { userAgent?.let { header("User-Agent", it) } }.build()
    }.getOrNull() ?: return null
    return suspendCancellableCoroutine { continuation ->
        val call = newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resume(null)

            override fun onResponse(call: Call, response: Response) =
                continuation.resume(runCatching { response.use(read) }.getOrNull())
        })
    }
}
