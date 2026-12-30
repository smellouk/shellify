package io.shellify.app.core.backup

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Files in [folder] that only make sense together, such as a database and its journal. [names] can be files and folders. */
internal data class FileGroup(val archivePath: String, val folder: File, val names: List<String>)

/**
 * Where both engines keep the sign-ins of websites: cookies, local storage and IndexedDB. Caches, downloaded lists and
 * other data that an engine makes again are left out, and so is everything incognito.
 */
internal class WebsiteFiles(dataDir: File) {

    val webView = File(dataDir, "app_webview")
    val webViewCache = File(dataDir, "cache/WebView")
    val gecko = File(dataDir, "files/mozilla")

    /** The profile that is in use, or null when GeckoView never ran. Its folder has another name on each device. */
    val geckoProfile: File?
        get() {
            val name = runCatching { File(gecko, PROFILES_INI).readLines() }.getOrDefault(emptyList())
                .firstOrNull { it.startsWith(PROFILE_PATH) }?.removePrefix(PROFILE_PATH)?.trim()
            return name?.let { File(gecko, it) }?.takeIf { it.isDirectory }
        }

    fun createGeckoProfile(): File {
        val profile = File(gecko, NEW_PROFILE)
        profile.mkdirs()
        File(gecko, PROFILES_INI).writeText(
            "[Profile0]\nName=default\nIsRelative=1\n$PROFILE_PATH$NEW_PROFILE\nDefault=1\n\n" +
                "[General]\nStartWithLastProfile=1\nVersion=2\n"
        )
        return profile
    }

    /** Which folder belongs to which web app. System WebView keeps it in its settings, the rest of which stays on the device. */
    fun webViewProfiles(): JSONObject? = runCatching {
        val saved = JSONObject(File(webView, WEBVIEW_SETTINGS).readText()).getJSONObject(PROFILES)
        val list = saved.getJSONArray(PROFILE_LIST)
        val kept = (0 until list.length()).map(list::getJSONObject).filterNot { it.getString("name").startsWith(INCOGNITO_PROFILE) }
        JSONObject().put(PROFILES, saved.put(PROFILE_LIST, JSONArray(kept)))
    }.getOrNull()

    fun groups(webViewProfiles: JSONObject?): List<FileGroup> {
        val list = webViewProfiles?.getJSONObject(PROFILES)?.getJSONArray(PROFILE_LIST)
        val folders = (0 until (list?.length() ?: 0)).map { list!!.getJSONObject(it).getString("path") }
        return (listOf("Default") + folders).flatMap(::webViewGroups) + geckoProfile?.let(::geckoGroups).orEmpty()
    }

    private fun webViewGroups(profile: String): List<FileGroup> {
        val folder = File(webView, profile)
        return listOf(databaseFiles("Cookies"), listOf("Local Storage"), listOf("IndexedDB", "WebStorage"))
            .map { FileGroup("$WEBVIEW/$profile", folder, it) }
    }

    private fun geckoGroups(profile: File): List<FileGroup> {
        val sites = File(profile, GECKO_SITES).list().orEmpty().filter { it.startsWith("http") && GECKO_INCOGNITO !in it }
        return GECKO_DATABASES.map { FileGroup(GECKO, profile, databaseFiles(it)) } +
            sites.map { FileGroup(GECKO, profile, listOf("$GECKO_SITES/$it")) }
    }

    companion object {
        const val WEBVIEW = "webview"
        const val GECKO = "gecko"
        const val WEBVIEW_SETTINGS = "pref_store"
        const val GECKO_SITES = "storage/default"

        /** Lists the sites with stored data. It has to match the folders. */
        const val GECKO_SITE_LIST = "storage.sqlite"
        val GECKO_DATABASES = listOf("cookies.sqlite", GECKO_SITE_LIST, "storage/ls-archive.sqlite")

        private const val PROFILES = "profile"
        private const val PROFILE_LIST = "list"
        private const val INCOGNITO_PROFILE = "pwa_incognito_"
        private const val GECKO_INCOGNITO = "privateBrowsingId"
        private const val PROFILES_INI = "profiles.ini"
        private const val PROFILE_PATH = "Path="
        private const val NEW_PROFILE = "restored.default"

        // Not "-shm": it is only valid while the database is open.
        fun databaseFiles(name: String) = listOf(name, "$name-journal", "$name-wal")

        /** Caches of websites, and files that the engine makes again. */
        private val SKIPPED = setOf("CacheStorage", "Service Worker", "cache", "LOCK", "LOG", "LOG.old")

        fun filesOf(group: FileGroup): List<File> = group.names.flatMap { name ->
            File(group.folder, name).walkTopDown().onEnter { it.name !in SKIPPED }.filter { it.isFile && it.name !in SKIPPED }.toList()
        }
    }
}
