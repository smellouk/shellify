package io.shellify.app.core.download

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.annotation.RequiresApi
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Saves downloads to the device's public Downloads folder. A failed download leaves no file behind. */
class PublicDownloadStore(private val context: Context) {

    /** Only Android 8 and 9 need a permission to add a file to Downloads. */
    val isPermissionNeeded: Boolean
        get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED

    /**
     * Returns the final name, which gets a number when the folder already has a file of that name.
     * [onProgress] gets the bytes written so far and the size of the file, if known, on a background thread.
     */
    @Throws(IOException::class)
    suspend fun save(request: DownloadRequest, onProgress: (written: Long, total: Long?) -> Unit = { _, _ -> }): String =
        withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) saveToMediaStore(request, onProgress) else saveToFolder(request, onProgress)
        }

    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun saveToMediaStore(request: DownloadRequest, onProgress: (Long, Long?) -> Unit): String {
        val resolver = context.contentResolver
        // The source URL is deliberately not recorded: other apps could read it as browsing history.
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, request.fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeTypeOf(request.fileName))
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("No Downloads folder")
        var isSaved = false
        try {
            val out = resolver.openOutputStream(uri) ?: throw IOException("Cannot write to Downloads")
            out.use { request.content.writeTo(it.counted(request, onProgress)) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            isSaved = true
        } finally {
            if (!isSaved) resolver.delete(uri, null, null)
        }
        return displayNameOf(uri) ?: request.fileName
    }

    private fun displayNameOf(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }

    private suspend fun saveToFolder(request: DownloadRequest, onProgress: (Long, Long?) -> Unit): String {
        @Suppress("DEPRECATION")
        val folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val file = createUniqueFile(folder, request.fileName)
        var isSaved = false
        try {
            file.outputStream().use { request.content.writeTo(it.counted(request, onProgress)) }
            isSaved = true
        } finally {
            if (!isSaved) file.delete()
        }
        MediaScannerConnection.scanFile(context, arrayOf(file.path), null, null)
        return file.name
    }

    private fun OutputStream.counted(request: DownloadRequest, onProgress: (Long, Long?) -> Unit): OutputStream =
        CountingOutputStream(this) { onProgress(it, request.content.expectedSize) }

    // MediaStore appends an extension when the type does not match the name, for example when a
    // server sends "notes.md" as text/plain. The name wins, so the type is derived from it.
    private fun mimeTypeOf(fileName: String): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(fileName.substringAfterLast('.', "").lowercase())
            ?: "application/octet-stream"
}

/** "report.pdf", then "report (1).pdf", and so on. createNewFile never overwrites. */
internal fun createUniqueFile(folder: File, name: String): File {
    if (!folder.isDirectory && !folder.mkdirs()) throw IOException("No Downloads folder")
    val stem = name.substringBeforeLast('.')
    val extension = name.removePrefix(stem)
    return generateSequence(0) { it + 1 }
        .map { File(folder, if (it == 0) name else "$stem ($it)$extension") }
        .first { it.createNewFile() }
}

/** Reports the total number of bytes after every write. Closing stays with the owner of [out]. */
internal class CountingOutputStream(private val out: OutputStream, private val onWritten: (Long) -> Unit) : OutputStream() {
    private var written = 0L

    override fun write(byte: Int) {
        out.write(byte)
        add(1)
    }

    override fun write(bytes: ByteArray, offset: Int, count: Int) {
        out.write(bytes, offset, count)
        add(count)
    }

    override fun flush() = out.flush()

    private fun add(count: Int) {
        written += count
        onWritten(written)
    }
}
