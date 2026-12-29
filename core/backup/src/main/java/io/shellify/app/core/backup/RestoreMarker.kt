package io.shellify.app.core.backup

import android.content.Context
import java.io.File

/**
 * Remembers that a backup was just restored. If the app does not start afterwards, the recovery screen can point to it.
 * A plain file, because it has to be readable when nothing else is. The app removes it once it runs well.
 */
class RestoreMarker(context: Context) {

    enum class State { STARTED, FINISHED }

    private val file = File(context.noBackupFilesDir, "restore_marker")

    val state: State? get() = runCatching { State.valueOf(file.readText()) }.getOrNull()

    fun set(state: State) {
        runCatching { file.writeText(state.name) }
    }

    fun clear() {
        file.delete()
    }
}
