package io.shellify.app.domain.recovery

/** Checks the app database and gets out of it what can still be read. */
interface DatabaseDoctor {

    suspend fun check(): DatabaseHealth

    /** Reads row by row, so one bad row or page does not cost the others. Never changes the database. */
    suspend fun salvage(): SalvagedDatabase

    /** Writes the readable values of the unreadable rows back and removes rows that are beyond repair. Returns their number. */
    suspend fun repairRows(): Int

    /** Lets go of the database files, so that they can be moved. */
    fun close()
}

/**
 * @property sql the rows in the format of a backup
 * @property changed rows that were kept, but with some of their settings back to the default
 * @property lost rows that are known to exist and cannot be saved
 * @property hasLockedApps true when an app is protected by the lock of the device
 * @property isIncomplete true when parts of the database could not be read, so there may be more lost rows
 */
data class SalvagedDatabase(
    val sql: String,
    val appCount: Int,
    val categoryCount: Int,
    val changed: List<UnreadableRow> = emptyList(),
    val lost: List<UnreadableRow> = emptyList(),
    val hasLockedApps: Boolean = false,
    val isIncomplete: Boolean = false,
) {
    val isEmpty: Boolean get() = appCount == 0 && categoryCount == 0
}
