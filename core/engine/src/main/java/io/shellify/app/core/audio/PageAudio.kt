package io.shellify.app.core.audio

/** The sound of a web app: what plays, and what the page lets the user do with it. */
data class PageAudio(
    val status: AudioStatus,
    val title: String? = null,
    val artist: String? = null,
    val canSkipToNext: Boolean = false,
    val canSkipToPrevious: Boolean = false,
) {
    companion object {
        val NONE = PageAudio(AudioStatus.NONE)
    }
}

enum class AudioStatus { NONE, PAUSED, PLAYING }

/** [action] is the name of the matching action in the Media Session API of web pages. */
enum class AudioCommand(val action: String) {
    PLAY("play"),
    PAUSE("pause"),
    STOP("stop"),
    NEXT("nexttrack"),
    PREVIOUS("previoustrack"),
}
