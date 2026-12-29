package io.shellify.app.core.download

import java.io.ByteArrayOutputStream
import java.net.URI

private const val FALLBACK_NAME = "download"
private const val MAX_NAME_BYTES = 180
private const val MAX_EXTENSION_LENGTH = 16
private const val HEX_RADIX = 16
private const val GENERIC_MIME_TYPE = "application/octet-stream"

private val EXTENDED_NAME = Regex("""filename\*\s*=\s*([^']*)'[^']*'([^;\s]+)""", RegexOption.IGNORE_CASE)
private val QUOTED_NAME = Regex("""filename\s*=\s*"((?:\\.|[^"\\])*)"""", RegexOption.IGNORE_CASE)
private val PLAIN_NAME = Regex("""filename\s*=\s*([^;"]+)""", RegexOption.IGNORE_CASE)

// Path separators, characters Android storage rejects, and controls. The last two groups are
// invisible or direction-changing characters, which can make "exe.pdf" out of "fdp.exe".
private val UNSAFE_CHARACTERS = Regex("""[/\\:*?"<>|\p{Cntrl}\u200B-\u200F\u202A-\u202E\u2060-\u2069\uFEFF]""")

/**
 * Picks the file name of a download, in browser order: the server's Content-Disposition, then
 * [suggestedName] (`<a download="…">`), then the last part of the URL. The result has no path and
 * always has an extension when [extensionForMime] knows one.
 */
internal fun downloadFileName(
    url: String,
    contentDisposition: String?,
    suggestedName: String?,
    mimeType: String?,
    extensionForMime: (String) -> String?,
): String {
    val raw = contentDisposition?.let(::nameFromContentDisposition)
        ?: suggestedName?.takeIf { it.isNotBlank() }
        ?: nameFromUrl(url)
        ?: FALLBACK_NAME
    val name = sanitizeFileName(raw)
    if (hasExtension(name)) return name
    val extension = bareMimeType(mimeType)?.takeIf { it != GENERIC_MIME_TYPE }?.let(extensionForMime)
    return if (extension == null) name else "$name.$extension"
}

/** "Text/HTML; charset=utf-8" to "text/html". */
internal fun bareMimeType(mimeType: String?): String? =
    mimeType?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

internal fun nameFromContentDisposition(header: String): String? {
    EXTENDED_NAME.find(header)?.let { match ->
        val charset = runCatching { charset(match.groupValues[1].trim()) }.getOrDefault(Charsets.UTF_8)
        return percentDecode(match.groupValues[2]).toString(charset).takeIf { it.isNotBlank() }
    }
    QUOTED_NAME.find(header)?.let { match ->
        return match.groupValues[1].replace(Regex("""\\(.)"""), "$1").takeIf { it.isNotBlank() }
    }
    return PLAIN_NAME.find(header)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }
}

internal fun sanitizeFileName(name: String): String {
    // Leading dots would hide the file, trailing ones are dropped by Android's storage.
    val clean = name.replace(UNSAFE_CHARACTERS, "_").trim().trimStart('.').trimEnd('.', ' ')
    return shorten(clean).ifBlank { FALLBACK_NAME }
}

internal fun percentDecode(text: String): ByteArray {
    val out = ByteArrayOutputStream(text.length)
    var i = 0
    while (i < text.length) {
        val hex = if (text[i] == '%' && i + 2 < text.length) text.substring(i + 1, i + 3).toIntOrNull(HEX_RADIX) else null
        if (hex != null) {
            out.write(hex)
            i += 3
        } else {
            val end = i + Character.charCount(text.codePointAt(i))
            out.write(text.substring(i, end).toByteArray())
            i = end
        }
    }
    return out.toByteArray()
}

private fun nameFromUrl(url: String): String? {
    if (!isHttpUrl(url)) return null
    val path = runCatching { URI(url).rawPath }.getOrNull() ?: url.substringBefore('?').substringBefore('#')
    return percentDecode(path.substringAfterLast('/')).toString(Charsets.UTF_8).takeIf { it.isNotBlank() }
}

internal fun isHttpUrl(url: String): Boolean =
    url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)

private fun hasExtension(name: String): Boolean {
    val extension = name.substringAfterLast('.', "")
    return extension.isNotEmpty() && extension.length <= MAX_EXTENSION_LENGTH && extension.all { it.isLetterOrDigit() }
}

// File systems limit names to 255 bytes; the rest leaves room for " (1)" and the pending prefix.
private fun shorten(name: String): String {
    if (name.toByteArray().size <= MAX_NAME_BYTES) return name
    val extension = if (hasExtension(name)) "." + name.substringAfterLast('.') else ""
    val stem = StringBuilder()
    var size = extension.toByteArray().size
    var i = 0
    val source = name.removeSuffix(extension)
    while (i < source.length) {
        val end = i + Character.charCount(source.codePointAt(i))
        val part = source.substring(i, end)
        size += part.toByteArray().size
        if (size > MAX_NAME_BYTES) break
        stem.append(part)
        i = end
    }
    return stem.toString() + extension
}
