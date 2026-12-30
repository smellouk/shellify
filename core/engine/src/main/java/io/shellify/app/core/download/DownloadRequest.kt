package io.shellify.app.core.download

import java.io.IOException
import java.io.OutputStream

/** Where the bytes of a download come from. Implementations never fall back to another network path. */
interface DownloadContent {
    /** Size of the whole file in bytes, or null while it is not known. Can become known during [writeTo]. */
    val expectedSize: Long? get() = null

    /** Copies the whole file to [out]. Throws [IOException] if it is incomplete or refused. */
    @Throws(IOException::class)
    suspend fun writeTo(out: OutputStream)

    /** Frees the source when the download will not happen. */
    fun discard() = Unit
}

/** A download a page asked for, independent of the engine. [fileName] is already safe to use as a file name. */
class DownloadRequest(
    val fileName: String,
    val mimeType: String?,
    val content: DownloadContent,
) {
    fun discard() = content.discard()
}
