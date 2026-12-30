package io.shellify.app.core.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import io.shellify.app.core.iconpack.SimpleIconsManager
import io.shellify.app.core.iconpack.SimpleIconsState
import io.shellify.app.core.isolation.CookieJarManager
import io.shellify.app.core.isolation.IsolatedDataCleaner
import io.shellify.app.core.security.PasswordManager
import io.shellify.app.core.theme.ThemeManager
import io.shellify.app.core.theme.ThemeMode
import io.shellify.app.data.local.AppDatabase
import io.shellify.app.data.local.DatabaseDump
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.UserAgentMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

// One parameter for each part of the app that goes into the archive.
@Suppress("LongParameterList")
class BackupManager(
    private val context: Context,
    // Asked for each time: the recovery screen closes the database to replace its files and opens a new one.
    private val database: () -> AppDatabase,
    private val cookieJarManager: CookieJarManager,
    private val dataCleaner: () -> IsolatedDataCleaner,
    private val themeManager: ThemeManager,
    private val passwordManager: PasswordManager,
    private val backupSettings: BackupSettings,
    private val simpleIconsManager: SimpleIconsManager,
    private val adBlocker: AdBlockerSetting,
    /** Makes the engines write the sign-ins that they still have in memory. */
    private val saveOpenWebsites: suspend () -> Unit,
) {

    private val websites = WebsiteDataRestore(context)

    private val running = MutableStateFlow(0)

    // ── Public API ────────────────────────────────────────────────────────────

    /** Creates an encrypted .pwab file inside [directoryUri] (SAF tree URI). Returns the filename. */
    suspend fun backup(password: String, directoryUri: Uri): Result<String> =
        uninterrupted {
            runCatching {
                val filename =
                    "shellify_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.pwab"
                val dir = DocumentFile.fromTreeUri(context, directoryUri)
                    ?: error("Cannot open backup directory")
                val file = dir.createFile("application/octet-stream", filename)
                    ?: error("Cannot create backup file in selected directory")
                try {
                    val out = context.contentResolver.openOutputStream(file.uri) ?: error("Cannot write the backup file")
                    out.use { writeArchive(BackupCrypto.encryptTo(it, password)) }
                } catch (e: Exception) {
                    // Half a backup would look like a good one until it is needed.
                    runCatching { file.delete() }
                    throw e
                }
                filename
            }
        }

    /**
     * Decrypts and restores a .pwab file from [sourceUri]. The result is true when the app has to start anew, because only
     * then the sign-ins of websites are brought back.
     */
    suspend fun restore(password: String, sourceUri: Uri): Result<Boolean> =
        uninterrupted {
            runCatching {
                val content = try {
                    openBackup({ context.contentResolver.openInputStream(sourceUri)!! }, password)
                } catch (e: Exception) {
                    error("Wrong password or corrupted backup")
                }
                val marker = RestoreMarker(context)
                marker.set(RestoreMarker.State.STARTED)
                clearExistingData()
                applyEntries(content)
                keepReadablePassword(password)
                marker.set(RestoreMarker.State.FINISHED)
                websites.isWaiting
            }
        }

    /**
     * Builds an encrypted backup for the recovery screen from [databaseSql], without website data. Every section stands
     * on its own: one that cannot be read goes to [onProblem] and the others are still saved.
     */
    suspend fun createRescueBackup(password: String, databaseSql: String, onProblem: (BackupSection) -> Unit): ByteArray =
        uninterrupted {
            val out = ByteArrayOutputStream()
            writeArchive(BackupCrypto.encryptTo(out, password), isWithWebsites = false, onProblem) { databaseSql }
            out.toByteArray()
        }

    /** Checks all of [source], which is opened several times. Throws when the password is wrong or the file is damaged. */
    fun openBackup(source: () -> InputStream, password: String): BackupContent {
        val content = BackupContent { BackupCrypto.open(source(), password) }
        content.open().use { stream ->
            val zip = ZipInputStream(stream)
            require(DATABASE_DUMP in generateSequence { zip.nextEntry?.name }.toSet()) { "Not a backup" }
            // The archive can end before the file does, and only the end proves that nothing was cut off.
            val rest = ByteArray(DEFAULT_BUFFER_SIZE)
            while (stream.read(rest) >= 0) Unit
        }
        return content
    }

    /**
     * Applies the [content] of a backup to an app whose own data was cleared before. Sign-ins of websites, which only a
     * backup from the settings has, are brought back at the next start.
     *
     * @param typedPassword the password of a file the user chose, null for a backup that the repair made itself
     */
    suspend fun applyRescueBackup(content: BackupContent, typedPassword: String?) = uninterrupted {
        applyEntries(content)
        if (typedPassword != null) keepReadablePassword(typedPassword)
    }

    val isIdle: Boolean get() = running.value == 0

    /** Returns once no backup or restore is running. */
    suspend fun awaitIdle() {
        running.first { it == 0 }
    }

    // Leaving the settings screen must not leave half a file or half-restored data behind.
    private suspend fun <T> uninterrupted(block: suspend () -> T): T {
        running.update { it + 1 }
        return try {
            withContext(Dispatchers.IO + NonCancellable) { block() }
        } finally {
            running.update { it - 1 }
        }
    }

    // ── Build archive ─────────────────────────────────────────────────────────

    /** Closes [out]. */
    private suspend fun writeArchive(
        out: OutputStream,
        isWithWebsites: Boolean = true,
        onProblem: ((BackupSection) -> Unit)? = null,
        databaseSql: () -> String = { DatabaseDump.export(database().openHelper.readableDatabase) },
    ) {
        ZipOutputStream(out).use { zip ->

            // Metadata, first because it tells the restore what to expect
            zip.entry("meta.json") {
                JSONObject().apply {
                    put("version", 1)
                    put("timestamp", System.currentTimeMillis())
                    put("package", context.packageName)
                    put("apiLevel", Build.VERSION.SDK_INT)
                    put(META_WEBSITES, isWithWebsites)
                }.toString().toByteArray()
            }

            // Database: portable SQL dump (works across devices with different SQLCipher keys)
            zip.entry(DATABASE_DUMP) { databaseSql().toByteArray(Charsets.UTF_8) }

            // Icons
            File(context.filesDir, "icons").walkSafe { file, relative ->
                zip.entry("icons/$relative") { file.readBytes() }
            }

            // Icon pack data
            File(context.filesDir, "icon_packs").walkSafe { file, relative ->
                zip.entry("icon_packs/$relative") { file.readBytes() }
            }

            // DataStore binary files: kept for the encrypted backup password (device-specific)
            val datastoreDir = File(context.filesDir.parent!!, "datastore")
            listOf(
                "pwa_theme.preferences_pb",
                "pwa_password.preferences_pb",
                "pwa_backup.preferences_pb",
            ).forEach { name ->
                val f = File(datastoreDir, name)
                if (f.exists()) zip.entry("datastore/$name") { f.readBytes() }
            }

            // Settings snapshot: applied via manager APIs on restore so DataStore flows update
            // immediately without a process restart.
            zip.entry("settings.json") { buildSettingsJson(onProblem).toByteArray(Charsets.UTF_8) }

            // SharedPreferences: user locale + icon pack import state
            val prefsDir = File(context.filesDir.parent!!, "shared_prefs")
            listOf("locale_prefs.xml", "simple_icons.xml").forEach { name ->
                val f = File(prefsDir, name)
                if (f.exists()) zip.entry("shared_prefs/$name") { f.readBytes() }
            }

            // Cookies: decrypted for cross-device portability, re-encrypted by BackupCrypto
            val cookies = section(BackupSection.LOGINS, onProblem) { cookieJarManager.exportAll() }.orEmpty()
            if (cookies.isNotEmpty()) {
                zip.entry("cookies.json") {
                    JSONObject(cookies).toString().toByteArray(Charsets.UTF_8)
                }
            }

            if (isWithWebsites) {
                runCatching { saveOpenWebsites() }.onFailure { Log.w(TAG, "Open websites could not be saved first", it) }
                WebsiteDataSaver(WebsiteFiles(context.dataDir), File(context.cacheDir, "website_backup")).save(zip)
            }
        }
    }

    private suspend fun buildSettingsJson(onProblem: ((BackupSection) -> Unit)?): String {
        val json = JSONObject()
        section(BackupSection.APPEARANCE, onProblem) { json.putAppearance() }
        section(BackupSection.SECURITY, onProblem) { json.putSecurity() }
        section(BackupSection.BACKUP_SETTINGS, onProblem) { json.putBackupSettings() }
        // Not part of the appearance: it is stored elsewhere, so it survives when those settings are damaged.
        json.put("ad_blocker", adBlocker.name)
        val iconsState = simpleIconsManager.state.value as? SimpleIconsState.Imported
        json.put("simple_icons_imported", iconsState != null)
        json.put("simple_icons_count", iconsState?.iconCount ?: 0)
        return json.toString()
    }

    private suspend fun JSONObject.putAppearance() {
        put("theme_mode", themeManager.themeMode.first().name)
        put("dynamic_color", themeManager.dynamicColor.first())
        themeManager.accentColor.first()?.let { put("accent_color", it) }
        put("default_ua_mode", themeManager.defaultUaMode.first().name)
        put("default_engine", themeManager.defaultEngineType.first().name)
        put("gecko_safe_browsing", themeManager.geckoSafeBrowsing.first())
        put("language_code", themeManager.languageCode.first())
    }

    private suspend fun JSONObject.putSecurity() {
        put("wipe_on_failed_attempts", passwordManager.wipeOnFailedAttempts.first())
        put("screenshot_protection", passwordManager.screenshotProtection.first())
        passwordManager.passwordHash.first()?.let { put("password_hash", it) }
    }

    private suspend fun JSONObject.putBackupSettings() {
        put("backup_enabled", backupSettings.enabled.first())
        put("backup_schedule", backupSettings.schedule.first().name)
        backupSettings.directoryUri.first()?.let { put("backup_directory_uri", it) }
        put("backup_last_time", backupSettings.lastBackupTime.first())
        backupSettings.getEncryptedPassword()?.let { put("backup_password_encrypted", it) }
    }

    /** Runs [block]. When it fails, the whole backup fails, unless [onProblem] is there to take the [section]. */
    private inline fun <T> section(section: BackupSection, noinline onProblem: ((BackupSection) -> Unit)?, block: () -> T): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (onProblem == null) throw e
            onProblem(section)
            null
        }

    // ── Apply archive ─────────────────────────────────────────────────────────

    // Another installation cannot read the stored password, but the user just typed the same one.
    private suspend fun keepReadablePassword(typed: String) {
        if (backupSettings.getEncryptedPassword() != null && backupSettings.getPassword() == null) {
            backupSettings.setPassword(typed)
        }
    }

    private suspend fun clearExistingData() {
        // Shared spaces are keyed by category id, and a restored category can reuse the id of a
        // local one. Clear them first so it does not open with the local category's logins.
        dataCleaner().clearAllSharedSpaces()

        // Database
        val db = database().openHelper.writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM `web_apps`")
            db.execSQL("DELETE FROM `categories`")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }

        // Files
        File(context.filesDir, "icons").deleteRecursively()
        File(context.filesDir, "icon_packs").deleteRecursively()

        // SharedPreferences
        val prefsDir = File(context.filesDir.parent!!, "shared_prefs")
        listOf("locale_prefs.xml", "simple_icons.xml").forEach {
            File(prefsDir, it).delete()
        }

        // Cookies
        cookieJarManager.importAll(emptyMap())
    }

    private suspend fun applyEntries(content: BackupContent) {
        val cookies = mutableMapOf<String, String>()
        var hasWebsites = false
        try {
            ZipInputStream(content.open()).use { zip ->
                generateSequence { zip.nextEntry }.filterNot { it.isDirectory }.forEach { entry ->
                    when {
                        entry.name == "meta.json" -> {
                            hasWebsites = JSONObject(zip.readText()).optBoolean(META_WEBSITES)
                            if (hasWebsites) websites.begin()
                        }
                        // Not read as a whole: one file can be larger than the memory.
                        entry.name.startsWith(WebsiteDataSaver.FOLDER) ->
                            if (hasWebsites) websites.add(entry.name.removePrefix(WebsiteDataSaver.FOLDER), zip)
                        entry.name == "cookies.json" -> {
                            val json = JSONObject(zip.readText())
                            json.keys().forEach { key -> cookies[key] = json.getString(key) }
                        }
                        else -> applyEntry(entry.name, zip.readBytes())
                    }
                }
            }
            if (cookies.isNotEmpty()) cookieJarManager.importAll(cookies)
            if (hasWebsites) websites.finish()
        } catch (e: Exception) {
            if (hasWebsites) websites.discard()
            throw e
        }
    }

    private suspend fun applyEntry(name: String, bytes: ByteArray) {
        val folder = name.substringBefore('/')
        when {
            name == DATABASE_DUMP ->
                DatabaseDump.restore(database().openHelper.writableDatabase, bytes.toString(Charsets.UTF_8))

            name == "settings.json" -> applySettingsJson(bytes.toString(Charsets.UTF_8))

            folder == "icons" || folder == "icon_packs" -> write(context.filesDir, name, bytes)

            folder == "shared_prefs" -> write(context.dataDir, name, bytes)

            folder == "datastore" -> {
                val file = write(context.dataDir, name, bytes)
                // Reload in-memory state for the backup password (device-specific
                // Keystore-encrypted value that can't go into settings.json).
                if (file?.name == "pwa_backup.preferences_pb") backupSettings.reloadFromFile(file)
            }
        }
    }

    /** Writes the entry [name], whose first part is a folder in [root] that it must stay in. */
    private fun write(root: File, name: String, bytes: ByteArray): File? {
        val dir = File(root, name.substringBefore('/')).also { it.mkdirs() }
        return dir.safeResolve(name.substringAfter('/', ""))?.also { it.writeBytes(bytes) }
    }

    private fun InputStream.readText() = readBytes().toString(Charsets.UTF_8)

    private suspend fun applySettingsJson(json: String) {
        val obj = JSONObject(json)

        // Theme
        runCatching { themeManager.setThemeMode(ThemeMode.valueOf(obj.getString("theme_mode"))) }
        runCatching { themeManager.setDynamicColor(obj.getBoolean("dynamic_color")) }
        runCatching { themeManager.setAccentColor(if (obj.has("accent_color")) obj.getInt("accent_color") else null) }
        runCatching { themeManager.setDefaultUaMode(UserAgentMode.valueOf(obj.getString("default_ua_mode"))) }
        runCatching { themeManager.setDefaultEngineType(EngineType.valueOf(obj.getString("default_engine"))) }
        runCatching { themeManager.setGeckoSafeBrowsing(obj.getBoolean("gecko_safe_browsing")) }
        runCatching { themeManager.setLanguageCode(obj.getString("language_code")) }

        // Older backups do not have it. The choice on this device then stays.
        runCatching { adBlocker.restore(obj.getString("ad_blocker")) }

        // Security
        runCatching { passwordManager.setWipeOnFailedAttempts(obj.getBoolean("wipe_on_failed_attempts")) }
        runCatching { passwordManager.setScreenshotProtection(obj.getBoolean("screenshot_protection")) }
        if (obj.has("password_hash")) {
            runCatching { passwordManager.restorePasswordHash(obj.getString("password_hash")) }
        } else {
            passwordManager.clearPassword()
        }

        // Backup settings
        runCatching { backupSettings.setEnabled(obj.getBoolean("backup_enabled")) }
        runCatching { backupSettings.setSchedule(BackupSchedule.valueOf(obj.getString("backup_schedule"))) }
        val bkDir = obj.optString("backup_directory_uri", "")
        if (bkDir.isNotEmpty()) {
            // Re-take the SAF write permission. This succeeds on same-device restores where the
            // original grant still exists; it throws SecurityException after reinstall or on a
            // different device. In that case we leave the directory unset so the user re-selects.
            val permGranted = runCatching {
                context.contentResolver.takePersistableUriPermission(
                    Uri.parse(bkDir),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }.isSuccess
            if (permGranted) runCatching { backupSettings.setDirectoryUri(bkDir) }
        }
        val bkLastTime = obj.optLong("backup_last_time", 0L)
        if (bkLastTime > 0L) runCatching { backupSettings.setLastBackupTime(bkLastTime) }
        val bkPasswordEnc = obj.optString("backup_password_encrypted", "")
        if (bkPasswordEnc.isNotEmpty()) runCatching {
            backupSettings.setEncryptedPassword(
                bkPasswordEnc
            )
        }

        // Simple Icons
        val iconsImported = obj.optBoolean("simple_icons_imported", false)
        val iconsCount = obj.optInt("simple_icons_count", 0)
        simpleIconsManager.restoreState(iconsImported, iconsCount)
    }

    // ── Utilities ─────────────────────────────────────────────────────────────

    private inline fun ZipOutputStream.entry(name: String, block: () -> ByteArray) {
        val bytes = block()
        putNextEntry(ZipEntry(name))
        write(bytes)
        closeEntry()
    }

    private inline fun File.walkSafe(crossinline action: (file: File, relative: String) -> Unit) {
        if (!exists()) return
        walkTopDown().filter { it.isFile }.forEach { file ->
            runCatching { action(file, file.relativeTo(this).path) }
        }
    }

    private companion object {
        const val TAG = "BackupManager"
        const val DATABASE_DUMP = "db/dump.sql"
        const val META_WEBSITES = "websites"
    }
}
