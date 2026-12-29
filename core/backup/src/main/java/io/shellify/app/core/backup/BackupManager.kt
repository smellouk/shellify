package io.shellify.app.core.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.documentfile.provider.DocumentFile
import io.shellify.app.core.iconpack.SimpleIconsManager
import io.shellify.app.core.iconpack.SimpleIconsState
import io.shellify.app.core.isolation.CookieJarManager
import io.shellify.app.core.isolation.IsolatedDataCleaner
import io.shellify.app.core.security.PasswordManager
import io.shellify.app.core.theme.ThemeManager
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
) {

    private val running = MutableStateFlow(0)

    // ── Public API ────────────────────────────────────────────────────────────

    /** Creates an encrypted .pwab file inside [directoryUri] (SAF tree URI). Returns the filename. */
    suspend fun backup(password: String, directoryUri: Uri): Result<String> =
        uninterrupted {
            runCatching {
                val zipBytes = buildZipArchive()
                val encrypted = BackupCrypto.encrypt(zipBytes, password)
                val filename =
                    "shellify_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.pwab"
                val dir = DocumentFile.fromTreeUri(context, directoryUri)
                    ?: error("Cannot open backup directory")
                val file = dir.createFile("application/octet-stream", filename)
                    ?: error("Cannot create backup file in selected directory")
                context.contentResolver.openOutputStream(file.uri)!!.use { it.write(encrypted) }
                filename
            }
        }

    /** Decrypts and restores a .pwab file from [sourceUri]. */
    suspend fun restore(password: String, sourceUri: Uri): Result<Unit> =
        uninterrupted {
            runCatching {
                val encrypted = context.contentResolver.openInputStream(sourceUri)!!.readBytes()
                val zipBytes = try {
                    BackupCrypto.decrypt(encrypted, password)
                } catch (e: Exception) {
                    error("Wrong password or corrupted backup")
                }
                val marker = RestoreMarker(context)
                marker.set(RestoreMarker.State.STARTED)
                clearExistingData()
                applyEntries(zipBytes, isWithWebsiteData = true)
                keepReadablePassword(password)
                marker.set(RestoreMarker.State.FINISHED)
            }
        }

    /**
     * Builds an encrypted backup for the recovery screen from [databaseSql], without website data. Every section stands
     * on its own: one that cannot be read goes to [onProblem] and the others are still saved.
     */
    suspend fun createRescueBackup(password: String, databaseSql: String, onProblem: (BackupSection) -> Unit): ByteArray =
        uninterrupted {
            BackupCrypto.encrypt(buildZipArchive(isWithWebsiteData = false, onProblem) { databaseSql }, password)
        }

    /** Returns the content of [encrypted] for [applyRescueBackup]. Throws when the password is wrong or the file is damaged. */
    fun openBackup(encrypted: ByteArray, password: String): ByteArray {
        val content = BackupCrypto.decrypt(encrypted, password)
        ZipInputStream(content.inputStream()).use { zip ->
            val names = generateSequence { zip.nextEntry?.name }.toSet()
            require("meta.json" in names) { "Not a backup" }
        }
        return content
    }

    /**
     * Applies the [content] of a backup to an app whose own data was cleared before. Leaves website data alone.
     *
     * @param typedPassword the password of a file the user chose, null for a backup that the repair made itself
     */
    suspend fun applyRescueBackup(content: ByteArray, typedPassword: String?) = uninterrupted {
        applyEntries(content, isWithWebsiteData = false)
        if (typedPassword != null) keepReadablePassword(typedPassword)
    }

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

    private suspend fun buildZipArchive(
        isWithWebsiteData: Boolean = true,
        onProblem: ((BackupSection) -> Unit)? = null,
        databaseSql: () -> String = { DatabaseDump.export(database().openHelper.readableDatabase) },
    ): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->

            // Metadata
            zip.entry("meta.json") {
                JSONObject().apply {
                    put("version", 1)
                    put("timestamp", System.currentTimeMillis())
                    put("package", context.packageName)
                    put("apiLevel", Build.VERSION.SDK_INT)
                }.toString().toByteArray()
            }

            // Database: portable SQL dump (works across devices with different SQLCipher keys)
            zip.entry("db/dump.sql") { databaseSql().toByteArray(Charsets.UTF_8) }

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

            // WebView profile directories (API 33+): best-effort binary copy
            if (isWithWebsiteData && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val profilesDir = File(context.filesDir.parent!!, "app_webview/profiles")
                profilesDir.walkSafe { file, relative ->
                    zip.entry("webview/$relative") { file.readBytes() }
                }
            }
        }
        return out.toByteArray()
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

        // WebView profiles
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            File(context.filesDir.parent!!, "app_webview/profiles").deleteRecursively()
        }
    }

    private suspend fun applyEntries(zipBytes: ByteArray, isWithWebsiteData: Boolean) {
        val cookieMap = mutableMapOf<String, String>()

        ZipInputStream(zipBytes.inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val bytes = zip.readBytes()
                    when {
                        entry.name == "db/dump.sql" ->
                            DatabaseDump.restore(database().openHelper.writableDatabase, bytes.toString(Charsets.UTF_8))

                        entry.name.startsWith("icons/") -> {
                            val name = entry.name.removePrefix("icons/")
                            val dir = File(context.filesDir, "icons").also { it.mkdirs() }
                            dir.safeResolve(name)?.writeBytes(bytes)
                        }

                        entry.name.startsWith("icon_packs/") -> {
                            val name = entry.name.removePrefix("icon_packs/")
                            val dir = File(context.filesDir, "icon_packs").also { it.mkdirs() }
                            dir.safeResolve(name)?.writeBytes(bytes)
                        }

                        entry.name.startsWith("datastore/") -> {
                            val name = entry.name.removePrefix("datastore/")
                            val dir =
                                File(context.filesDir.parent!!, "datastore").also { it.mkdirs() }
                            val file = dir.safeResolve(name)?.also { it.writeBytes(bytes) }
                            // Reload in-memory state for the backup password (device-specific
                            // Keystore-encrypted value that can't go into settings.json).
                            if (file != null && name == "pwa_backup.preferences_pb") {
                                backupSettings.reloadFromFile(file)
                            }
                        }

                        entry.name == "settings.json" ->
                            applySettingsJson(bytes.toString(Charsets.UTF_8))

                        entry.name.startsWith("shared_prefs/") -> {
                            val name = entry.name.removePrefix("shared_prefs/")
                            val dir =
                                File(context.filesDir.parent!!, "shared_prefs").also { it.mkdirs() }
                            dir.safeResolve(name)?.writeBytes(bytes)
                        }

                        entry.name == "cookies.json" -> {
                            val json = JSONObject(bytes.toString(Charsets.UTF_8))
                            json.keys().forEach { key -> cookieMap[key] = json.getString(key) }
                        }

                        entry.name.startsWith("webview/") && isWithWebsiteData &&
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                            val relative = entry.name.removePrefix("webview/")
                            val baseDir = File(context.filesDir.parent!!, "app_webview")
                            val target = baseDir.safeResolve(relative)
                            if (target != null) {
                                target.parentFile?.mkdirs()
                                target.writeBytes(bytes)
                            }
                        }
                    }
                }
                entry = zip.nextEntry
            }
        }

        if (cookieMap.isNotEmpty()) cookieJarManager.importAll(cookieMap)
    }

    private suspend fun applySettingsJson(json: String) {
        val obj = JSONObject(json)

        // Theme
        runCatching {
            themeManager.setThemeMode(
                io.shellify.app.core.theme.ThemeMode.valueOf(
                    obj.getString(
                        "theme_mode"
                    )
                )
            )
        }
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

    /**
     * Resolves [name] relative to this directory and returns the File only if it stays
     * inside this directory, i.e. rejects path traversal sequences like "../../etc".
     */
    private fun File.safeResolve(name: String): File? {
        if (name.isBlank()) return null
        val target = File(this, name)
        val base = canonicalPath + File.separator
        return if (target.canonicalPath.startsWith(base)) target else null
    }
}
