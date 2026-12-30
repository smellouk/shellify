package io.shellify.app.presentation.webview

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.PersistableBundle
import android.util.Log
import android.widget.FrameLayout
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.shellify.app.core.theme.ThemeManager
import io.shellify.app.core.theme.ThemeMode
import io.shellify.app.presentation.theme.ShellifyTheme
import io.shellify.core.ui.R
import kotlinx.coroutines.launch

/**
 * System UI side of the control center's link actions: share sheet, clipboard, browser and open-link dialog.
 *
 * [currentUrl] must read the engine at the moment of the tap, because single-page apps change their
 * address without a page load.
 */
internal class WebViewLinkActions(
    private val activity: FragmentActivity,
    private val viewModel: WebViewViewModel,
    private val themeManager: ThemeManager,
    private val currentUrl: () -> String?,
) {

    fun share() = viewModel.onShareLink(currentUrl())

    fun copy() = viewModel.onCopyLink(currentUrl())

    fun openInBrowser() = viewModel.onOpenInBrowser(currentUrl())

    fun attach(container: FrameLayout) {
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.linkEvents.collect(::handle)
            }
        }
        container.addView(
            buildDialogOverlay(),
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        )
    }

    // Separate from the control center, which leaves the composition on every page load and would take
    // a half-typed address with it.
    private fun buildDialogOverlay() = ComposeView(activity).apply {
        setContent {
            val themeMode by themeManager.themeMode.collectAsState(ThemeMode.SYSTEM)
            val dynamicColor by themeManager.dynamicColor.collectAsState(true)
            val state by viewModel.uiState.collectAsState()
            if (!state.showOpenLinkDialog) return@setContent
            ShellifyTheme(
                themeMode = themeMode,
                dynamicColor = dynamicColor,
                accentColor = state.app?.themeColor?.let { runCatching { Color.parseColor(it) }.getOrNull() },
                controlStatusBar = false,
            ) {
                OpenLinkDialog(
                    error = state.openLinkError,
                    onTextChanged = viewModel::onOpenLinkTextChanged,
                    onOpen = viewModel::onOpenLinkSubmitted,
                    onDismiss = viewModel::onOpenLinkDismissed,
                )
            }
        }
    }

    private fun handle(event: WebViewLinkEvent) {
        when (event) {
            is WebViewLinkEvent.Share -> attempt { startShareSheet(event.url) }
            is WebViewLinkEvent.Copy -> attempt { copyToClipboard(event.url, event.isSensitive) }
            is WebViewLinkEvent.OpenInBrowser -> attempt { openInBrowser(event.url) }
            WebViewLinkEvent.NothingToShare -> toast(R.string.webview_link_none)
        }
    }

    // An address can be longer than a system call may carry. That must not crash the web app, and the
    // exception stays out of the log because its message can contain the address.
    private fun attempt(action: () -> Unit) {
        runCatching(action).onFailure {
            Log.w(TAG, "Link action failed: ${it.javaClass.simpleName}")
            toast(R.string.webview_link_failed)
        }
    }

    private fun startShareSheet(url: String) {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, url)
        activity.startActivity(Intent.createChooser(send, null))
    }

    private fun openInBrowser(url: String) {
        val intent = ExternalBrowser(activity).intentFor(url)
        if (intent != null) activity.startActivity(intent) else toast(R.string.webview_browser_none)
    }

    private fun copyToClipboard(url: String, isSensitive: Boolean) {
        val clip = ClipData.newPlainText(activity.getString(R.string.webview_link_clip_label), url)
        if (isSensitive) {
            clip.description.extras = PersistableBundle().apply { putBoolean(EXTRA_IS_SENSITIVE, true) }
        }
        activity.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        // Android 13 and later confirm a copy themselves.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) toast(R.string.webview_link_copied)
    }

    private fun toast(@StringRes message: Int) = Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()

    private companion object {
        const val TAG = "WebViewLinkActions"

        // ClipDescription.EXTRA_IS_SENSITIVE needs API 33, but keyboards honour the key before that.
        const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
    }
}
