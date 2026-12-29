package io.shellify.app.presentation.webview

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import io.shellify.app.core.engine.FileChooserRequest

private const val MIME_ANY = "*/*"

/**
 * Shows the system file picker for a page's `<input type="file">` and hands the picked files back
 * to the engine. Create it as an Activity property: the result launcher must be registered before
 * the Activity is started.
 */
internal class FileChooserLauncher(
    private val activity: ComponentActivity,
    private val onUnavailable: () -> Unit,
) {
    private var pending: FileChooserRequest? = null

    private val launcher = activity.registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
        ::onPickerResult,
    )

    fun launch(request: FileChooserRequest) {
        cancelPending()
        pending = request
        try {
            launcher.launch(buildPickerIntent(request))
        } catch (_: ActivityNotFoundException) {
            cancelPending()
            onUnavailable()
        }
    }

    /** Releases the page when the picker can no longer answer it. */
    fun cancelPending() {
        pending?.cancel()
        pending = null
    }

    private fun onPickerResult(result: ActivityResult) {
        val request = pending ?: return
        pending = null
        val picked = if (result.resultCode == Activity.RESULT_OK) pickedUris(result.data) else emptyList()
        request.resolve(picked.filter { isSafeToUpload(it, activity.packageName) })
    }
}

internal fun buildPickerIntent(request: FileChooserRequest): Intent =
    Intent(Intent.ACTION_GET_CONTENT)
        .addCategory(Intent.CATEGORY_OPENABLE)
        .setType(request.mimeTypes.singleOrNull() ?: MIME_ANY)
        .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, request.isMultiple)
        .apply {
            if (request.mimeTypes.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, request.mimeTypes.toTypedArray())
        }

/** Several picked files arrive in clipData; a single one may be in data only. */
internal fun pickedUris(data: Intent?): List<Uri> {
    val clip = data?.clipData
    val fromClip = if (clip == null) emptyList() else (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
    return fromClip.ifEmpty { listOfNotNull(data?.data) }
}

/**
 * Any app can act as the picker, and Shellify reads the answer with its own permissions. Refusing
 * file paths and Shellify's own providers stops a hostile picker from uploading private app data.
 */
internal fun isSafeToUpload(uri: Uri, packageName: String): Boolean {
    val authority = uri.authority?.substringAfterLast('@') ?: return false
    return uri.scheme == ContentResolver.SCHEME_CONTENT &&
        authority != packageName && !authority.startsWith("$packageName.")
}
