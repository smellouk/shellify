package io.shellify.app.core.recovery

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Takes the data of the app away in a way that can be undone at any moment, also after the process was killed: the
 * files are only moved to [aside], and [journal] says what was where. The old data is deleted once the new data works.
 */
internal class DataSwap(private val root: File, private val journal: File, private val aside: File) {

    val isUnfinished: Boolean get() = journal.exists()

    /** Moves [paths], which are relative to the data folder of the app. */
    fun begin(paths: List<String>) {
        check(!isUnfinished) { "The last repair was not finished" }
        aside.deleteRecursively()
        val lines = paths.map { (if (File(root, it).exists()) PRESENT else ABSENT) + it }
        journal.parentFile?.mkdirs()
        FileOutputStream(journal).use {
            it.write(lines.joinToString("\n").toByteArray())
            it.fd.sync()
        }
        lines.filter { it.startsWith(PRESENT) }.forEach { line ->
            val path = line.drop(1)
            move(File(root, path), File(aside, path))
        }
    }

    /** Makes the new data final. */
    fun commit() {
        if (journal.exists() && !journal.delete()) throw IOException("Cannot finish the repair")
        aside.deleteRecursively()
    }

    /** Brings the old data back. Can be repeated when it is interrupted itself. Returns false when there is nothing to undo. */
    fun rollBack(): Boolean {
        if (!isUnfinished) {
            aside.deleteRecursively()
            return false
        }
        journal.readLines().filter { it.isNotEmpty() }.forEach { line ->
            val path = line.drop(1)
            val saved = File(aside, path)
            when {
                line.startsWith(ABSENT) -> File(root, path).deleteRecursively()
                saved.exists() -> {
                    File(root, path).deleteRecursively()
                    move(saved, File(root, path))
                }
            }
        }
        commit()
        return true
    }

    private fun move(from: File, to: File) {
        to.parentFile?.mkdirs()
        if (!from.renameTo(to)) throw IOException("Cannot move ${from.name}")
    }

    private companion object {
        const val PRESENT = '+'
        const val ABSENT = '-'
    }
}
