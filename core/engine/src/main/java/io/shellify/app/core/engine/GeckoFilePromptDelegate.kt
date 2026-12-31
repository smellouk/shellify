package io.shellify.app.core.engine

import android.content.Context
import android.net.Uri
import io.shellify.app.domain.model.CustomProxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.FilePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse

/**
 * Serves `<input type="file">` prompts, and what [GeckoPagePromptDelegate] and [GeckoCertificatePromptDelegate] answer.
 * Every other prompt type keeps the interface default (null), which Gecko treats exactly like having no delegate at all.
 */
internal class GeckoFilePromptDelegate(
    private val context: Context,
    private val callback: BrowserEngineCallback,
    appProxy: () -> CustomProxy?,
) : GeckoPagePromptDelegate(callback, appProxy) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val copies = UploadCopyStore(context)

    override fun onFilePrompt(session: GeckoSession, prompt: FilePrompt): GeckoResult<PromptResponse>? {
        // Folder uploads need a tree picker and per-file relative paths, which are not supported.
        if (prompt.type == FilePrompt.Type.FOLDER) return GeckoResult.fromValue(prompt.dismiss())
        val result = GeckoResult<PromptResponse>()
        val request = FileChooserRequest(
            mimeTypes = acceptToMimeTypes(prompt.mimeTypes?.toList().orEmpty()),
            isMultiple = prompt.type == FilePrompt.Type.MULTIPLE,
        ) { uris -> answer(prompt, uris, result) }
        callback.onShowFileChooser(request)
        return result
    }

    private fun answer(prompt: FilePrompt, uris: List<Uri>, result: GeckoResult<PromptResponse>) {
        if (uris.isEmpty()) {
            result.complete(prompt.dismiss())
            return
        }
        scope.launch {
            val files = withContext(Dispatchers.IO) { copies.copyAll(uris) }
            val response = when {
                files == null -> prompt.dismiss()
                prompt.type == FilePrompt.Type.MULTIPLE -> prompt.confirm(context, files.toTypedArray())
                else -> prompt.confirm(context, files.first())
            }
            result.complete(response)
        }
    }

    /** Stops running copies and deletes finished ones; the sessions using them must be closed. */
    fun release() {
        scope.cancel()
        CoroutineScope(Dispatchers.IO).launch { copies.clear() }
    }
}
