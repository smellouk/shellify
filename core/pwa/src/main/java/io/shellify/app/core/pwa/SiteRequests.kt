package io.shellify.app.core.pwa

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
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
 * route without leaving the device.
 */
internal fun OkHttpClient.on(route: SiteRoute): OkHttpClient = when (route) {
    SiteRoute.Direct -> withoutOnions()
    is SiteRoute.Tor -> newBuilder()
        .proxy(route.proxy)
        .connectTimeout(TOR_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(TOR_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()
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
