package io.shellify.app.core.download

import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.MalformedURLException
import java.net.URL

private const val MAX_REDIRECTS = 10
private const val CONNECT_TIMEOUT_MS = 30_000
private const val READ_TIMEOUT_MS = 60_000
private const val HTTP_OK_FIRST = 200
private const val HTTP_OK_LAST = 299
private const val HTTP_TEMPORARY_REDIRECT = 307
private const val HTTP_PERMANENT_REDIRECT = 308
private val REDIRECTS = setOf(
    HttpURLConnection.HTTP_MOVED_PERM,
    HttpURLConnection.HTTP_MOVED_TEMP,
    HttpURLConnection.HTTP_SEE_OTHER,
    HTTP_TEMPORARY_REDIRECT,
    HTTP_PERMANENT_REDIRECT,
)
private val HTML_MIME_TYPES = setOf("text/html", "application/xhtml+xml")

/** The cookies of one web app's isolated profile. */
interface DownloadCookies {
    fun cookiesFor(url: String): String?
    fun store(url: String, setCookie: String)
}

/**
 * Fetches a file again for System WebView, which reports downloads without giving access to the
 * response. Must not be used for Tor apps.
 *
 * Redirects are followed by hand: HttpURLConnection would send the first site's Cookie header to
 * every other site on the way.
 */
internal class HttpContent(
    private val url: String,
    private val userAgent: String?,
    private val pageUrl: String?,
    private val expectedMimeType: String?,
    private val cookies: DownloadCookies,
    private val isBlocked: (String) -> Boolean = { false },
) : DownloadContent {

    // Set on the thread that downloads and only read there, while bytes arrive.
    override var expectedSize: Long? = null
        private set

    override suspend fun writeTo(out: OutputStream) {
        var target = url
        repeat(MAX_REDIRECTS + 1) {
            val connection = connect(target)
            try {
                val status = connection.responseCode
                storeCookies(connection, target)
                if (status !in REDIRECTS) {
                    save(connection, status, out)
                    return
                }
                val location = connection.getHeaderField("Location") ?: throw IOException("Redirect without a target")
                target = resolveRedirect(target, location)
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }

    private fun connect(target: String): HttpURLConnection {
        if (!isHttpUrl(target)) throw IOException("Unsupported download address")
        if (isBlocked(target)) throw IOException("Plain HTTP is not allowed for this app")
        val connection = URL(target).openConnection() as HttpURLConnection
        return connection.apply {
            instanceFollowRedirects = false
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            // Otherwise the length check below would compare compressed and uncompressed sizes.
            setRequestProperty("Accept-Encoding", "identity")
            setRequestProperty("Accept", "*/*")
            userAgent?.takeIf { it.isNotBlank() }?.let { setRequestProperty("User-Agent", it) }
            refererFor(pageUrl, target)?.let { setRequestProperty("Referer", it) }
            cookies.cookiesFor(target)?.takeIf { it.isNotBlank() }?.let { setRequestProperty("Cookie", it) }
        }
    }

    private fun storeCookies(connection: HttpURLConnection, target: String) {
        connection.headerFields
            .filterKeys { it.equals("Set-Cookie", ignoreCase = true) }
            .values.flatten()
            .forEach { cookies.store(target, it) }
    }

    private suspend fun save(connection: HttpURLConnection, status: Int, out: OutputStream) {
        if (status !in HTTP_OK_FIRST..HTTP_OK_LAST) throw IOException("HTTP $status")
        // An expired session answers with a login page. Saving that under the file's name would
        // look like a successful download.
        val expected = bareMimeType(expectedMimeType)
        val actual = bareMimeType(connection.contentType)
        if (expected != null && expected !in HTML_MIME_TYPES && actual in HTML_MIME_TYPES) {
            throw IOException("Got a web page instead of the file")
        }
        val expectedLength = connection.contentLengthLong
        expectedSize = expectedLength.takeIf { it > 0 }
        val written = connection.inputStream.use { copyAll(it, out) }
        if (expectedLength > written) throw IOException("Connection lost after $written of $expectedLength bytes")
    }
}

internal fun resolveRedirect(from: String, location: String): String =
    try {
        URL(URL(from), location).toString()
    } catch (e: MalformedURLException) {
        throw IOException("Bad redirect target", e)
    }

/** The browsers' default policy, strict-origin-when-cross-origin. */
internal fun refererFor(pageUrl: String?, target: String): String? {
    if (pageUrl == null || !isHttpUrl(pageUrl)) return null
    val page = runCatching { URL(pageUrl) }.getOrNull() ?: return null
    val destination = runCatching { URL(target) }.getOrNull() ?: return null
    val isDowngrade = page.protocol == "https" && destination.protocol != "https"
    if (isDowngrade) return null
    val origin = page.protocol + "://" + page.host + if (page.port == -1) "" else ":${page.port}"
    val isSameOrigin = page.protocol == destination.protocol && page.host.equals(destination.host, ignoreCase = true) &&
        effectivePort(page) == effectivePort(destination)
    return if (isSameOrigin) origin + page.file.ifEmpty { "/" } else "$origin/"
}

private fun effectivePort(url: URL): Int = if (url.port == -1) url.defaultPort else url.port
