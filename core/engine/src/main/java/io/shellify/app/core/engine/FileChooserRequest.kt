package io.shellify.app.core.engine

import android.net.Uri
import android.webkit.MimeTypeMap
import java.util.concurrent.atomic.AtomicBoolean

internal const val MIME_ANY = "*/*"

/**
 * A page asked for files (`<input type="file">`). The host shows a picker and answers with
 * [resolve] or [cancel].
 *
 * Both engines freeze the page's file input until they get an answer and reject a second one, so
 * only the first answer is forwarded; later ones are ignored.
 */
class FileChooserRequest(
    val mimeTypes: List<String>,
    val isMultiple: Boolean,
    private val onResult: (List<Uri>) -> Unit,
) {
    private val isResolved = AtomicBoolean(false)

    fun resolve(uris: List<Uri>) {
        if (isResolved.compareAndSet(false, true)) onResult(if (isMultiple) uris else uris.take(1))
    }

    fun cancel() = resolve(emptyList())
}

/**
 * Converts the tokens of an HTML `accept` attribute (MIME types and/or `.ext`) to MIME types.
 * An extension Android does not know widens the filter to everything: a too narrow filter would
 * hide the very file the page is asking for.
 */
internal fun acceptToMimeTypes(
    accept: List<String>,
    mimeForExtension: (String) -> String? = { MimeTypeMap.getSingleton().getMimeTypeFromExtension(it) },
): List<String> {
    val types = accept
        .flatMap { it.split(',') }
        .map { it.trim().lowercase() }
        .filter { it.isNotEmpty() }
        .map { token ->
            when {
                token.startsWith(".") -> mimeForExtension(token.drop(1)) ?: MIME_ANY
                '/' in token -> token
                else -> MIME_ANY
            }
        }
        .distinct()
    return if (types.isEmpty() || MIME_ANY in types) listOf(MIME_ANY) else types
}
