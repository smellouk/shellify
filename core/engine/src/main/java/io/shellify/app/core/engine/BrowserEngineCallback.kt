package io.shellify.app.core.engine

import android.graphics.Bitmap
import android.view.View
import io.shellify.app.core.audio.PageAudio
import io.shellify.app.core.clientcert.ClientCertificateRequest
import io.shellify.app.core.download.DownloadRequest
import io.shellify.app.core.video.FullScreenVideo

interface BrowserEngineCallback {
    fun onPageStarted(url: String?)
    fun onPageFinished(url: String?)
    fun onProgressChanged(progress: Int)
    fun onTitleChanged(title: String?)
    fun onIconReceived(icon: Bitmap?)
    fun onError(errorCode: Int, description: String)

    /**
     * The user went back from a page reported with [BrowserEngine.ERROR_HTTP_BLOCKED]. The page before it
     * was never replaced and does not load again, so the host only has to show it.
     */
    fun onBlockedPageLeft() {}

    fun onSslError(error: String)
    fun onExternalLink(url: String)
    fun onShowCustomView(view: View?, callback: Any?)
    fun onHideCustomView()

    /** The page or one of its popups offers a file. Default: drop it, for hosts without a user watching. */
    fun onDownload(request: DownloadRequest) = request.discard()

    fun onNotificationReceived(title: String, body: String?, iconUrl: String?, tag: String?)

    /** The site closed the notification it had shown under [tag]. Default: leave it, for hosts that show none. */
    fun onNotificationClosed(tag: String) {}

    fun onNotificationPermissionRequested(onResult: (Boolean) -> Unit)

    fun onRequestIntercepted(url: String, blocked: Boolean) {}

    /** What the page and its popups play has changed. Only for apps with background audio. */
    fun onAudioChanged(audio: PageAudio) {}

    /** The page shows [video] in full screen, or it was paused or goes on. Null once there is none any more. */
    fun onFullScreenVideoChanged(video: FullScreenVideo?) {}

    /**
     * A page opened a new window (`window.open()` / `target="_blank"`), typically an OAuth /
     * "Sign in with Google" popup. The engine has created [view] to host that window; the host
     * must attach it as an overlay so the popup is visible and interactive. Default no-op for
     * hosts that do not support popups.
     */
    fun onShowPopup(view: View) {}

    /**
     * A popup previously surfaced via [onShowPopup] requested to close (e.g. the OAuth flow
     * finished and called `window.close()`). The host must detach [view] from its overlay.
     */
    fun onClosePopup(view: View) {}

    /**
     * The page or one of its popups wants the user to pick files. The host must answer [request]
     * with resolve() or cancel(), otherwise the page's file input stays blocked. The default
     * cancels, for hosts that cannot show a picker.
     */
    fun onShowFileChooser(request: FileChooserRequest) = request.cancel()

    /**
     * The page or one of its popups asks the user something. The host must answer [prompt], because the
     * page waits for it. The default closes it without an answer, for hosts without a user watching.
     */
    fun onPagePrompt(prompt: PagePrompt<*>) = prompt.dismiss()

    /** The page that asked [prompt] is gone, or asks something else now. The host must hide it. */
    fun onPagePromptGone(prompt: PagePrompt<*>) {}

    /**
     * A site asks for a client certificate, for the page, one of its resources or a popup. The host
     * must answer [request]: the connection waits for it. The default goes on without a certificate.
     */
    fun onClientCertificateRequested(request: ClientCertificateRequest) = request.answer(null)

    /**
     * The page at [url] failed in a way that a refused client certificate can cause. Reported in
     * addition to [onError] or [onSslError].
     */
    fun onConnectionRefused(url: String) {}
}
