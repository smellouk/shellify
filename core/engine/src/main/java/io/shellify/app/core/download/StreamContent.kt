package io.shellify.app.core.download

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private const val BUFFER_SIZE = 64 * 1024
private const val HTTP_OK_FIRST = 200
private const val HTTP_OK_LAST = 299

/**
 * A response body the engine already received. GeckoView downloads use only this, so they keep the
 * session's cookies and proxy; for Tor apps nothing is ever fetched outside the Tor circuit.
 * [statusCode] is 0 for responses without HTTP, such as blob: and data: URLs.
 */
internal class StreamContent(
    private val body: InputStream?,
    private val statusCode: Int,
    private val expectedLength: Long = -1L,
) : DownloadContent {

    override val expectedSize: Long? = expectedLength.takeIf { it > 0 }

    override suspend fun writeTo(out: OutputStream) {
        val stream = body ?: throw IOException("The engine gave no response body")
        stream.use {
            if (statusCode != 0 && statusCode !in HTTP_OK_FIRST..HTTP_OK_LAST) throw IOException("HTTP $statusCode")
            val written = copyAll(it, out)
            if (expectedLength > written) throw IOException("Connection lost after $written of $expectedLength bytes")
        }
    }

    override fun discard() {
        runCatching { body?.close() }
    }
}

/** Like InputStream.copyTo, but stops when the coroutine is cancelled. */
internal suspend fun copyAll(input: InputStream, out: OutputStream): Long {
    val buffer = ByteArray(BUFFER_SIZE)
    var total = 0L
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = input.read(buffer)
        if (count < 0) return total
        out.write(buffer, 0, count)
        total += count
    }
}
