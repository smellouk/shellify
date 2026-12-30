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
import io.shellify.app.domain.model.EngineType
import io.shellify.app.domain.model.UserAgentMode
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

class BackupManager(
    private val context: Context,
    private val database: AppDatabase,
    private val cookieJarManager: CookieJarManager,
    private val dataCleaner: IsolatedDataCleaner,
    private val themeManager: ThemeManager,
    private val passwordManager: PasswordManager,
    private val backupSettings: BackupSettings,
    private val simpleIconsManager: SimpleIconsManager,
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
                applyZipArchive(zipBytes)
                // Another installation cannot read the stored password, but the user just typed the same one.
                if (backupSettings.getEncryptedPassword() != null && backupSettings.getPassword() == null) {
                    backupSettings.setPassword(password)
                }
            }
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

    private suspend fun buildZipArchive(): ByteArray {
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
            zip.entry("db/dump.sql") { exportDatabaseSql().toByteArray(Charsets.UTF_8) }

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
            zip.entry("settings.json") { buildSettingsJson().toByteArray(Charsets.UTF_8) }

            // SharedPreferences: user locale + icon pack import state
            val prefsDir = File(context.filesDir.parent!!, "shared_prefs")
            listOf("locale_prefs.xml", "simple_icons.xml").forEach { name ->
                val f = File(prefsDir, name)
                if (f.exists()) zip.entry("shared_prefs/$name") { f.readBytes() }
            }

            // Cookies: decrypted for cross-device portability, re-encrypted by BackupCrypto
            val cookies = cookieJarManager.exportAll()
            if (cookies.isNotEmpty()) {
                zip.entry("cookies.json") {
                    JSONObject(cookies).toString().toByteArray(Charsets.UTF_8)
                }
            }

            // WebView profile directories (API 33+): best-effort binary copy
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val profilesDir = File(context.filesDir.parent!!, "app_webview/profiles")
                profilesDir.walkSafe { file, relative ->
                    zip.entry("webview/$relative") { file.readBytes() }
                }
            }
        }
        return out.toByteArray()
    }

    private suspend fun buildSettingsJson(): String {
        val themeMode = themeManager.themeMode.first()
        val dynamicColor = themeManager.dynamicColor.first()
        val accentColor = themeManager.accentColor.first()
        val defaultUaMode = themeManager.defaultUaMode.first()
        val defaultEngine = themeManager.defaultEngineType.first()
        val geckoSafeBrowsing = themeManager.geckoSafeBrowsing.first()
        val languageCode = themeManager.languageCode.first()
        val wipe = passwordManager.wipeOnFailedAttempts.first()
        val screenshot = passwordManager.screenshotProtection.first()
        val passwordHash = passwordManager.passwordHash.first()
        val bkEnabled = backupSettings.enabled.first()
        val bkSchedule = backupSettings.schedule.first()
        val bkDirectory = backupSettings.directoryUri.first()
        val bkLastTime = backupSettings.lastBackupTime.first()
        val bkPasswordEnc = backupSettings.getEncryptedPassword()
        val iconsState = simpleIconsManager.state.value
        val iconsImported = iconsState is SimpleIconsState.Imported
        val iconsCount =
            if (iconsImported) (iconsState as SimpleIconsState.Imported).iconCount else 0

        return JSONObject().apply {
            put("theme_mode", themeMode.name)
            put("dynamic_color", dynamicColor)
            if (accentColor != null) put("accent_color", accentColor)
            put("default_ua_mode", defaultUaMode.name)
            put("default_engine", defaultEngine.name)
            put("gecko_safe_browsing", geckoSafeBrowsing)
            put("language_code", languageCode)
            put("wipe_on_failed_attempts", wipe)
            put("screenshot_protection", screenshot)
            if (passwordHash != null) put("password_hash", passwordHash)
            put("backup_enabled", bkEnabled)
            put("backup_schedule", bkSchedule.name)
            if (bkDirectory != null) put("backup_directory_uri", bkDirectory)
            put("backup_last_time", bkLastTime)
            if (bkPasswordEnc != null) put("backup_password_encrypted", bkPasswordEnc)
            put("simple_icons_imported", iconsImported)
            put("simple_icons_count", iconsCount)
        }.toString()
    }

    // ── Apply archive ─────────────────────────────────────────────────────────

    private suspend fun clearExistingData() {
        // Shared spaces are keyed by category id, and a restored category can reuse the id of a
        // local one. Clear them first so it does not open with the local category's logins.
        dataCleaner.clearAllSharedSpaces()

        // Database
        val db = database.openHelper.writableDatabase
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

    private suspend fun applyZipArchive(zipBytes: ByteArray) {
        clearExistingData()
        val cookieMap = mutableMapOf<String, String>()

        ZipInputStream(zipBytes.inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val bytes = zip.readBytes()
                    when {
                        entry.name == "db/dump.sql" ->
                            restoreDatabaseSql(bytes.toString(Charsets.UTF_8))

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

                        entry.name.startsWith("webview/") &&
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
        runCatching { themeManager.setLanguageCode(obj.optString("language_code", "en")) }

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

    // ── Database helpers ──────────────────────────────────────────────────────

    private fun exportDatabaseSql(): String {
        val sb = StringBuilder()
        val db = database.openHelper.readableDatabase
        listOf("categories", "web_apps").forEach { table ->
            val cursor = db.query("SELECT * FROM `$table`")
            cursor.use {
                val cols = it.columnNames
                while (it.moveToNext()) {
                    val values = cols.indices.map { i ->
                        val v = it.getString(i)
                        if (v == null) "NULL" else "'${v.replace("'", "''")}'"
                    }
                    sb.appendLine(
                        "INSERT OR REPLACE INTO `$table` " +
                                "(${cols.joinToString(",") { "`$it`" }}) " +
                                "VALUES (${values.joinToString(",")});"
                    )
                }
            }
        }
        return sb.toString()
    }

    private fun restoreDatabaseSql(sql: String) {
        val db = database.openHelper.writableDatabase
        db.beginTransaction()
        try {
            sql.lineSequence().filter { it.isNotBlank() }.forEach { stmt ->
                val trimmed = stmt.trim()
                // Only allow INSERT OR REPLACE statements into known tables, no arbitrary SQL.
                if (!trimmed.startsWith("INSERT OR REPLACE INTO `")) return@forEach
                val table = trimmed.removePrefix("INSERT OR REPLACE INTO `").substringBefore("`")
                if (table !in RESTORE_ALLOWED_TABLES) return@forEach
                runCatching { db.execSQL(trimmed) }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ── Utilities ─────────────────────────────────────────────────────────────

    private inline fun ZipOutputStream.entry(name: String, block: () -> ByteArray) {
        putNextEntry(ZipEntry(name))
        write(block())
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

    companion object {
        private val RESTORE_ALLOWED_TABLES = setOf("web_apps", "categories")
    }
}
