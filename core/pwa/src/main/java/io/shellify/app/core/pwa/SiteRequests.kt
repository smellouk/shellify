package io.shellify.app.core.pwa

import io.shellify.app.domain.model.isPlainHttpBlocked
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

// A circuit adds several relays to every round trip.
private const val TOR_TIMEOUT_SECONDS = 30L

/**
 * This client on [route]. The proxy also applies to redirects. OkHttp hands host names to a SOCKS proxy
 * unresolved, and has no direct fallback for a proxy that was set explicitly. Onion addresses fail on the direct
 * route without leaving the device, and so does plain HTTP unless [allowHttp].
 */
internal fun OkHttpClient.on(route: SiteRoute, allowHttp: Boolean): OkHttpClient {
    val routed = when (route) {
        SiteRoute.Direct -> withoutOnions()
        is SiteRoute.Tor -> newBuilder()
            .proxy(route.proxy)
            .connectTimeout(TOR_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TOR_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }
    return if (allowHttp) routed else routed.withoutPlainHttp()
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
