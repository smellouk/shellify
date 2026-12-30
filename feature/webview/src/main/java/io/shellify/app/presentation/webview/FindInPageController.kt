package io.shellify.app.presentation.webview

import io.shellify.app.core.engine.FindInPageResult
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.update

/** The search bar's part of [WebViewUiState]. [result] is null until the engine has answered once. */
data class FindInPage(val query: String = "", val result: FindInPageResult? = null)

/** What the engine has to do for the search bar. Never replayed: a new collector has a new page. */
sealed interface WebViewFindEvent {
    data class Search(val query: String) : WebViewFindEvent
    data class Next(val isForward: Boolean) : WebViewFindEvent
    data object Clear : WebViewFindEvent
}

/**
 * Find in page, as the part of [WebViewViewModel] that owns [WebViewUiState.findInPage].
 *
 * The searched text stays in memory only, because it can say as much about a private session as an address.
 */
class FindInPageController internal constructor(
    private val uiState: MutableStateFlow<WebViewUiState>,
    private val canSearch: () -> Boolean,
) {

    // While someone types fast, only the last text matters.
    private val _events = MutableSharedFlow<WebViewFindEvent>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val events: SharedFlow<WebViewFindEvent> = _events.asSharedFlow()

    private val current: FindInPage? get() = uiState.value.findInPage

    fun open() {
        if (canSearch() && current == null) show(FindInPage())
    }

    fun onQueryChanged(query: String) {
        val bar = current ?: return
        if (query == bar.query) return
        if (query.isBlank()) {
            show(FindInPage(query))
            _events.tryEmit(WebViewFindEvent.Clear)
        } else {
            // The old count stays until the new one is there, so that it does not flicker.
            show(bar.copy(query = query))
            _events.tryEmit(WebViewFindEvent.Search(query))
        }
    }

    fun onNext(isForward: Boolean) {
        if ((current?.result?.total ?: 0) > 0) _events.tryEmit(WebViewFindEvent.Next(isForward))
    }

    /** [query] is what the engine was asked for. An answer to an older question is dropped. */
    fun onResult(query: String, result: FindInPageResult) {
        val bar = current ?: return
        if (bar.query == query) show(bar.copy(result = result))
    }

    fun close() {
        if (current == null) return
        show(null)
        _events.tryEmit(WebViewFindEvent.Clear)
    }

    private fun show(bar: FindInPage?) = uiState.update { it.copy(findInPage = bar) }
}
