package io.shellify.app.core.audio

/**
 * Joins the sounds of one web app, whose page, frames and popups each play on their own, into the one
 * that the user sees and controls: the last that started, as long as anything plays.
 */
internal class PageAudioSources<K : Any>(private val onChanged: (PageAudio) -> Unit) {
    // The last that started is at the end.
    private val sources = LinkedHashMap<K, PageAudio>()
    private var reported = PageAudio.NONE

    fun update(source: K, audio: PageAudio) {
        val known = sources[source]
        val hasStarted = audio.status == AudioStatus.PLAYING && known?.status != AudioStatus.PLAYING
        if (hasStarted || audio.status == AudioStatus.NONE) sources.remove(source)
        // A page can have any number of frames, and this must not grow with them.
        val hasRoom = known != null || sources.size < MAX_SOURCES
        if (audio.status != AudioStatus.NONE && hasRoom) sources[source] = audio
        report()
    }

    fun removeIf(isGone: (K) -> Boolean) {
        sources.keys.removeAll(isGone)
        report()
    }

    /** Pausing means silence, so it goes to everything that plays. The rest is for the sound the user sees. */
    fun targetsOf(command: AudioCommand): List<K> = when (command) {
        AudioCommand.PAUSE, AudioCommand.STOP -> sources.keys.toList()
        else -> listOfNotNull(current()?.key)
    }

    private fun current(): Map.Entry<K, PageAudio>? =
        sources.entries.lastOrNull { it.value.status == AudioStatus.PLAYING } ?: sources.entries.lastOrNull()

    private fun report() {
        val audio = current()?.value ?: PageAudio.NONE
        if (audio == reported) return
        reported = audio
        onChanged(audio)
    }

    private companion object {
        const val MAX_SOURCES = 32
    }
}
