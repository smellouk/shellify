package io.shellify.app.core.download

import java.io.IOException
import java.io.OutputStream
import java.util.Base64

/** The file is in the URL itself: `data:[mime][;base64],payload`. */
internal class DataUrlContent(private val url: String) : DownloadContent {

    override suspend fun writeTo(out: OutputStream) {
        val comma = url.indexOf(',')
        if (comma < 0) throw IOException("Malformed data URL")
        val isBase64 = url.substring(0, comma).endsWith(";base64", ignoreCase = true)
        val payload = percentDecode(url.substring(comma + 1))
        out.write(if (isBase64) decodeBase64(payload) else payload)
    }

    private fun decodeBase64(payload: ByteArray): ByteArray = try {
        Base64.getMimeDecoder().decode(payload)
    } catch (e: IllegalArgumentException) {
        throw IOException("Malformed base64 in data URL", e)
    }
}
