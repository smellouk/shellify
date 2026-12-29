package io.shellify.app.core.engine

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Private copies of picked files, for GeckoView only: Gecko opens uploads by file path, and a
 * `content://` document usually has none. The page may read a copy long after picking it (e.g. on
 * form submit), so copies live as long as the engine and are removed by [clear].
 */
internal class UploadCopyStore(private val context: Context) {

    companion object {
        private const val TAG = "UploadCopyStore"
        private const val ROOT_DIR = "webview_uploads"
        private const val FALLBACK_NAME = "upload"
        private const val MAX_NAME_LENGTH = 120
        private val hasPurgedStaleCopies = AtomicBoolean(false)

        /** Keeps the display name (pages show it) but never lets it leave the target directory. */
        internal fun safeFileName(displayName: String?): String {
            val name = displayName.orEmpty()
                .substringAfterLast('/')
                .substringAfterLast('\\')
                .filterNot { it.isISOControl() }
                .trim()
            if (name.isEmpty() || name.all { it == '.' }) return FALLBACK_NAME
            if (name.length <= MAX_NAME_LENGTH) return name
            val extension = name.substringAfterLast('.', "").take(MAX_NAME_LENGTH / 2)
            val suffix = if (extension.isEmpty()) "" else ".$extension"
            return name.take(MAX_NAME_LENGTH - suffix.length) + suffix
        }
    }

    private val root = File(context.cacheDir, ROOT_DIR)
    private val engineDir = File(root, UUID.randomUUID().toString())

    /** Blocking; call off the main thread. Returns null when any of [uris] cannot be read. */
    fun copyAll(uris: List<Uri>): List<Uri>? {
        // Copies left behind by a killed process: no engine of this process has written any yet.
        if (hasPurgedStaleCopies.compareAndSet(false, true)) root.deleteRecursively()
        val requestDir = File(engineDir, UUID.randomUUID().toString())
        return try {
            uris.mapIndexed { index, uri -> Uri.fromFile(copy(uri, File(requestDir, index.toString()))) }
        } catch (e: IOException) {
            Log.e(TAG, "Could not copy a picked file", e)
            requestDir.deleteRecursively()
            null
        } catch (e: SecurityException) {
            Log.e(TAG, "No access to a picked file", e)
            requestDir.deleteRecursively()
            null
        }
    }

    fun clear() {
        engineDir.deleteRecursively()
    }

    private fun copy(uri: Uri, dir: File): File {
        if (!dir.mkdirs()) throw IOException("Cannot create upload directory")
        val target = File(dir, safeFileName(displayName(uri)))
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Provider returned no data")
        input.use { source -> target.outputStream().use { source.copyTo(it) } }
        return target
    }

    private fun displayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
}
