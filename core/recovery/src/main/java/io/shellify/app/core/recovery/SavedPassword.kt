package io.shellify.app.core.recovery

import kotlinx.coroutines.CancellationException

/**
 * The backup password from the settings, for a user who does not have to type it again. Counts as missing when the settings
 * or the key of the device are broken, which is likely here.
 */
internal class SavedPassword(
    private val readSettings: suspend () -> String?,
    private val openBackup: (ByteArray, String) -> ByteArray,
) {

    suspend fun read(): String? = attempt { readSettings() }

    /** False for a file from another installation or from before the password was changed. */
    suspend fun opens(source: BackupFile): Boolean {
        val password = read() ?: return false
        return attempt { VerifiedBackup.read(source) { openBackup(it, password) } } != null
    }

    private suspend fun <T : Any> attempt(block: suspend () -> T?): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}
