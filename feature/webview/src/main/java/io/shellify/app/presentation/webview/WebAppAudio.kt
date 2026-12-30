package io.shellify.app.presentation.webview

import io.shellify.app.core.audio.AudioCommand
import io.shellify.app.core.audio.PageAudio
import io.shellify.app.core.engine.BrowserEngine
import io.shellify.app.domain.model.WebApp

/** Connects the page of one open web app with the [controller] that all of them share. */
internal class WebAppAudio(
    private val engine: BrowserEngine,
    private val controller: BackgroundAudioController,
    override val appId: Long,
    app: WebApp,
    private val sessionIsolationId: String,
) : AudioHost {
    override var app: WebApp = app
        private set

    /** The app was deleted while its page was still open. */
    var isAppDeleted = false
        private set
    private var isClosed = false

    override val hasOwnAudioFocus: Boolean get() = engine.hasOwnAudioFocus
    override fun control(command: AudioCommand) = engine.controlAudio(command)
    override fun keepInFront(isKept: Boolean) = engine.keepInFront(isKept)

    // An incognito session has a partition of its own, but belongs to the app whose data is removed.
    override fun usesPartition(isolationId: String): Boolean = isolationId == sessionIsolationId || isolationId == app.isolationId

    fun onAudioChanged(audio: PageAudio) {
        if (!isClosed) controller.onAudioChanged(this, audio)
    }

    /** Takes over the settings as saved now, or null for a deleted app. Turning the option on waits for the next visit. */
    fun onAppChanged(stored: WebApp?) {
        // The engine is gone, but its activity may stay until the user returns.
        if (isClosed) return
        if (stored == null) {
            silenceDeletedApp()
            return
        }
        app = stored
        if (stored.backgroundAudioEnabled) {
            controller.onAppChanged(this)
        } else {
            controller.stop(this)
            engine.applyBackgroundAudio(stored)
        }
    }

    // Sound can come from anything in the page, and without the option nobody knows about it.
    private fun silenceDeletedApp() {
        isAppDeleted = true
        controller.stop(this)
        while (engine.closeTopPopup()) Unit
        engine.loadUrl(BLANK_PAGE)
    }

    /** To be called before the engine is destroyed. */
    fun close() {
        controller.stop(this)
        isClosed = true
    }

    private companion object {
        const val BLANK_PAGE = "about:blank"
    }
}
