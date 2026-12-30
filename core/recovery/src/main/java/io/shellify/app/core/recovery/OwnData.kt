package io.shellify.app.core.recovery

import io.shellify.app.core.backup.WebsiteDataRestore
import java.io.File

/** Where the app keeps its data, relative to its data folder. */
internal object OwnData {

    private val DATABASE = listOf("", "-wal", "-shm", "-journal").map { "databases/shellify.db$it" }
    private val OTHER = listOf("files/icons", "files/icon_packs", "shared_prefs/simple_icons.xml")

    /** Cookies, storage and caches of websites in both engines. A backup of the recovery screen does not contain them. */
    private const val GECKO_PROFILE = "files/mozilla"
    private const val WEBVIEW_PREFIX = "app_webview"

    fun settings(file: SettingsFile): String = "files/datastore/${file.fileName}.preferences_pb"

    fun paths(): List<String> = DATABASE + SettingsFile.entries.map(::settings) + OTHER

    fun websiteData(root: File): List<String> =
        root.list().orEmpty().filter { it.startsWith(WEBVIEW_PREFIX) } + GECKO_PROFILE + WebsiteDataRestore.PATH
}
