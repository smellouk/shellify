package io.shellify.app.core.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.concurrent.thread

/**
 * Brings the sign-ins of a backup back. An engine that runs would overwrite them, so a restore only puts them aside. They
 * take the place of the old ones at the next start of the app, before an engine is loaded.
 */
class WebsiteDataRestore internal constructor(private val dir: File, private val files: WebsiteFiles) {

    constructor(context: Context) : this(File(context.noBackupFilesDir, FOLDER), WebsiteFiles(context.dataDir))

    private val webView = File(dir, WebsiteFiles.WEBVIEW)
    private val gecko = File(dir, WebsiteFiles.GECKO)
    private val ready = File(dir, "ready")
    private val cleared = File(dir, "cleared")
    private val trash = File(dir.parentFile, "$FOLDER.old")

    /** True from the end of a restore until the app starts anew. What websites save in between is lost. */
    val isWaiting: Boolean get() = ready.exists()

    internal fun begin() {
        discard()
        // Both, even if one stays empty: the old data of that engine then has to go.
        if (!webView.mkdirs() || !gecko.mkdirs()) throw IOException("Cannot store the website data")
    }

    internal fun add(path: String, content: InputStream) {
        val target = dir.safeResolve(path) ?: return
        target.parentFile?.mkdirs()
        target.outputStream().use { content.copyTo(it) }
    }

    internal fun finish() {
        forgetSiteList()
        ready.writeText("")
    }

    internal fun discard() {
        // First, so that half of the data is never used.
        ready.delete()
        dir.deleteRecursively()
    }

    // The list was perhaps saved at another moment than the folders. GeckoView then looks at the folders instead.
    private fun forgetSiteList() {
        val list = File(gecko, WebsiteFiles.GECKO_SITE_LIST).takeIf { it.exists() } ?: return
        runCatching {
            SQLiteDatabase.openDatabase(list.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.execSQL("UPDATE cache SET valid = 0") }
        }.onFailure { Log.w(TAG, "Could not reset the list of sites", it) }
    }

    /**
     * Must run before System WebView or GeckoView is loaded. Folders are only moved, which takes no time. It can be repeated
     * when the process is killed half way. Returns true when there was something to bring back.
     */
    fun apply(): Boolean {
        val isRestoring = isWaiting
        if (isRestoring) {
            try {
                applyWebView()
                applyGecko()
            } catch (e: IOException) {
                Log.e(TAG, "Could not bring the website data back", e)
            }
            ready.delete()
        }
        if (dir.exists()) moveToTrash(dir)
        if (trash.exists()) thread(name = "website-cleanup") { trash.deleteRecursively() }
        return isRestoring
    }

    private fun applyWebView() {
        if (!webView.exists()) return
        moveToTrash(files.webView)
        // The folders in the cache have the same names, but now belong to other apps.
        moveToTrash(files.webViewCache)
        move(webView, files.webView)
    }

    // The profile itself stays: the ad blocker is installed in it.
    private fun applyGecko() {
        val isEmpty = gecko.list().isNullOrEmpty()
        val profile = files.geckoProfile ?: if (isEmpty) return else files.createGeckoProfile()
        if (!cleared.exists()) {
            clear(profile)
            cleared.writeText("")
        }
        gecko.walkTopDown().filter { it.isFile || it.parentFile == File(gecko, WebsiteFiles.GECKO_SITES) }.toList().forEach {
            if (it.exists()) move(it, File(profile, it.relativeTo(gecko).path))
        }
    }

    private fun clear(profile: File) {
        val databases = WebsiteFiles.GECKO_DATABASES.flatMap { WebsiteFiles.databaseFiles(it) + "$it-shm" }
        databases.forEach { moveToTrash(File(profile, it)) }
        // Not the folders of the ad blocker, which start with "moz-extension".
        File(profile, WebsiteFiles.GECKO_SITES).listFiles().orEmpty().filter { it.name.startsWith("http") }.forEach(::moveToTrash)
    }

    private fun moveToTrash(file: File) {
        if (!file.exists()) return
        trash.mkdirs()
        move(file, File.createTempFile("old", null, trash).also { it.delete() })
    }

    private fun move(from: File, to: File) {
        to.parentFile?.mkdirs()
        if (!from.renameTo(to)) throw IOException("Cannot move ${from.name}")
    }

    companion object {
        private const val TAG = "WebsiteDataRestore"
        private const val FOLDER = "website_restore"

        /** Relative to the data folder of the app. */
        const val PATH = "no_backup/$FOLDER"
    }
}

/** This folder's file with the relative path [name], or null when it would be outside, as with "../../etc". */
internal fun File.safeResolve(name: String): File? {
    if (name.isBlank()) return null
    val target = File(this, name)
    return target.takeIf { it.canonicalPath.startsWith(canonicalPath + File.separator) }
}
