package io.shellify.app.presentation.webview

import io.shellify.app.core.engine.PagePrompt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What pages ask the user, one at a time and in the order they asked. Main thread only. */
internal class PagePromptQueue {

    private val waiting = ArrayDeque<PagePrompt<*>>()
    private val _current = MutableStateFlow<PagePrompt<*>?>(null)
    val current: StateFlow<PagePrompt<*>?> = _current.asStateFlow()

    fun add(prompt: PagePrompt<*>) {
        waiting += prompt
        showNext()
    }

    /** The user answered [prompt], or the page took it back. */
    fun remove(prompt: PagePrompt<*>) {
        waiting -= prompt
        showNext()
    }

    private fun showNext() {
        _current.value = waiting.firstOrNull()
    }
}
