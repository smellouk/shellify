package io.shellify.app.core.webbridge

import android.util.Log
import android.webkit.JavascriptInterface

/**
 * Kotlin entry point for the System WebView JS notification bridge.
 * Added to WebView via addJavascriptInterface(ShellifyBridge(...), "ShellifyBridge").
 *
 * All inputs from @JavascriptInterface are fully untrusted (T-06-06): the web page can
 * call onNotification() with arbitrary content. Inputs are validated and truncated
 * before being forwarded to the callback. A thrown callback exception is swallowed via
 * runCatching so a misbehaving caller cannot crash the WebView thread.
 */
class ShellifyBridge(
    private val permissionProvider: () -> String = { "UNKNOWN" },
    private val permissionRequestCallback: () -> Unit = {},
    private val taggedNotificationCallback: (TaggedNotification) -> Unit = {},
    private val closeCallback: (tag: String) -> Unit = {},
    private val notificationCallback: (title: String, body: String, icon: String) -> Unit,
) {

    /**
     * A notification that can be replaced or closed later. [isSilentUpdate] is the default of the web: replacing one
     * that is still shown makes no sound.
     */
    data class TaggedNotification(
        val title: String,
        val body: String,
        val icon: String,
        val tag: String,
        val isSilentUpdate: Boolean,
    )

    companion object {
        private const val TAG = "ShellifyBridge"
        const val MAX_TITLE_LEN = 256
        const val MAX_BODY_LEN = 1024
        const val MAX_ICON_LEN = 2048
    }

    @JavascriptInterface
    fun getNotificationPermission(): String = permissionProvider()

    @JavascriptInterface
    fun requestNotificationPermission() {
        runCatching { permissionRequestCallback() }
            .onFailure { Log.d(TAG, "requestNotificationPermission: callback threw", it) }
    }

    /** Used by the script of [NotificationBridge]. [tag] is untrusted and only ever compared within the same app. */
    @JavascriptInterface
    fun showNotification(title: String?, body: String?, icon: String?, tag: String?, isSilentUpdate: Boolean) {
        if (title.isNullOrBlank() || tag.isNullOrEmpty()) {
            Log.d(TAG, "showNotification: rejected: no title or no tag")
            return
        }
        val notification = TaggedNotification(
            title = title.take(MAX_TITLE_LEN),
            body = (body ?: "").take(MAX_BODY_LEN),
            icon = (icon ?: "").take(MAX_ICON_LEN),
            tag = tag,
            isSilentUpdate = isSilentUpdate,
        )
        runCatching { taggedNotificationCallback(notification) }
            .onFailure { Log.d(TAG, "showNotification: callback threw", it) }
    }

    @JavascriptInterface
    fun closeNotification(tag: String?) {
        if (tag.isNullOrEmpty()) return
        runCatching { closeCallback(tag) }
            .onFailure { Log.d(TAG, "closeNotification: callback threw", it) }
    }

    /** For pages that call the bridge themselves, such as the developer tools of the website. */
    @JavascriptInterface
    fun onNotification(title: String?, body: String?, icon: String?) {
        if (title.isNullOrBlank()) {
            Log.d(TAG, "onNotification: rejected: null or blank title")
            return
        }

        val safeTitle = title.take(MAX_TITLE_LEN)
        val safeBody = (body ?: "").take(MAX_BODY_LEN)
        val safeIcon = (icon ?: "").take(MAX_ICON_LEN)

        Log.d(TAG, "onNotification: title='${safeTitle.take(40)}'")

        runCatching { notificationCallback(safeTitle, safeBody, safeIcon) }
            .onFailure { Log.d(TAG, "onNotification: callback threw", it) }
    }
}
