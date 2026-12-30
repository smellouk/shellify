package io.shellify.app.core.backup

import kotlinx.coroutines.delay
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Puts the sign-ins of all websites into a backup, also while a website is open. */
internal class WebsiteDataSaver(private val files: WebsiteFiles, private val workDir: File) {

    suspend fun save(zip: ZipOutputStream) {
        try {
            val profiles = files.webViewProfiles()
            if (profiles != null) {
                zip.putNextEntry(ZipEntry("$FOLDER${WebsiteFiles.WEBVIEW}/${WebsiteFiles.WEBVIEW_SETTINGS}"))
                zip.write(profiles.toString().toByteArray())
                zip.closeEntry()
            }
            files.groups(profiles).forEach { group ->
                copy(group)
                workDir.walkTopDown().filter { it.isFile }.forEach { file ->
                    zip.putNextEntry(ZipEntry("$FOLDER${group.archivePath}/${file.relativeTo(workDir).path}"))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        } finally {
            workDir.deleteRecursively()
        }
    }

    /**
     * Copies the files as they were at one moment. The engine can write to them at any time, and half of a change could
     * make a database unreadable. A website that never stops writing is saved as it is.
     */
    private suspend fun copy(group: FileGroup) {
        var problem: IOException? = null
        repeat(ATTEMPTS) { attempt ->
            if (attempt > 0) delay(PAUSE_MS)
            val before = state(group)
            problem = try {
                copyOnce(group)
                null
            } catch (e: IOException) {
                e
            }
            if (problem == null && state(group) == before) return
        }
        problem?.let { throw it }
    }

    private fun copyOnce(group: FileGroup) {
        workDir.deleteRecursively()
        WebsiteFiles.filesOf(group).forEach { it.copyTo(File(workDir, it.relativeTo(group.folder).path)) }
    }

    private fun state(group: FileGroup) = WebsiteFiles.filesOf(group).map { Triple(it.path, it.length(), it.lastModified()) }

    companion object {
        /** In the archive. */
        const val FOLDER = "websites/"
        private const val ATTEMPTS = 5
        private const val PAUSE_MS = 300L
    }
}
