package io.shellify.app.core.backup

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.shellify.app.core.crypto.CryptoManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.io.File

enum class BackupSchedule { NONE, WEEKLY, MONTHLY }

private val Context.backupStore by preferencesDataStore(name = "pwa_backup")

class BackupSettings(private val context: Context, private val crypto: CryptoManager) {

    private val keyEnabled = booleanPreferencesKey("enabled")
    private val keyPasswordEnc = stringPreferencesKey("password_enc")
    private val keyDirectoryUri = stringPreferencesKey("directory_uri")
    private val keySchedule = stringPreferencesKey("schedule")
    private val keyLastBackup = longPreferencesKey("last_backup")

    val enabled: Flow<Boolean> = context.backupStore.data.map { it[keyEnabled] ?: false }

    /** False too for a password from another installation, which cannot be read here. */
    val hasPassword: Flow<Boolean> = context.backupStore.data.map { it[keyPasswordEnc] }
        .distinctUntilChanged()
        .map { it != null && decrypt(it) != null }
        .flowOn(Dispatchers.IO)
    val directoryUri: Flow<String?> = context.backupStore.data.map { it[keyDirectoryUri] }
    val schedule: Flow<BackupSchedule> = context.backupStore.data.map {
        runCatching {
            BackupSchedule.valueOf(
                it[keySchedule] ?: ""
            )
        }.getOrDefault(BackupSchedule.NONE)
    }
    val lastBackupTime: Flow<Long> = context.backupStore.data.map { it[keyLastBackup] ?: 0L }

    /** The schedule to follow now: [BackupSchedule.NONE] while backups are off or something they need is missing. */
    val activeSchedule: Flow<BackupSchedule> =
        combine(enabled, schedule, directoryUri, hasPassword) { isEnabled, schedule, folder, hasPassword ->
            activeSchedule(isEnabled, schedule, hasFolder = folder != null, hasPassword)
        }.distinctUntilChanged()

    suspend fun setEnabled(v: Boolean) = context.backupStore.edit { it[keyEnabled] = v }
    suspend fun setDirectoryUri(uri: String) =
        context.backupStore.edit { it[keyDirectoryUri] = uri }

    suspend fun setSchedule(s: BackupSchedule) =
        context.backupStore.edit { it[keySchedule] = s.name }

    suspend fun setLastBackupTime(t: Long) = context.backupStore.edit { it[keyLastBackup] = t }

    suspend fun setPassword(password: String) {
        val encrypted = crypto.encryptString(password)
        context.backupStore.edit { it[keyPasswordEnc] = encrypted }
    }

    suspend fun clearPassword() {
        context.backupStore.edit { it.remove(keyPasswordEnc) }
    }

    suspend fun getPassword(): String? {
        val enc = context.backupStore.data.first()[keyPasswordEnc] ?: return null
        return decrypt(enc)
    }

    private fun decrypt(encrypted: String): String? = runCatching { crypto.decryptString(encrypted) }.getOrNull()

    /** Returns the raw Keystore-encrypted password string for inclusion in a backup. */
    suspend fun getEncryptedPassword(): String? =
        context.backupStore.data.first()[keyPasswordEnc]

    /** Restores the raw Keystore-encrypted password directly (same-device restore). */
    suspend fun setEncryptedPassword(enc: String) =
        context.backupStore.edit { it[keyPasswordEnc] = enc }

    suspend fun clearAll() {
        context.backupStore.edit { it.clear() }
    }

    /** Reads a restored DataStore file and applies its contents (incl. encrypted password) to the live instance. */
    suspend fun reloadFromFile(restoredFile: File) {
        val tempFile = File(context.cacheDir, "tmp_backup_restore.preferences_pb")
        restoredFile.copyTo(tempFile, overwrite = true)
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val tempStore = PreferenceDataStoreFactory.create(scope = scope) { tempFile }
        try {
            val restored = tempStore.data.first()
            context.backupStore.edit { current ->
                current.clear()
                @Suppress("UNCHECKED_CAST")
                restored.asMap().forEach { (key, value) ->
                    (current as MutablePreferences)[key as Preferences.Key<Any>] = value
                }
            }
        } finally {
            tempFile.delete()
            scope.cancel()
        }
    }

    internal companion object {
        fun activeSchedule(isEnabled: Boolean, schedule: BackupSchedule, hasFolder: Boolean, hasPassword: Boolean): BackupSchedule =
            if (isEnabled && hasFolder && hasPassword) schedule else BackupSchedule.NONE
    }
}
