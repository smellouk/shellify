package io.shellify.app.presentation.webview

import io.shellify.app.core.engine.TorState
import io.shellify.app.domain.model.WebApp

data class WebViewUiState(
    val app: WebApp? = null,
    val error: WebLoadError? = null,
    val isRetrying: Boolean = false,
    val authState: AuthState = AuthState.Loading,
    val isPageLoaded: Boolean = false,
    val showPanicConfirm: Boolean = false,
    val torState: TorState = TorState.Stopped,
    val isReadingModeActive: Boolean = false,
    val showOpenLinkDialog: Boolean = false,
    val openLinkError: OpenLinkError? = null,
    /** The search bar, or null while it is closed. */
    val findInPage: FindInPage? = null,
)

enum class OpenLinkError { INVALID, UNSUPPORTED_SCHEME, TOR_NOT_READY }

sealed interface AuthState {
    data object Loading : AuthState
    data object Authenticated : AuthState
    data class PasswordRequired(
        val hash: String,
        val failedAttempts: Int,
        val wipeEnabled: Boolean,
    ) : AuthState
    data object SystemLockRequired : AuthState
}

/** One-shot link actions. Never replayed, unlike [WebViewCommand]: a page address must not be sent twice. */
sealed interface WebViewLinkEvent {
    data class Share(val url: String) : WebViewLinkEvent
    data class Copy(val url: String, val isSensitive: Boolean) : WebViewLinkEvent
    data class OpenInBrowser(val url: String) : WebViewLinkEvent
    data object NothingToShare : WebViewLinkEvent
}

/**
 * The last command is kept for an Activity that is in the background. Emit nothing here that only
 * reports an event: it would replace a load that is still waiting.
 */
sealed interface WebViewCommand {
    data class LoadUrl(val url: String) : WebViewCommand
    data object Reload : WebViewCommand
    data object Finish : WebViewCommand
    data object NavigateHome : WebViewCommand
    data object NewTorIdentityRequested : WebViewCommand
    data object LoadReadingMode : WebViewCommand
}
