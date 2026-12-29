package io.shellify.app.core.download

import android.webkit.MimeTypeMap
import org.mozilla.geckoview.WebResponse

private const val READ_TIMEOUT_MS = 60_000L

/** GeckoView already holds the response, including for blob: and data: URLs, so nothing is requested again. */
internal fun WebResponse.toDownloadRequest(): DownloadRequest {
    setReadTimeoutMillis(READ_TIMEOUT_MS)
    val mimeType = headers["Content-Type"]
    // Gecko decompresses the body, which makes the announced length meaningless.
    val length = if (headers["Content-Encoding"] == null) headers["Content-Length"]?.toLongOrNull() else null
    val name = downloadFileName(uri, headers["Content-Disposition"], suggestedName = null, mimeType = mimeType) {
        MimeTypeMap.getSingleton().getExtensionFromMimeType(it)
    }
    return DownloadRequest(name, bareMimeType(mimeType), StreamContent(body, statusCode, length ?: -1L))
}
